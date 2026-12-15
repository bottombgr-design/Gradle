# Network Platform

Native Android network-control application (Kotlin, Jetpack Compose).

**Current state: Phases 00 to 02 written and Phase 03 started, none yet built.** The app has a VPN service that
creates a *test tunnel* capturing only reserved test addresses (198.18.0.0/15 and
2001:db8::/32). Packets there are counted and discarded. **No traffic is forwarded,
monitored, routed or protected, and there is no kill switch.** Other screens are shells.

## Requirements
- JDK 17 or later
- Android Studio version that supports Android Gradle plugin 9.5
- Android SDK Platform 37.1
- Android 10 (API 29) or later on the device or emulator

## Build and test
Android Studio: open this folder, let Gradle sync, run the `app` configuration.

Command line (set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=...`):

    ./gradlew assembleDebug :core:common:test :core:tun:test :core:security:test :core:engine-api:test :engines:wireguard:test testDebugUnitTest lintDebug
    ./gradlew :app:connectedDebugAndroidTest   # needs an emulator or device

Without a local Android setup, push this folder to a GitHub repository as its root.
`.github/workflows/android.yml` then builds the APK, runs unit tests and lint, and
runs the instrumentation tests on an emulator.

## Modules
| Module | Contents |
|---|---|
| `:app` | Manifest, dependency wiring, navigation |
| `:core:common` | Platform-independent types: theme mode, VPN state machine, tunnel config, network selection, socket protection contract |
| `:core:security` | Secret holder and redaction of secrets from text |
| `:core:engine-api` | Engine contract, registry, capabilities, power profiles, typed errors |
| `:engines:wireguard` | WireGuard profile model, strict config parser, validator, engine, backend boundary, native bridge adapter (no native library yet) |
| `:features:wireguard` | WireGuard screen: import, list, delete profiles |
| `:data:encrypted-config` | Android Keystore key provider |
| `:core:tun` | Packet validation, reader, writer, bounded queue, counters (pure Kotlin) |
| `:core:network-state` | Single process-wide network listener |
| `:core:vpn-service` | The one `VpnService`, consent launcher, notification, protected-socket helper |
| `:design-system:theme` | Colours, typography, shapes, spacing |
| `:design-system:components` | Cards, states, chart, timeline, dialog, icons |
| `:features:*` | One module per screen: dashboard, vpn-engines, scanner, applications, traffic, rules, settings |

## Phase 00 acceptance, to be confirmed by you or CI
- [ ] Project opens in Android Studio
- [ ] Gradle sync succeeds
- [ ] Debug build succeeds
- [ ] App launches on an emulator
- [ ] Light, dark and system selection works (also check system bar icons by eye)

## Phase 01 acceptance, to be confirmed by you or CI
- [ ] All primary screens navigate, and Back returns correctly
- [ ] Bottom bar on a phone, side rail on a tablet
- [ ] Theme switching works from Settings
- [ ] Previews render in Android Studio; check large font and landscape by eye
- [x] No screen shows placeholder network values (code review; previews use labelled samples)

## Phase 02 acceptance, to be confirmed by you or CI
- [ ] Start test tunnel on the Dashboard shows the system VPN consent dialog, then "Test tunnel running"
- [ ] A key icon appears in the status bar; other apps keep working normally
- [ ] Stop (button or notification) returns to Stopped; the key icon disappears
- [ ] Revoking VPN permission in system settings shows "VPN permission was revoked"
- [ ] `VpnServiceTest` runs (it is skipped if the device refuses the shell consent grant)
- [ ] Optional: from a shell on the device, `ping 198.18.0.5` makes the packet counter rise
- [ ] Network type on the Dashboard changes when switching between Wi-Fi and cellular

## Phase 03 status
WireGuard profiles can be parsed, validated and exported, and the engine follows the common
contract, but **WireGuard cannot connect**. Option C is decided (`DECISIONS.md` D-016): wireguard-go
in process. The Kotlin adapter is written and tested against a fake bridge; the Go wrapper, JNI layer and
NDK build are not built yet (see `docs/architecture/wireguard-backend.md`). The Engines screen shows this honestly.

## Continuous integration
`.github/workflows/android.yml` builds the debug APK and the instrumented-test APK, runs the JVM unit tests and lint on every push and pull request. The first CI run (2026-12-15) built the project, passed unit tests and lint, and passed the instrumented tests after one fix (the foreground service type, D-012). The code was written without an Android SDK, so treat anything not covered by those tests as unverified. Instrumented tests run on an API 36 emulator; their reports are uploaded as the `instrumented-test-reports` artifact (check there whether `VpnServiceTest` ran or skipped itself).
