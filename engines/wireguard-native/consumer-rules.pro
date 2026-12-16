# The native library calls these by name, and the JVM calls its entry points by name.
-keep class org.netplatform.engines.wireguard.JniWireGuardBridge { native <methods>; }
-keep class * implements org.netplatform.engines.wireguard.NativeCallbacks { public <methods>; }
