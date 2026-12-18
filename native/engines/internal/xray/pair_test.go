//go:build linux

package xray

import (
	"bytes"
	"syscall"
	"testing"
	"time"
)

func newTestPair(t *testing.T) *packetPair {
	t.Helper()
	p, err := newPacketPair()
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(p.close)
	return p
}

func TestPacketsFromTheEngineKeepTheirBoundaries(t *testing.T) {
	p := newTestPair(t)
	a, b := bytes.Repeat([]byte{1}, 60), bytes.Repeat([]byte{2}, 1400)
	for _, pkt := range [][]byte{a, b} {
		if _, err := syscall.Write(p.theirs, pkt); err != nil {
			t.Fatal(err)
		}
	}
	buf := make([]byte, 2048)
	if n := p.receive(buf, time.Second); n != 60 || !bytes.Equal(buf[:n], a) {
		t.Fatalf("first packet: %d", n)
	}
	if n := p.receive(buf, time.Second); n != 1400 || !bytes.Equal(buf[:n], b) {
		t.Fatalf("second packet: %d", n)
	}
	if c := p.counters(); c.FromEnginePackets != 2 || c.FromEngineBytes != 1460 {
		t.Fatalf("counters %+v", c)
	}
}

func TestPacketsToTheEngineArriveWhole(t *testing.T) {
	p := newTestPair(t)
	pkt := bytes.Repeat([]byte{7}, 500)
	if !p.send(pkt) {
		t.Fatal("send refused")
	}
	got := make([]byte, 2048)
	n, err := syscall.Read(p.theirs, got)
	if err != nil || n != 500 || !bytes.Equal(got[:n], pkt) {
		t.Fatalf("n=%d err=%v", n, err)
	}
}

func TestReceiveTimesOutWithZero(t *testing.T) {
	p := newTestPair(t)
	start := time.Now()
	if n := p.receive(make([]byte, 64), 50*time.Millisecond); n != 0 {
		t.Fatalf("got %d", n)
	}
	if time.Since(start) < 40*time.Millisecond {
		t.Fatal("returned early")
	}
}

func TestAnEngineThatDoesNotReadCannotMakeSendWaitOrGrowMemory(t *testing.T) {
	p := newTestPair(t)
	pkt := bytes.Repeat([]byte{9}, 1400)
	done := make(chan bool)
	go func() {
		refused := false
		for i := 0; i < 20000 && !refused; i++ {
			refused = !p.send(pkt)
		}
		done <- refused
	}()
	select {
	case refused := <-done:
		if !refused {
			t.Fatal("the buffer never filled; send must refuse when the engine is not reading")
		}
	case <-time.After(10 * time.Second):
		t.Fatal("send blocked")
	}
	if p.counters().ToEngineDropped == 0 {
		t.Fatal("the refusal must be counted")
	}
}

func TestTheReceiveQueueIsBounded(t *testing.T) {
	p := newTestPair(t)
	pkt := bytes.Repeat([]byte{3}, 100)
	for i := 0; i < queueDepth*4; i++ {
		if _, err := syscall.Write(p.theirs, pkt); err != nil {
			t.Fatal(err)
		}
	}
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		c := p.counters()
		if c.FromEnginePackets+c.FromEngineDropped >= uint64(queueDepth*4) {
			break
		}
		time.Sleep(10 * time.Millisecond)
	}
	if c := p.counters(); c.FromEnginePackets > queueDepth || c.FromEngineDropped == 0 {
		t.Fatalf("queue not bounded: %+v", c)
	}
}

func TestAnOversizedPacketForTheCallerBufferIsDroppedNotTruncated(t *testing.T) {
	p := newTestPair(t)
	if _, err := syscall.Write(p.theirs, bytes.Repeat([]byte{1}, 1000)); err != nil {
		t.Fatal(err)
	}
	if n := p.receive(make([]byte, 100), time.Second); n != 0 {
		t.Fatalf("got %d", n)
	}
	if p.counters().FromEngineDropped != 1 {
		t.Fatal("drop not counted")
	}
}

func TestCloseUnblocksReceiveAndIsIdempotent(t *testing.T) {
	p, err := newPacketPair()
	if err != nil {
		t.Fatal(err)
	}
	result := make(chan int)
	go func() { result <- p.receive(make([]byte, 64), time.Minute) }()
	time.Sleep(50 * time.Millisecond)
	p.close()
	p.close()
	select {
	case n := <-result:
		if n != -1 {
			t.Fatalf("got %d", n)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("receive did not return after close")
	}
	if p.send([]byte{1}) {
		t.Fatal("send must fail after close")
	}
	if n := p.receive(make([]byte, 64), time.Second); n != -1 {
		t.Fatalf("receive after close: %d", n)
	}
}

func TestSendRejectsEmptyAndOversizedPackets(t *testing.T) {
	p := newTestPair(t)
	if p.send(nil) || p.send(make([]byte, maxPacket+1)) {
		t.Fatal("must be refused")
	}
}
