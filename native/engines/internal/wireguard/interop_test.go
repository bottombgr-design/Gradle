package wireguard

import (
	"bytes"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"fmt"
	"os"
	"strconv"
	"testing"
	"time"
)

// TestInteropWithKernelWireGuard talks to an independent implementation (the Linux kernel's
// WireGuard, set up by the CI workflow) instead of another wireguard-go. It is skipped unless
// the workflow supplies the environment:
//
//	NP_INTEROP_PRIVATE   our private key, base64
//	NP_INTEROP_PEER_PUB  the kernel peer's public key, base64
//	NP_INTEROP_PEER_PORT the kernel peer's UDP port on 127.0.0.1
//
// The kernel peer owns 10.9.0.2 and accepts 10.9.0.1/32 from us. We send an ICMP echo request
// and expect the kernel's echo reply.
func TestInteropWithKernelWireGuard(t *testing.T) {
	privB64, peerB64, portS := os.Getenv("NP_INTEROP_PRIVATE"), os.Getenv("NP_INTEROP_PEER_PUB"), os.Getenv("NP_INTEROP_PEER_PORT")
	if privB64 == "" || peerB64 == "" || portS == "" {
		t.Skip("interop environment not provided")
	}
	priv, err1 := base64.StdEncoding.DecodeString(privB64)
	peer, err2 := base64.StdEncoding.DecodeString(peerB64)
	port, err3 := strconv.Atoi(portS)
	if err1 != nil || err2 != nil || err3 != nil || len(priv) != 32 || len(peer) != 32 {
		t.Fatal("bad interop environment")
	}
	uapi := fmt.Sprintf("private_key=%s\nreplace_peers=true\npublic_key=%s\nendpoint=127.0.0.1:%d\nreplace_allowed_ips=true\nallowed_ip=10.9.0.2/32\n",
		hex.EncodeToString(priv), hex.EncodeToString(peer), port)
	tn, err := New(uapi, 1420, func(int) error { return nil }, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer tn.Close()

	payload := []byte("np-interop-0123456789")
	echo := icmpEcho(8, 0x4e50, 1, payload)
	req := ipv4Header([4]byte{10, 9, 0, 1}, [4]byte{10, 9, 0, 2}, 1, echo)

	deadline := time.Now().Add(30 * time.Second)
	for time.Now().Before(deadline) {
		if !tn.Inject(req) {
			t.Fatal("inject refused")
		}
		pkt, timedOut, closed := tn.Extract(2 * time.Second)
		if closed {
			t.Fatal("tunnel closed")
		}
		if timedOut {
			continue // handshake or first packet still in flight; send again
		}
		if len(pkt) < 28 || pkt[9] != 1 || pkt[20] != 0 {
			t.Fatalf("unexpected packet from kernel peer: %x", pkt)
		}
		if !bytes.Equal(pkt[12:16], []byte{10, 9, 0, 2}) || !bytes.Equal(pkt[16:20], []byte{10, 9, 0, 1}) {
			t.Fatalf("reply has wrong addresses: %x", pkt[12:20])
		}
		if !bytes.Equal(pkt[28:], payload) {
			t.Fatalf("reply payload changed: %q", pkt[28:])
		}
		stats, _ := tn.Stats()
		t.Logf("kernel peer answered; stats:\n%s", stats)
		return
	}
	t.Fatal("no echo reply from the kernel peer within 30s")
}

func checksum(b []byte) uint16 {
	var sum uint32
	for i := 0; i+1 < len(b); i += 2 {
		sum += uint32(binary.BigEndian.Uint16(b[i:]))
	}
	if len(b)%2 == 1 {
		sum += uint32(b[len(b)-1]) << 8
	}
	for sum>>16 != 0 {
		sum = (sum & 0xffff) + sum>>16
	}
	return ^uint16(sum)
}

func icmpEcho(typ byte, id, seq uint16, payload []byte) []byte {
	m := make([]byte, 8+len(payload))
	m[0] = typ
	binary.BigEndian.PutUint16(m[4:], id)
	binary.BigEndian.PutUint16(m[6:], seq)
	copy(m[8:], payload)
	binary.BigEndian.PutUint16(m[2:], checksum(m))
	return m
}

func ipv4Header(src, dst [4]byte, proto byte, payload []byte) []byte {
	p := make([]byte, 20+len(payload))
	p[0] = 0x45
	binary.BigEndian.PutUint16(p[2:], uint16(len(p)))
	p[8] = 64
	p[9] = proto
	copy(p[12:], src[:])
	copy(p[16:], dst[:])
	binary.BigEndian.PutUint16(p[10:], checksum(p[:20]))
	copy(p[20:], payload)
	return p
}
