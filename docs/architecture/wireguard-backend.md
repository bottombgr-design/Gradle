# WireGuard backend (option C): design and remaining native work

Status: the Kotlin side is written and tested against a fake bridge. The native side is **not built**:
this session cannot reach the wireguard-go sources or an Android NDK.

## Why not the official Android library
`GoBackend` starts its own `VpnService` and creates its own tunnel (see DECISIONS.md D-016).
This application owns one `VpnService` and one tunnel, so wireguard-go is embedded directly.

## Shape
```
dispatcher --IpPacketPort--> WireGuardNativeBackend --NativeWireGuardBridge (JNI)--> Go wrapper --> wireguard-go
                                                                                      custom tun.Device (queues, no fd)
```
Kotlin (done, in `engines/wireguard`): `WireGuardUapi` (profile to configuration text, statistics parsing),
`NativeWireGuardBridge` (contract), `WireGuardNativeBackend` (resolve endpoints, start, protect sockets,
tear down on failure, statistics), `IpPacketPort` (in `core/engine-api`).

## To build (needs Go, the Android NDK, network access to the wireguard-go module)
1. Pin a wireguard-go release. Record version and license (MIT) in LICENSES_AND_NOTICES.md.
2. Go wrapper package, built as a c-shared library per ABI (arm64-v8a, armeabi-v7a, x86_64, x86):
   - a `tun.Device` whose `Read` takes packets from a bounded queue filled by `writeToTunnel`, and whose
     `Write` puts decrypted packets on a bounded queue drained by `readFromTunnel`; `Close` releases blocked callers;
   - `turnOn(uapiConfig, mtu)`: create the device and `device.Device`, apply the configuration with `IpcSet`, bring it up;
   - `turnOff`, `socketDescriptors` (the UDP socket descriptors, as `GoBackend` obtains them), `currentConfig` (`IpcGet`).
   The recent wireguard-go `tun.Device` interface uses batched reads and writes; check the pinned version.
3. JNI layer in C mapping those functions to a Kotlin class implementing `NativeWireGuardBridge`
   (error codes to `BridgeError`, no secrets in messages, no logging of configuration text).
4. Gradle: CMake or a Gradle task that runs `go build -buildmode=c-shared` with the NDK clang; reproducible builds
   with a pinned Go version and `-trimpath`.
5. Instrumented tests against a controlled WireGuard server; confirm handshake, statistics, protected sockets, teardown.

## Not verified
The configuration key names in `WireGuardUapi` follow the cross-platform protocol from memory of its documentation.
Check each against the pinned version. Hostname resolution before start uses the resolver supplied by the service
(it must use the underlying network, not the tunnel).
