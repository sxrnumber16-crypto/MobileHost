package com.mobilehost.app.core.common

import java.net.Inet4Address
import java.net.NetworkInterface

/** Local network facts, read live from the OS — never cached or guessed. */
object NetworkInfo {

    /** First non-loopback IPv4 address (usually the Wi-Fi LAN address), or null when offline. */
    fun localIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces()?.let { interfaces ->
            interfaces.asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }
    } catch (e: Exception) {
        null
    }
}
