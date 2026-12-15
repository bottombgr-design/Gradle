# Licenses and notices
No protocol engine or native protocol binary is included. Option C (DECISIONS.md D-016) will embed wireguard-go (MIT license, WireGuard LLC) and its Go dependencies once a version is pinned; their notices must be recorded here and in the app before any binary ships. The project itself has no
license yet; that is the owner's choice.

Licenses below are the publishers' usual terms and have **not** been verified against
the resolved artifacts or their transitive dependencies. Do that after the first build,
before distributing any binary.

| Component | Version | License |
|---|---|---|
| Android Gradle plugin | 9.5.0 | Apache-2.0 |
| Gradle and Gradle wrapper (`gradle-wrapper.jar` is committed) | 9.6.0 distribution | Apache-2.0 |
| Kotlin, Compose compiler plugin | 2.4.20 | Apache-2.0 |
| AndroidX Compose (BOM) | 2026.12.00 | Apache-2.0 |
| AndroidX Activity | 1.13.0 | Apache-2.0 |
| AndroidX Core KTX | 1.19.1 | Apache-2.0 |
| AndroidX Lifecycle | 2.11.1 | Apache-2.0 |
| AndroidX DataStore | 1.3.0 | Apache-2.0 |
| AndroidX Test (ext junit, runner, espresso) | 1.3.0, 1.7.0, 3.7.0 | Apache-2.0 |
| kotlinx.coroutines | 1.11.0 | Apache-2.0 |
| JUnit (test only) | 4.13.2 | EPL-1.0 |
