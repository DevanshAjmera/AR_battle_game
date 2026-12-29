package com.arbattle.lansurvival.net

import com.arbattle.lansurvival.core.ArenaId
import com.arbattle.lansurvival.core.InputPacket
import com.arbattle.lansurvival.core.KillFeedEntry
import com.arbattle.lansurvival.core.LobbyPlayer
import com.arbattle.lansurvival.core.MatchSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight LAN client handling TCP control/lobby messages and UDP 25 Hz input / snapshot sync.
 */
class LanClient(
    private val hostIp: String,
    private val playerName: String,
    private val skinId: Int,
    private val tcpPort: Int = NetworkUtils.TCP_PORT
) {
    interface Listener {
        fun onConnected(myPlayerId: Int, players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean)
        fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean)
        fun onChatMessage(sender: String, text: String)
        fun onMatchStarting(arenaId: ArenaId)
        fun onReturnLobby(players: List<LobbyPlayer>, arenaId: ArenaId)
        fun onSnapshot(snapshot: MatchSnapshot)
        fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int)
        fun onExplosion(x: Float, y: Float, z: Float, radius: Float)
        fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean)
        fun onKillFeed(entry: KillFeedEntry)
        fun onMatchOver(winnerId: Int, winnerName: String)
        fun onDisconnected(reason: String)
    }

    @Volatile var listener: Listener? = null
    @Volatile var myPlayerId: Int = -1
        private set
    @Volatile var pingMs: Int = 0
        private set

    private val running = AtomicBoolean(false)
    private val seqGen = AtomicInteger(1)
    private var tcpSocket: Socket? = null
    private var tcpWriter: PrintWriter? = null
    private var udpSocket: DatagramSocket? = null
    private var hostAddr: InetAddress? = null
    private var hostUdpPort: Int = NetworkUtils.UDP_PORT
    private var tcpThread: Thread? = null
    private var udpThread: Thread? = null
    private var pingThread: Thread? = null

    fun connect() {
        if (running.getAndSet(true)) return
        tcpThread = Thread({
            try {
                hostAddr = InetAddress.getByName(hostIp)
                val sock = Socket()
                sock.connect(InetSocketAddress(hostIp, tcpPort), 4000)
                sock.tcpNoDelay = true
                tcpSocket = sock
                val writer = PrintWriter(sock.getOutputStream(), true)
                tcpWriter = writer
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))

                // Open client UDP socket
                udpSocket = DatagramSocket()
                startUdpRecv()
                startPingLoop()

                writer.println(JSONObject().apply {
                    put("type", "join")
                    put("name", playerName)
                    put("skinId", skinId)
                })

                while (running.get()) {
                    val line = reader.readLine() ?: break
                    handleTcpMessage(JSONObject(line))
                }
                if (running.get()) {
                    listener?.onDisconnected("Host closed the room")
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    listener?.onDisconnected(t.message ?: "Unable to connect to $hostIp")
                }
            } finally {
                disconnect()
            }
        }, "lan-client-tcp").apply { isDaemon = true; start() }
    }

    private fun handleTcpMessage(msg: JSONObject) {
        when (msg.optString("type")) {
            "welcome" -> {
                myPlayerId = msg.optInt("playerId", 1)
                hostUdpPort = msg.optInt("udpPort", NetworkUtils.UDP_PORT)
                val arena = ArenaId.fromId(msg.optInt("arenaId", 0))
                val fill = msg.optBoolean("fillBots", true)
                listener?.onConnected(myPlayerId, parsePlayers(msg.optJSONArray("players")), arena, fill)
            }
            "lobby" -> {
                val arena = ArenaId.fromId(msg.optInt("arenaId", 0))
                val fill = msg.optBoolean("fillBots", true)
                listener?.onLobbyUpdated(parsePlayers(msg.optJSONArray("players")), arena, fill)
            }
            "chat" -> listener?.onChatMessage(msg.optString("sender"), msg.optString("text"))
            "start_match" -> listener?.onMatchStarting(ArenaId.fromId(msg.optInt("arenaId", 0)))
            "return_lobby" -> listener?.onReturnLobby(
                parsePlayers(msg.optJSONArray("players")),
                ArenaId.fromId(msg.optInt("arenaId", 0))
            )
            "tracer" -> listener?.onTracer(
                msg.optDouble("x1").toFloat(), msg.optDouble("y1").toFloat(), msg.optDouble("z1").toFloat(),
                msg.optDouble("x2").toFloat(), msg.optDouble("y2").toFloat(), msg.optDouble("z2").toFloat(),
                msg.optBoolean("hs"), msg.optInt("sid"), msg.optInt("wid")
            )
            "explosion" -> listener?.onExplosion(
                msg.optDouble("x").toFloat(), msg.optDouble("y").toFloat(), msg.optDouble("z").toFloat(),
                msg.optDouble("r").toFloat()
            )
            "hit" -> listener?.onHitConfirm(
                msg.optInt("sid"), msg.optInt("vid"), msg.optInt("dmg"), msg.optBoolean("hs")
            )
            "kill" -> listener?.onKillFeed(
                KillFeedEntry(
                    killer = msg.optString("killer"),
                    victim = msg.optString("victim"),
                    weaponName = msg.optString("weapon"),
                    headshot = msg.optBoolean("headshot")
                )
            )
            "match_over" -> listener?.onMatchOver(msg.optInt("winnerId", -1), msg.optString("winnerName", "DRAW"))
            "pong" -> {
                val sent = msg.optLong("ts", 0L)
                if (sent > 0L) pingMs = (System.currentTimeMillis() - sent).toInt().coerceIn(1, 999)
            }
            "error" -> listener?.onDisconnected(msg.optString("message", "Server rejected join"))
        }
    }

    private fun startUdpRecv() {
        udpThread = Thread({
            val buf = ByteArray(2048)
            while (running.get()) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    udpSocket?.receive(pkt) ?: break
                    val snap = Protocol.decodeSnapshot(pkt.data, pkt.length) ?: continue
                    listener?.onSnapshot(snap)
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }, "lan-client-udp").apply { isDaemon = true; start() }
    }

    private fun startPingLoop() {
        pingThread = Thread({
            while (running.get()) {
                try {
                    sendTcp(JSONObject().apply {
                        put("type", "ping")
                        put("ts", System.currentTimeMillis())
                    })
                    Thread.sleep(2000L)
                } catch (_: Throwable) {
                    break
                }
            }
        }, "lan-client-ping").apply { isDaemon = true; start() }
    }

    fun sendInput(input: InputPacket) {
        val addr = hostAddr ?: return
        val sock = udpSocket ?: return
        if (myPlayerId < 0) return
        val withId = input.copy(playerId = myPlayerId, seq = seqGen.getAndIncrement())
        val data = Protocol.encodeInput(withId)
        try {
            sock.send(DatagramPacket(data, data.size, addr, hostUdpPort))
        } catch (_: Throwable) {
        }
    }

    fun setReady(ready: Boolean) = sendTcp(JSONObject().apply {
        put("type", "ready")
        put("ready", ready)
    })

    fun setSkin(skinId: Int) = sendTcp(JSONObject().apply {
        put("type", "skin")
        put("skinId", skinId)
    })

    fun sendChat(text: String) = sendTcp(JSONObject().apply {
        put("type", "chat")
        put("text", text)
    })

    /** Sends a live-camera player-hit event to the host so the opponent's HP deducts immediately. */
    fun sendCameraShot(targetId: Int, weaponId: Int, headshot: Boolean, estimatedDistM: Float) = sendTcp(JSONObject().apply {
        put("type", "cam_shot")
        put("targetId", targetId)
        put("weaponId", weaponId)
        put("headshot", headshot)
        put("dist", estimatedDistM.toDouble())
    })

    private fun sendTcp(json: JSONObject) {
        val writer = tcpWriter ?: return
        Thread {
            try { writer.println(json.toString()) } catch (_: Throwable) {}
        }.start()
    }

    private fun parsePlayers(arr: JSONArray?): List<LobbyPlayer> {
        if (arr == null) return emptyList()
        val list = mutableListOf<LobbyPlayer>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                LobbyPlayer(
                    id = o.optInt("id"),
                    name = o.optString("name"),
                    skinId = o.optInt("skinId"),
                    isHost = o.optBoolean("isHost"),
                    isBot = o.optBoolean("isBot"),
                    isReady = o.optBoolean("isReady"),
                    pingMs = o.optInt("pingMs")
                )
            )
        }
        return list
    }

    fun disconnect() {
        if (!running.getAndSet(false)) return
        try { tcpSocket?.close() } catch (_: Throwable) {}
        try { udpSocket?.close() } catch (_: Throwable) {}
        pingThread?.interrupt()
        udpThread?.interrupt()
    }
}
