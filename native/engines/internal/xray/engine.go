//go:build linux

package xray

import (
	"bytes"
	"errors"
	"fmt"
	"os"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/xtls/xray-core/core"
	"github.com/xtls/xray-core/infra/conf/serial"
	"github.com/xtls/xray-core/transport/internet"

	// Only what the engine needs is linked and registered. In particular not the commander (a gRPC
	// control API), the metrics listener, or the local proxy inbounds (socks, http, dokodemo):
	// each would be a way for another app on the device to reach this engine.
	_ "github.com/xtls/xray-core/app/dispatcher"
	_ "github.com/xtls/xray-core/app/dns"
	_ "github.com/xtls/xray-core/app/log"
	_ "github.com/xtls/xray-core/app/policy"
	_ "github.com/xtls/xray-core/app/proxyman/inbound"
	_ "github.com/xtls/xray-core/app/proxyman/outbound"
	_ "github.com/xtls/xray-core/app/router"
	_ "github.com/xtls/xray-core/app/stats"
	_ "github.com/xtls/xray-core/proxy/blackhole"
	_ "github.com/xtls/xray-core/proxy/freedom"
	_ "github.com/xtls/xray-core/proxy/tun"
	_ "github.com/xtls/xray-core/proxy/vless/outbound"
	_ "github.com/xtls/xray-core/transport/internet/reality"
	_ "github.com/xtls/xray-core/transport/internet/tagged/taggedimpl"
	_ "github.com/xtls/xray-core/transport/internet/tcp"
	_ "github.com/xtls/xray-core/transport/internet/tls"
	_ "github.com/xtls/xray-core/transport/internet/udp"
	_ "github.com/xtls/xray-core/transport/internet/websocket"
)

// tunFDVariable is the variable Xray's Android TUN inbound reads its descriptor from.
const tunFDVariable = "XRAY_TUN_FD"

var (
	// ErrAlreadyRunning: the descriptor reaches Xray through a process-wide variable, so one Xray
	// engine runs per process at a time.
	ErrAlreadyRunning = errors.New("an Xray engine is already running")
	errNoProtector    = errors.New("no socket protector is installed")
	errProtectFailed  = errors.New("a socket could not be protected from the tunnel")
)

// StartError is a failure to start. The message has had every configuration value removed.
type StartError struct{ Message string }

func (e *StartError) Error() string { return "the Xray engine could not start: " + e.Message }

var (
	startMu   sync.Mutex
	running   bool
	hookOnce  sync.Once
	hookErr   error
	protector atomic.Pointer[func(fd int) bool]
)

// socketsRefused counts sockets that were made unusable because they could not be protected.
var socketsRefused atomic.Uint64

var (
	nullOnce sync.Once
	nullFile *os.File
)

// poison makes the socket behind c unusable. Xray applies its socket controllers but only logs
// an error they return and then uses the socket anyway, so returning an error is not a refusal.
// Replacing the descriptor with /dev/null is: the real socket is closed before it ever connected
// or sent, and Xray's next connect or bind on it fails with "not a socket". The descriptor number
// stays valid, so Xray and the Go runtime still close it exactly once.
func poison(c syscall.RawConn) {
	nullOnce.Do(func() { nullFile, _ = os.OpenFile(os.DevNull, os.O_RDWR, 0) })
	if nullFile == nil {
		return
	}
	_ = c.Control(func(fd uintptr) {
		_ = syscall.Dup3(int(nullFile.Fd()), int(fd), syscall.O_CLOEXEC)
	})
}

// controlSocket runs before every socket Xray opens connects or binds. With no protector, or if
// protection fails, the socket is poisoned so that it can never carry a packet.
func controlSocket(network, address string, c syscall.RawConn) error {
	p := protector.Load()
	if p == nil {
		socketsRefused.Add(1)
		poison(c)
		return errNoProtector
	}
	ok := false
	if err := c.Control(func(fd uintptr) { ok = (*p)(int(fd)) }); err != nil {
		socketsRefused.Add(1)
		poison(c)
		return err
	}
	if !ok {
		socketsRefused.Add(1)
		poison(c)
		return errProtectFailed
	}
	return nil
}

// installHooks routes every socket Xray opens through controlSocket. The hooks cannot be
// removed, so they are installed once and consult the current protector.
func installHooks() error {
	hookOnce.Do(func() {
		if hookErr = internet.RegisterDialerController(controlSocket); hookErr != nil {
			return
		}
		hookErr = internet.RegisterListenerController(controlSocket)
	})
	return hookErr
}

// Engine is one running Xray instance and the packet pair it reads and writes.
type Engine struct {
	inst *core.Instance
	pair *packetPair
	once sync.Once
}

// Start validates config (see Sanitize), runs Xray with it, and returns the engine. protect is
// called, before connect, for every socket Xray opens; if it answers false that socket is refused.
func Start(config []byte, mtu int, protect func(fd int) bool) (engine *Engine, err error) {
	if protect == nil {
		return nil, &StartError{Message: "no socket protector was given"}
	}
	clean, err := Sanitize(config, mtu)
	if err != nil {
		return nil, err
	}
	secrets := secretsOf(config)

	startMu.Lock()
	defer startMu.Unlock()
	if running {
		return nil, ErrAlreadyRunning
	}
	if err := installHooks(); err != nil {
		return nil, &StartError{Message: "the socket hooks could not be installed"}
	}

	pair, err := newPacketPair()
	if err != nil {
		return nil, &StartError{Message: err.Error()}
	}
	protector.Store(&protect)
	var inst *core.Instance
	defer func() {
		// Any failure leaves nothing behind: no descriptor, no protector, no variable.
		_ = os.Unsetenv(tunFDVariable)
		if r := recover(); r != nil {
			err = &StartError{Message: "the engine failed unexpectedly"}
		}
		if err != nil {
			if inst != nil {
				_ = inst.Close()
			}
			pair.close()
			protector.Store(nil)
			engine = nil
		}
	}()

	if err := os.Setenv(tunFDVariable, pair.engineFD()); err != nil {
		return nil, &StartError{Message: "the descriptor could not be passed to the engine"}
	}
	parsed, err := serial.LoadJSONConfig(bytes.NewReader(clean))
	if err != nil {
		return nil, &StartError{Message: Redact(fmt.Sprint("the configuration was not accepted: ", err), secrets)}
	}
	inst, err = core.New(parsed)
	if err != nil {
		return nil, &StartError{Message: Redact(fmt.Sprint("the engine could not be built: ", err), secrets)}
	}
	if err = inst.Start(); err != nil {
		return nil, &StartError{Message: Redact(fmt.Sprint("the engine did not start: ", err), secrets)}
	}
	running = true
	return &Engine{inst: inst, pair: pair}, nil
}

// Close stops Xray and releases everything. Idempotent. It returns after Xray has stopped.
func (e *Engine) Close() {
	e.once.Do(func() {
		func() {
			defer func() { _ = recover() }()
			_ = e.inst.Close()
		}()
		e.pair.close()
		protector.Store(nil)
		startMu.Lock()
		running = false
		startMu.Unlock()
	})
}

// Send hands an IP packet to the engine. False means it was dropped (counted).
func (e *Engine) Send(pkt []byte) bool { return e.pair.send(pkt) }

// Receive waits up to timeout for a packet from the engine. See packetPair.receive.
func (e *Engine) Receive(buf []byte, timeout time.Duration) int { return e.pair.receive(buf, timeout) }

// Counters reports packets and bytes in each direction and the drops.
func (e *Engine) Counters() Counters {
	c := e.pair.counters()
	c.SocketsRefused = socketsRefused.Load()
	return c
}
