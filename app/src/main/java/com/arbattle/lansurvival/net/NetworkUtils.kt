package com.arbattle.lansurvival.net

import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object NetworkUtils {
    const val DISCOVERY_PORT = 47777
    const val TCP_PORT = 47778
    const val UDP_PORT = 47779
    const val MAX_PLAYERS = 4

    /**
     * Returns the best LAN IPv4 address for Wi-Fi or Android Mobile Hotspot
     * (e.g. 192.168.43.1 on hotspot, 192.168.1.x on home router).
     */
    fun getLocalIpAddress(): String {
        val candidates = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (name.contains("wlan") || name.contains("ap") || name.contains("swlan")) {
                            candidates.add(0, ip)
                        } else if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            candidates.add(ip)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return candidates.firstOrNull() ?: "127.0.0.1"
    }

    /** Returns broadcast targets including 255.255.255.255, subnet broadcast, and Android Hotspot defaults. */
    fun getBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<String>()
        result.add("255.255.255.255")
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address) {
                        bcast.hostAddress?.let { result.add(it) }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        val local = getLocalIpAddress()
        if (local.count { it == '.' } == 3) {
            val prefix = local.substringBeforeLast('.')
            result.add("$prefix.255")
        }
        // Common Android mobile hotspot subnet
        result.add("192.168.43.255")
        return result.mapNotNull {
            try { InetAddress.getByName(it) } catch (_: Throwable) { null }
        }
    }

    fun acquireMulticastLock(context: Context): WifiManager.MulticastLock? {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.createMulticastLock("ar_battle_lan_lock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
            null
        }
    }
}
