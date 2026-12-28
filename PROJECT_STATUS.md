# Project status
Updated: 2026-12-25

## Current phase
Phase 03, engine API and WireGuard: **In progress. Native library built and tested in CI. Connected to the one VpnService through an engine pump; verified on an API 36 emulator against an in-process WireGuard server (traffic both ways, statistics, disconnect, reconnect, engine failure). A Connect button on each stored profile starts it (compiled, linted and launched in CI, but its consent flow has no automated test). No DNS, no full-tunnel routes.**
Phase 04, Xray: **In progress (started 2026-12-19).** Xray-core v1.260327.0 is built into the shared `libnpengines.so` and started behind a socketpair that stands in for a TUN device. Measured on an API 36 emulator (`XrayJniTest`, 4 tests): packets written to the app's end are answered by Xray and come back; a socket that cannot be protected is made unusable and nothing reaches the server; unsafe configurations are refused without quoting values; one engine runs at a time and restarts work. **Also done (2026-12-19):** the `XrayProfile` model, a strict `vless://` link parser (tcp and ws, tls and reality, vision flow; certificate checks cannot be turned off; messages never quote the link) and `XrayConfigBuilder`, which generates the JSON from the model only. 16 unit tests, and an emulator test that real Xray accepts the generated configuration for REALITY, TLS, TLS with WebSocket and an IPv6 server. **Also written (2026-12-20; CI-verified 2026-12-21):** the Kotlin `XrayEngine`, `XrayNativeBackend` (resolves the server name before it starts, protects every socket, redacts errors) and `XrayValidator`, with 21 JVM unit tests against a fake bridge; the app's `XrayTunnelPlan` and `AppContainer.xrayPlan`; and `XrayTunnelTest` (5 emulator tests: system traffic reaches Xray, stop and restart, engine failure fails the tunnel, unresolvable server, full tunnel refused). That test uses a server address that accepts nothing, so it shows the plumbing and not proxying. **Also written (2026-12-20; unit tests CI-verified 2026-12-21):** `XrayLinkExporter`, the encrypted `XrayProfileStore` (same design as the WireGuard one), and `XrayProfileService` with strict route parsing; 220 JVM tests pass locally. **Screen (2026-12-22, CI-verified in PR #10 with 34 emulator tests):** `features/xray` with import, list, delete, a destinations field and Connect; Xray registered in the engine list; `MainActivity.connectXray` parses the destinations and refuses bad or wide ones before anything starts; `XrayScreenTest` (3 emulator tests). **Not done:** any test against a real proxy server, DNS inside the tunnel, size reduction (34.9 MB for one ABI). **Blocked before release:** a GPL-licensed dependency (D-025).
Phase 05, dispatcher: **In progress (started 2026-12-20).** Written and CI-verified on 2026-12-21 (PR #9: build, lint, 270 JVM tests, native workflow, and 31 emulator tests, all passing): the dispatcher core, `DispatchingTunnelPlan`, the service running a `Dispatcher`, `VpnRuntime.failedEngines`, `AndroidFlowOwnerResolver`, and `MultiEngineTunnelTest`. Measured on an emulator through the one VpnService: WireGuard (against an in-process WireGuard server) and Xray run at the same time and each gets its own traffic; WireGuard traffic returns; stopping Xray alone leaves WireGuard working and reports Xray as failed, and stopping both fails the tunnel; two apps (the test app and the shell) sending to the same address are sent to different engines by app rule. **Not verified:** return traffic through a real Xray proxy server (the test's Xray server address accepts nothing), a direct-escape check by capture, route loops under load, a physical device. Known limit: two engines that check the source address cannot run together (no address translation). **Screen (2026-12-22, CI-verified in PR #11):** `features/combined` (choose one WireGuard and one Xray profile, enter Xray's destinations, Connect both; shows when one engine has failed), a "Run two engines" card under Engines, `MainActivity.connectCombined`, and `CombinedScreenTest` (2 emulator tests). App rules are not in the screen yet. Phase 05 stays In progress until Xray is tested against a real server.
Phase 06, local monitoring: **In progress (started 2026-12-24).** Slice 1 merged (PR #13, CI green). Slice 2 written 2026-12-25, CI pending: `MonitorRuntime` hands the monitor to the VPN service (observer on the dispatcher, 10 s sweep, flush on stop), `:data:traffic-store` (SQLite store with a bounded write queue and retention), `TrafficController`, and a working Traffic screen (off by default; on/off switch, Live, History, Destinations, Applications and DNS lists with attribution confidence, retention choices, reduced or full CSV export through the share sheet, delete all). Emulator tests added: `SqliteRecordStoreTest`, `TrafficScreenTest`, and a monitored-tunnel test in `MultiEngineTunnelTest`. Slice 1 detail: written (JVM tests pass locally; CI result pending): `FlowObserver` hook in the dispatcher, new `:core:monitoring` module (flow records with attribution confidence, plain-DNS metadata parser, bounded flow monitor with enable/disable and a reduced level, in-memory record store with retention, CSV export with redaction, app labels that never overclaim). Not built yet: the Local Monitor forwarding path (direct forwarding through the underlying network, no remote gateway), Background Statistics mode.
Phases 00 to 02 ran in CI (build, lint, unit and emulator tests) but have not been checked on a physical device.

## Completed phases
None.

## Active task
Phases 03, 04 and 05 are built and CI-verified as far as an emulator and in-process servers allow (see the phase lines above). What stops them being marked Complete: a run against a real remote server for WireGuard and Xray, and a physical device. The library size is being reduced (D-027). Phase 06 (local monitoring) is in progress.

## Next file to create
Phase 06 slice 4 written 2026-12-27 (CI pending): the Local Monitor forwarder, UDP only (`:engines:local`, `LocalMonitorTunnelPlan`, `features:local` screen under Engines, `LocalMonitorTunnelTest`). TCP is not forwarded and is dropped; routes must stay narrow until Phase 08. Slice 3 (single-engine tunnels through the dispatcher) is merged. Slice 5 written 2026-12-28 (CI pending): Background Statistics mode (Usage tab, D-030). Still open for Phase 06: TCP forwarding for the Local Monitor (so forwarding is functional for all traffic), the connected-UDP-socket question in D-028.

## Build status
The project lives at the repository root (it was first uploaded under `phase-03/`, which kept CI from running). CI on GitHub (2026-12-15) built the debug APK and test APK, ran the JVM unit tests and lint, and ran the instrumented tests on an API 36 emulator: all passed after the foreground-service-type fix. `VpnServiceTest` first ran for real after two test and service fixes (below): the earlier green run had skipped its main test.
The authoring environment itself cannot build: its network settings reject dl.google.com,
maven.google.com, repo1.maven.org, plugins.gradle.org and services.gradle.org,
and it has no Android SDK or emulator.

## Test status
| Check | Result |
|---|---|
| Pure Kotlin compile, `-Werror` (Kotlin 2.0.21, not the pinned 2.4.20) | Passed |
| 149 JVM unit tests (adds, over 121: UAPI text builder and statistics parser, native backend adapter against a fake bridge, redacted engine log, not-loaded bridge), run locally with JUnit and in CI | Passed |
| 6 Go tests on wireguard-go (`go test -race`, two peers over loopback, incl. preshared key and keepalive), CI | Passed 2026-12-16 |
| Cross-compile `libnpengines.so` for arm64-v8a and x86_64 (D-027); JNI/`np_wg_*` symbols present; load segments 16 KiB aligned, CI | Passed 2026-12-16 |
| Interop: our library handshakes with the Linux kernel's WireGuard (independent implementation, GitHub runner, loopback) and gets an ICMP echo reply back through the tunnel, CI | Passed 2026-12-16 |
| `WireGuardJniTest` (4 tests) on an API 36 x86_64 emulator, through the real JNI layer: library loads, two tunnels handshake and exchange a packet over loopback, refused protect fails the start, bad config rejected without quoting it, statistics hold no key | Passed 2026-12-16 |
| All Kotlin sources, syntax errors only | None found |
| XML, version catalog, resource references, imports | Passed (scripted) |
| Colour contrast, light and dark | Lowest 4.98:1 |
| Android code (service, network observer, activity wiring, dashboard) | Never compiled |
| Gradle sync, debug build, lint | Not run |
| Instrumentation tests (8 UI tests, 3 VPN tests) | Not run |
| WireGuard in the app against a server (Phase 03 acceptance) | **Partly met: `WireGuardTunnelTest` passes on an emulator against an in-process server (not a remote server, not a physical device).** The library alone has passed the kernel interop test above |
| VPN consent, tunnel start/stop, revocation, notification, network change | Not run |

## Blockers
- D-025: `sagernet/sing` (GPL) is linked through Xray-core. The owner must decide before any release (LICENSES_AND_NOTICES.md).
- No physical device and no remote WireGuard or Xray server in the authoring environment; emulator tests use in-process servers.

## Known limitations
- WireGuard screen: configuration text is not hidden while typing or pasted, and screenshots are not blocked; issue messages are English only. No log view or statistics view yet (nothing to show without a backend).
- Encrypted profile storage is written and tested with a software key; the Android Keystore key provider (`AndroidKeystoreKeys`) has never run. The WireGuard screen (import, list, delete) is wired to it but has never run; no instrumented UI test covers it.
- WireGuard cannot connect in the app: `AppContainer` still passes fail-closed placeholders (not-loaded bridge, no resolver, protector that refuses), so profiles never connect and diagnostics report the handshake test as NOT_RUN. The library is tested against another wireguard-go instance and against the Linux kernel implementation (loopback, one ICMP echo; no sustained traffic, roaming, rekey or IPv6 tests). The `INTERNET` permission was added to the app manifest because engine sockets need it.
- Phase 03 is missing: an automated test of the Connect consent flow, DNS, log view wiring, a run against a real remote server and a physical device. Full-tunnel routes are refused until the Phase 08 kill switch exists.
- The WireGuard screen has a log section (refresh and clear buttons, newest 30 entries, no export, no live updates). It has never run.
- `EngineLog` is in memory only, capped at 500 entries and 300 characters each, and redacts by pattern: a secret in an unusual format could pass through, so callers must not log secret-bearing text.
- Key pairs are not checked to match (needs X25519, which the backend will provide), and key generation is absent.
- Engine-specific power profile and capabilities exist for WireGuard only; `AdapterContract` is documentation, not yet enforced by the dispatcher.
- The Engines screen reads the registry once per activity start.
- Dependency versions were taken from official web pages and have never been resolved together.
- `gradle-wrapper.jar` was generated by local Gradle 8.14.3 for distribution 9.6.0.
- No `distributionSha256Sum` or Gradle dependency verification yet.
- No release signing or shrinking.
- The tunnel captures only reserved test ranges, discards what it reads and protects nothing. This is deliberate until forwarding exists (Phase 03 onward).
- `BoundedPacketQueue`, `PacketWriter` and `ProtectedSocketHelper` are built and (where pure) tested but not yet used by the service.
- Verified in CI on an API 36 x86_64 Google APIs emulator (not a physical device, not other API levels): the `specialUse` foreground type starts the VPN service; start/stop reach RUNNING/STOPPED; three start/stop cycles leave no reader thread and no extra descriptors (this also shows closing the descriptor wakes the reader); the `appops ... ACTIVATE_VPN` grant works when the test waits for it. Still unverified: physical devices, API 29-35 and 37, Play Console review of the `specialUse` justification, and revocation by the system.
- Bug found by CI and fixed: a queued `stopSelf()` destroyed a service restarted after it; the service now uses `stopSelf(startId)` (D-012).
- Always-on VPN and lockdown start the service but are not otherwise integrated (Phase 08). A restart with no command does not recreate a tunnel; process death ends the tunnel and the app starts at Stopped.
- No structured redacted logging or audit events yet (Phases 08 and 10).
- Header checksums are not verified, and IPv6 extension headers are reported as the next-header value.
- Power management (spec 17.2) is only partly addressed: one network listener, held only while the UI is visible or the tunnel runs; counters are sampled only while the UI watches. No wake locks, timers or polling otherwise.
- Screens other than Appearance and the Dashboard VPN and network cards are shells with no behaviour.
- UI strings are English only; engine names are fixed product names.

## Latest checkpoint
`deliverables/checkpoints/phase-03.zip` (Kotlin side of option C; unbuilt); earlier checkpoints are kept.
