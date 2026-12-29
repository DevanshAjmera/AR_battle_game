package com.arbattle.lansurvival.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.arbattle.lansurvival.R
import com.arbattle.lansurvival.core.ArenaId
import com.arbattle.lansurvival.core.DiscoveredRoom
import com.arbattle.lansurvival.core.KillFeedEntry
import com.arbattle.lansurvival.core.LobbyPlayer
import com.arbattle.lansurvival.core.MatchSnapshot
import com.arbattle.lansurvival.core.OperatorSkins
import com.arbattle.lansurvival.core.Preferences
import com.arbattle.lansurvival.core.SoundManager
import com.arbattle.lansurvival.databinding.ActivityLobbyBinding
import com.arbattle.lansurvival.net.GameSession
import com.arbattle.lansurvival.net.LanClient
import com.arbattle.lansurvival.net.LanDiscoveryManager
import com.arbattle.lansurvival.net.LanServer
import com.arbattle.lansurvival.net.NetworkUtils

class LobbyActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "lobby_mode"
        const val MODE_HOST = "HOST"
        const val MODE_JOIN = "JOIN"
        const val MODE_SOLO = "SOLO"
    }

    private lateinit var binding: ActivityLobbyBinding
    private lateinit var discovery: LanDiscoveryManager
    private var sound: SoundManager? = null
    private var mode = MODE_HOST
    private var currentArena = ArenaId.URBAN_COURTYARD
    private var fillBots = true
    private var isReady = false
    private var connectedToHost = false
    private var launchingBattle = false
    private val chatLog = ArrayDeque<String>()

    private val roomsAdapter = DiscoveredRoomsAdapter { room ->
        connectToHost(room.hostIp, room.tcpPort)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLobbyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveMode()

        sound = SoundManager(this)
        discovery = LanDiscoveryManager(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_HOST

        binding.rvDiscoveredRooms.layoutManager = LinearLayoutManager(this)
        binding.rvDiscoveredRooms.adapter = roomsAdapter

        binding.btnBack.setOnClickListener {
            sound?.playClick()
            leaveLobby()
        }

        binding.btnCopyIp.setOnClickListener {
            val ip = GameSession.hostIp
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Host IP", ip))
            Toast.makeText(this, "Copied IP: $ip", Toast.LENGTH_SHORT).show()
        }

        binding.btnDirectJoin.setOnClickListener {
            sound?.playClick()
            val ip = binding.etDirectIp.text.toString().trim()
            if (ip.isEmpty()) {
                Toast.makeText(this, "Enter Host IP (e.g. 192.168.43.1)", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Preferences.lastJoinIp = ip
            connectToHost(ip, NetworkUtils.TCP_PORT)
        }

        binding.btnArenaPrev.setOnClickListener {
            if (!GameSession.isHost) return@setOnClickListener
            sound?.playClick()
            val next = (currentArena.id + ArenaId.entries.size - 1) % ArenaId.entries.size
            currentArena = ArenaId.fromId(next)
            GameSession.server?.updateSettings(currentArena, fillBots)
        }
        binding.btnArenaNext.setOnClickListener {
            if (!GameSession.isHost) return@setOnClickListener
            sound?.playClick()
            val next = (currentArena.id + 1) % ArenaId.entries.size
            currentArena = ArenaId.fromId(next)
            GameSession.server?.updateSettings(currentArena, fillBots)
        }

        binding.swFillBots.setOnCheckedChangeListener { _, checked ->
            if (GameSession.isHost) {
                fillBots = checked
                GameSession.server?.updateSettings(currentArena, fillBots)
            }
        }

        binding.btnPrimaryAction.setOnClickListener {
            sound?.playClick()
            if (GameSession.isHost) {
                GameSession.server?.startMatch()
            } else if (connectedToHost) {
                isReady = !isReady
                GameSession.client?.setReady(isReady)
                binding.btnPrimaryAction.text = if (isReady) "CANCEL READY" else "READY"
            }
        }

        // Quick tactical chat pills
        val sendQuickChat = { msg: String ->
            sound?.playClick()
            if (GameSession.isHost) {
                GameSession.server?.sendChat(Preferences.callsign, msg)
            } else {
                GameSession.client?.sendChat(msg)
            }
        }
        binding.btnChatReady.setOnClickListener { sendQuickChat("Ready!") }
        binding.btnChatGo.setOnClickListener { sendQuickChat("Let's Deploy!") }
        binding.btnChatRush.setOnClickListener { sendQuickChat("Rush Center!") }

        when (mode) {
            MODE_HOST -> setupHost(solo = false)
            MODE_SOLO -> setupHost(solo = true)
            MODE_JOIN -> setupJoinBrowser()
        }
    }

    private fun setupHost(solo: Boolean) {
        GameSession.clear()
        val ip = NetworkUtils.getLocalIpAddress()
        GameSession.isHost = true
        GameSession.isSolo = solo
        GameSession.localPlayerId = 0
        GameSession.hostIp = ip

        val server = LanServer(
            hostName = Preferences.callsign,
            hostSkinId = Preferences.skinId,
            soloMode = solo
        )
        server.fillWithBots = true
        server.arenaId = currentArena
        server.listener = object : LanServer.Listener {
            override fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {
                runOnUiThread {
                    currentArena = arenaId
                    this@LobbyActivity.fillBots = fillBots
                    renderPlayers(players)
                    renderArenaUi()
                }
            }
            override fun onChatMessage(sender: String, text: String) {
                runOnUiThread { appendChat("$sender: $text") }
            }
            override fun onMatchStarting(arenaId: ArenaId) {
                runOnUiThread { launchBattle(arenaId) }
            }
            override fun onSnapshot(snapshot: MatchSnapshot) {}
            override fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int) {}
            override fun onExplosion(x: Float, y: Float, z: Float, radius: Float) {}
            override fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {}
            override fun onKillFeed(entry: KillFeedEntry) {}
            override fun onMatchOver(winnerId: Int, winnerName: String) {}
            override fun onHostError(message: String) {
                runOnUiThread {
                    Toast.makeText(this@LobbyActivity, message, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
        GameSession.server = server
        server.start()

        if (!solo) {
            discovery.startBroadcasting { server.getDiscoveryJson() }
            binding.tvLobbyTitle.text = "HOST LAN SQUAD"
            binding.tvHostIp.text = "HOST IP: $ip"
            binding.btnCopyIp.visibility = View.VISIBLE
        } else {
            binding.tvLobbyTitle.text = "SOLO vs 3 AI BOTS"
            binding.tvHostIp.text = "OFFLINE PRACTICE MODE"
            binding.btnCopyIp.visibility = View.GONE
        }

        binding.layoutJoinBrowser.visibility = View.GONE
        binding.layoutRoomPanel.visibility = View.VISIBLE
        binding.btnArenaPrev.visibility = View.VISIBLE
        binding.btnArenaNext.visibility = View.VISIBLE
        binding.swFillBots.isEnabled = !solo
        binding.btnPrimaryAction.text = "DEPLOY NOW"
        renderArenaUi()
    }

    private fun setupJoinBrowser() {
        GameSession.clear()
        GameSession.isHost = false
        GameSession.isSolo = false
        binding.tvLobbyTitle.text = "JOIN LAN MATCH"
        binding.tvHostIp.text = "SAME WI-FI OR HOTSPOT"
        binding.btnCopyIp.visibility = View.GONE
        binding.etDirectIp.setText(Preferences.lastJoinIp)
        binding.layoutJoinBrowser.visibility = View.VISIBLE
        binding.layoutRoomPanel.visibility = View.GONE

        discovery.startListening { list ->
            runOnUiThread {
                roomsAdapter.submit(list)
                binding.tvScanningStatus.text = if (list.isEmpty()) {
                    "Scanning Wi-Fi / Hotspot for hosts... (or enter IP below)"
                } else {
                    "Found ${list.size} room(s) nearby — tap to join!"
                }
            }
        }
    }

    private fun connectToHost(ip: String, port: Int) {
        discovery.stop()
        binding.tvScanningStatus.text = "Connecting to $ip..."
        val client = LanClient(ip, Preferences.callsign, Preferences.skinId, port)
        client.listener = object : LanClient.Listener {
            override fun onConnected(myPlayerId: Int, players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {
                runOnUiThread {
                    connectedToHost = true
                    GameSession.localPlayerId = myPlayerId
                    GameSession.hostIp = ip
                    currentArena = arenaId
                    this@LobbyActivity.fillBots = fillBots
                    binding.layoutJoinBrowser.visibility = View.GONE
                    binding.layoutRoomPanel.visibility = View.VISIBLE
                    binding.btnArenaPrev.visibility = View.INVISIBLE
                    binding.btnArenaNext.visibility = View.INVISIBLE
                    binding.swFillBots.isEnabled = false
                    binding.tvHostIp.text = "CONNECTED: $ip"
                    binding.btnPrimaryAction.text = "READY"
                    renderPlayers(players)
                    renderArenaUi()
                    appendChat("Joined host $ip")
                }
            }
            override fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {
                runOnUiThread {
                    currentArena = arenaId
                    this@LobbyActivity.fillBots = fillBots
                    renderPlayers(players)
                    renderArenaUi()
                }
            }
            override fun onChatMessage(sender: String, text: String) {
                runOnUiThread { appendChat("$sender: $text") }
            }
            override fun onMatchStarting(arenaId: ArenaId) {
                runOnUiThread { launchBattle(arenaId) }
            }
            override fun onReturnLobby(players: List<LobbyPlayer>, arenaId: ArenaId) {}
            override fun onSnapshot(snapshot: MatchSnapshot) {}
            override fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int) {}
            override fun onExplosion(x: Float, y: Float, z: Float, radius: Float) {}
            override fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {}
            override fun onKillFeed(entry: KillFeedEntry) {}
            override fun onMatchOver(winnerId: Int, winnerName: String) {}
            override fun onDisconnected(reason: String) {
                runOnUiThread {
                    if (!launchingBattle) {
                        Toast.makeText(this@LobbyActivity, reason, Toast.LENGTH_LONG).show()
                        connectedToHost = false
                        setupJoinBrowser()
                    }
                }
            }
        }
        GameSession.client = client
        client.connect()
    }

    private fun renderArenaUi() {
        binding.tvArenaName.text = currentArena.title
        binding.tvArenaSub.text = currentArena.subtitle
        binding.swFillBots.isChecked = fillBots
    }

    private fun renderPlayers(players: List<LobbyPlayer>) {
        val slots = listOf(binding.slot0, binding.slot1, binding.slot2, binding.slot3)
        val names = listOf(binding.tvSlotName0, binding.tvSlotName1, binding.tvSlotName2, binding.tvSlotName3)
        val badges = listOf(binding.tvSlotBadge0, binding.tvSlotBadge1, binding.tvSlotBadge2, binding.tvSlotBadge3)
        val swatches = listOf(binding.viewSlotColor0, binding.viewSlotColor1, binding.viewSlotColor2, binding.viewSlotColor3)

        for (i in 0..3) {
            val p = players.getOrNull(i)
            if (p != null) {
                val skin = OperatorSkins.byId(p.skinId)
                slots[i].alpha = 1.0f
                names[i].text = "${p.name}  •  WEAR ${skin.name.uppercase()}"
                swatches[i].setBackgroundColor(skin.argb)
                badges[i].text = when {
                    p.isHost -> "HOST"
                    p.isReady -> "READY"
                    else -> "WAITING"
                }
                badges[i].setTextColor(
                    when {
                        p.isHost -> 0xFFFFB300.toInt()
                        p.isReady -> 0xFF00E676.toInt()
                        else -> 0xFF94A3B8.toInt()
                    }
                )
            } else {
                slots[i].alpha = 0.50f
                names[i].text = if (fillBots) "AI BOT SLOT" else "OPEN SLOT"
                swatches[i].setBackgroundColor(0xFF334155.toInt())
                badges[i].text = if (fillBots) "BOT FILL" else "EMPTY"
                badges[i].setTextColor(0xFF00E5FF.toInt())
            }
        }
    }

    private fun appendChat(line: String) {
        chatLog.addLast(line)
        while (chatLog.size > 4) chatLog.removeFirst()
        binding.tvChatLog.text = chatLog.joinToString("\n")
    }

    private fun launchBattle(arenaId: ArenaId) {
        if (launchingBattle) return
        launchingBattle = true
        discovery.stop()
        val intent = Intent(this, BattleActivity::class.java).apply {
            putExtra(BattleActivity.EXTRA_ARENA_ID, arenaId.id)
        }
        startActivity(intent)
    }

    private fun leaveLobby() {
        discovery.stop()
        GameSession.clear()
        finish()
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        if (launchingBattle) {
            // Returned from BattleActivity
            launchingBattle = false
            if (GameSession.isHost && !GameSession.isSolo) {
                GameSession.server?.let { srv ->
                    discovery.startBroadcasting { srv.getDiscoveryJson() }
                }
            }
        }
    }

    override fun onDestroy() {
        discovery.stop()
        sound?.release()
        if (!launchingBattle) {
            GameSession.clear()
        }
        super.onDestroy()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
    }
}

private class DiscoveredRoomsAdapter(
    private val onJoin: (DiscoveredRoom) -> Unit
) : RecyclerView.Adapter<DiscoveredRoomsAdapter.VH>() {

    private val items = mutableListOf<DiscoveredRoom>()

    fun submit(newItems: List<DiscoveredRoom>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvRoomName)
        val tvMeta: TextView = view.findViewById(R.id.tvRoomMeta)
        val btnJoin: Button = view.findViewById(R.id.btnRoomJoin)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_room, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val room = items[position]
        val arena = ArenaId.fromId(room.arenaId)
        holder.tvName.text = "${room.roomName}  (${room.hostIp})"
        holder.tvMeta.text = "${arena.title}  •  ${room.playerCount}/${room.maxPlayers} Players"
        holder.btnJoin.isEnabled = !room.inMatch
        holder.btnJoin.text = if (room.inMatch) "IN GAME" else "JOIN"
        holder.btnJoin.setOnClickListener { onJoin(room) }
    }

    override fun getItemCount(): Int = items.size
}
