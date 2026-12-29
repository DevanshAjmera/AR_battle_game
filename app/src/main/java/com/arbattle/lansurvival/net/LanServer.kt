package com.arbattle.lansurvival.net

import com.arbattle.lansurvival.core.ArenaId
import com.arbattle.lansurvival.core.ArenaMap
import com.arbattle.lansurvival.core.ArenaMapData
import com.arbattle.lansurvival.core.BotAI
import com.arbattle.lansurvival.core.GrenadeEntity
import com.arbattle.lansurvival.core.InputPacket
import com.arbattle.lansurvival.core.KillFeedEntry
import com.arbattle.lansurvival.core.LobbyPlayer
import com.arbattle.lansurvival.core.LootType
import com.arbattle.lansurvival.core.MatchSnapshot
import com.arbattle.lansurvival.core.Physics
import com.arbattle.lansurvival.core.PlayerState
import com.arbattle.lansurvival.core.WeaponType
import com.arbattle.lansurvival.core.Weapons
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Host-authoritative multiplayer server & 20 Hz Battle Royale simulation engine.
 * Works identically for:
 *  - 2 to 4 players over Wi-Fi / Android Mobile Hotspot
 *  - Solo Practice vs 3 Tactical AI Bots
 */
class LanServer(
    private val hostName: String,
    private val hostSkinId: Int,
    private val soloMode: Boolean = false
) {
    interface Listener {
        fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean)
        fun onChatMessage(sender: String, text: String)
        fun onMatchStarting(arenaId: ArenaId)
        fun onSnapshot(snapshot: MatchSnapshot)
        fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int)
        fun onExplosion(x: Float, y: Float, z: Float, radius: Float)
        fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean)
        fun onKillFeed(entry: KillFeedEntry)
        fun onMatchOver(winnerId: Int, winnerName: String)
        fun onHostError(message: String)
    }

    private class ClientConn(
        val playerId: Int,
        val socket: Socket,
        val writer: PrintWriter,
        @Volatile var udpAddress: InetAddress? = socket.inetAddress,
        @Volatile var udpPort: Int = 0
    )

    private val running = AtomicBoolean(false)
    private val nextPlayerId = AtomicInteger(1)
    private val nextGrenadeId = AtomicInteger(1)

    @Volatile var arenaId: ArenaId = ArenaId.URBAN_COURTYARD
    @Volatile var fillWithBots: Boolean = true
    @Volatile var listener: Listener? = null

    private var tcpServer: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var acceptThread: Thread? = null
    private var udpRecvThread: Thread? = null
    private var simThread: Thread? = null

    private val clients = ConcurrentHashMap<Int, ClientConn>()
    private val lobbyPlayers = ConcurrentHashMap<Int, LobbyPlayer>()
    private val playerStates = ConcurrentHashMap<Int, PlayerState>()
    private val latestInputs = ConcurrentHashMap<Int, InputPacket>()
    private val botBrains = ConcurrentHashMap<Int, BotAI>()
    private val grenades = mutableListOf<GrenadeEntity>()
    private val playerVy = ConcurrentHashMap<Int, Float>()
    private val lastMedkitMs = ConcurrentHashMap<Int, Long>()
    private val lastGrenadeMs = ConcurrentHashMap<Int, Long>()
    private val jumpCooldownMs = ConcurrentHashMap<Int, Long>()

    private var arenaData: ArenaMapData = ArenaMap.build(arenaId)
    @Volatile private var phase = 0 // 0=lobby, 1=countdown, 2=active, 3=over
    private var matchStartMs = 0L
    private var countdownEndMs = 0L
    private var zoneCenterX = 0f
    private var zoneCenterZ = 0f
    private var zoneRadius = 24f
    private var targetZoneRadius = 24f
    private var zonePhaseIdx = 0
    private var zonePhaseStartMs = 0L
    private var zoneStartRadius = 24f
    private var lastZoneTickMs = 0L
    private var winnerId = -1
    private var winnerName = ""
    private var matchOverAtMs = 0L

    val hostPlayerId = 0

    fun start() {
        if (running.getAndSet(true)) return

        // Add host slot 0
        lobbyPlayers[hostPlayerId] = LobbyPlayer(
            id = hostPlayerId,
            name = hostName,
            skinId = hostSkinId,
            isHost = true,
            isBot = false,
            isReady = true
        )

        if (!soloMode) {
            try {
                tcpServer = ServerSocket(NetworkUtils.TCP_PORT).apply { reuseAddress = true }
                udpSocket = DatagramSocket(NetworkUtils.UDP_PORT).apply { reuseAddress = true }
                startAcceptLoop()
                startUdpRecvLoop()
            } catch (t: Throwable) {
                listener?.onHostError("Failed to start LAN server: ${t.message}")
                stop()
                return
            }
        }

        notifyLobby()
        startSimLoop()
    }

    fun getDiscoveryJson(): JSONObject = JSONObject().apply {
        put("roomName", "$hostName's Squad")
        put("hostName", hostName)
        put("arenaId", arenaId.id)
        put("playerCount", lobbyPlayers.values.count { !it.isBot })
        put("maxPlayers", NetworkUtils.MAX_PLAYERS)
        put("inMatch", phase == 1 || phase == 2)
    }

    fun updateSettings(newArena: ArenaId, newFillBots: Boolean) {
        arenaId = newArena
        fillWithBots = newFillBots
        notifyLobby()
        broadcastTcp(JSONObject().apply {
            put("type", "lobby")
            put("arenaId", arenaId.id)
            put("fillBots", fillWithBots)
            put("players", serializeLobby())
        })
    }

    fun sendChat(sender: String, text: String) {
        val clean = text.trim().take(80)
        if (clean.isEmpty()) return
        listener?.onChatMessage(sender, clean)
        broadcastTcp(JSONObject().apply {
            put("type", "chat")
            put("sender", sender)
            put("text", clean)
        })
    }

    fun submitLocalInput(input: InputPacket) {
        latestInputs[hostPlayerId] = input
    }

    /**
     * Handles a live-camera shot when a player sees and shoots another real player
     * in their phone's camera feed. Host validates alive state, ammo, fire-rate,
     * deducts HP & armor, triggers victim damage flash/vibration, and checks victory!
     */
    fun reportCameraShot(
        shooterId: Int,
        targetId: Int,
        weaponId: Int,
        headshot: Boolean,
        estimatedDistM: Float = 5f
    ) {
        if (phase != 2) return
        val nowMs = System.currentTimeMillis()
        val shooter = playerStates[shooterId] ?: return
        val victim = playerStates[targetId] ?: return
        if (!shooter.alive || !victim.alive || shooterId == targetId) return
        if (shooter.reloadingUntilMs > nowMs) return

        val spec = Weapons.spec(weaponId.coerceIn(0, 3))
        if (nowMs - shooter.lastFireMs < spec.fireIntervalMs) return
        if (shooter.ammoInMag[spec.type.id] <= 0) {
            if (shooter.ammoReserve[spec.type.id] > 0) {
                shooter.reloadingUntilMs = nowMs + spec.reloadMs
            }
            return
        }

        shooter.weaponId = spec.type.id
        shooter.lastFireMs = nowMs
        shooter.ammoInMag[spec.type.id]--
        shooter.shotsFired++
        shooter.shotsHit++
        shooter.firingFlag = true

        val dmg = Weapons.falloffDamage(spec, estimatedDistM.coerceIn(1f, spec.range), headshot)
        shooter.damageDealt += dmg
        applyDamage(victim, dmg, shooter, "${spec.type.shortName} CAM", headshot, nowMs, bypassArmor = false)
        emitHitConfirm(shooter.id, victim.id, dmg, headshot)

        if (shooter.ammoInMag[spec.type.id] == 0 && shooter.ammoReserve[spec.type.id] > 0) {
            shooter.reloadingUntilMs = nowMs + spec.reloadMs
        }
    }

    fun kickPlayer(playerId: Int) {
        if (playerId == hostPlayerId) return
        clients.remove(playerId)?.let {
            try { it.socket.close() } catch (_: Throwable) {}
        }
        lobbyPlayers.remove(playerId)
        notifyLobby()
    }

    fun startMatch() {
        if (phase == 1 || phase == 2) return
        arenaData = ArenaMap.build(arenaId)
        playerStates.clear()
        botBrains.clear()
        latestInputs.clear()
        synchronized(grenades) { grenades.clear() }
        playerVy.clear()
        winnerId = -1
        winnerName = ""

        // Remove stale bot lobby entries before rebuilding
        for ((k, v) in lobbyPlayers) {
            if (v.isBot) lobbyPlayers.remove(k)
        }

        val humans = lobbyPlayers.values.sortedBy { it.id }.take(NetworkUtils.MAX_PLAYERS)
        val totalSlots = if (fillWithBots || soloMode) NetworkUtils.MAX_PLAYERS else humans.size

        val botNames = listOf("ALPHA-BOT", "VANGUARD-AI", "GHOST-BOT", "SPECTRE-AI")
        var spawnIdx = 0

        for (hp in humans) {
            val sp = arenaData.spawnPoints[spawnIdx % arenaData.spawnPoints.size]
            val ps = createSpawnedPlayer(hp.id, hp.name, hp.skinId, false, sp.x, sp.z)
            playerStates[hp.id] = ps
            spawnIdx++
        }

        val usedSkins = humans.map { it.skinId }.toMutableSet()
        var botIdx = 0
        while (playerStates.size < totalSlots) {
            val bid = 100 + botIdx
            val skin = (0..3).firstOrNull { it !in usedSkins } ?: (botIdx % 4)
            usedSkins.add(skin)
            val sp = arenaData.spawnPoints[spawnIdx % arenaData.spawnPoints.size]
            val ps = createSpawnedPlayer(bid, botNames[botIdx % botNames.size], skin, true, sp.x, sp.z)
            playerStates[bid] = ps
            botBrains[bid] = BotAI(bid)
            spawnIdx++
            botIdx++
        }

        // Reset safe zone
        zoneCenterX = 0f
        zoneCenterZ = 0f
        zoneRadius = arenaData.radius
        zoneStartRadius = arenaData.radius
        targetZoneRadius = arenaData.radius * ArenaMap.ZONE_PHASES[0].second
        zonePhaseIdx = 0
        val now = System.currentTimeMillis()
        countdownEndMs = now + 3000L
        matchStartMs = countdownEndMs
        zonePhaseStartMs = countdownEndMs
        lastZoneTickMs = countdownEndMs
        phase = 1

        broadcastTcp(JSONObject().apply {
            put("type", "start_match")
            put("arenaId", arenaId.id)
        })
        listener?.onMatchStarting(arenaId)
    }

    fun returnToLobby() {
        phase = 0
        playerStates.clear()
        botBrains.clear()
        synchronized(grenades) { grenades.clear() }
        broadcastTcp(JSONObject().apply {
            put("type", "return_lobby")
            put("arenaId", arenaId.id)
            put("players", serializeLobby())
        })
        notifyLobby()
    }

    private fun createSpawnedPlayer(id: Int, name: String, skinId: Int, isBot: Boolean, x: Float, z: Float): PlayerState {
        val yawToCenter = kotlin.math.atan2(x, z)
        return PlayerState(
            id = id,
            name = name,
            skinId = skinId,
            isBot = isBot,
            x = x, y = 0f, z = z,
            yaw = yawToCenter,
            pitch = 0f,
            hp = 100, maxHp = 100,
            armor = 25, maxArmor = 100,
            alive = true,
            weaponId = WeaponType.M4A1.id,
            grenades = 3,
            medkits = 2,
            ammoInMag = intArrayOf(30, 35, 5, 15),
            ammoReserve = intArrayOf(150, 175, 25, 75),
            placement = playerStates.size + 1
        )
    }

    private fun startAcceptLoop() {
        acceptThread = Thread({
            while (running.get()) {
                try {
                    val sock = tcpServer?.accept() ?: break
                    sock.tcpNoDelay = true
                    Thread({ handleClientTcp(sock) }, "lan-client-tcp").apply { isDaemon = true; start() }
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }, "lan-tcp-accept").apply { isDaemon = true; start() }
    }

    private fun handleClientTcp(socket: Socket) {
        var assignedId = -1
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val writer = PrintWriter(socket.getOutputStream(), true)
            while (running.get()) {
                val line = reader.readLine() ?: break
                val msg = JSONObject(line)
                when (msg.optString("type")) {
                    "join" -> {
                        if (lobbyPlayers.values.count { !it.isBot } >= NetworkUtils.MAX_PLAYERS) {
                            writer.println(JSONObject().apply {
                                put("type", "error")
                                put("message", "Lobby is full (4/4 players)")
                            })
                            break
                        }
                        if (phase == 1 || phase == 2) {
                            writer.println(JSONObject().apply {
                                put("type", "error")
                                put("message", "Match already in progress")
                            })
                            break
                        }
                        assignedId = nextPlayerId.getAndIncrement()
                        val name = msg.optString("name", "PLAYER-$assignedId").take(14)
                        val skinId = msg.optInt("skinId", assignedId % 4).coerceIn(0, 3)
                        val conn = ClientConn(assignedId, socket, writer)
                        clients[assignedId] = conn
                        lobbyPlayers[assignedId] = LobbyPlayer(assignedId, name, skinId, false, false, false)

                        writer.println(JSONObject().apply {
                            put("type", "welcome")
                            put("playerId", assignedId)
                            put("arenaId", arenaId.id)
                            put("fillBots", fillWithBots)
                            put("udpPort", NetworkUtils.UDP_PORT)
                            put("players", serializeLobby())
                        })
                        notifyLobby()
                        broadcastLobbyTcp()
                    }
                    "ready" -> {
                        if (assignedId >= 0) {
                            lobbyPlayers[assignedId]?.isReady = msg.optBoolean("ready", false)
                            notifyLobby()
                            broadcastLobbyTcp()
                        }
                    }
                    "skin" -> {
                        if (assignedId >= 0) {
                            lobbyPlayers[assignedId]?.skinId = msg.optInt("skinId", 0).coerceIn(0, 3)
                            notifyLobby()
                            broadcastLobbyTcp()
                        }
                    }
                    "chat" -> {
                        val sender = lobbyPlayers[assignedId]?.name ?: "PLAYER"
                        sendChat(sender, msg.optString("text", ""))
                    }
                    "cam_shot" -> {
                        if (assignedId >= 0 && phase == 2) {
                            val targetId = msg.optInt("targetId", -1)
                            val weaponId = msg.optInt("weaponId", WeaponType.M4A1.id).coerceIn(0, 3)
                            val headshot = msg.optBoolean("headshot", false)
                            val estDist = msg.optDouble("dist", 5.0).toFloat().coerceIn(1f, 30f)
                            reportCameraShot(assignedId, targetId, weaponId, headshot, estDist)
                        }
                    }
                    "ping" -> {
                        val ts = msg.optLong("ts", 0L)
                        writer.println(JSONObject().apply {
                            put("type", "pong")
                            put("ts", ts)
                        })
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            if (assignedId >= 0) {
                clients.remove(assignedId)
                lobbyPlayers.remove(assignedId)
                playerStates[assignedId]?.let { ps ->
                    if (ps.alive && phase == 2) {
                        eliminatePlayer(ps, null, "DISCONNECT", false, System.currentTimeMillis())
                    }
                }
                notifyLobby()
                broadcastLobbyTcp()
            }
            try { socket.close() } catch (_: Throwable) {}
        }
    }

    private fun startUdpRecvLoop() {
        udpRecvThread = Thread({
            val buf = ByteArray(512)
            while (running.get()) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    udpSocket?.receive(pkt) ?: break
                    val input = Protocol.decodeInput(pkt.data, pkt.length) ?: continue
                    clients[input.playerId]?.let { conn ->
                        conn.udpAddress = pkt.address
                        conn.udpPort = pkt.port
                    }
                    latestInputs[input.playerId] = input
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }, "lan-udp-recv").apply { isDaemon = true; start() }
    }

    private fun startSimLoop() {
        simThread = Thread({
            val tickMs = 50L // 20 Hz server tick — light CPU on Redmi A2, crisp LAN feel!
            var lastTickNs = System.nanoTime()
            while (running.get()) {
                val startNs = System.nanoTime()
                val dt = ((startNs - lastTickNs) / 1_000_000_000.0).toFloat().coerceIn(0.01f, 0.1f)
                lastTickNs = startNs
                val nowMs = System.currentTimeMillis()

                if (phase == 1 || phase == 2 || phase == 3) {
                    stepMatch(dt, nowMs)
                    val snap = buildSnapshot(nowMs)
                    listener?.onSnapshot(snap)
                    if (!soloMode && clients.isNotEmpty()) {
                        sendUdpSnapshot(snap)
                    }
                }

                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                val sleepMs = (tickMs - elapsedMs).coerceAtLeast(4L)
                try { Thread.sleep(sleepMs) } catch (_: InterruptedException) { break }
            }
        }, "lan-sim").apply { isDaemon = true; start() }
    }

    private fun stepMatch(dt: Float, nowMs: Long) {
        if (phase == 1) {
            if (nowMs >= countdownEndMs) {
                phase = 2
                zonePhaseStartMs = nowMs
                lastZoneTickMs = nowMs
            }
            return
        }

        if (phase == 3) {
            // Keep updating death fall animations on victory screen
            for (p in playerStates.values) {
                if (!p.alive) p.deathTimer += dt
            }
            return
        }

        // Update safe zone shrink
        updateZone(nowMs)

        val allPlayers = playerStates.values

        // Update each player / bot
        for (p in allPlayers) {
            p.hitFlash = (p.hitFlash - dt * 4.5f).coerceAtLeast(0f)
            p.firingFlag = false
            if (!p.alive) {
                p.deathTimer += dt
                continue
            }
            p.survivalSeconds = ((nowMs - matchStartMs) / 1000L).toInt().coerceAtLeast(0)

            val input = if (p.isBot) {
                botBrains[p.id]?.decide(p, allPlayers, arenaData, zoneCenterX, zoneCenterZ, zoneRadius, nowMs)
            } else {
                latestInputs[p.id]
            }

            if (input != null) {
                applyPlayerInput(p, input, dt, nowMs)
            }

            // Finish reload if complete
            if (p.reloadingUntilMs in 1..nowMs) {
                val w = p.weaponId
                val spec = Weapons.spec(w)
                val needed = spec.magSize - p.ammoInMag[w]
                val load = needed.coerceAtMost(p.ammoReserve[w])
                p.ammoInMag[w] += load
                p.ammoReserve[w] -= load
                p.reloadingUntilMs = 0L
            }

            // Auto-pickup nearby loot
            checkLootPickup(p)
        }

        // Step grenades & explosions
        val exploded = mutableListOf<GrenadeEntity>()
        synchronized(grenades) {
            val iter = grenades.iterator()
            while (iter.hasNext()) {
                val g = iter.next()
                Physics.stepGrenade(g, dt, arenaData)
                if (g.fuseRemaining <= 0f) {
                    g.active = false
                    exploded.add(g)
                    iter.remove()
                }
            }
        }
        for (g in exploded) {
            detonateGrenade(g, nowMs)
        }

        // Safe zone damage tick (1x per second)
        if (nowMs - lastZoneTickMs >= 1000L) {
            lastZoneTickMs = nowMs
            val dmg = ArenaMap.ZONE_PHASES[zonePhaseIdx.coerceAtMost(ArenaMap.ZONE_PHASES.lastIndex)].third
            for (p in allPlayers) {
                if (!p.alive) continue
                val d = sqrt((p.x - zoneCenterX) * (p.x - zoneCenterX) + (p.z - zoneCenterZ) * (p.z - zoneCenterZ))
                if (d > zoneRadius) {
                    applyDamage(p, dmg, null, "SAFE ZONE", false, nowMs, bypassArmor = true)
                }
            }
        }

        // Check Last-Player-Standing victory condition
        val alivePlayers = allPlayers.filter { it.alive }
        if (alivePlayers.size <= 1 && allPlayers.size >= 2) {
            phase = 3
            matchOverAtMs = nowMs
            val winner = alivePlayers.firstOrNull()
            winnerId = winner?.id ?: -1
            winnerName = winner?.name ?: "DRAW"
            winner?.placement = 1
            listener?.onMatchOver(winnerId, winnerName)
            broadcastTcp(JSONObject().apply {
                put("type", "match_over")
                put("winnerId", winnerId)
                put("winnerName", winnerName)
            })
        }
    }

    private fun updateZone(nowMs: Long) {
        val currentPhase = ArenaMap.ZONE_PHASES[zonePhaseIdx]
        val elapsedSec = (nowMs - zonePhaseStartMs) / 1000f
        val progress = (elapsedSec / currentPhase.first.toFloat()).coerceIn(0f, 1f)
        targetZoneRadius = arenaData.radius * currentPhase.second
        zoneRadius = zoneStartRadius + (targetZoneRadius - zoneStartRadius) * progress

        if (elapsedSec >= currentPhase.first && zonePhaseIdx < ArenaMap.ZONE_PHASES.lastIndex) {
            zonePhaseIdx++
            zoneStartRadius = zoneRadius
            zonePhaseStartMs = nowMs
        }
    }

    private fun applyPlayerInput(p: PlayerState, input: InputPacket, dt: Float, nowMs: Long) {
        p.yaw = input.yaw
        p.pitch = input.pitch.coerceIn(-1.15f, 1.15f)
        p.crouching = input.crouching
        p.ads = input.ads

        if (input.weaponId != p.weaponId) {
            p.weaponId = input.weaponId.coerceIn(0, 3)
            p.reloadingUntilMs = 0L // Cancel reload on quick switch
        }

        val spec = Weapons.spec(p.weaponId)
        val baseSpeed = when {
            p.crouching -> 3.0f
            p.ads -> 3.6f
            else -> 6.0f
        } * spec.moveSpeedMult

        // Move in player horizontal basis (yaw=0 faces -Z)
        val forwardX = -sin(p.yaw)
        val forwardZ = -cos(p.yaw)
        val rightX = cos(p.yaw)
        val rightZ = -sin(p.yaw)

        var vx = (forwardX * input.moveY + rightX * input.moveX) * baseSpeed
        var vz = (forwardZ * input.moveY + rightZ * input.moveX) * baseSpeed
        val speedSq = vx * vx + vz * vz
        if (speedSq > baseSpeed * baseSpeed) {
            val s = baseSpeed / sqrt(speedSq)
            vx *= s; vz *= s
        }
        p.vx = vx
        p.vz = vz

        val resolved = Physics.resolvePlayerPosition(p.x + vx * dt, p.z + vz * dt, arenaData)
        p.x = resolved.first
        p.z = resolved.second

        if (speedSq > 0.25f) {
            p.walkCycle += dt * (if (p.crouching) 6f else 10.5f)
        } else {
            p.walkCycle *= 0.85f
        }

        // Jump physics
        var vy = playerVy[p.id] ?: 0f
        val lastJump = jumpCooldownMs[p.id] ?: 0L
        if (input.wantJump && p.y <= 0.02f && nowMs - lastJump > 500L) {
            vy = 6.2f
            jumpCooldownMs[p.id] = nowMs
        }
        if (p.y > 0f || vy > 0f) {
            vy -= Physics.GRAVITY * dt
            p.y += vy * dt
            if (p.y <= 0f) {
                p.y = 0f
                vy = 0f
            }
            playerVy[p.id] = vy
        }

        // Medkit use
        if (input.wantMedkit && p.medkits > 0 && p.hp < p.maxHp) {
            val lastMed = lastMedkitMs[p.id] ?: 0L
            if (nowMs - lastMed > 1400L) {
                p.medkits--
                p.hp = (p.hp + 45).coerceAtMost(p.maxHp)
                lastMedkitMs[p.id] = nowMs
            }
        }

        // Reload
        if (input.wantReload && p.reloadingUntilMs <= nowMs &&
            p.ammoInMag[p.weaponId] < spec.magSize && p.ammoReserve[p.weaponId] > 0
        ) {
            p.reloadingUntilMs = nowMs + spec.reloadMs
        }

        // Grenade throw
        if (input.wantGrenade && p.grenades > 0) {
            val lastG = lastGrenadeMs[p.id] ?: 0L
            if (nowMs - lastG > 1100L) {
                p.grenades--
                lastGrenadeMs[p.id] = nowMs
                val dirX = -sin(p.yaw) * cos(p.pitch)
                val dirY = sin(p.pitch) + 0.34f
                val dirZ = -cos(p.yaw) * cos(p.pitch)
                val len = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ).coerceAtLeast(0.01f)
                val speed = 13.5f
                val g = GrenadeEntity(
                    id = nextGrenadeId.getAndIncrement(),
                    ownerId = p.id,
                    x = p.x + dirX * 0.6f,
                    y = p.y + p.eyeHeight - 0.1f,
                    z = p.z + dirZ * 0.6f,
                    vx = (dirX / len) * speed,
                    vy = (dirY / len) * speed,
                    vz = (dirZ / len) * speed,
                    fuseRemaining = 2.2f,
                    active = true
                )
                synchronized(grenades) { grenades.add(g) }
            }
        }

        // Fire weapon
        if (input.firing && p.reloadingUntilMs <= nowMs &&
            nowMs - p.lastFireMs >= spec.fireIntervalMs
        ) {
            if (p.ammoInMag[p.weaponId] > 0) {
                p.lastFireMs = nowMs
                p.ammoInMag[p.weaponId]--
                p.shotsFired++
                p.firingFlag = true
                fireWeaponShot(p, spec, nowMs)
                // Auto-reload when mag hits 0
                if (p.ammoInMag[p.weaponId] == 0 && p.ammoReserve[p.weaponId] > 0) {
                    p.reloadingUntilMs = nowMs + spec.reloadMs
                }
            } else if (p.ammoReserve[p.weaponId] > 0) {
                p.reloadingUntilMs = nowMs + spec.reloadMs
            }
        }
    }

    private fun fireWeaponShot(shooter: PlayerState, spec: com.arbattle.lansurvival.core.WeaponSpec, nowMs: Long) {
        val spread = if (shooter.ads) spec.spreadAds else spec.spreadHip
        val syaw = shooter.yaw + (Random.nextFloat() - 0.5f) * spread * 2f
        val spitch = shooter.pitch + (Random.nextFloat() - 0.5f) * spread * 2f

        val dx = -sin(syaw) * cos(spitch)
        val dy = sin(spitch)
        val dz = -cos(syaw) * cos(spitch)
        val ox = shooter.x
        val oy = shooter.y + shooter.eyeHeight
        val oz = shooter.z

        val hit = Physics.raycastShot(ox, oy, oz, dx, dy, dz, spec.range, shooter.id, arenaData, playerStates.values)
        emitTracer(ox + dx * 0.5f, oy - 0.08f, oz + dz * 0.5f, hit.hx, hit.hy, hit.hz, hit.headshot, shooter.id, shooter.weaponId)

        if (hit.hit) {
            val victim = playerStates[hit.targetPlayerId] ?: return
            val dmg = Weapons.falloffDamage(spec, hit.distance, hit.headshot)
            shooter.shotsHit++
            shooter.damageDealt += dmg
            applyDamage(victim, dmg, shooter, spec.type.shortName, hit.headshot, nowMs, bypassArmor = false)
            emitHitConfirm(shooter.id, victim.id, dmg, hit.headshot)
        }
    }

    private fun detonateGrenade(g: GrenadeEntity, nowMs: Long) {
        val blastRadius = 6.0f
        emitExplosion(g.x, g.y, g.z, blastRadius)
        val owner = playerStates[g.ownerId]
        for (p in playerStates.values) {
            if (!p.alive) continue
            val dx = p.x - g.x
            val dy = (p.y + 0.8f) - g.y
            val dz = p.z - g.z
            val d = sqrt(dx * dx + dy * dy + dz * dz)
            if (d <= blastRadius) {
                val dmg = ((1f - d / blastRadius) * 115f).toInt().coerceAtLeast(18)
                if (owner != null && owner.id != p.id) owner.damageDealt += dmg
                applyDamage(p, dmg, owner, "FRAG", false, nowMs, bypassArmor = false)
                if (owner != null && owner.id != p.id) emitHitConfirm(owner.id, p.id, dmg, false)
            }
        }
    }

    private fun applyDamage(
        victim: PlayerState,
        rawDamage: Int,
        attacker: PlayerState?,
        weaponName: String,
        headshot: Boolean,
        nowMs: Long,
        bypassArmor: Boolean
    ) {
        if (!victim.alive) return
        var dmg = rawDamage
        if (!bypassArmor && victim.armor > 0) {
            val absorbed = (dmg * 0.40f).toInt().coerceAtMost(victim.armor)
            victim.armor -= absorbed
            dmg -= absorbed
        }
        victim.hp = (victim.hp - dmg).coerceAtLeast(0)
        victim.hitFlash = 1.0f
        if (victim.hp <= 0) {
            eliminatePlayer(victim, attacker, weaponName, headshot, nowMs)
        }
    }

    private fun eliminatePlayer(
        victim: PlayerState,
        attacker: PlayerState?,
        weaponName: String,
        headshot: Boolean,
        nowMs: Long
    ) {
        victim.alive = false
        victim.deathTimer = 0f
        val remainingAlive = playerStates.values.count { it.alive }
        victim.placement = remainingAlive + 1
        victim.survivalSeconds = ((nowMs - matchStartMs) / 1000L).toInt().coerceAtLeast(0)
        if (attacker != null && attacker.id != victim.id) {
            attacker.kills++
        }
        val entry = KillFeedEntry(
            killer = attacker?.name ?: weaponName,
            victim = victim.name,
            weaponName = weaponName,
            headshot = headshot,
            timestampMs = nowMs
        )
        listener?.onKillFeed(entry)
        broadcastTcp(JSONObject().apply {
            put("type", "kill")
            put("killer", entry.killer)
            put("victim", entry.victim)
            put("weapon", entry.weaponName)
            put("headshot", entry.headshot)
        })
    }

    private fun checkLootPickup(p: PlayerState) {
        for (loot in arenaData.lootSpawns) {
            if (!loot.active) continue
            val dx = p.x - loot.x
            val dz = p.z - loot.z
            if (dx * dx + dz * dz < 1.35f * 1.35f) {
                var picked = false
                when (loot.type) {
                    LootType.MEDKIT -> {
                        if (p.hp < p.maxHp) { p.hp = (p.hp + 40).coerceAtMost(p.maxHp); picked = true }
                        else if (p.medkits < 5) { p.medkits++; picked = true }
                    }
                    LootType.ARMOR -> {
                        if (p.armor < p.maxArmor) { p.armor = (p.armor + 50).coerceAtMost(p.maxArmor); picked = true }
                    }
                    LootType.GRENADE -> {
                        if (p.grenades < 6) { p.grenades++; picked = true }
                    }
                    LootType.AMMO -> {
                        p.ammoReserve[0] = (p.ammoReserve[0] + 60).coerceAtMost(300)
                        p.ammoReserve[1] = (p.ammoReserve[1] + 70).coerceAtMost(350)
                        p.ammoReserve[2] = (p.ammoReserve[2] + 10).coerceAtMost(50)
                        p.ammoReserve[3] = (p.ammoReserve[3] + 30).coerceAtMost(150)
                        picked = true
                    }
                }
                if (picked) loot.active = false
            }
        }
    }

    private fun emitTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, hs: Boolean, shooterId: Int, weaponId: Int) {
        listener?.onTracer(x1, y1, z1, x2, y2, z2, hs, shooterId, weaponId)
        if (!soloMode && clients.isNotEmpty()) {
            broadcastTcp(JSONObject().apply {
                put("type", "tracer")
                put("x1", x1.toDouble()); put("y1", y1.toDouble()); put("z1", z1.toDouble())
                put("x2", x2.toDouble()); put("y2", y2.toDouble()); put("z2", z2.toDouble())
                put("hs", hs); put("sid", shooterId); put("wid", weaponId)
            })
        }
    }

    private fun emitExplosion(x: Float, y: Float, z: Float, radius: Float) {
        listener?.onExplosion(x, y, z, radius)
        if (!soloMode && clients.isNotEmpty()) {
            broadcastTcp(JSONObject().apply {
                put("type", "explosion")
                put("x", x.toDouble()); put("y", y.toDouble()); put("z", z.toDouble())
                put("r", radius.toDouble())
            })
        }
    }

    private fun emitHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {
        listener?.onHitConfirm(shooterId, victimId, damage, headshot)
        if (!soloMode && clients.isNotEmpty()) {
            broadcastTcp(JSONObject().apply {
                put("type", "hit")
                put("sid", shooterId); put("vid", victimId)
                put("dmg", damage); put("hs", headshot)
            })
        }
    }

    private fun buildSnapshot(nowMs: Long): MatchSnapshot {
        val currentPhase = ArenaMap.ZONE_PHASES[zonePhaseIdx]
        val elapsed = ((nowMs - zonePhaseStartMs) / 1000L).toInt().coerceAtLeast(0)
        val timerLeft = (currentPhase.first - elapsed).coerceAtLeast(0)
        val cdLeft = if (phase == 1) ((countdownEndMs - nowMs) / 1000L).toInt().coerceAtLeast(0) + 1 else 0
        val activeLoot = arenaData.lootSpawns.filter { it.active }.map { it.id }.toIntArray()
        val gCopy = synchronized(grenades) { grenades.map { it.copy() } }
        val pCopy = playerStates.values.map {
            it.copy(
                ammoInMag = it.ammoInMag.copyOf(),
                ammoReserve = it.ammoReserve.copyOf()
            )
        }
        return MatchSnapshot(
            serverTimeMs = nowMs,
            phase = phase,
            countdownSec = cdLeft,
            zoneCenterX = zoneCenterX,
            zoneCenterZ = zoneCenterZ,
            zoneRadius = zoneRadius,
            targetZoneRadius = targetZoneRadius,
            zonePhase = zonePhaseIdx + 1,
            zoneTimerSec = timerLeft,
            aliveCount = pCopy.count { it.alive },
            players = pCopy,
            grenades = gCopy,
            activeLootIds = activeLoot,
            winnerId = winnerId,
            winnerName = winnerName
        )
    }

    private fun sendUdpSnapshot(snap: MatchSnapshot) {
        val data = Protocol.encodeSnapshot(snap)
        val sock = udpSocket ?: return
        for (c in clients.values) {
            val addr = c.udpAddress ?: continue
            val port = c.udpPort
            if (port <= 0) continue
            try {
                sock.send(DatagramPacket(data, data.size, addr, port))
            } catch (_: Throwable) {
            }
        }
    }

    private fun serializeLobby(): JSONArray = JSONArray().apply {
        for (p in lobbyPlayers.values.sortedBy { it.id }) {
            put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("skinId", p.skinId)
                put("isHost", p.isHost)
                put("isBot", p.isBot)
                put("isReady", p.isReady)
                put("pingMs", p.pingMs)
            })
        }
    }

    private fun broadcastLobbyTcp() {
        broadcastTcp(JSONObject().apply {
            put("type", "lobby")
            put("arenaId", arenaId.id)
            put("fillBots", fillWithBots)
            put("players", serializeLobby())
        })
    }

    private fun notifyLobby() {
        listener?.onLobbyUpdated(lobbyPlayers.values.sortedBy { it.id }, arenaId, fillWithBots)
    }

    private fun broadcastTcp(json: JSONObject) {
        val line = json.toString()
        for (c in clients.values) {
            try { c.writer.println(line) } catch (_: Throwable) {}
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        for (c in clients.values) {
            try { c.socket.close() } catch (_: Throwable) {}
        }
        clients.clear()
        try { tcpServer?.close() } catch (_: Throwable) {}
        try { udpSocket?.close() } catch (_: Throwable) {}
        simThread?.interrupt()
        acceptThread?.interrupt()
        udpRecvThread?.interrupt()
    }
}
