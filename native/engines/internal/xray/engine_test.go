//go:build linux

package xray

import (
	"context"
	"errors"
	"net"
	"os"
	"strings"
	"syscall"
	"testing"
	"time"
)

func openDescriptors(t *testing.T) int {
	t.Helper()
	entries, err := os.ReadDir("/proc/self/fd")
	if err != nil {
		t.Skip("no /proc/self/fd")
	}
	return len(entries)
}

func TestStartRefusesWhatSanitizeRefuses(t *testing.T) {
	_, err := Start([]byte(`{"inbounds":[{"protocol":"socks"}],"outbounds":[{"protocol":"blackhole"}]}`), 1400, func(int) bool { return true })
	var ce *ConfigError
	if !errors.As(err, &ce) {
		t.Fatalf("got %v", err)
	}
	if running {
		t.Fatal("nothing may be marked as running")
	}
}

func TestStartRequiresAProtector(t *testing.T) {
	if _, err := Start([]byte(goodConfig), 1400, nil); err == nil {
		t.Fatal("must refuse without a protector")
	}
}

// On a plain Linux host Xray's TUN inbound opens /dev/net/tun itself, which an unprivileged test
// cannot do, so the start fails here. What matters is that nothing is left behind.
// (On Android the inbound takes the descriptor from the variable; that path is exercised by the
// instrumented test on a device.)
func TestAFailedStartLeavesNothingBehind(t *testing.T) {
	before := openDescriptors(t)
	secret := "SECRET-VALUE-1234567890"
	cfg := `{"inbounds":[{"protocol":"tun"}],"outbounds":[{"protocol":"freedom","tag":"` + secret + `","settings":{"redirect":"127.0.0.1:9"}}]}`
	e, err := Start([]byte(cfg), 1400, func(int) bool { return true })
	if err == nil {
		e.Close() // a privileged host can create the device; nothing more to check then
		t.Skip("the host allowed a TUN device")
	}
	if strings.Contains(err.Error(), secret) {
		t.Fatalf("the error quotes a configuration value: %v", err)
	}
	if running {
		t.Fatal("running must be false after a failed start")
	}
	if protector.Load() != nil {
		t.Fatal("the protector must be cleared")
	}
	if _, set := os.LookupEnv(tunFDVariable); set {
		t.Fatal("the descriptor variable must be cleared")
	}
	if after := openDescriptors(t); after > before {
		t.Fatalf("leaked descriptors: %d -> %d", before, after)
	}
}

// Xray applies its socket controllers but only logs the errors they return, so a refusal has to
// make the socket itself unusable. These tests use the same hook Xray calls.
func listenWith(t *testing.T) error {
	t.Helper()
	lc := net.ListenConfig{Control: controlSocket}
	pc, err := lc.ListenPacket(context.Background(), "udp", "127.0.0.1:0")
	if err == nil {
		pc.Close()
	}
	return err
}

func dialWith() error {
	d := net.Dialer{Control: controlSocket, Timeout: 2 * time.Second}
	c, err := d.Dial("tcp", "127.0.0.1:9")
	if err == nil {
		c.Close()
	}
	return err
}

func TestAnUnprotectableSocketCannotBeBoundOrConnected(t *testing.T) {
	deny := func(int) bool { return false }
	protector.Store(&deny)
	t.Cleanup(func() { protector.Store(nil) })
	before := socketsRefused.Load()
	if err := listenWith(t); err == nil {
		t.Fatal("a listener whose protect failed must not open")
	}
	if err := dialWith(); err == nil {
		t.Fatal("a dial whose protect failed must not connect")
	}
	if got := socketsRefused.Load() - before; got != 2 {
		t.Fatalf("refused %d sockets, want 2", got)
	}
}

func TestWithoutAProtectorNoSocketOpens(t *testing.T) {
	protector.Store(nil)
	if err := listenWith(t); err == nil {
		t.Fatal("must refuse")
	}
}

func TestAProtectedSocketWorksAndIsOfferedToProtect(t *testing.T) {
	var calls int
	allow := func(fd int) bool { calls++; return fd > 2 }
	protector.Store(&allow)
	t.Cleanup(func() { protector.Store(nil) })
	if err := listenWith(t); err != nil {
		t.Fatal(err)
	}
	if calls != 1 {
		t.Fatalf("protect called %d times", calls)
	}
}

// Even when the hook's error is ignored, as Xray does, the descriptor is dead.
func TestAPoisonedDescriptorFailsEveryUse(t *testing.T) {
	deny := func(int) bool { return false }
	protector.Store(&deny)
	t.Cleanup(func() { protector.Store(nil) })
	fd, err := syscall.Socket(syscall.AF_INET, syscall.SOCK_DGRAM, 0)
	if err != nil {
		t.Fatal(err)
	}
	f := os.NewFile(uintptr(fd), "probe")
	defer f.Close()
	rc, _ := f.SyscallConn()
	_ = controlSocket("udp", "", rc) // the error is ignored on purpose
	var cerr error
	_ = rc.Control(func(fd uintptr) {
		cerr = syscall.Connect(int(fd), &syscall.SockaddrInet4{Port: 9, Addr: [4]byte{127, 0, 0, 1}})
	})
	if cerr == nil {
		t.Fatal("a poisoned descriptor must not connect")
	}
}
