package wireguard

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"sync"
	"syscall"

	"golang.zx2c4.com/wireguard/conn"
)

// ProtectFunc must exclude the socket from the VPN (VpnService.protect). A non-nil error
// means the socket must not be used.
type ProtectFunc func(fd int) error

type protectError struct{ err error }

func (e *protectError) Error() string { return "socket protection failed: " + e.err.Error() }
func (e *protectError) Unwrap() error { return e.err }

// protectedBind is a UDP conn.Bind that protects every socket before it binds. The standard
// bind has no such hook, so its sockets could carry packets through the tunnel itself.
type protectedBind struct {
	protect ProtectFunc

	mu sync.RWMutex
	c4 *net.UDPConn
	c6 *net.UDPConn
}

func newProtectedBind(p ProtectFunc) *protectedBind { return &protectedBind{protect: p} }

type endpoint struct{ ap netip.AddrPort }

func (e *endpoint) ClearSrc()           {}
func (e *endpoint) SrcToString() string { return "" }
func (e *endpoint) DstToString() string { return e.ap.String() }
func (e *endpoint) DstToBytes() []byte  { b, _ := e.ap.MarshalBinary(); return b }
func (e *endpoint) DstIP() netip.Addr   { return e.ap.Addr() }
func (e *endpoint) SrcIP() netip.Addr   { return netip.Addr{} }

func (b *protectedBind) listen(network string, port int) (*net.UDPConn, error) {
	lc := net.ListenConfig{Control: func(_, _ string, rc syscall.RawConn) error {
		var perr error
		if err := rc.Control(func(fd uintptr) { perr = b.protect(int(fd)) }); err != nil {
			return err
		}
		if perr != nil {
			return &protectError{perr}
		}
		return nil
	}}
	pc, err := lc.ListenPacket(context.Background(), network, fmt.Sprintf(":%d", port))
	if err != nil {
		return nil, err
	}
	return pc.(*net.UDPConn), nil
}

func (b *protectedBind) Open(port uint16) ([]conn.ReceiveFunc, uint16, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if b.c4 != nil || b.c6 != nil {
		return nil, 0, errors.New("bind already open")
	}
	c4, err4 := b.listen("udp4", int(port))
	var pe *protectError
	if errors.As(err4, &pe) {
		return nil, 0, err4
	}
	actual := port
	if c4 != nil {
		actual = uint16(c4.LocalAddr().(*net.UDPAddr).Port)
	}
	c6, err6 := b.listen("udp6", int(actual))
	if errors.As(err6, &pe) {
		if c4 != nil {
			c4.Close()
		}
		return nil, 0, err6
	}
	if c4 == nil && c6 == nil {
		return nil, 0, fmt.Errorf("cannot listen: ipv4: %v; ipv6: %v", err4, err6)
	}
	if c4 == nil {
		actual = uint16(c6.LocalAddr().(*net.UDPAddr).Port)
	}
	b.c4, b.c6 = c4, c6
	var fns []conn.ReceiveFunc
	if c4 != nil {
		fns = append(fns, receiver(c4))
	}
	if c6 != nil {
		fns = append(fns, receiver(c6))
	}
	return fns, actual, nil
}

func receiver(c *net.UDPConn) conn.ReceiveFunc {
	return func(packets [][]byte, sizes []int, eps []conn.Endpoint) (int, error) {
		n, ap, err := c.ReadFromUDPAddrPort(packets[0])
		if err != nil {
			return 0, err // after Close this wraps net.ErrClosed, which wireguard-go expects
		}
		sizes[0] = n
		eps[0] = &endpoint{ap: netip.AddrPortFrom(ap.Addr().Unmap(), ap.Port())}
		return 1, nil
	}
}

func (b *protectedBind) Close() error {
	b.mu.Lock()
	defer b.mu.Unlock()
	var first error
	for _, c := range []*net.UDPConn{b.c4, b.c6} {
		if c != nil {
			if err := c.Close(); err != nil && first == nil {
				first = err
			}
		}
	}
	b.c4, b.c6 = nil, nil
	return first
}

func (b *protectedBind) SetMark(uint32) error { return nil }

func (b *protectedBind) Send(bufs [][]byte, ep conn.Endpoint) error {
	e, ok := ep.(*endpoint)
	if !ok {
		return errors.New("unexpected endpoint type")
	}
	b.mu.RLock()
	c := b.c6
	if e.ap.Addr().Is4() {
		c = b.c4
	}
	b.mu.RUnlock()
	if c == nil {
		return net.ErrClosed
	}
	for _, buf := range bufs {
		if _, err := c.WriteToUDPAddrPort(buf, e.ap); err != nil {
			return err
		}
	}
	return nil
}

func (b *protectedBind) ParseEndpoint(s string) (conn.Endpoint, error) {
	ap, err := netip.ParseAddrPort(s)
	if err != nil {
		return nil, err
	}
	return &endpoint{ap: netip.AddrPortFrom(ap.Addr().Unmap(), ap.Port())}, nil
}

func (b *protectedBind) BatchSize() int { return 1 }
