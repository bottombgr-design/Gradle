//go:build linux

package xray

import (
	"errors"
	"os"
	"strconv"
	"sync"
	"sync/atomic"
	"syscall"
	"time"
)

const (
	// queueDepth bounds the packets waiting for the dispatcher. A full queue drops and counts.
	queueDepth = 256
	maxPacket  = 65535
	bufferSize = 1 << 20
)

// Counters are packets and bytes seen at the app's end of the pair.
type Counters struct {
	ToEnginePackets, ToEngineBytes     uint64
	FromEnginePackets, FromEngineBytes uint64
	ToEngineDropped, FromEngineDropped uint64
	// SocketsRefused counts engine sockets made unusable because they could not be protected.
	SocketsRefused uint64
}

// packetPair is a datagram socketpair. Xray's TUN inbound gets one end as its "TUN device" and
// reads and writes whole IP packets on it; the app keeps the other. Datagram semantics keep the
// packet boundaries that a real TUN device has.
type packetPair struct {
	file   *os.File
	rc     syscall.RawConn
	theirs int

	rx   chan []byte
	done chan struct{}
	once sync.Once

	toPackets, toBytes, fromPackets, fromBytes, toDropped, fromDropped atomic.Uint64
}

func newPacketPair() (*packetPair, error) {
	fds, err := syscall.Socketpair(syscall.AF_UNIX, syscall.SOCK_DGRAM|syscall.SOCK_CLOEXEC, 0)
	if err != nil {
		return nil, errors.New("could not create the packet pair")
	}
	for _, fd := range fds {
		_ = syscall.SetsockoptInt(fd, syscall.SOL_SOCKET, syscall.SO_SNDBUF, bufferSize)
		_ = syscall.SetsockoptInt(fd, syscall.SOL_SOCKET, syscall.SO_RCVBUF, bufferSize)
	}
	// Our end is non-blocking so reads join the Go poller and writes can refuse instead of wait.
	if err := syscall.SetNonblock(fds[0], true); err != nil {
		_ = syscall.Close(fds[0])
		_ = syscall.Close(fds[1])
		return nil, errors.New("could not configure the packet pair")
	}
	file := os.NewFile(uintptr(fds[0]), "np-xray-pair")
	rc, err := file.SyscallConn()
	if err != nil {
		_ = file.Close()
		_ = syscall.Close(fds[1])
		return nil, errors.New("could not configure the packet pair")
	}
	p := &packetPair{file: file, rc: rc, theirs: fds[1], rx: make(chan []byte, queueDepth), done: make(chan struct{})}
	go p.readLoop()
	return p, nil
}

// engineFD is the descriptor Xray is given. The pair owns it and closes it in close.
func (p *packetPair) engineFD() string { return strconv.Itoa(p.theirs) }

func (p *packetPair) readLoop() {
	buf := make([]byte, maxPacket)
	for {
		n, err := p.file.Read(buf)
		if err != nil {
			return
		}
		if n == 0 {
			continue
		}
		pkt := make([]byte, n)
		copy(pkt, buf[:n])
		select {
		case p.rx <- pkt:
			p.fromPackets.Add(1)
			p.fromBytes.Add(uint64(n))
		default:
			p.fromDropped.Add(1)
		}
	}
}

// send hands one IP packet to Xray. It never waits: when Xray is not keeping up the packet is
// dropped and counted, so the queue in the kernel is the only buffer and it is bounded.
func (p *packetPair) send(pkt []byte) bool {
	if len(pkt) == 0 || len(pkt) > maxPacket {
		p.toDropped.Add(1)
		return false
	}
	var werr error
	if err := p.rc.Write(func(fd uintptr) bool {
		_, werr = syscall.Write(int(fd), pkt)
		return true // one attempt, never wait for writability
	}); err != nil {
		return false
	}
	if werr != nil {
		p.toDropped.Add(1)
		return false
	}
	p.toPackets.Add(1)
	p.toBytes.Add(uint64(len(pkt)))
	return true
}

// receive waits up to timeout for a packet from Xray. It returns the length, 0 on timeout (or a
// packet that did not fit buf, which is dropped and counted), and -1 once the pair is closed.
func (p *packetPair) receive(buf []byte, timeout time.Duration) int {
	timer := time.NewTimer(timeout)
	defer timer.Stop()
	select {
	case pkt := <-p.rx:
		if len(pkt) > len(buf) {
			p.fromDropped.Add(1)
			return 0
		}
		return copy(buf, pkt)
	case <-timer.C:
		return 0
	case <-p.done:
		return -1
	}
}

func (p *packetPair) counters() Counters {
	return Counters{
		ToEnginePackets: p.toPackets.Load(), ToEngineBytes: p.toBytes.Load(),
		FromEnginePackets: p.fromPackets.Load(), FromEngineBytes: p.fromBytes.Load(),
		ToEngineDropped: p.toDropped.Load(), FromEngineDropped: p.fromDropped.Load(),
	}
}

// close releases both ends. Call it after Xray has stopped using the descriptor. Idempotent.
func (p *packetPair) close() {
	p.once.Do(func() {
		close(p.done)
		_ = p.file.Close()
		_ = syscall.Close(p.theirs)
	})
}
