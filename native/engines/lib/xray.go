package main

/*
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "np_wg.h"

static inline int np_call_protect_xr(np_protect_fn f, void *ctx, int fd) { return f(ctx, fd); }
*/
import "C"

import (
	"errors"
	"sync"
	"time"
	"unsafe"

	"org.netplatform/engines/internal/xray"
)

const errAlreadyRunning = -5

var (
	xrMu     sync.Mutex
	xrNextID int32 = 1
	xrID     int32
	xrEngine *xray.Engine
)

func xrLookup(h C.int) *xray.Engine {
	xrMu.Lock()
	defer xrMu.Unlock()
	if xrEngine == nil || xrID != int32(h) {
		return nil
	}
	return xrEngine
}

// putError copies msg into the caller's buffer, NUL-terminated and truncated to fit.
func putError(buf *C.char, capacity C.int, msg string) {
	if buf == nil || capacity <= 0 {
		return
	}
	out := unsafe.Slice((*byte)(unsafe.Pointer(buf)), int(capacity))
	n := copy(out[:len(out)-1], msg)
	out[n] = 0
}

// np_xr_start validates the configuration and starts one Xray engine. It returns the handle
// (> 0) or a negative code; on failure errBuf holds a message with no configuration values.
//
//export np_xr_start
func np_xr_start(config *C.char, mtu C.int, protect C.np_protect_fn, ctx unsafe.Pointer, errBuf *C.char, errCap C.int) (result C.int) {
	putError(errBuf, errCap, "")
	defer func() {
		if recover() != nil {
			putError(errBuf, errCap, "the engine failed unexpectedly")
			result = errInternal
		}
	}()
	if config == nil || protect == nil || mtu < 576 || mtu > 9000 {
		return errInvalidArgument
	}
	cfg := C.GoBytes(unsafe.Pointer(config), C.int(C.strnlen(config, xray.MaxConfigBytes+1)))
	engine, err := xray.Start(cfg, int(mtu), func(fd int) bool {
		return C.np_call_protect_xr(protect, ctx, C.int(fd)) != 0
	})
	for i := range cfg {
		cfg[i] = 0
	}
	if err != nil {
		putError(errBuf, errCap, err.Error())
		if errors.Is(err, xray.ErrAlreadyRunning) {
			return errAlreadyRunning
		}
		return errConfig
	}
	xrMu.Lock()
	defer xrMu.Unlock()
	xrID = xrNextID
	xrNextID++
	xrEngine = engine
	return C.int(xrID)
}

//export np_xr_stop
func np_xr_stop(h C.int) {
	defer func() { _ = recover() }()
	xrMu.Lock()
	var engine *xray.Engine
	if xrEngine != nil && xrID == int32(h) {
		engine, xrEngine = xrEngine, nil
	}
	xrMu.Unlock()
	if engine != nil {
		engine.Close() // returns after Xray stopped; no protect callback can run after this
	}
}

// np_xr_send returns 1 if the packet was handed to the engine, 0 if it was dropped.
//
//export np_xr_send
func np_xr_send(h C.int, p *C.uint8_t, n C.int) (ok C.int) {
	defer func() {
		if recover() != nil {
			ok = 0
		}
	}()
	e := xrLookup(h)
	if e == nil || p == nil || n <= 0 || n > 65535 {
		return 0
	}
	if e.Send(C.GoBytes(unsafe.Pointer(p), n)) {
		return 1
	}
	return 0
}

// np_xr_receive returns the packet length, 0 on timeout (or a packet that did not fit, which is
// dropped), and -1 when the engine is closed or the handle is invalid.
//
//export np_xr_receive
func np_xr_receive(h C.int, buf *C.uint8_t, capacity C.int, timeoutMs C.int) (n C.int) {
	defer func() {
		if recover() != nil {
			n = -1
		}
	}()
	e := xrLookup(h)
	if e == nil || buf == nil || capacity <= 0 || timeoutMs < 0 {
		return -1
	}
	out := unsafe.Slice((*byte)(unsafe.Pointer(buf)), int(capacity))
	return C.int(e.Receive(out, time.Duration(timeoutMs)*time.Millisecond))
}

// np_xr_stats returns a malloc'd statistics text (free with np_wg_free), or NULL.
//
//export np_xr_stats
func np_xr_stats(h C.int) (s *C.char) {
	defer func() {
		if recover() != nil {
			s = nil
		}
	}()
	e := xrLookup(h)
	if e == nil {
		return nil
	}
	c := e.Counters()
	return C.CString(
		"to_engine_packets=" + u(c.ToEnginePackets) + "\n" +
			"to_engine_bytes=" + u(c.ToEngineBytes) + "\n" +
			"from_engine_packets=" + u(c.FromEnginePackets) + "\n" +
			"from_engine_bytes=" + u(c.FromEngineBytes) + "\n" +
			"to_engine_dropped=" + u(c.ToEngineDropped) + "\n" +
			"from_engine_dropped=" + u(c.FromEngineDropped) + "\n" +
			"sockets_refused=" + u(c.SocketsRefused) + "\n")
}

func u(v uint64) string {
	if v == 0 {
		return "0"
	}
	var b [20]byte
	i := len(b)
	for v > 0 {
		i--
		b[i] = byte('0' + v%10)
		v /= 10
	}
	return string(b[i:])
}
