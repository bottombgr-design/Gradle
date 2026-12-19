# Licenses and notices
The Go engines (DECISIONS.md D-016, D-023, D-024) are built into one library, `libnpengines.so`:
wireguard-go (MIT) and Xray-core v1.260327.0 (Mozilla Public License 2.0, unmodified) with their Go modules and
the Go runtime. The full license texts must be shipped with the app before any release; that has not been done.
The project itself has no license yet; that is the owner's choice, and it interacts with the open items below.

**Open licensing items (must be settled before any release):**

1. `github.com/sagernet/sing` v0.5.1 and `github.com/sagernet/sing-shadowsocks` v0.2.7 are linked (Xray-core
   depends on them). The `LICENSE` files in those module versions match "GNU General Public License"; the exact
   version and any additional terms have not been read yet. GPL code inside a distributed app can require the
   whole app to be offered under the GPL. Options: confirm the terms and accept them, replace the Xray parts that
   need sing, or drop Xray. See D-025.
2. `github.com/juju/ratelimit` v1.0.2 is LGPL-family (the file says it is LGPL with an exception; not yet read in full).
3. MPL-2.0 (Xray-core, xtls/reality): file-level copyleft. We link the modules unmodified from the module proxy;
   if any of their files is ever modified, those files must be published. The notice and a pointer to the
   upstream source must ship with the app.

**Go modules linked into `libnpengines.so`.** Read from the module sources by the `native` CI job (run 50442556238,
2026-12-19). "Kind" is the licence family named in the module's own LICENSE file; texts still have to be bundled.

| Module | Version | Kind |
|---|---|---|
| github.com/xtls/xray-core | v1.260327.0 | MPL-2.0 |
| github.com/xtls/reality | v0.0.0-20260322125925-9234c772ba8f | MPL-2.0 |
| golang.zx2c4.com/wireguard | v0.0.0-20261024220952-b3bc704ef0ee | MIT |
| github.com/sagernet/sing | v0.5.1 | GPL (to verify, open item 1) |
| github.com/sagernet/sing-shadowsocks | v0.2.7 | GPL (to verify, open item 1) |
| github.com/juju/ratelimit | v1.0.2 | LGPL family (to verify, open item 2) |
| gvisor.dev/gvisor | v0.0.0-20260122175437-89a5d21be8f0 | Apache-2.0 |
| google.golang.org/grpc | v1.79.3 | Apache-2.0 |
| google.golang.org/genproto/googleapis/rpc | v0.0.0-20251202230838-ff82c1b0f217 | Apache-2.0 |
| google.golang.org/protobuf | v1.36.11 | BSD-3-Clause |
| github.com/google/btree | v1.1.2 | Apache-2.0 |
| github.com/pires/go-proxyproto | v0.11.0 | Apache-2.0 |
| github.com/vishvananda/netlink | v1.3.1 | Apache-2.0 |
| github.com/vishvananda/netns | v0.0.5 | Apache-2.0 |
| gopkg.in/yaml.v2 | v2.4.0 | Apache-2.0 |
| github.com/apernet/quic-go | v0.59.1-0.20260217092621-db4786c77a22 | MIT |
| github.com/quic-go/qpack | v0.6.0 | MIT |
| github.com/andybalholm/brotli | v1.0.6 | MIT |
| github.com/ghodss/yaml | v1.0.1-0.20220118164431-d8423dcdf344 | MIT |
| github.com/klauspost/cpuid/v2 | v2.3.0 | MIT |
| github.com/pelletier/go-toml | v1.9.5 | MIT |
| lukechampine.com/blake3 | v1.4.1 | MIT |
| github.com/cloudflare/circl | v1.6.3 | BSD-3-Clause |
| github.com/gorilla/websocket | v1.5.3 | BSD-2/3-Clause (redistribution terms) |
| github.com/klauspost/compress | v1.17.4 | BSD-3-Clause |
| github.com/miekg/dns | v1.1.72 | BSD-3-Clause |
| github.com/refraction-networking/utls | v1.8.3-0.20260301010127-aa6edf4b11af | BSD-3-Clause |
| go4.org/netipx | v0.0.0-20231129151722-fdeea329fbba | BSD-3-Clause |
| golang.org/x/crypto | v0.49.0 | BSD-3-Clause |
| golang.org/x/exp | v0.0.0-20240506185415-9bf2ced13842 | BSD-3-Clause |
| golang.org/x/net | v0.52.0 | BSD-3-Clause |
| golang.org/x/sync | v0.20.0 | BSD-3-Clause |
| golang.org/x/sys | v0.42.0 | BSD-3-Clause |
| golang.org/x/text | v0.35.0 | BSD-3-Clause |
| golang.org/x/time | v0.12.0 | BSD-3-Clause |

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
