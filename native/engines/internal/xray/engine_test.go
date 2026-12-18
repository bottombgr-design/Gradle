//go:build linux

package xray

import (
	"errors"
	"os"
	"strings"
	"testing"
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
