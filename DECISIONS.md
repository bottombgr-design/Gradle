# Architecture decisions
All dated 2026-12-11.

## D-001 Toolchain
- Context: new project; no existing constraints.
- Chosen: AGP 9.5.0 with built-in Kotlin, Gradle 9.6.0, Kotlin 2.4.20, Compose BOM 2026.12.00, compileSdk 37.1, targetSdk 37.
- Alternatives: AGP 9.6 (preview); older BOM with compileSdk 36.
- Consequences: needs a recent Android Studio.
- Reversal: the first sync shows an incompatibility, or a required library cannot use these versions.

## D-002 minSdk 29
- Context: flow attribution (spec 5.9) needs `ConnectivityManager.getConnectionOwnerUid`, added in API 29.
- Chosen: minSdk 29.
- Alternatives: 26, with unknown attribution on API 26-28.
- Consequences: Android 9 and earlier are unsupported.
- Reversal: a stated need for older devices that accepts no attribution there.

## D-003 Manual dependency injection
- Context: Phase 00 needs an injection foundation with a very small graph.
- Chosen: one hand-written `AppContainer`.
- Alternatives: Hilt, Koin.
- Consequences: no code generation; wiring is maintained by hand.
- Reversal: wiring across engine modules becomes error-prone (review at Phase 03).

## D-004 Create modules only when used
- Context: the spec lists the full layout and also says to add directories when needed.
- Chosen: `:app`, `:core:common`, `:design-system:theme`.
- Alternatives: empty stubs for every listed module.
- Consequences: later phases add their own modules.
- Reversal: none expected.

## D-005 Neutral identity
- Chosen: name "Network Platform", application ID `org.netplatform.android`.
- Alternatives: any product name you prefer.
- Consequences: the application ID cannot change after publishing.
- Reversal: choose the final ID before the first release. Confirm you control or are free to use it.

## D-006 Backup disabled
- Context: later phases store VPN keys and traffic history.
- Chosen: `allowBackup=false` and exclude everything from device transfer.
- Alternatives: selective cloud backup.
- Consequences: settings do not follow the user to a new device until encrypted backup exists.
- Reversal: Phase 06 or later introduces explicit encrypted export and restore.

## D-007 GitHub Actions workflow
- Context: not in the spec layout, but the authoring environment cannot build Android.
- Chosen: `.github/workflows/android.yml` for build and emulator tests.
- Alternatives: local builds only.
- Consequences: actions are pinned to major tags, not commit hashes.
- Reversal: another CI is adopted; pin hashes before release either way.

## D-008 Hand-written navigation
- Context: eight fixed screens, no arguments or deep links; dependencies cannot be resolved here.
- Chosen: a `Destination` enum, saved route and `BackHandler`.
- Alternatives: Navigation Compose, Navigation 3.
- Consequences: no transition animations, deep links or predictive-back preview between screens.
- Reversal: engine detail screens need arguments (Phase 03).

## D-009 Own vector icons
- Chosen: a few drawables in `design-system/components`; no icon library or separate `icons` module.
- Alternatives: Material icon artifacts.
- Consequences: new icons are drawn by hand.
- Reversal: the icon set grows past what is practical to maintain.

## D-010 Short bar labels
- Chosen: "Engines" and "Apps" in the bar and rail; screen titles keep the full names.
- Alternatives: full names, truncated on narrow phones.
- Consequences: bar label and title differ.
- Reversal: owner prefers the full names.

## D-011 Test-range-only tunnel in Phase 02
- Context: no engine or forwarding exists, so a tunnel that captured real routes would cut off the device's internet.
- Chosen: capture only 198.18.0.0/15 and 2001:db8::/32; refuse wider routes in code (`TunConfig.capturesOnlyNarrowRanges`). Packets are counted and discarded.
- Alternatives: default route with passthrough (needs forwarding, Phase 06); no tunnel until Phase 03.
- Consequences: the UI says "test tunnel", never "protected". Packets can be provoked with a ping to 198.18.0.x.
- Reversal: Phase 05/06 replace this with real routing.

## D-012 Foreground service type and restart behaviour
- Chosen: `specialUse` on Android 14+ with the declared use-case property, `START_NOT_STICKY`, always call `startForeground` first in `onStartCommand`.
- Alternatives: `systemExempted` (first choice; the Android docs list VPN apps configured in Settings, but CI lint on 2026-12-15 requires exact-alarm permissions with it, and the platform throws if the criteria are not met, which could not be tested); sticky restart.
- Stopping uses `stopSelf(startId)`, never plain `stopSelf()`: CI showed a queued stop destroying a service that had just been restarted.
- Consequences: after the system kills the service, the user must start it again. The use-case text is reviewed in the Play Console. Verify on a device that the service starts.
- Reversal: the platform rejects the type, Play rejects the justification, or Phase 08 lockdown needs automatic restart.

## D-013 Coroutines 1.11.0, plain threads for the packet loop
- Chosen: kotlinx.coroutines 1.11.0 (latest stable seen) for flows and timers; a dedicated daemon thread for the blocking tunnel read, so the pure `core:tun` module needs no dependencies.
- Alternatives: coroutines for the read loop (blocking IO on a descriptor is awkward to cancel).
- Reversal: the dispatcher design in Phase 05 prefers coroutines throughout.

## D-014 One network listener
- Chosen: a process singleton, reference counted; excludes our own VPN network so the result is a valid underlying network. Selection rules live in pure, tested code.
- Alternatives: separate listeners for the UI and the service (rejected: duplicate listeners, spec 17.2).
- Reversal: none expected.

## D-015 Controller state is process-global
- Chosen: `VpnRuntime` object holding a `StateFlow` driven by a pure state machine.
- Alternatives: bound service with a binder.
- Consequences: simple, testable; assumes one process.
- Reversal: a second process is introduced.

## D-016 WireGuard backend (DECIDED 2026-12-14: option C; native side not built)
- Context: spec 3.1 allows one VpnService; engines must not own the tunnel. The official `wireguard-android` tunnel library cannot serve: its `GoBackend` declares and starts its own nested `VpnService`, creates the tunnel itself and waits for that class to report ready (checked against its source on 2026-12-14). Its JNI methods (`wgTurnOn(ifName, tunFd, settings)` and others) are bound to the `GoBackend` class.
- Options:
  - A. Use `GoBackend` as is. Rejected: second VpnService, breaks multi-engine and the kill switch design.
  - B. Build `wireguard-go` (MIT) ourselves with our own JNI binding, and pass it the tunnel descriptor. Needs Go and the NDK. Simple, but wireguard-go then reads the descriptor directly, which conflicts with the dispatcher's packet ownership (spec 3.5) as soon as a second engine runs.
  - C. Build `wireguard-go` with a custom in-process tun device that exchanges packets with our dispatcher. Fits the multi-engine design; most work; needs Go, NDK and a small Go wrapper that we maintain.
- Recommendation: C, with B only as a stopgap for single-engine testing. Needs: Go toolchain, Android NDK, license review for redistribution (wireguard-go MIT, record in LICENSES_AND_NOTICES.md).
- Decision: owner chose C on 2026-12-14. The Kotlin adapter and bridge contract are written and tested with a fake bridge; the Go wrapper and JNI layer are not built (no Go module access or NDK here). See docs/architecture/wireguard-backend.md.
- Status: engine runs behind `WireGuardBackend`; `UnavailableWireGuardBackend` reports BACKEND_UNAVAILABLE. Nothing is faked.

## D-017 Engine contract shape
- Chosen: one `ProtocolEngine` interface (suspend lifecycle, `StateFlow` state, flow of events), typed `EngineResult` and `EngineErrorCode` with redacted messages, an `EngineRegistry` that also serves as the capability registry and refuses engines whose power profile breaks the rules (no automatic keepalive changes, health checks no more often than every 15 s).
- Alternatives: callbacks; throwing exceptions for errors.
- Consequences: engines never throw for expected failures; UI branches on codes.
- Reversal: Phase 05 shows the dispatcher needs different lifecycle hooks.

## D-018 Configuration import policy
- Chosen: wg-quick text is untrusted input: 64 KiB and 2000-line limits, command directives (`PreUp`, `PostUp`, `PreDown`, `PostDown`) and every unknown key rejected, canonical Base64 keys only, DNS must be IP addresses, MTU 1280 to 1500, messages never include values. Warnings (full tunnel, no keepalive, hostname endpoint resolved outside the tunnel, no DNS, no preshared key) never block.
- Alternatives: ignore unknown keys like wg-quick.
- Consequences: some valid wg-quick files (for example `Table`) are rejected until supported.
- Reversal: owner wants broader wg-quick compatibility; add keys one at a time.

## D-019 Secrets in memory
- Chosen: `Secret` wrapper whose `toString` is a mask, plus `Redactor` as a safety net for text. Profiles hold keys as `Secret`.
- Consequences: a profile can be printed or logged without leaking its keys; tests enforce this.
- Reversal: none expected. Encrypted storage at rest (Keystore) is still to do.

## D-020 Encrypted profile files, not database columns
- Context: spec 15 wants Room for structured data and Keystore-encrypted sensitive profile data.
- Chosen: one AES-256-GCM encrypted file per WireGuard profile (name and config together, nothing readable on disk), key in the Android Keystore, profile id bound as authenticated data, atomic writes, strict re-parse on load, corrupt files reported not dropped, ids limited to `[A-Za-z0-9-]` so they cannot form paths.
- Alternatives: Room with encrypted columns; Jetpack Security Crypto (deprecated).
- Consequences: no queries across profiles; listing decrypts every file (fine for tens of profiles). A lost Keystore key loses all profiles; they show as corrupt.
- Reversal: Phase 06/07 need queryable profile metadata; add an index table without secrets then.

## D-021: Engine tunnels refuse wide routes until the kill switch exists
Status: Decided. An engine tunnel is established only for routes no wider than /8 (IPv4) or /16 (IPv6), an MTU of 1280..1500 and at most 256 routes (`TunConfig.forEngine`). A full tunnel would send everything into the tunnel with no kill switch behind it, so it is refused with a message naming the kill switch (Phase 08). An engine that fails or stops fails the tunnel; packets are dropped and counted, never sent direct.

## D-022: JNI callback method IDs are resolved on the NativeCallbacks interface
Status: Decided. The shim first resolved `protect` and `log` on the class of the first callbacks object, so a second implementing class aborted the process under CheckJNI. Found by WireGuardTunnelTest. IDs are now resolved once on the interface.

## D-023: One native library for all Go engines (`native/engines`, `libnpengines.so`)
Status: Decided. Phase 05 needs WireGuard and Xray in the same process. Go does not support two Go c-shared libraries loaded into one process (two runtimes), so both engines are built into one library from one Go module. `native/wireguard` became `native/engines`, the library `libnpengines.so`, the WireGuard package `internal/wireguard`. No behavior change in this step; Xray is added next (D-024, pending). Inputs to D-024 from reading Xray-core v1.260327.0 (MPL-2.0, needs Go 1.26): the TUN inbound has no ICMP support, configures no addresses or routes and accepts connections to any destination; on Android it takes a file descriptor from the `XRAY_TUN_FD` variable and wraps it in gVisor's fd endpoint without ioctl, while the plain Linux build opens `/dev/net/tun` itself, so the socketpair approach can only be measured on Android.

## D-024: Xray runs behind a socketpair, and a socket that cannot be protected is made unusable
Status: Decided and measured on an API 36 emulator (XrayJniTest, 4 tests). Xray's TUN inbound on Android takes a file descriptor from `XRAY_TUN_FD` and wraps it in gVisor's fd endpoint without ioctl. The engine gives it one end of a datagram socketpair and keeps the other, so the app (later the dispatcher) stays the only owner of the system tunnel and WireGuard and Xray can run together. Measured: UDP sent to the app's end is answered by Xray through a local outbound and comes back whole. Findings that shaped the code:
- Xray applies socket controllers but only logs an error they return and then uses the socket anyway (found because the fail-closed test failed). The controller therefore replaces a socket it cannot protect with /dev/null (`dup3`), counts it (`sockets_refused`), and the dial or bind fails with "not a socket". Verified on the Linux host and on the emulator.
- The TUN inbound has no ICMP support and configures no addresses or routes.
- One Xray engine per process (the descriptor travels in a process-wide variable); a second start is refused.
- Configurations pass `Sanitize` first: one `tun` inbound and nothing else that listens, no file or asset references, no API or metrics sections, logging forced off, and no direct outbound unless it redirects to loopback. Errors and messages never contain configuration values (values are redacted from Xray's own error text). The app still builds the configuration from a typed model (Phase 04 next step); the guard is the second line of defence.
- Only the needed Xray packages are linked, not `main/distro/all`, which would add a gRPC control API, a metrics listener and local proxy inbounds.
- Size: `libnpengines.so` is 34.9 MB for x86_64 (WireGuard alone was a fraction of that). Per-ABI size is to be measured and reduced before release.

## D-025: The project is licensed GPL-3.0-only (decided by the owner 2026-12-20)
Status: Decided. Xray-core links `sagernet/sing` (a GPL-family module), so the owner chose to license the whole project under GNU GPL version 3 so that it can be distributed. `LICENSE` holds the GPL-3.0 text. "Only" is deliberate: it is compatible with a module offered under "3 or later" and with one offered under "3 only".
Still to do before any release: read the exact terms in the `sing` and `sing-shadowsocks` LICENSE files (including any additional terms, such as a restriction on using the authors' names) and record them; bundle the full license texts and a pointer to the corresponding source in the app; add a license screen. The owner also accepted `juju/ratelimit` (LGPL family) on the condition that its text is bundled and the library stays replaceable; Go links statically, so we will publish the source and build script that let a user relink it.

## D-026: One dispatcher, one lane per engine, no fallback
Status: Decided (design); core written and unit tested 2026-12-20, not yet run inside the VpnService.
- The dispatcher (`core/engine-api/.../dispatch`) is the only thing between the one tunnel and the engines. Each engine is a lane with its own bounded port and its own downlink thread; all lanes write to the one tunnel.
- Precedence: an app rule, then the longest destination prefix. No rule means the packet is dropped and counted. There is no default engine and never a direct path. A flow keeps the engine it first got.
- Conflicts are refused when the policy is built: two engines for the same prefix or the same app, unknown engines, bad prefixes. A wider range for one engine around a narrower range for another is allowed and reported.
- Return path: an engine's answer is written to the tunnel only if its flow was given to that engine (5-tuple match on the reversed key). An engine cannot inject traffic into another engine's flows.
- Failure isolation: a failed engine fails only its lane. Its flows are refused (not moved to another engine, not sent direct). The owner of the dispatcher gets one callback and decides about the tunnel.
- Bounds: engine ports are bounded; the flow table holds at most 4096 flows (least recently used goes first) and forgets a flow after 120 s idle.
- Known limits, chosen on purpose: IPv4 fragments are dropped (later fragments carry no ports); IPv6 packets with extension headers are classified by addresses only (ports 0); ICMP errors from routers on the path are dropped because their source is not the flow's destination; a long-idle flow's late answer is dropped. Each is counted.
- Per-app routing needs the app that owns a flow. The dispatcher takes a `FlowOwnerResolver`; the Android one (`getConnectionOwnerUid`, API 29+) is not written yet. Where it returns nothing, only destination rules apply.
- Hook-up (2026-12-21): `DispatchingTunnelPlan` turns each engine's own routes into destination rules for that engine and merges addresses and routes into one tunnel with the smallest MTU. The service fails the tunnel only when every engine has failed; one failed engine is published in `VpnRuntime.failedEngines` and its traffic stays refused.
- Source addresses: WireGuard's server accepts only packets from the profile's tunnel address; Xray ignores the source. The system uses the first address on the tunnel, so the engine that checks goes first. Two engines that check different addresses are refused, because address translation is not built.
- App rules only choose among traffic that already reaches the tunnel through the routes. They do not pull an app's other traffic in.
- Tunnel services are shared by the plans of a multi-engine tunnel and are released when the last plan stops, so stopping one engine does not break socket protection for the other.
- App lookup failure (2026-12-22, found by `MultiEngineTunnelTest` in CI): when app rules exist and the app that owns a TCP or UDP flow cannot be found, the packet is refused and counted (`ownerUnknown`) and the flow is not remembered. Falling back to the destination rule would have put the flow on the wrong engine for its whole life. A retransmission is looked up again. Protocols without ports (ICMP) use the destination rule, because their owner cannot be found.

## D-027: Ship arm64-v8a and x86_64 only (decided by the owner 2026-12-20; applied 2026-12-23)
Status: Decided. `libnpengines.so` is 34.9 MB per ABI (already built with `-s -w`), so four ABIs cost a lot. The default build now makes arm64-v8a (phones) and x86_64 (emulators and Chromebooks). armeabi-v7a and x86 still build if named on the command line, but are not shipped or tested.
Consequence: a 32-bit-only device can install the app but has no engine library, so the engines show as unavailable. Android 10 and later 32-bit-only phones exist but are rare.
Library size by package is printed by `native/engines/size-report.sh` (a CI step, informational). Trimming Go packages comes only after that report shows which ones are linked and unused; nothing is removed on a guess.
Measured on x86_64 (CI, 2026-12-23, unstripped sections): code 14.0 MB, Go function tables (`.gopclntab`) 11.9 MB, read-only relocated data 3.8 MB, relocations 3.65 MB, everything else about 1.5 MB. A further 32 MB is zero-initialised memory (`crypto/internal/fips140/drbg.memory`); it takes no file space. No single package dominates; the code is the Go runtime plus many modules of 0.1 to 2 MB, so removing packages gains little for its risk. The relocations are packed with `--pack-dyn-relocs=android` (supported from Android 9; the minimum is Android 10). Whether that works is shown by the emulator tests loading the library, and the gain by the size printed in CI.

## D-028: Local monitoring is metadata-only and built in slices (2026-12-24)
Status: Decided for slice 1.
- The dispatcher reports to an optional `FlowObserver`; it cannot affect routing and its exceptions are swallowed. Records hold destination, port, protocol, app uid, attribution, engine, rule, result and byte counts. They hold no payload and no source address (a test checks the record fields).
- Attribution is CONFIRMED only when the platform's connection-owner lookup returned a uid. A uid shared by several packages, or one with no package, is shown as best effort; no uid is "Unknown app". A refused flow with an unknown owner is recorded as unknown, never as a guessed app.
- Hostnames appear only when a plain DNS answer seen in this tunnel named the address (10 minute lifetime). Encrypted DNS is not read and not claimed.
- Byte counts are whole IP packets, headers included. "Forwarded" means handed to an engine, not that the remote side answered.
- Resource use is bounded (1024 open flows, 128 in the reduced level, 2048 remembered names). The owner can switch the level independently of the tunnel and its routing rules; disabling clears the in-memory state at once.
- Retention defaults to 7 days and 5000 records each; limits are validated (1 hour to 90 days, 100 to 100000 records). Export is explicit and offers a reduced form (IPv4 /24, IPv6 /48, no names). CSV cells that could run as spreadsheet formulas are neutralised.
- Not decided yet: the Local Monitor forwarding path. It needs a userspace forwarder that relays the app's TCP and UDP through the underlying network. That is a large, security-sensitive piece and it is not started; Phase 06 stays In progress until it exists and is measured. Until then monitoring only works while an engine carries the traffic (the VPN Monitor mode of spec section 8).
- Slice 2 (2026-12-25): monitoring is off until the person turns it on, and the choice is remembered. Records live in a private SQLite database that is excluded from backup and device transfer. Tunnel threads only enqueue (bounded queue of 4000; overflow is dropped and counted), one thread writes. Retention is 1, 7 or 30 days and is applied at start, on change, and every minute while writing. Export builds text only after the person taps it and hands it to the system share sheet; the reduced form hides address tails and names. Delete all also compacts the file. Known limit: only multi-engine tunnels run through the dispatcher, so single-engine tunnels are not monitored yet; the screen says so.- Late attribution (2026-12-25, found in CI): the system did not always know a new connected UDP socket at its first packet, so the flow was labelled unknown for its whole life. The monitor now asks again for flows with no app, at most 3 more times and 200 ms apart; a flow that never resolves stays "unknown". Bytes counted before the app was found are attributed to it afterwards.
- Open item: in that CI run a connected UDP socket sent to the WireGuard address with no app rules never reached the in-process WireGuard server, while the same socket works with app rules and an unconnected socket works without. The monitor saw and attributed the flow correctly and the tunnel stayed up. Not explained yet; it needs a capture or counters per lane to find out whether it is a test artefact or a routing problem.- Slice 3 (2026-12-25): with monitoring on at connect time, a one-engine tunnel runs through the dispatcher with one rule per captured route, all to one lane called "engine" (`SingleLanePolicy`); otherwise the plain pump is used, so nothing changes when monitoring is off. The choice is made when the tunnel starts; turning monitoring on later takes effect at the next connect. The dispatcher's return-path check and refusal rules apply to that lane as they do to any other.
## D-029: Local Monitor forwarder is UDP-only first (2026-12-27)
Status: Decided for slice 4.
- Local Monitor is a plan like the engines: the tunnel captures only the destinations the person typed (narrow ranges, same refusal as the engines until Phase 08), and `UdpLocalForwarder` relays their UDP datagrams over the device's own network and returns replies as IP packets. No remote gateway, no encryption. The screen says it is not protection; the status never claims a tunnel to a remote end.
- Every forwarder socket is protected (so it cannot loop back into the tunnel) before any datagram leaves; if protecting fails the datagram is dropped. Replies larger than the tunnel MTU are dropped, never fragmented.
- Not forwarded, and dropped and counted: TCP, ICMP, IPv4 fragments, IPv6 extension headers. This is deliberate fail-closed behaviour for a monitor that cannot yet carry TCP; the screen tells the person. A TCP relay (a userspace TCP stack) is a separate, large piece and is not started.
- Never contacted: loopback, unspecified, multicast, broadcast, port 0. Bounds: 256 flows, 60 s idle, 512 queued replies.
- Hostnames come from DNS answers the monitor sees (DNS over UDP is forwarded, so plain DNS to a captured resolver is visible).- Test limit (found in CI): traffic to an address the device itself owns never enters the tunnel (the kernel delivers it locally), so the emulator test cannot use a local echo server. It captures a datagram to the emulator's DNS address and checks that the monitor sees it; the relay-and-reply path is proven only by the JVM tests with real sockets. An end-to-end reply through a protected socket on a device is still unmeasured.
## D-030: Background Statistics mode (2026-12-28)
Status: Decided.
- Spec section 8 mode 3 is the Usage tab on the Traffic screen: per-app totals for the last 24 hours from Android's `NetworkStatsManager`, Wi-Fi and mobile separately. It works without this app owning the VPN and without the recording switch. It is labelled on screen as aggregated statistics, not live traffic, and says it shows neither connections nor destinations.
- It needs the special "usage access" permission, which only the person can grant in Settings. Without it the tab explains why and offers the settings page; nothing else is requested. The permission is declared in the manifest for that single purpose.
- Mapping of the four spec modes to the product: Local Monitor = the Local monitor screen (UDP only, D-029); VPN Monitor = recording on while an engine tunnel runs; Background Statistics = the Usage tab; Disabled = recording off (memory cleared at once) and, when no tunnel runs, no monitor work at all.
- Limits: mobile statistics may be unavailable without a SIM or on devices that restrict them; then only Wi-Fi totals appear, or the tab says statistics are unavailable. Uids without a visible package are shown as best effort.

## D-031: Local Monitor relays TCP by ending the connection on the device (2026-12-30)
- Decision: for each app TCP connection the Local Monitor answers the handshake itself (`TcpConnection`) and relays the bytes over a separate protected socket to the real destination (split TCP). This avoids rewriting packets and keeps the packet path simple.
- Limits, stated plainly: in-order segments only (others are answered with a plain ACK so the app resends), no window scaling, SACK or timestamps, 64 KiB buffer per connection, 128 connections, 10 s connect timeout, 5 min idle. No payload is read for any purpose other than relaying it, and none is stored.
- Failure behaviour: a refused, blocked or unprotectable destination is answered with a reset; traffic is never sent any other way. Loopback, unspecified, multicast, broadcast and port 0 are never contacted.
- Measured 2026-12-31 (PR #19, API 36 emulator in CI): a real HTTP HEAD to 1.1.1.1:80 went through the tunnel and a protected channel socket, the reply came back, the forwarder counted the connection, and the monitor counted both directions. `ParcelFileDescriptor.fromSocket` works on a channel socket. Android moves an app's new sockets onto the VPN a moment after it starts, so a connection made in the first second can still leave directly; the test retries. Not measured: a physical device, cellular networks, IPv6 TCP.

## D-032: Phase 06 acceptance review and close (2027-01-01)
Acceptance checks from the spec, with the evidence for each:
- Monitoring works without a remote gateway: `LocalMonitorTunnelTest` (emulator) captures UDP and TCP to a chosen destination with no engine and the monitor records them. Passed in CI.
- Traffic forwarding remains functional: UDP and TCP are relayed through protected sockets (JVM tests with real loopback sockets; emulator TCP round trip to a public server). Engine tunnels are unchanged when monitoring is off (plain pump), and with it on run through the dispatcher (`MultiEngineTunnelTest`, `SingleLanePolicyTest`).
- Attribution confidence is visible: every flow carries CONFIRMED or UNKNOWN and the Traffic screen shows it; unresolved owners stay "unknown" (`FlowMonitorTest`, `TrafficScreenTest`).
- Encrypted payload contents are not collected: the observer receives packets only to read headers, and a narrow plain-DNS question/answer (disabled in the reduced level); records hold addresses, ports, byte counts, times, app and rule. No payload field exists in any model or table.
- Monitoring can be disabled cleanly: `setEnabled(false)` clears memory at once, the service stops sweeping, stored records can be deleted, and the tunnel keeps running.
Known limits carried forward: no physical device run; the connected-UDP-socket oddity in D-028 is unexplained and was seen in one emulator test with a WireGuard lane and no app rules; fragments and non-TCP/UDP protocols are dropped by the Local Monitor; two source-checking engines with different addresses still need address translation; real-server tests for WireGuard and Xray remain impossible without a server.
Decision: Phase 06 is marked Complete on the emulator evidence above, with these limits listed. Phases 03 to 05 stay In progress for their own open items.
