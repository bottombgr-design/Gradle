package wireguard

import (
	"bytes"
	"crypto/rand"
	"encoding/binary"
	"encoding/hex"
	"errors"
	"fmt"
	"net"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"golang.org/x/crypto/curve25519"
)

const sharedPSK = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"

type keyPair struct{ priv, pub [32]byte }

func newKeyPair(t *testing.T) keyPair {
	t.Helper()
	var k keyPair
	if _, err := rand.Read(k.priv[:]); err != nil {
		t.Fatal(err)
	}
	k.priv[0] &= 248
	k.priv[31] = (k.priv[31] & 127) | 64
	pub, err := curve25519.X25519(k.priv[:], curve25519.Basepoint)
	if err != nil {
		t.Fatal(err)
	}
	copy(k.pub[:], pub)
	return k
}

func freeUDPPort(t *testing.T) int {
	t.Helper()
	c, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	return c.LocalAddr().(*net.UDPAddr).Port
}

func cfg(self keyPair, listen int, peer keyPair, peerPort int, allowed string) string {
	var sb strings.Builder
	fmt.Fprintf(&sb, "private_key=%s\nlisten_port=%d\nreplace_peers=true\n", hex.EncodeToString(self.priv[:]), listen)
	fmt.Fprintf(&sb, "public_key=%s\n", hex.EncodeToString(peer.pub[:]))
	// Same names WireGuardUapi.kt emits; both sides must accept them and agree on the key.
	fmt.Fprintf(&sb, "preshared_key=%s\npersistent_keepalive_interval=25\n", sharedPSK)
	if peerPort != 0 {
		fmt.Fprintf(&sb, "endpoint=127.0.0.1:%d\n", peerPort)
	}
	fmt.Fprintf(&sb, "replace_allowed_ips=true\nallowed_ip=%s\n", allowed)
	return sb.String()
}

func ipv4Packet(src, dst [4]byte, payload []byte) []byte {
	p := make([]byte, 20+len(payload))
	p[0] = 0x45
	binary.BigEndian.PutUint16(p[2:], uint16(len(p)))
	p[8] = 64
	p[9] = 17
	copy(p[12:], src[:])
	copy(p[16:], dst[:])
	copy(p[20:], payload)
	return p
}

func allowAll(int) error { return nil }

func TestTwoPeersExchangePacketsOverLoopback(t *testing.T) {
	a, b := newKeyPair(t), newKeyPair(t)
	pa, pb := freeUDPPort(t), freeUDPPort(t)
	var protectedA atomic.Int32
	ta, err := New(cfg(a, pa, b, pb, "10.9.0.2/32"), 1420, func(int) error { protectedA.Add(1); return nil }, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer ta.Close()
	tb, err := New(cfg(b, pb, a, 0, "10.9.0.1/32"), 1420, allowAll, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer tb.Close()
	if protectedA.Load() == 0 {
		t.Fatal("no socket was passed to protect before use")
	}

	want := ipv4Packet([4]byte{10, 9, 0, 1}, [4]byte{10, 9, 0, 2}, []byte("hello through the tunnel"))
	if !ta.Inject(want) {
		t.Fatal("inject refused")
	}
	got, timedOut, closed := tb.Extract(10 * time.Second)
	if timedOut || closed {
		t.Fatalf("no packet arrived (timedOut=%v closed=%v)", timedOut, closed)
	}
	if !bytes.Equal(got, want) {
		t.Fatalf("packet changed in transit: %x vs %x", got, want)
	}

	// And back.
	reply := ipv4Packet([4]byte{10, 9, 0, 2}, [4]byte{10, 9, 0, 1}, []byte("reply"))
	if !tb.Inject(reply) {
		t.Fatal("reply inject refused")
	}
	got, timedOut, _ = ta.Extract(10 * time.Second)
	if timedOut || !bytes.Equal(got, reply) {
		t.Fatalf("reply not received (timedOut=%v)", timedOut)
	}

	stats, err := ta.Stats()
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stats, "tx_bytes=") || !strings.Contains(stats, "rx_bytes=") || !strings.Contains(stats, "last_handshake_time_sec=") {
		t.Fatalf("statistics incomplete: %q", stats)
	}
	if strings.Contains(stats, "last_handshake_time_sec=0\n") {
		t.Fatalf("no handshake recorded: %q", stats)
	}
	for _, secret := range []string{"private_key", "preshared_key", hex.EncodeToString(a.priv[:])} {
		if strings.Contains(stats, secret) {
			t.Fatalf("statistics leak %q", secret)
		}
	}
}

func TestProtectFailureStopsStartAndLeavesNoSocket(t *testing.T) {
	a, b := newKeyPair(t), newKeyPair(t)
	port := freeUDPPort(t)
	_, err := New(cfg(a, port, b, 51820, "10.9.0.2/32"), 1420, func(int) error { return errors.New("denied") }, nil)
	if !errors.Is(err, ErrProtect) {
		t.Fatalf("want ErrProtect, got %v", err)
	}
	// The port must be free again: nothing may stay open after the failure.
	c, err := net.ListenPacket("udp4", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		t.Fatalf("socket left open after failed start: %v", err)
	}
	c.Close()
}

func TestBadConfigurationIsRejectedWithoutDetail(t *testing.T) {
	_, err := New("private_key=not-hex\n", 1420, allowAll, nil)
	if !errors.Is(err, ErrConfig) {
		t.Fatalf("want ErrConfig, got %v", err)
	}
	if strings.Contains(err.Error(), "not-hex") {
		t.Fatal("error quotes configuration")
	}
}

func TestNilProtectIsRefused(t *testing.T) {
	if _, err := New("", 1420, nil, nil); !errors.Is(err, ErrProtect) {
		t.Fatalf("want ErrProtect, got %v", err)
	}
}

func TestCloseIsIdempotentAndUnblocksExtract(t *testing.T) {
	a, b := newKeyPair(t), newKeyPair(t)
	tn, err := New(cfg(a, freeUDPPort(t), b, 0, "10.9.0.2/32"), 1420, allowAll, nil)
	if err != nil {
		t.Fatal(err)
	}
	done := make(chan bool)
	go func() { _, _, closed := tn.Extract(30 * time.Second); done <- closed }()
	time.Sleep(100 * time.Millisecond)
	tn.Close()
	tn.Close()
	select {
	case closed := <-done:
		if !closed {
			t.Fatal("extract did not report closed")
		}
	case <-time.After(5 * time.Second):
		t.Fatal("extract stayed blocked after close")
	}
	if tn.Inject([]byte{0x45}) {
		t.Fatal("inject accepted after close")
	}
}

func TestQueuesAreBounded(t *testing.T) {
	q := newQueueTun(1420)
	accepted := 0
	for i := 0; i < QueueLen*2; i++ {
		if q.inject([]byte{0x45, 0, 0, 20}) {
			accepted++
		}
	}
	if accepted != QueueLen || q.dropped.Load() != QueueLen {
		t.Fatalf("accepted=%d dropped=%d", accepted, q.dropped.Load())
	}
}
