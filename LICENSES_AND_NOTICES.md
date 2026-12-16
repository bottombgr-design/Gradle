# Licenses and notices
Option C (DECISIONS.md D-016) embeds wireguard-go `v0.0.0-20261024220952-b3bc704ef0ee` (MIT license, copyright WireGuard LLC / Jason A. Donenfeld) in `libnpwg.so`, with Go modules golang.org/x/crypto, x/net, x/sys (BSD-3-Clause, The Go Authors) and the Go runtime (BSD-3-Clause). The `native` CI job lists the linked packages (2026-12-16): only x/crypto, x/net and x/sys plus the Go standard library; x/time, gvisor and btree appear in go.sum but are not linked. The full license texts must be shipped with the app and listed here before any release; that has not been done yet. The library is not used by the app's VPN service yet. The project itself has no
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
