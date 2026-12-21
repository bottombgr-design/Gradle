# Xray backend (Phase 04)

```
 system tunnel (the one VpnService)            libnpengines.so (one Go runtime, D-023)
        |  IP packets                                 |
   EnginePump / dispatcher  <-- np_xr_send/receive -->  packetPair (datagram socketpair)
                                                         |  our end <-> engine's end (XRAY_TUN_FD)
                                                      Xray TUN inbound (gVisor) -> outbound proxy
                                                         |  every outbound socket -> controlSocket
                                                         v  protect(fd) via JNI, else the socket is poisoned
```

What is proven (emulator, `XrayJniTest`): packets written to our end of the pair reach Xray's TUN inbound and its
answers come back whole; the protect callback sees every outbound socket; a socket that cannot be protected is
replaced with /dev/null so the connect fails (Xray itself only logs the controller's error); unsafe configurations are
refused without quoting values; one engine per process, restart works.

Kotlin side: `XrayNativeBackend` resolves the server name through the VPN service (so the lookup is not itself
tunnelled), builds the configuration from the profile, starts Xray and hands out a packet port; `XrayEngine` is the
lifecycle on top and reports health as unknown because Xray gives no handshake. `XrayTunnelPlan` (app) runs it inside
the service's tunnel. Xray's TUN inbound has no routes, so the caller names the destinations, and routes wide
enough to catch most traffic stay refused until the kill switch exists (Phase 08).

What is not done: profile storage and screens, a test against a real proxy server, DNS inside the tunnel, binary size
reduction, and the open licence item D-025.

Rules the code keeps: no imported JSON reaches Xray (the app builds the configuration; `Sanitize` is the second line of
defence); no listener of any kind; logging off; no direct outbound; errors carry no configuration values.
