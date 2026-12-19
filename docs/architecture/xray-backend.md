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

What is not done: the profile model and parser, the typed configuration builder, `XrayEngine` (Kotlin), the hook into
`EngineTunnelPlan`, a test against a real proxy server, binary size reduction, and the open licence item D-025.

Rules the code keeps: no imported JSON reaches Xray (the app builds the configuration; `Sanitize` is the second line of
defence); no listener of any kind; logging off; no direct outbound; errors carry no configuration values.
