# File manifest

| Path | Phase | Purpose | Status | Last verification | Test reference |
|---|---|---|---|---|---|
| `.gitattributes` | 00 | Line endings | Complete | Reviewed 2026-12-11 | - |
| `.github/workflows/android.yml` | 00, 01, 02, 03 | CI build and emulator tests | In progress | Parses; not resolved | - |
| `.github/workflows/native-probe.yml` | 03 | One-off probe of wireguard-go interfaces | Complete | Run once; can be deleted | - |
| `.github/workflows/native.yml` | 03 | Go tests and NDK build | Complete | Run in CI | - |
| `.gitignore` | 00 | Excludes caches and secrets | Complete | Reviewed 2026-12-11 | - |
| `DECISIONS.md` | 00, 01, 02, 03 | Decision log | Complete | Parses; not resolved | - |
| `FILE_MANIFEST.md` | 00, 01, 02 | This manifest | Complete | Reviewed 2026-12-11 | - |
| `LICENSES_AND_NOTICES.md` | 00, 01, 02 | Third-party notices | In progress | Licenses not yet verified | - |
| `PROJECT_STATUS.md` | 00, 01, 02, 03 | Status | Complete | Parses; not resolved | - |
| `README.md` | 00, 01, 02, 03 | Overview and build steps | Complete | Parses; not resolved | - |
| `app/build.gradle.kts` | 00, 01, 02, 03 | App module build | In progress | Parses; not resolved | - |
| `app/src/androidTest/kotlin/org/netplatform/android/AdaptiveLayoutTest.kt` | 01 | AdaptiveLayoutTest | In progress | Syntax only 2026-12-11; not built | Self (not run) |
| `app/src/androidTest/kotlin/org/netplatform/android/NavigationTest.kt` | 01 | NavigationTest | In progress | Syntax only 2026-12-11; not built | Self (not run) |
| `app/src/androidTest/kotlin/org/netplatform/android/ThemeSelectionTest.kt` | 00, 01 | Launch and theme persistence tests | In progress | Syntax only 2026-12-11; not built | Self (not run) |
| `app/src/androidTest/kotlin/org/netplatform/android/VpnServiceTest.kt` | 02 | VpnServiceTest | In progress | Syntax only 2026-12-13; not built | Self (not run) |
| `app/src/androidTest/kotlin/org/netplatform/android/WireGuardJniTest.kt` | 03 | JNI test on the emulator | Complete | CI | - |
| `app/src/main/AndroidManifest.xml` | 00, 01, 02 | Manifest, no permissions | In progress | XML parses 2026-12-13; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/MainActivity.kt` | 00, 01, 02, 03 | Entry activity, system bars | In progress | Syntax only 2026-12-15; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/NetworkPlatformApplication.kt` | 00, 01 | Application class | In progress | Syntax only 2026-12-11; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/app/NetworkPlatformApp.kt` | 01, 02, 03 | NetworkPlatformApp | In progress | Syntax only 2026-12-15; not built | - |
| `app/src/main/kotlin/org/netplatform/android/app/ThemePreferenceRepository.kt` | 00, 01 | Persists theme choice | In progress | Syntax only 2026-12-11; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/app/ThemeViewModel.kt` | 00, 01 | Theme state | In progress | Syntax only 2026-12-11; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/di/AppContainer.kt` | 00, 01, 02, 03 | Dependency wiring | In progress | Syntax only 2026-12-15; not built | ThemeSelectionTest (not run) |
| `app/src/main/kotlin/org/netplatform/android/navigation/AppShell.kt` | 01 | AppShell | In progress | Syntax only 2026-12-11; not built | - |
| `app/src/main/kotlin/org/netplatform/android/navigation/NavigationState.kt` | 01 | NavigationState | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | NavigationStateTest (passed) |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | 00, 01 | Icon artwork | In progress | XML parses 2026-12-11; not built | - |
| `app/src/main/res/mipmap-anydpi/ic_launcher.xml` | 00, 01 | Adaptive launcher icon | In progress | XML parses 2026-12-11; not built | - |
| `app/src/main/res/values-night/themes.xml` | 00, 01 | Dark window theme | In progress | XML parses 2026-12-11; not built | - |
| `app/src/main/res/values/colors.xml` | 00, 01 | Icon background | In progress | XML parses 2026-12-11; not built | - |
| `app/src/main/res/values/strings.xml` | 00, 01 | UI strings | In progress | XML parses 2026-12-11; not built | ThemeSelectionTest (not run) |
| `app/src/main/res/values/themes.xml` | 00, 01 | Light window theme | In progress | XML parses 2026-12-11; not built | - |
| `app/src/main/res/xml/data_extraction_rules.xml` | 00, 01 | Disables backup and transfer | In progress | XML parses 2026-12-11; not built | - |
| `app/src/test/kotlin/org/netplatform/android/navigation/NavigationStateTest.kt` | 01 | NavigationStateTest | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | Self |
| `build.gradle.kts` | 00 | Root plugin declarations | In progress | Not built | - |
| `core/common/build.gradle.kts` | 00 | JVM module build | In progress | Not built | - |
| `core/common/src/main/kotlin/org/netplatform/core/common/IpLiteral.kt` | 03 | IpLiteral | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | IpLiteralTest |
| `core/common/src/main/kotlin/org/netplatform/core/common/NetworkModel.kt` | 02 | NetworkModel | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | NetworkSelectionTest |
| `core/common/src/main/kotlin/org/netplatform/core/common/SocketProtector.kt` | 02 | SocketProtector | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | SocketProtectorTest |
| `core/common/src/main/kotlin/org/netplatform/core/common/ThemeMode.kt` | 00 | Appearance choice logic | Complete | Compiled and tested 2026-12-13 (Kotlin 2.0.21) | ThemeModeTest (passed) |
| `core/common/src/main/kotlin/org/netplatform/core/common/TunConfig.kt` | 02, 03 | TunConfig | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | TunConfigTest |
| `core/common/src/main/kotlin/org/netplatform/core/common/VpnState.kt` | 02 | VpnState | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | VpnStateMachineTest |
| `core/common/src/test/kotlin/org/netplatform/core/common/IpLiteralTest.kt` | 03 | IpLiteralTest | Complete | Passed 2026-12-14 | Self |
| `core/common/src/test/kotlin/org/netplatform/core/common/NetworkSelectionTest.kt` | 02 | NetworkSelectionTest | Complete | Passed 2026-12-13 | Self |
| `core/common/src/test/kotlin/org/netplatform/core/common/SocketProtectorTest.kt` | 02 | SocketProtectorTest | Complete | Passed 2026-12-13 | Self |
| `core/common/src/test/kotlin/org/netplatform/core/common/ThemeModeTest.kt` | 00 | Unit tests | Complete | 5/5 passed 2026-12-13 | Self |
| `core/common/src/test/kotlin/org/netplatform/core/common/TunConfigTest.kt` | 02 | TunConfigTest | Complete | Passed 2026-12-13 | Self |
| `core/common/src/test/kotlin/org/netplatform/core/common/VpnStateMachineTest.kt` | 02 | VpnStateMachineTest | Complete | Passed 2026-12-13 | Self |
| `core/engine-api/build.gradle.kts` | 03 | Module build | In progress | Not built | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/EngineLog.kt` | 03 | EngineLog | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/EngineModel.kt` | 03 | EngineModel | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | EngineRegistryTest |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/EngineRegistry.kt` | 03 | EngineRegistry | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | EngineRegistryTest |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/IpPacketPort.kt` | 03 | IpPacketPort | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/ProtocolEngine.kt` | 03 | ProtocolEngine | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | EngineRegistryTest |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/ProtocolPowerProfile.kt` | 03 | ProtocolPowerProfile | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | EngineRegistryTest |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/EngineLogTest.kt` | 03 | EngineLogTest | Complete | Passed 2026-12-15 | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/EngineRegistryTest.kt` | 03 | EngineRegistryTest | Complete | Passed 2026-12-14 | Self |
| `core/network-state/build.gradle.kts` | 02 | Module build | In progress | Not built | - |
| `core/network-state/src/main/AndroidManifest.xml` | 02 | Module manifest | In progress | XML parses 2026-12-13; not built | - |
| `core/network-state/src/main/kotlin/org/netplatform/core/networkstate/NetworkStateObserver.kt` | 02 | NetworkStateObserver | In progress | Syntax only 2026-12-13; not built | - |
| `core/security/build.gradle.kts` | 03 | Module build | In progress | Not built | - |
| `core/security/src/main/kotlin/org/netplatform/core/security/Redactor.kt` | 03 | Redactor | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | RedactorTest |
| `core/security/src/main/kotlin/org/netplatform/core/security/Secret.kt` | 03 | Secret | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | RedactorTest |
| `core/security/src/main/kotlin/org/netplatform/core/security/SecretCipher.kt` | 03 | SecretCipher | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | AesGcmCipherTest |
| `core/security/src/test/kotlin/org/netplatform/core/security/AesGcmCipherTest.kt` | 03 | AesGcmCipherTest | Complete | Passed 2026-12-14 | Self |
| `core/security/src/test/kotlin/org/netplatform/core/security/RedactorTest.kt` | 03 | RedactorTest | Complete | Passed 2026-12-14 | Self |
| `core/tun/build.gradle.kts` | 02 | Module build | In progress | Not built | - |
| `core/tun/src/main/kotlin/org/netplatform/core/tun/BoundedPacketQueue.kt` | 02 | BoundedPacketQueue | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | BoundedPacketQueueTest |
| `core/tun/src/main/kotlin/org/netplatform/core/tun/PacketCounters.kt` | 02 | PacketCounters | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | TunReaderTest |
| `core/tun/src/main/kotlin/org/netplatform/core/tun/PacketParser.kt` | 02 | PacketParser | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | PacketParserTest |
| `core/tun/src/main/kotlin/org/netplatform/core/tun/PacketWriter.kt` | 02 | PacketWriter | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | PacketWriterTest |
| `core/tun/src/main/kotlin/org/netplatform/core/tun/TunReader.kt` | 02 | TunReader | Complete | Compiled with -Werror, tests passed 2026-12-13 (Kotlin 2.0.21) | TunReaderTest |
| `core/tun/src/test/kotlin/org/netplatform/core/tun/BoundedPacketQueueTest.kt` | 02 | BoundedPacketQueueTest | Complete | Passed 2026-12-13 | Self |
| `core/tun/src/test/kotlin/org/netplatform/core/tun/PacketParserTest.kt` | 02 | PacketParserTest | Complete | Passed 2026-12-13 | Self |
| `core/tun/src/test/kotlin/org/netplatform/core/tun/PacketWriterTest.kt` | 02 | PacketWriterTest | Complete | Passed 2026-12-13 | Self |
| `core/tun/src/test/kotlin/org/netplatform/core/tun/TestPackets.kt` | 02 | TestPackets | Complete | Passed 2026-12-13 | Self |
| `core/tun/src/test/kotlin/org/netplatform/core/tun/TunReaderTest.kt` | 02 | TunReaderTest | Complete | Passed 2026-12-13 | Self |
| `core/vpn-service/build.gradle.kts` | 02 | Module build | In progress | Not built | - |
| `core/vpn-service/src/main/AndroidManifest.xml` | 02 | Module manifest | In progress | XML parses 2026-12-13; not built | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/NetworkPlatformVpnService.kt` | 02 | NetworkPlatformVpnService | Complete | VpnServiceTest and MultiEngineTunnelTest, CI 2026-12-21 | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/ProtectedSocketHelper.kt` | 02 | ProtectedSocketHelper | In progress | Syntax only 2026-12-13; not built | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/ServiceNotification.kt` | 02 | ServiceNotification | In progress | Syntax only 2026-12-13; not built | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/TunSession.kt` | 02 | TunSession | In progress | Syntax only 2026-12-13; not built | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/VpnLauncher.kt` | 02 | VpnLauncher | In progress | Syntax only 2026-12-13; not built | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/VpnRuntime.kt` | 02 | VpnRuntime | In progress | Syntax only 2026-12-13; not built | - |
| `core/vpn-service/src/main/res/drawable/ic_vpn_notification.xml` | 02 | ic_vpn_notification | In progress | XML parses 2026-12-13; not built | - |
| `core/vpn-service/src/main/res/values/strings.xml` | 02 | UI strings | In progress | XML parses 2026-12-13; not built | - |
| `data/encrypted-config/build.gradle.kts` | 03 | build.gradle | In progress | Not built | - |
| `data/encrypted-config/src/main/AndroidManifest.xml` | 03 | AndroidManifest | In progress | XML parses 2026-12-14; not built | - |
| `data/encrypted-config/src/main/kotlin/org/netplatform/data/encryptedconfig/AndroidKeystoreKeys.kt` | 03 | AndroidKeystoreKeys | In progress | Syntax only 2026-12-14; not built | - |
| `design-system/components/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `design-system/components/src/debug/kotlin/org/netplatform/designsystem/components/ComponentPreviews.kt` | 01 | ComponentPreviews | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/AdaptiveDialog.kt` | 01 | AdaptiveDialog | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/Cards.kt` | 01 | Cards | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/ChartMath.kt` | 01 | ChartMath | Complete | Compiled and tested 2026-12-11 (Kotlin 2.0.21) | ChartMathTest (passed) |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/ConnectionTimeline.kt` | 01 | ConnectionTimeline | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/Layout.kt` | 01 | Layout | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/States.kt` | 01 | States | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/Status.kt` | 01 | Status | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/kotlin/org/netplatform/designsystem/components/TrafficChart.kt` | 01 | TrafficChart | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_apps.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_back.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_check.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_dashboard.xml` | 01, 02 | Icon | In progress | XML parses 2026-12-13; not built | - |
| `design-system/components/src/main/res/drawable/ic_engines.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_error.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_inactive.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_more.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_scanner.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/main/res/drawable/ic_warning.xml` | 01 | Icon | In progress | XML parses 2026-12-11; not built | - |
| `design-system/components/src/test/kotlin/org/netplatform/designsystem/components/ChartMathTest.kt` | 01 | ChartMathTest | Complete | Passed 2026-12-11 | Self |
| `design-system/theme/build.gradle.kts` | 00, 01 | Theme module build | In progress | Not built | - |
| `design-system/theme/src/main/kotlin/org/netplatform/designsystem/theme/Color.kt` | 00, 01 | Light and dark colour schemes | In progress | Syntax, contrast 2026-12-11; not built | ThemeSelectionTest (not run) |
| `design-system/theme/src/main/kotlin/org/netplatform/designsystem/theme/Shape.kt` | 01 | Shape | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/theme/src/main/kotlin/org/netplatform/designsystem/theme/StatusColors.kt` | 01 | StatusColors | In progress | Syntax only 2026-12-11; not built | - |
| `design-system/theme/src/main/kotlin/org/netplatform/designsystem/theme/Theme.kt` | 00, 01 | App theme | In progress | Syntax, contrast 2026-12-11; not built | ThemeSelectionTest (not run) |
| `design-system/theme/src/main/kotlin/org/netplatform/designsystem/theme/Type.kt` | 01 | Type | In progress | Syntax only 2026-12-11; not built | - |
| `docs/architecture/wireguard-backend.md` | 03 | Design of option C and the unbuilt native work | In progress | Written; native side not built | - |
| `engines/native-bridge/build.gradle.kts` | 03 | Android module for the JNI bridge and libraries | Complete | Built in CI | - |
| `engines/native-bridge/consumer-rules.pro` | 03 | Keep rules for JNI | Complete | Not exercised (no minified build yet) | - |
| `engines/native-bridge/src/main/kotlin/org/netplatform/engines/wireguard/JniWireGuardBridge.kt` | 03 | JNI bridge | Complete | WireGuardJniTest, CI | - |
| `engines/wireguard/build.gradle.kts` | 03 | Module build | In progress | Not built | - |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/NativeWireGuard.kt` | 03 | NativeWireGuardBridge interface, packet port | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/NotLoadedWireGuardBridge.kt` | 03 | NotLoadedWireGuardBridge | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardBackend.kt` | 03 | WireGuardBackend | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardEngineTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardConfigExporter.kt` | 03 | WireGuardConfigExporter | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardExporterTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardConfigParser.kt` | 03 | WireGuardConfigParser | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardParserTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardEngine.kt` | 03 | WireGuardEngine | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardEngineTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardModel.kt` | 03 | WireGuardModel | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardParserTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardNativeBackend.kt` | 03 | WireGuardNativeBackend | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardProfileService.kt` | 03 | WireGuardProfileService | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardProfileServiceTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardProfileStore.kt` | 03 | WireGuardProfileStore | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardProfileStoreTest |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardUapi.kt` | 03 | WireGuardUapi | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/main/kotlin/org/netplatform/engines/wireguard/WireGuardValidator.kt` | 03 | WireGuardValidator | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | WireGuardValidatorTest |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/NotLoadedWireGuardBridgeTest.kt` | 03 | NotLoadedWireGuardBridgeTest | Complete | Passed 2026-12-15 | - |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/TestProfiles.kt` | 03 | TestProfiles | Complete | Passed 2026-12-14 | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardEngineTest.kt` | 03 | WireGuardEngineTest | Complete | Passed 2026-12-14 | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardExporterTest.kt` | 03 | WireGuardExporterTest | Complete | Passed 2026-12-14 | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardNativeBackendTest.kt` | 03 | WireGuardNativeBackendTest | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardParserTest.kt` | 03 | WireGuardParserTest | Complete | Passed 2026-12-14 | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardProfileServiceTest.kt` | 03 | WireGuardProfileServiceTest | Complete | Compiled with -Werror, tests passed 2026-12-14 (Kotlin 2.0.21) | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardProfileStoreTest.kt` | 03 | WireGuardProfileStoreTest | Complete | Passed 2026-12-14 | Self |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardUapiTest.kt` | 03 | WireGuardUapiTest | Complete | Compiled with -Werror and passed (Kotlin 2.0.21, local) 2026-12-15; not built with the pinned toolchain | - |
| `engines/wireguard/src/test/kotlin/org/netplatform/engines/wireguard/WireGuardValidatorTest.kt` | 03 | WireGuardValidatorTest | Complete | Passed 2026-12-14 | Self |
| `features/applications/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `features/applications/src/main/kotlin/org/netplatform/feature/applications/ApplicationsScreen.kt` | 01 | ApplicationsScreen | In progress | Syntax only 2026-12-11; not built | - |
| `features/applications/src/main/res/values/strings.xml` | 01 | UI strings | In progress | XML parses 2026-12-11; not built | - |
| `features/dashboard/build.gradle.kts` | 01, 02 | Module build | In progress | Parses; not resolved | - |
| `features/dashboard/src/main/kotlin/org/netplatform/feature/dashboard/DashboardScreen.kt` | 01, 02 | DashboardScreen | In progress | Syntax only 2026-12-13; not built | - |
| `features/dashboard/src/main/res/values/strings.xml` | 01, 02 | UI strings | In progress | XML parses 2026-12-13; not built | - |
| `features/rules/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `features/rules/src/main/kotlin/org/netplatform/feature/rules/RulesScreen.kt` | 01 | RulesScreen | In progress | Syntax only 2026-12-11; not built | - |
| `features/rules/src/main/res/values/strings.xml` | 01 | UI strings | In progress | XML parses 2026-12-11; not built | - |
| `features/scanner/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `features/scanner/src/main/kotlin/org/netplatform/feature/scanner/ScannerScreen.kt` | 01 | ScannerScreen | In progress | Syntax only 2026-12-11; not built | - |
| `features/scanner/src/main/res/values/strings.xml` | 01 | UI strings | In progress | XML parses 2026-12-11; not built | - |
| `features/settings/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `features/settings/src/main/kotlin/org/netplatform/feature/settings/SettingsScreen.kt` | 01 | SettingsScreen | In progress | Syntax only 2026-12-11; not built | - |
| `features/settings/src/main/res/values/strings.xml` | 01 | UI strings | In progress | XML parses 2026-12-11; not built | - |
| `features/traffic/build.gradle.kts` | 01 | Module build | In progress | Not built | - |
| `features/traffic/src/main/kotlin/org/netplatform/feature/traffic/TrafficScreen.kt` | 01 | TrafficScreen | In progress | Syntax only 2026-12-11; not built | - |
| `features/traffic/src/main/res/values/strings.xml` | 01 | UI strings | In progress | XML parses 2026-12-11; not built | - |
| `features/vpn-engines/build.gradle.kts` | 01, 03 | Module build | In progress | Parses; not resolved | - |
| `features/vpn-engines/src/main/kotlin/org/netplatform/feature/engines/EnginesScreen.kt` | 01, 03 | EnginesScreen | In progress | Syntax only 2026-12-14; not built | - |
| `features/vpn-engines/src/main/res/values/strings.xml` | 01, 03 | UI strings | In progress | XML parses 2026-12-14; not built | - |
| `features/wireguard/build.gradle.kts` | 03 | build.gradle | In progress | Not built | - |
| `features/wireguard/src/main/kotlin/org/netplatform/feature/wireguard/WireGuardScreen.kt` | 03 | WireGuardScreen | In progress | Syntax only 2026-12-15; not built | - |
| `features/wireguard/src/main/res/values/strings.xml` | 03 | strings | In progress | Syntax only 2026-12-15; not built | - |
| `gradle.properties` | 00 | Build settings | In progress | Not built | - |
| `gradle/libs.versions.toml` | 00, 01, 02, 03 | Version catalog | In progress | Parses; not resolved | - |
| `gradle/wrapper/gradle-wrapper.jar` | 00 | Gradle wrapper | In progress | Generated; not run | - |
| `gradle/wrapper/gradle-wrapper.properties` | 00 | Gradle distribution pin | In progress | Generated; not run | - |
| `gradlew.bat` | 00 | Wrapper script, Windows | In progress | Generated; not run | - |
| `gradlew` | 00 | Wrapper script, Unix | In progress | Starts; download blocked | - |
| `native/engines/build-android.sh` | 03 | Builds libnpengines.so per ABI | Complete | Run in CI | - |
| `native/engines/go.mod` | 03 | Go module, pinned wireguard-go | Complete | CI: go mod tidy clean | - |
| `native/engines/go.sum` | 03 | Go module checksums | Complete | CI: go mod verify | - |
| `native/engines/internal/wireguard/bind.go` | 03 | UDP bind that protects sockets before bind | Complete | Go tests, CI | - |
| `native/engines/internal/wireguard/interop_test.go` | 03 | Interop test against the kernel peer | Complete | Run in CI (`interop-kernel`); skipped elsewhere | - |
| `native/engines/internal/wireguard/tundev.go` | 03 | In-memory tun device | Complete | Go tests, CI | - |
| `native/engines/internal/wireguard/tunnel.go` | 03 | Tunnel, filtered statistics | Complete | Go tests, CI | - |
| `native/engines/internal/wireguard/tunnel_test.go` | 03 | Go tests | Complete | go test -race, CI | - |
| `native/engines/internal/wireguard/util.go` | 03 | Helper | Complete | Go vet, CI | - |
| `native/engines/lib/jni.c` | 03 | JNI adapter | Complete | Cross-compiled in CI; exercised by WireGuardJniTest | - |
| `native/engines/lib/main.go` | 03 | C exports of the library | Complete | Cross-compiled in CI; exercised by WireGuardJniTest | - |
| `native/engines/lib/np_wg.h` | 03 | C callback types | Complete | Cross-compiled in CI | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/EnginePump.kt` | 03 | Moves packets between the system tunnel and an engine, drops when the engine refuses | Complete | EnginePumpTest (11) and WireGuardTunnelTest | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/EngineTunnelPlan.kt` | 03 | Hand-over of an engine plan to the service | Complete | EngineTunnelRegistryTest (4) and WireGuardTunnelTest | - |
| `app/src/main/kotlin/org/netplatform/android/engine/WireGuardTunnelPlan.kt` | 03 | WireGuard plan: validates routes, starts and stops the engine | Complete | WireGuardTunnelTest (emulator) | - |
| `app/src/androidTest/kotlin/org/netplatform/android/WireGuardTunnelTest.kt` | 03 | End-to-end: real service, real engine, in-process WireGuard server | Complete | 5 tests pass on API 36 emulator in CI | - |
| `settings.gradle.kts` | 00, 01, 02, 03 | Module list, repositories | In progress | Parses; not resolved | - |

Removed in Phase 01: `app/.../app/HomeScreen.kt`. Phases 02 and 03 removed no files.
| `native/engines/internal/xray/guard.go` | 04 | Config guard: one tun inbound, no listeners, files, direct outbounds; redaction | Complete | guard_test.go (host) | - |
| `native/engines/internal/xray/pair.go` | 04 | Datagram socketpair with bounded queues and counted drops | Complete | pair_test.go (host, race) | - |
| `native/engines/internal/xray/engine.go` | 04 | Starts and stops Xray; protects or poisons every socket | Complete | engine_test.go (host) and XrayJniTest (emulator) | - |
| `native/engines/lib/xray.go` | 04 | np_xr_* C exports | Complete | XrayJniTest | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/NativeXray.kt` | 04 | NativeXrayBridge and XrayCallbacks | Complete | XrayJniTest | - |
| `engines/native-bridge/src/main/kotlin/org/netplatform/engines/xray/JniXrayBridge.kt` | 04 | JNI bridge for Xray | Complete | XrayJniTest | - |
| `app/src/androidTest/kotlin/org/netplatform/android/XrayJniTest.kt` | 04 | Emulator test of the Xray premise | Complete | 4 tests pass on API 36 | - |
| `app/src/androidTest/kotlin/org/netplatform/android/TestPackets.kt` | 04 | Test helper for IPv4/UDP packets | Complete | Used by XrayJniTest | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayModel.kt` | 04 | XrayProfile and issue types; user id held in Secret | Complete | XrayLinkParserTest | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayLinkParser.kt` | 04 | Strict vless:// parser | Complete | XrayLinkParserTest (10) | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayConfigBuilder.kt` | 04 | JSON from the model only | Complete | XrayConfigBuilderTest (6) and XrayJniTest against real Xray | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/MiniJson.kt` | 04 | Test-only strict JSON reader | Complete | Used by builder tests | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/TunnelServices.kt` | 04 | DescriptorProtector and EndpointResolver, shared by both engines | Complete | Compiled with -Werror; used by WireGuard and Xray tests | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayValidator.kt` | 04 | Checks a stored profile again before use | Complete | XrayValidatorTest | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayBackend.kt` | 04 | Backend interface and XrayNativeBackend | Complete | XrayNativeBackendTest (9) | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayEngine.kt` | 04 | ProtocolEngine for Xray and its factory | Complete | XrayEngineTest (9) | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayTestSupport.kt` | 04 | Fake bridge and sample profile | Complete | Used by the Xray tests | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayValidatorTest.kt` | 04 | Validator tests | Complete | Run locally | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayNativeBackendTest.kt` | 04 | Backend tests with a fake bridge | Complete | Run locally | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayEngineTest.kt` | 04 | Engine lifecycle tests | Complete | Run locally | - |
| `app/src/main/kotlin/org/netplatform/android/engine/XrayTunnelPlan.kt` | 04 | Runs an Xray profile inside the VpnService tunnel | Complete | XrayTunnelTest (5), CI 2026-12-21 | - |
| `app/src/androidTest/kotlin/org/netplatform/android/XrayTunnelTest.kt` | 04 | Emulator test of Xray under the real VpnService | Complete | Passed in CI 2026-12-21 | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayLinkExporter.kt` | 04 | Writes a profile back to a vless:// link, with or without the user id | Complete | XrayLinkExporterTest (3) | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayProfileStore.kt` | 04 | Encrypted profile storage | Complete | XrayProfileStoreTest (8) | - |
| `engines/xray/src/main/kotlin/org/netplatform/engines/xray/XrayProfileService.kt` | 04 | Import, list, load, delete and route parsing for the UI | Complete | XrayProfileServiceTest (7) | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayLinkExporterTest.kt` | 04 | Round-trip tests | Complete | Run locally | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayProfileStoreTest.kt` | 04 | Store tests | Complete | Run locally | - |
| `engines/xray/src/test/kotlin/org/netplatform/engines/xray/XrayProfileServiceTest.kt` | 04 | Service tests | Complete | Run locally | - |
| `LICENSE` | 04 | GNU GPL version 3 (DECISIONS.md D-025) | Complete | Text copied from the system license directory | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/dispatch/FlowKey.kt` | 05 | Flow identifiers and the classifier | Complete | FlowClassifierTest (6) | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/dispatch/RoutePolicy.kt` | 05 | Route precedence and conflict detection | Complete | RoutePolicyTest (10) | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/dispatch/FlowTable.kt` | 05 | Bounded flow memory | Complete | FlowTableTest (2) | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/dispatch/Dispatcher.kt` | 05 | Lanes, return-path mapping, failure isolation | Complete | DispatcherTest (18) and MultiEngineTunnelTest, CI 2026-12-21 | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/DispatchTestSupport.kt` | 05 | Fake engines and packet builders | Complete | Used by the dispatcher tests | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/FlowClassifierTest.kt` | 05 | Classifier tests | Complete | Run locally | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/RoutePolicyTest.kt` | 05 | Policy tests | Complete | Run locally | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/FlowTableTest.kt` | 05 | Table tests | Complete | Run locally | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/DispatcherTest.kt` | 05 | Dispatcher tests | Complete | Run locally, repeated 3 times for thread timing | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/DispatchingTunnelPlan.kt` | 05 | Several engine plans in one tunnel | Complete | DispatchingTunnelPlanTest (10), run locally | - |
| `core/vpn-service/src/test/kotlin/org/netplatform/core/vpnservice/DispatchingTunnelPlanTest.kt` | 05 | Plan tests | Complete | Run locally | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/AndroidFlowOwnerResolver.kt` | 05 | Finds the app that owns a flow | Complete | MultiEngineTunnelTest per-app test, CI 2026-12-21 | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/NetworkPlatformVpnService.kt` | 05 | Runs a dispatcher when the plan has several engines | Complete | VpnServiceTest and MultiEngineTunnelTest, CI 2026-12-21 | - |
| `app/src/androidTest/kotlin/org/netplatform/android/MultiEngineTunnelTest.kt` | 05 | Emulator acceptance test for two engines | Complete | 3 tests passed in CI 2026-12-21 | - |
| `features/xray/build.gradle.kts` | 04 | Xray feature module | Complete | Built and passed in CI 2026-12-22 (XrayScreenTest, 3) | - |
| `features/xray/src/main/kotlin/org/netplatform/feature/xray/XrayScreen.kt` | 04 | Xray profiles screen | Complete | Built and passed in CI 2026-12-22 (XrayScreenTest, 3) | - |
| `features/xray/src/main/res/values/strings.xml` | 04 | Xray screen text | Complete | Built and passed in CI 2026-12-22 (XrayScreenTest, 3) | - |
| `app/src/androidTest/kotlin/org/netplatform/android/XrayScreenTest.kt` | 04 | UI test for the Xray screen | Complete | Built and passed in CI 2026-12-22 (XrayScreenTest, 3) | - |
| `features/combined/build.gradle.kts` | 05 | Two-engine feature module | Complete | Built and passed in CI 2026-12-22 (CombinedScreenTest, 2) | - |
| `features/combined/src/main/kotlin/org/netplatform/feature/combined/CombinedScreen.kt` | 05 | Screen to run WireGuard and Xray together | Complete | Built and passed in CI 2026-12-22 (CombinedScreenTest, 2) | - |
| `features/combined/src/main/res/values/strings.xml` | 05 | Screen text | Complete | Built and passed in CI 2026-12-22 (CombinedScreenTest, 2) | - |
| `app/src/androidTest/kotlin/org/netplatform/android/CombinedScreenTest.kt` | 05 | UI test for the two-engine screen | Complete | Built and passed in CI 2026-12-22 (CombinedScreenTest, 2) | - |
| `native/engines/size-report.sh` | 04 | Prints library size by Go package (informational) | In progress | Runs in the native workflow | - |
| `core/monitoring/build.gradle.kts` | 06 | Monitoring module (pure JVM) | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/Models.kt` | 06 | Records, attribution confidence, retention limits | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/DnsParser.kt` | 06 | Reads plain DNS questions and A/AAAA answers | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/FlowMonitor.kt` | 06 | Bounded flow monitor fed by the dispatcher | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/RecordStore.kt` | 06 | Record store interface and in-memory store with retention | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/RecordExporter.kt` | 06 | CSV export with redaction | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/AppLabeler.kt` | 06 | App label that never overclaims | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/test/kotlin/org/netplatform/core/monitoring/DnsParserTest.kt` | 06 | DNS parser tests | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/test/kotlin/org/netplatform/core/monitoring/FlowMonitorTest.kt` | 06 | Flow monitor tests | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/test/kotlin/org/netplatform/core/monitoring/RecordStoreTest.kt` | 06 | Store, export and label tests | In progress | JVM tests pass locally; CI pending | - |
| `core/engine-api/src/main/kotlin/org/netplatform/core/engineapi/dispatch/FlowObserver.kt` | 06 | Metadata hook for monitoring | In progress | JVM tests pass locally; CI pending | - |
| `core/engine-api/src/test/kotlin/org/netplatform/core/engineapi/dispatch/DispatcherObserverTest.kt` | 06 | Observer hook tests | In progress | JVM tests pass locally; CI pending | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/MonitorRuntime.kt` | 06 | Hands the monitor to the service | In progress | Written 2026-12-25; CI pending | - |
| `data/traffic-store/build.gradle.kts` | 06 | Traffic store module | In progress | Written 2026-12-25; CI pending | - |
| `data/traffic-store/src/main/kotlin/org/netplatform/data/trafficstore/SqliteRecordStore.kt` | 06 | SQLite record store with bounded write queue | In progress | Written 2026-12-25; CI pending | - |
| `features/traffic/src/main/kotlin/org/netplatform/feature/traffic/TrafficPanel.kt` | 06 | What the traffic screen needs | In progress | Written 2026-12-25; CI pending | - |
| `features/traffic/src/main/kotlin/org/netplatform/feature/traffic/TrafficTags.kt` | 06 | Test tags | In progress | Written 2026-12-25; CI pending | - |
| `features/traffic/src/main/kotlin/org/netplatform/feature/traffic/TrafficScreen.kt` | 06 | Traffic screen with controls | In progress | Written 2026-12-25; CI pending | - |
| `app/src/main/kotlin/org/netplatform/android/app/TrafficController.kt` | 06 | Connects monitor, store and settings to the screen | In progress | Written 2026-12-25; CI pending | - |
| `app/src/androidTest/kotlin/org/netplatform/android/SqliteRecordStoreTest.kt` | 06 | Store tests on device | In progress | Written 2026-12-25; CI pending | - |
| `app/src/androidTest/kotlin/org/netplatform/android/TrafficScreenTest.kt` | 06 | Traffic screen tests | In progress | Written 2026-12-25; CI pending | - |
| `core/vpn-service/src/main/kotlin/org/netplatform/core/vpnservice/SingleLanePolicy.kt` | 06 | Policy that runs a one-engine tunnel through the dispatcher | In progress | JVM test pass locally; CI pending | - |
| `core/vpn-service/src/test/kotlin/org/netplatform/core/vpnservice/SingleLanePolicyTest.kt` | 06 | Single-lane policy tests | In progress | pass locally; CI pending | - |
| `engines/local/build.gradle.kts` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/UdpPacketCodec.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/UdpLocalForwarder.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `engines/local/src/test/kotlin/org/netplatform/engines/local/UdpLocalForwarderTest.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/TcpPacketCodec.kt` | 06 | Local Monitor TCP packets | In progress | JVM tests pass locally; CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/TcpConnection.kt` | 06 | Local Monitor TCP endpoint | In progress | JVM tests pass locally; CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/TcpLocalForwarder.kt` | 06 | Local Monitor TCP relay | In progress | JVM tests pass locally; CI pending | - |
| `engines/local/src/main/kotlin/org/netplatform/engines/local/LocalForwarder.kt` | 06 | Combined UDP and TCP forwarder | In progress | JVM tests pass locally; CI pending | - |
| `engines/local/src/test/kotlin/org/netplatform/engines/local/TcpConnectionTest.kt` | 06 | TCP endpoint tests | In progress | Pass locally | - |
| `engines/local/src/test/kotlin/org/netplatform/engines/local/LocalForwarderTcpTest.kt` | 06 | TCP relay tests | In progress | Pass locally | - |
| `app/src/main/kotlin/org/netplatform/android/engine/LocalMonitorTunnelPlan.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `features/local/build.gradle.kts` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `features/local/src/main/kotlin/org/netplatform/feature/local/LocalMonitorScreen.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `app/src/androidTest/kotlin/org/netplatform/android/LocalMonitorTunnelTest.kt` | 06 | Local Monitor forwarder (UDP) | In progress | JVM tests pass locally; Android parts CI pending | - |
| `core/monitoring/src/main/kotlin/org/netplatform/core/monitoring/UsageAggregator.kt` | 06 | Per-app usage totals | In progress | JVM tests pass locally; CI pending | - |
| `core/monitoring/src/test/kotlin/org/netplatform/core/monitoring/UsageAggregatorTest.kt` | 06 | Usage aggregator tests | In progress | pass locally | - |
