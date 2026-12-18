// Package tunnel runs wireguard-go inside the app process. It never opens a TUN device and
// never opens a socket that has not been passed to the protect callback first.
package wireguard

import (
	"os"
	"sync"
	"sync/atomic"
	"time"

	"golang.zx2c4.com/wireguard/tun"
)

// QueueLen bounds each direction. Packets beyond it are dropped and counted, never buffered
// without limit.
const QueueLen = 256

// queueTun is a tun.Device whose "interface" is a pair of bounded in-memory queues.
// in: packets from the app going into the tunnel (wireguard-go reads these and encrypts).
// out: decrypted packets from wireguard-go going back to the app.
type queueTun struct {
	mtu       int
	in        chan []byte
	out       chan []byte
	events    chan tun.Event
	closed    chan struct{}
	closeOnce sync.Once
	dropped   atomic.Uint64
}

func newQueueTun(mtu int) *queueTun {
	t := &queueTun{
		mtu:    mtu,
		in:     make(chan []byte, QueueLen),
		out:    make(chan []byte, QueueLen),
		events: make(chan tun.Event, 1),
		closed: make(chan struct{}),
	}
	t.events <- tun.EventUp
	return t
}

func (t *queueTun) File() *os.File { return nil }

func (t *queueTun) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	select {
	case pkt := <-t.in:
		if offset > len(bufs[0]) {
			return 0, nil
		}
		n := copy(bufs[0][offset:], pkt)
		if n < len(pkt) {
			t.dropped.Add(1) // larger than wireguard-go's buffer; cannot be sent
			return 0, nil
		}
		sizes[0] = n
		return 1, nil
	case <-t.closed:
		return 0, os.ErrClosed
	}
}

func (t *queueTun) Write(bufs [][]byte, offset int) (int, error) {
	select {
	case <-t.closed:
		return 0, os.ErrClosed
	default:
	}
	for _, b := range bufs {
		if offset > len(b) {
			continue
		}
		pkt := append([]byte(nil), b[offset:]...)
		select {
		case t.out <- pkt:
		default:
			t.dropped.Add(1)
		}
	}
	return len(bufs), nil
}

func (t *queueTun) MTU() (int, error)        { return t.mtu, nil }
func (t *queueTun) Name() (string, error)    { return "np-wg", nil }
func (t *queueTun) Events() <-chan tun.Event { return t.events }
func (t *queueTun) BatchSize() int           { return 1 }

func (t *queueTun) Close() error {
	t.closeOnce.Do(func() {
		close(t.closed)
		close(t.events)
	})
	return nil
}

// inject queues a packet for encryption. It reports false when the queue is full or the
// tunnel is closed; it never blocks.
func (t *queueTun) inject(pkt []byte) bool {
	select {
	case <-t.closed:
		return false
	default:
	}
	cp := append([]byte(nil), pkt...)
	select {
	case t.in <- cp:
		return true
	default:
		t.dropped.Add(1)
		return false
	}
}

// extract waits up to timeout for a decrypted packet. It returns the packet, whether the
// wait timed out, and whether the tunnel is closed.
func (t *queueTun) extract(timeout time.Duration) (pkt []byte, timedOut bool, closed bool) {
	timer := time.NewTimer(timeout)
	defer timer.Stop()
	select {
	case p := <-t.out:
		return p, false, false
	case <-t.closed:
		return nil, false, true
	case <-timer.C:
		return nil, true, false
	}
}
