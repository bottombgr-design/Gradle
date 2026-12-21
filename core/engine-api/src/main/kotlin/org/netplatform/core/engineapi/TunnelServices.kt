package org.netplatform.core.engineapi

/** Exempts a socket from the VPN by descriptor (`VpnService.protect(int)`). */
fun interface DescriptorProtector {
    fun protect(fd: Int): Boolean
}

/** Turns a host name into IP literals, outside the tunnel. Null means resolution failed. */
fun interface EndpointResolver {
    suspend fun resolve(host: String): List<String>?
}
