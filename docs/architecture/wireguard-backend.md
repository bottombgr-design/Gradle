# WireGuard backend (option C)

Status (2026-12-16): the native library is built and tested; it is **not yet connected to the VPN service**.
`AppContainer` still uses fail-closed placeholders, so WireGuard cannot connect in the app.

## Why not the official Android library
`GoBackend` starts its own `VpnService` and creates its own tunnel (DECISIONS.md D-016). This application owns one
`VpnService` and one tunnel, so wireguard-go is embedded directly.

## Shape
```
dispatcher --IpPacketPort--> WireGuardNativeBackend --NativeWireGuardBridge--> JniWireGuardBridge (Kotlin, JNI)
   (engines/wireguard, JVM, unit-tested)                 (engines/wireguard-native, Android)
                                         libnpwg.so:  lib/jni.c --> lib/main.go (C exports) --> internal/tunnel
                                                                         wireguard-go device
                                                                         queueTun   (bounded packet queues, no fd)
                                                                         protectedBind (UDP, protect before bind)
```
- `native/wireguard/internal/tunnel` (pure Go, tested on the CI host with a real two-peer handshake over loopback):
  - `queueTun`: a `tun.Device` over two bounded queues (256 packets). `Inject` feeds packets in, `Extract` takes
    decrypted packets out. Neither blocks the caller indefinitely. Overflow is dropped and counted.
  - `protectedBind`: a UDP `conn.Bind`. Each socket is passed to the protect callback inside the socket's
    `Control` hook, before it binds. If protect fails the bind fails, `New` returns `ErrProtect`, and everything opened
    so far is closed. No unprotected socket ever exists. (The standard bind has no such hook.)
  - `Tunnel.Stats` returns only public statistics lines. wireguard-go's own status output contains the private key,
    so it never leaves the Go package.
  - Errors carry no configuration text.
- `native/wireguard/lib`: C exports (`np_wg_*`) and the JNI adapter, built as one `libnpwg.so` per ABI by
  `native/wireguard/build-android.sh` (Go c-shared, NDK clang, API 29, 16 KiB page alignment, `-trimpath`).
- `engines/wireguard-native`: `JniWireGuardBridge` loads the library; if it is missing it reports "not loaded".
- Kotlin `NativeCallbacks.protect` is called from Go threads (attached to the JVM once per thread);
  `WireGuardNativeBackend` forwards it to the `DescriptorProtector` supplied by the VPN service.

## Pinned version
wireguard-go `v0.0.0-20261024220952-b3bc704ef0ee` (MIT). `native/wireguard/go.sum` is committed; CI fails if
`go mod tidy` would change `go.mod` or `go.sum`.

## Verified
- Interop (CI job `interop-kernel`): the Linux kernel WireGuard peer on the runner completes a handshake with our library and answers an ICMP echo. On Ubuntu 26.04 the job runs an unconfined copy of `wg` because the distribution's AppArmor profile blocks it from reading key input; this affects only the test setup.
- Go: handshake and packet exchange both ways, protect called before use, protect failure leaves no socket,
  bad configuration rejected without quoting it, close is idempotent and unblocks readers, queues bounded
  (`go test -race`, CI).
- Cross-compile for arm64-v8a, armeabi-v7a, x86_64, x86 (CI); JNI and `np_wg_*` symbols exported; load segments 16 KiB aligned.
- On an API 36 emulator through the real JNI layer: see `WireGuardJniTest` and PROJECT_STATUS.md for the latest result.

## Not done
1. Wire `WireGuardNativeBackend` into `NetworkPlatformVpnService`/the dispatcher: a `DescriptorProtector` over
   `VpnService.protect(int)`, an `EndpointResolver` that uses the underlying network, and the packet pump between
   the system tunnel and `IpPacketPort` (Phase 05 dispatcher).
2. Wider interoperability: the kernel test covers handshake and one echo over IPv4. Not covered: rekeying, roaming, IPv6 endpoints, MTU edge cases, sustained traffic.
3. Real-device and other-ABI runs; battery and keepalive behaviour (Phase 09).
4. Linked third-party licenses: confirm from the CI listing before shipping a release (LICENSES_AND_NOTICES.md).
