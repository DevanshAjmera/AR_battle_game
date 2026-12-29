package com.arbattle.lansurvival.net

import android.content.Context
import android.net.wifi.WifiManager
import com.arbattle.lansurvival.core.DiscoveredRoom
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Discovers AR BATTLE hosts over Wi-Fi or Android Mobile Hotspot using UDP broadcasts.
 */
class LanDiscoveryManager(private val context: Context) {
    private val running = AtomicBoolean(false)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var beaconThread: Thread? = null
    private var listenThread: Thread? = null
    private val rooms = ConcurrentHashMap<String, DiscoveredRoom>()

    fun startBroadcasting(roomInfoProvider: () -> JSONObject) {
        stop()
        running.set(true)
        multicastLock = NetworkUtils.acquireMulticastLock(context)
        beaconThread = Thread({
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (running.get()) {
                    val payload = roomInfoProvider().apply {
                        put("app", "AR_BATTLE_LAN")
                        put("tcpPort", NetworkUtils.TCP_PORT)
                    }.toString().toByteArray(Charsets.UTF_8)
                    val targets = NetworkUtils.getBroadcastAddresses()
                    for (addr in targets) {
                        try {
                            socket.send(DatagramPacket(payload, payload.size, addr, NetworkUtils.DISCOVERY_PORT))
                        } catch (_: Throwable) {
                        }
                    }
                    Thread.sleep(950L)
                }
            } catch (_: Throwable) {
            } finally {
                socket?.close()
            }
        }, "lan-beacon").apply { isDaemon = true; start() }
    }

    fun startListening(onRoomsUpdated: (List<DiscoveredRoom>) -> Unit) {
        stop()
        running.set(true)
        rooms.clear()
        multicastLock = NetworkUtils.acquireMulticastLock(context)
        listenThread = Thread({
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(NetworkUtils.DISCOVERY_PORT))
                    soTimeout = 1000
                }
                val buf = ByteArray(1024)
                while (running.get()) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        socket.receive(pkt)
                        val json = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                        if (json.optString("app") != "AR_BATTLE_LAN") continue
                        val ip = pkt.address.hostAddress ?: continue
                        val room = DiscoveredRoom(
                            hostIp = ip,
                            tcpPort = json.optInt("tcpPort", NetworkUtils.TCP_PORT),
                            roomName = json.optString("roomName", "LAN Squad"),
                            hostName = json.optString("hostName", "HOST"),
                            arenaId = json.optInt("arenaId", 0),
                            playerCount = json.optInt("playerCount", 1),
                            maxPlayers = json.optInt("maxPlayers", NetworkUtils.MAX_PLAYERS),
                            inMatch = json.optBoolean("inMatch", false),
                            lastSeenMs = System.currentTimeMillis()
                        )
                        rooms[ip] = room
                    } catch (_: Throwable) {
                    }
                    // Prune stale hosts (> 4.5s)
                    val now = System.currentTimeMillis()
                    for ((ipKey, rm) in rooms) {
                        if (now - rm.lastSeenMs > 4500L) rooms.remove(ipKey)
                    }
                    onRoomsUpdated(rooms.values.sortedByDescending { it.lastSeenMs })
                }
            } catch (_: Throwable) {
            } finally {
                socket?.close()
            }
        }, "lan-scanner").apply { isDaemon = true; start() }
    }

    fun stop() {
        running.set(false)
        beaconThread?.interrupt()
        listenThread?.interrupt()
        beaconThread = null
        listenThread = null
        try {
            multicastLock?.release()
        } catch (_: Throwable) {
        }
        multicastLock = null
    }
}
