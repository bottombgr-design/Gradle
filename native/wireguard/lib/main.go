// Command lib builds the shared library the app loads. Its C interface is declared in
// np_wg.h; jni.c adapts it to the JVM.
package main

/*
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "np_wg.h"

static inline int np_call_protect(np_protect_fn f, void *ctx, int fd) { return f(ctx, fd); }
static inline void np_call_log(np_log_fn f, void *ctx, int level, const char *msg) { f(ctx, level, msg); }
*/
import "C"

import (
	"errors"
	"sync"
	"time"
	"unsafe"

	"org.netplatform/wgbridge/internal/tunnel"
)

const (
	errInvalidArgument = -1
	errConfig          = -2
	errProtect         = -3
	errInternal        = -4
	maxConfigBytes     = 1 << 20
)

var (
	mu      sync.Mutex
	nextID  int32 = 1
	tunnels       = map[int32]*tunnel.Tunnel{}
)

func lookup(h C.int) *tunnel.Tunnel {
	mu.Lock()
	defer mu.Unlock()
	return tunnels[int32(h)]
}

//export np_wg_version
func np_wg_version() *C.char { return C.CString("np-wgbridge-1") }

//export np_wg_free
func np_wg_free(p *C.char) { C.free(unsafe.Pointer(p)) }

//export np_wg_turn_on
func np_wg_turn_on(uapi *C.char, mtu C.int, protect C.np_protect_fn, logf C.np_log_fn, ctx unsafe.Pointer) (result C.int) {
	defer func() {
		if recover() != nil {
			result = errInternal
		}
	}()
	if uapi == nil || protect == nil || mtu < 576 || mtu > 9000 {
		return errInvalidArgument
	}
	cfg := C.GoStringN(uapi, C.int(C.strnlen(uapi, maxConfigBytes)))
	t, err := tunnel.New(cfg, int(mtu),
		func(fd int) error {
			if C.np_call_protect(protect, ctx, C.int(fd)) == 0 {
				return errors.New("denied")
			}
			return nil
		},
		func(level int, msg string) {
			if logf == nil {
				return
			}
			cs := C.CString(msg)
			defer C.free(unsafe.Pointer(cs))
			C.np_call_log(logf, ctx, C.int(level), cs)
		})
	switch {
	case errors.Is(err, tunnel.ErrProtect):
		return errProtect
	case err != nil:
		return errConfig
	}
	mu.Lock()
	defer mu.Unlock()
	id := nextID
	nextID++
	tunnels[id] = t
	return C.int(id)
}

//export np_wg_turn_off
func np_wg_turn_off(h C.int) {
	defer func() { _ = recover() }()
	mu.Lock()
	t := tunnels[int32(h)]
	delete(tunnels, int32(h))
	mu.Unlock()
	if t != nil {
		t.Close()
	}
}

//export np_wg_write
func np_wg_write(h C.int, p *C.uint8_t, n C.int) (ok C.int) {
	defer func() {
		if recover() != nil {
			ok = 0
		}
	}()
	t := lookup(h)
	if t == nil || p == nil || n <= 0 || n > 65535 {
		return 0
	}
	if t.Inject(C.GoBytes(unsafe.Pointer(p), n)) {
		return 1
	}
	return 0
}

// np_wg_read returns the packet length, 0 on timeout, -1 when closed or invalid, and -2 when
// the packet did not fit in cap (it is dropped).
//
//export np_wg_read
func np_wg_read(h C.int, buf *C.uint8_t, capacity C.int, timeoutMs C.int) (n C.int) {
	defer func() {
		if recover() != nil {
			n = -1
		}
	}()
	t := lookup(h)
	if t == nil || buf == nil || capacity <= 0 || timeoutMs < 0 {
		return -1
	}
	pkt, timedOut, closed := t.Extract(time.Duration(timeoutMs) * time.Millisecond)
	switch {
	case closed:
		return -1
	case timedOut:
		return 0
	case len(pkt) > int(capacity):
		return -2
	}
	copy(unsafe.Slice((*byte)(unsafe.Pointer(buf)), int(capacity)), pkt)
	return C.int(len(pkt))
}

// np_wg_stats returns a malloc'd, NUL-terminated statistics text (free with np_wg_free),
// or NULL. It never contains key material.
//
//export np_wg_stats
func np_wg_stats(h C.int) (s *C.char) {
	defer func() {
		if recover() != nil {
			s = nil
		}
	}()
	t := lookup(h)
	if t == nil {
		return nil
	}
	text, err := t.Stats()
	if err != nil {
		return nil
	}
	return C.CString(text)
}

func main() {}
