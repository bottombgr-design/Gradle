package wireguard

import (
	"errors"
	"strings"
	"sync"
	"time"

	"golang.zx2c4.com/wireguard/device"
)

// LogFunc receives short event lines. level: 0 = verbose, 1 = error.
type LogFunc func(level int, msg string)

// Tunnel is one running wireguard-go device bound to in-memory packet queues.
type Tunnel struct {
	dev  *device.Device
	tun  *queueTun
	bind *protectedBind

	closeOnce sync.Once
}

// ErrConfig is returned for any configuration or start failure. It carries no detail on
// purpose: wireguard-go's own messages can quote configuration lines.
var ErrConfig = errors.New("tunnel start failed")

// ErrProtect is returned when a socket could not be protected.
var ErrProtect = errors.New("socket protection failed")

// New starts a tunnel from a wireguard-go UAPI configuration. Nothing is sent before every
// socket is protected. On any error everything opened so far is closed.
func New(uapi string, mtu int, protect ProtectFunc, logf LogFunc) (*Tunnel, error) {
	if protect == nil {
		return nil, ErrProtect
	}
	if logf == nil {
		logf = func(int, string) {}
	}
	t := newQueueTun(mtu)
	b := newProtectedBind(protect)
	logger := &device.Logger{
		Verbosef: func(string, ...any) {},
		Errorf:   func(format string, args ...any) { logf(1, sprintf(format, args...)) },
	}
	dev := device.NewDevice(t, b, logger)
	if err := dev.IpcSet(uapi); err != nil {
		dev.Close()
		return nil, ErrConfig
	}
	if err := dev.Up(); err != nil {
		dev.Close()
		var pe *protectError
		if errors.As(err, &pe) {
			return nil, ErrProtect
		}
		return nil, ErrConfig
	}
	return &Tunnel{dev: dev, tun: t, bind: b}, nil
}

func (t *Tunnel) Close() {
	t.closeOnce.Do(func() { t.dev.Close() })
}

// Inject queues one IP packet from the app into the tunnel.
func (t *Tunnel) Inject(pkt []byte) bool { return t.tun.inject(pkt) }

// Extract waits for one packet that came out of the tunnel.
func (t *Tunnel) Extract(timeout time.Duration) (pkt []byte, timedOut, closed bool) {
	return t.tun.extract(timeout)
}

// Dropped counts packets discarded because a queue was full or a packet was oversized.
func (t *Tunnel) Dropped() uint64 { return t.tun.dropped.Load() }

var statKeys = map[string]bool{
	"public_key":               true,
	"last_handshake_time_sec":  true,
	"last_handshake_time_nsec": true,
	"rx_bytes":                 true,
	"tx_bytes":                 true,
}

// Stats returns only the statistics lines of wireguard-go's status output. The raw output
// contains the private key, so it must never leave this package.
func (t *Tunnel) Stats() (string, error) {
	raw, err := t.dev.IpcGet()
	if err != nil {
		return "", ErrConfig
	}
	var out strings.Builder
	for _, line := range strings.Split(raw, "\n") {
		key, _, ok := strings.Cut(line, "=")
		if ok && statKeys[key] {
			out.WriteString(line)
			out.WriteByte('\n')
		}
	}
	return out.String(), nil
}
