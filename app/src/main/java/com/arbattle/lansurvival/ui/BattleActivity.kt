package com.arbattle.lansurvival.ui

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.arbattle.lansurvival.R
import com.arbattle.lansurvival.ar.CameraBackgroundController
import com.arbattle.lansurvival.ar.CameraTargetDetector
import com.arbattle.lansurvival.core.ArenaId
import com.arbattle.lansurvival.core.ArenaMap
import com.arbattle.lansurvival.core.ArenaMapData
import com.arbattle.lansurvival.core.BulletTracer
import com.arbattle.lansurvival.core.CameraTargetBox
import com.arbattle.lansurvival.core.ExplosionEffect
import com.arbattle.lansurvival.core.FloatingDamageText
import com.arbattle.lansurvival.core.InputPacket
import com.arbattle.lansurvival.core.KillFeedEntry
import com.arbattle.lansurvival.core.LobbyPlayer
import com.arbattle.lansurvival.core.MatchSnapshot
import com.arbattle.lansurvival.core.OperatorSkins
import com.arbattle.lansurvival.core.Particle
import com.arbattle.lansurvival.core.PerformanceProfile
import com.arbattle.lansurvival.core.PlayerState
import com.arbattle.lansurvival.core.Preferences
import com.arbattle.lansurvival.core.SoundManager
import com.arbattle.lansurvival.core.WeaponType
import com.arbattle.lansurvival.core.Weapons
import com.arbattle.lansurvival.databinding.ActivityBattleBinding
import com.arbattle.lansurvival.net.GameSession
import com.arbattle.lansurvival.net.LanClient
import com.arbattle.lansurvival.net.LanServer
import com.arbattle.lansurvival.render.BattleRenderer
import com.arbattle.lansurvival.render.RenderSceneState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class BattleActivity : AppCompatActivity(), SensorEventListener {

    companion object {
        const val EXTRA_ARENA_ID = "arena_id"
    }

    private lateinit var binding: ActivityBattleBinding
    private lateinit var renderer: BattleRenderer
    private var cameraController: CameraBackgroundController? = null
    private var sound: SoundManager? = null
    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var vibrator: Vibrator? = null

    private var arenaId = ArenaId.URBAN_COURTYARD
    private lateinit var arenaData: ArenaMapData
    // Camera MUST stay open continuously during gameplay for real-world AR player targeting
    private val ecoArenaMode: Boolean = false
    private val liveCameraPvpMode: Boolean
        get() = !GameSession.isSolo

    @Volatile private var detectedCameraTargets: List<CameraTargetBox> = emptyList()
    @Volatile private var lastCameraFireMs = 0L
    private val floatingDamages = CopyOnWriteArrayList<FloatingDamageText>()

    // Local input state (thread-safe volatile fields)
    @Volatile private var moveX = 0f
    @Volatile private var moveY = 0f
    @Volatile private var aimYaw = 0f
    @Volatile private var aimPitch = 0f
    @Volatile private var crouching = false
    @Volatile private var ads = false
    @Volatile private var firingPrimary = false
    @Volatile private var firingMirror = false
    @Volatile private var selectedWeaponId = WeaponType.M4A1.id
    @Volatile private var pendingJump = false
    @Volatile private var pendingReload = false
    @Volatile private var pendingGrenade = false
    @Volatile private var pendingMedkit = false

    // Smooth local VFX & camera feel
    @Volatile private var latestSnapshot: MatchSnapshot? = null
    @Volatile private var camX = 0f
    @Volatile private var camY = 1.56f
    @Volatile private var camZ = 0f
    @Volatile private var recoilKick = 0f
    @Volatile private var walkBob = 0f
    @Volatile private var shakeIntensity = 0f
    @Volatile private var muzzleFlashTimer = 0f
    @Volatile private var hitmarkerTimer = 0f
    @Volatile private var hitmarkerHeadshot = false
    @Volatile private var damageFlash = 0f
    @Volatile private var prevHp = 100
    @Volatile private var endDialogShown = false
    @Volatile private var initializedSpawnYaw = false

    private val tracers = CopyOnWriteArrayList<BulletTracer>()
    private val explosions = CopyOnWriteArrayList<ExplosionEffect>()
    private val particles = CopyOnWriteArrayList<Particle>()
    private val killFeed = ArrayDeque<KillFeedEntry>()

    private val lookLock = Any()
    private var lookPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastLookX = 0f
    private var lastLookY = 0f
    private var accelBaselineX = 0f
    private var accelBaselineReady = false

    private val inputLoopRunning = AtomicBoolean(false)
    private var inputThread: Thread? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var lastUiTickMs = System.currentTimeMillis()
    private var uiLoopActive = false

    private val uiTickRunnable = object : Runnable {
        override fun run() {
            if (!uiLoopActive) return
            val now = System.currentTimeMillis()
            val dt = ((now - lastUiTickMs) / 1000f).coerceIn(0.005f, 0.08f)
            lastUiTickMs = now
            stepLocalVfxAndCamera(dt)
            updateHud()
            uiHandler.postDelayed(this, 33L) // ~30 Hz HUD update
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBattleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveMode()

        arenaId = ArenaId.fromId(intent.getIntExtra(EXTRA_ARENA_ID, 0))
        arenaData = ArenaMap.build(arenaId)
        sound = SoundManager(this)
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        setupGlSurface()
        setupCameraIfArMode()
        setupControls()
        attachNetworkListeners()
        startInputLoop()
    }

    private fun setupGlSurface() {
        binding.glSurface.setEGLContextClientVersion(2)
        if (!ecoArenaMode) {
            binding.glSurface.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            binding.glSurface.holder.setFormat(PixelFormat.TRANSLUCENT)
            binding.glSurface.setZOrderMediaOverlay(true)
        }
        renderer = BattleRenderer(
            sceneProvider = { buildRenderState() },
            onScreenProjections = { tags, warnings ->
                binding.hudOverlay.tags = tags
                binding.hudOverlay.grenadeWarnings = warnings
                binding.hudOverlay.postInvalidateOnAnimation()
            }
        )
        renderer.setArena(arenaId)
        binding.glSurface.setRenderer(renderer)
        binding.glSurface.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    private fun setupCameraIfArMode() {
        // Rear camera stays OPEN throughout the entire match so opponents entering frame can be locked & shot
        binding.cameraPreview.visibility = View.VISIBLE
        binding.tvArBadge.text = "CAM LIVE"
        val detector = CameraTargetDetector(
            opponentsProvider = {
                val snap = latestSnapshot ?: return@CameraTargetDetector emptyList()
                snap.players.filter { it.id != GameSession.localPlayerId && it.alive && !it.isBot }
            },
            modeProvider = { Preferences.detectionMode },
            onTargetsDetected = { targets ->
                detectedCameraTargets = targets
                binding.hudOverlay.cameraTargets = targets
                binding.hudOverlay.postInvalidateOnAnimation()
            }
        )
        cameraController = CameraBackgroundController(this).also {
            it.start(this, binding.cameraPreview, detector) { err ->
                runOnUiThread {
                    Toast.makeText(this, "Camera required for Live AR Battle: $err", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setupControls() {
        binding.joystickMove.onMove = { x, y ->
            moveX = x
            moveY = y
        }

        // Right-side touch-drag aim pad (smooth Free Fire / BGMI look control with NO gyroscope!)
        binding.aimTouchPad.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val idx = event.actionIndex
                    if (lookPointerId == MotionEvent.INVALID_POINTER_ID) {
                        lookPointerId = event.getPointerId(idx)
                        lastLookX = event.getX(idx)
                        lastLookY = event.getY(idx)
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(lookPointerId)
                    if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        val dx = x - lastLookX
                        val dy = y - lastLookY
                        lastLookX = x
                        lastLookY = y
                        val sensScale = (if (ads && selectedWeaponId == WeaponType.AWM.id) 0.0022f else 0.0046f) * Preferences.sensitivity
                        synchronized(lookLock) {
                            aimYaw -= dx * sensScale
                            aimPitch = (aimPitch - dy * sensScale).coerceIn(-1.05f, 1.05f)
                        }
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                    val idx = event.actionIndex
                    if (event.getPointerId(idx) == lookPointerId || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        lookPointerId = MotionEvent.INVALID_POINTER_ID
                        return@setOnTouchListener true
                    }
                }
            }
            true
        }

        // Primary Fire Button (right thumb)
        binding.btnFirePrimary.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    firingPrimary = true
                    v.scaleX = 0.90f; v.scaleY = 0.90f
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    firingPrimary = false
                    v.scaleX = 1.0f; v.scaleY = 1.0f
                    true
                }
                else -> false
            }
        }

        // Left Mirror Fire Button (3-finger claw layout!)
        binding.btnFireMirror.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    firingMirror = true
                    v.scaleX = 0.90f; v.scaleY = 0.90f
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    firingMirror = false
                    v.scaleX = 1.0f; v.scaleY = 1.0f
                    true
                }
                else -> false
            }
        }

        binding.btnAds.setOnClickListener {
            sound?.playClick()
            ads = !ads
            binding.btnAds.alpha = if (ads) 1.0f else 0.72f
        }

        binding.btnCrouch.setOnClickListener {
            sound?.playClick()
            crouching = !crouching
            binding.btnCrouch.alpha = if (crouching) 1.0f else 0.72f
        }

        binding.btnJump.setOnClickListener {
            pendingJump = true
        }

        binding.btnReload.setOnClickListener {
            sound?.playReload()
            pendingReload = true
        }

        binding.btnGrenade.setOnClickListener {
            sound?.playClick()
            pendingGrenade = true
        }

        binding.btnMedkit.setOnClickListener {
            sound?.playPickup()
            pendingMedkit = true
        }

        // Weapon dock selection
        val wButtons = listOf(binding.btnWeapon0, binding.btnWeapon1, binding.btnWeapon2, binding.btnWeapon3)
        wButtons.forEachIndexed { idx, btn ->
            btn.setOnClickListener {
                sound?.playClick()
                selectedWeaponId = idx
                if (idx != WeaponType.AWM.id && ads) {
                    // keep ADS optional
                }
                updateWeaponDockHighlight()
            }
        }
        updateWeaponDockHighlight()

        binding.btnScoreboard.setOnClickListener {
            sound?.playClick()
            showScoreboardDialog()
        }

        binding.btnPause.setOnClickListener {
            sound?.playClick()
            showPauseDialog()
        }

        binding.btnEndPlayAgain.setOnClickListener {
            sound?.playClick()
            if (GameSession.isHost) {
                endDialogShown = false
                binding.layoutEndOverlay.visibility = View.GONE
                GameSession.server?.returnToLobby()
                GameSession.server?.startMatch()
            } else {
                finish()
            }
        }

        binding.btnEndLobby.setOnClickListener {
            sound?.playClick()
            if (GameSession.isHost) GameSession.server?.returnToLobby()
            finish()
        }
    }

    private fun updateWeaponDockHighlight() {
        val wButtons = listOf(binding.btnWeapon0, binding.btnWeapon1, binding.btnWeapon2, binding.btnWeapon3)
        wButtons.forEachIndexed { idx, btn ->
            btn.setBackgroundResource(
                if (idx == selectedWeaponId) R.drawable.bg_weapon_active else R.drawable.bg_weapon_idle
            )
        }
    }

    private fun attachNetworkListeners() {
        if (GameSession.isHost) {
            GameSession.server?.listener = object : LanServer.Listener {
                override fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {}
                override fun onChatMessage(sender: String, text: String) {}
                override fun onMatchStarting(arenaId: ArenaId) {}
                override fun onSnapshot(snapshot: MatchSnapshot) {
                    latestSnapshot = snapshot
                }
                override fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int) {
                    handleTracerEvent(x1, y1, z1, x2, y2, z2, headshot, shooterId, weaponId)
                }
                override fun onExplosion(x: Float, y: Float, z: Float, radius: Float) {
                    handleExplosionEvent(x, y, z, radius)
                }
                override fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {
                    handleHitConfirmEvent(shooterId, victimId, damage, headshot)
                }
                override fun onKillFeed(entry: KillFeedEntry) {
                    handleKillFeedEvent(entry)
                }
                override fun onMatchOver(winnerId: Int, winnerName: String) {
                    runOnUiThread { showMatchOver(winnerId, winnerName) }
                }
                override fun onHostError(message: String) {}
            }
        } else {
            GameSession.client?.listener = object : LanClient.Listener {
                override fun onConnected(myPlayerId: Int, players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {}
                override fun onLobbyUpdated(players: List<LobbyPlayer>, arenaId: ArenaId, fillBots: Boolean) {}
                override fun onChatMessage(sender: String, text: String) {}
                override fun onMatchStarting(arenaId: ArenaId) {}
                override fun onReturnLobby(players: List<LobbyPlayer>, arenaId: ArenaId) {
                    runOnUiThread { finish() }
                }
                override fun onSnapshot(snapshot: MatchSnapshot) {
                    latestSnapshot = snapshot
                }
                override fun onTracer(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, headshot: Boolean, shooterId: Int, weaponId: Int) {
                    handleTracerEvent(x1, y1, z1, x2, y2, z2, headshot, shooterId, weaponId)
                }
                override fun onExplosion(x: Float, y: Float, z: Float, radius: Float) {
                    handleExplosionEvent(x, y, z, radius)
                }
                override fun onHitConfirm(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {
                    handleHitConfirmEvent(shooterId, victimId, damage, headshot)
                }
                override fun onKillFeed(entry: KillFeedEntry) {
                    handleKillFeedEvent(entry)
                }
                override fun onMatchOver(winnerId: Int, winnerName: String) {
                    runOnUiThread { showMatchOver(winnerId, winnerName) }
                }
                override fun onDisconnected(reason: String) {
                    runOnUiThread {
                        Toast.makeText(this@BattleActivity, "Disconnected: $reason", Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            }
        }
    }

    private fun startInputLoop() {
        inputLoopRunning.set(true)
        inputThread = Thread({
            while (inputLoopRunning.get()) {
                val j = pendingJump; pendingJump = false
                val r = pendingReload; pendingReload = false
                val g = pendingGrenade; pendingGrenade = false
                val m = pendingMedkit; pendingMedkit = false
                val firingNow = firingPrimary || firingMirror
                val pkt = InputPacket(
                    playerId = GameSession.localPlayerId,
                    seq = 0,
                    moveX = moveX,
                    moveY = moveY,
                    yaw = aimYaw,
                    pitch = aimPitch,
                    crouching = crouching,
                    ads = ads,
                    firing = firingNow,
                    weaponId = selectedWeaponId,
                    wantJump = j,
                    wantReload = r,
                    wantGrenade = g,
                    wantMedkit = m
                )

                // Check Live Camera AR target lock: if another real player is inside your camera crosshair, shoot them!
                if (firingNow) {
                    tryFireAtCameraTarget()
                }

                if (GameSession.isHost) {
                    GameSession.server?.submitLocalInput(pkt)
                } else {
                    GameSession.client?.sendInput(pkt)
                }
                try { Thread.sleep(40L) } catch (_: InterruptedException) { break }
            }
        }, "battle-input-sender").apply { isDaemon = true; start() }
    }

    /** Fires directly at a real player detected inside the live camera crosshair and deducts their HP over LAN. */
    private fun tryFireAtCameraTarget() {
        val snap = latestSnapshot ?: return
        if (snap.phase != 2) return
        val me = snap.players.firstOrNull { it.id == GameSession.localPlayerId } ?: return
        if (!me.alive || me.reloadingUntilMs > snap.serverTimeMs) return

        val spec = Weapons.spec(selectedWeaponId)
        val now = System.currentTimeMillis()
        if (now - lastCameraFireMs < spec.fireIntervalMs) return
        if (me.ammoInMag[spec.type.id] <= 0) return

        val locked = detectedCameraTargets.firstOrNull { it.lockedOnCrosshair } ?: return
        lastCameraFireMs = now

        // Immediate tactile & audio feedback on shooter's phone
        muzzleFlashTimer = 0.065f
        recoilKick = 1.0f
        shakeIntensity = (shakeIntensity + if (spec.type == WeaponType.AWM) 0.85f else 0.22f).coerceAtMost(1.2f)
        sound?.playShot(spec.type, 0.88f)
        vibrate(if (locked.isHeadZoneInCrosshair) 34L else 18L)

        if (GameSession.isHost) {
            GameSession.server?.reportCameraShot(
                shooterId = GameSession.localPlayerId,
                targetId = locked.playerId,
                weaponId = selectedWeaponId,
                headshot = locked.isHeadZoneInCrosshair,
                estimatedDistM = locked.distanceM
            )
        } else {
            GameSession.client?.sendCameraShot(
                targetId = locked.playerId,
                weaponId = selectedWeaponId,
                headshot = locked.isHeadZoneInCrosshair,
                estimatedDistM = locked.distanceM
            )
        }
    }

    private fun handleTracerEvent(
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        headshot: Boolean, shooterId: Int, weaponId: Int
    ) {
        if (tracers.size > 16) tracers.removeAt(0)
        tracers.add(BulletTracer(x1, y1, z1, x2, y2, z2, 0.14f, 0.14f, headshot))

        val wType = WeaponType.fromId(weaponId)
        if (shooterId == GameSession.localPlayerId) {
            muzzleFlashTimer = 0.065f
            recoilKick = 1.0f
            shakeIntensity = (shakeIntensity + if (wType == WeaponType.AWM) 0.85f else 0.22f).coerceAtMost(1.2f)
            synchronized(lookLock) {
                aimPitch = (aimPitch + Weapons.spec(wType).recoilPitch * 0.45f).coerceIn(-1.05f, 1.05f)
            }
            sound?.playShot(wType, 0.85f)
            vibrate(14L)
        } else {
            val dx = x1 - camX
            val dz = z1 - camZ
            val dist = sqrt(dx * dx + dz * dz)
            val vol = (1f - dist / 45f).coerceIn(0.08f, 0.65f)
            sound?.playShot(wType, vol)
        }

        // Impact sparks
        spawnParticles(x2, y2, z2, 4, 1f, 0.85f, 0.35f, 0.09f)
    }

    private fun handleExplosionEvent(x: Float, y: Float, z: Float, radius: Float) {
        explosions.add(ExplosionEffect(x, y, z, 0f, 0.72f, radius))
        spawnParticles(x, y + 0.5f, z, 16, 1f, 0.45f, 0.1f, 0.18f)
        val dx = x - camX
        val dz = z - camZ
        val dist = sqrt(dx * dx + dz * dz)
        val vol = (1f - dist / 35f).coerceIn(0.25f, 1.0f)
        sound?.playExplosion(vol)
        if (dist < 18f) {
            shakeIntensity = (shakeIntensity + (1f - dist / 18f) * 1.4f).coerceAtMost(1.8f)
            vibrate(95L)
        }
    }

    private fun handleHitConfirmEvent(shooterId: Int, victimId: Int, damage: Int, headshot: Boolean) {
        if (shooterId == GameSession.localPlayerId) {
            hitmarkerTimer = 0.26f
            hitmarkerHeadshot = headshot
            sound?.playHit(headshot)
            vibrate(if (headshot) 38L else 20L)
            val txt = if (headshot) "HEADSHOT -$damage!" else "-$damage"
            val col = if (headshot) 0xFFFFB300.toInt() else 0xFFFFFFFF.toInt()
            if (floatingDamages.size > 4) floatingDamages.removeAt(0)
            floatingDamages.add(FloatingDamageText(txt, col))
        }
        if (victimId == GameSession.localPlayerId) {
            damageFlash = 0.95f
            shakeIntensity = (shakeIntensity + 0.65f).coerceAtMost(1.5f)
            vibrate(55L)
        }
    }

    private fun handleKillFeedEvent(entry: KillFeedEntry) {
        runOnUiThread {
            killFeed.addLast(entry)
            while (killFeed.size > 3) killFeed.removeFirst()
            val text = killFeed.joinToString("\n") {
                val hs = if (it.headshot) " HS" else ""
                "${it.killer} [${it.weaponName}$hs] ${it.victim}"
            }
            binding.tvKillFeed.text = text
            if (entry.killer == Preferences.callsign) {
                sound?.playKill()
            }
        }
    }

    private fun spawnParticles(x: Float, y: Float, z: Float, count: Int, r: Float, g: Float, b: Float, size: Float) {
        val cap = PerformanceProfile.maxParticles
        repeat(count) {
            if (particles.size >= cap) return
            particles.add(
                Particle(
                    x = x, y = y, z = z,
                    vx = (Random.nextFloat() - 0.5f) * 7f,
                    vy = Random.nextFloat() * 5f + 1.2f,
                    vz = (Random.nextFloat() - 0.5f) * 7f,
                    r = r, g = g, b = b,
                    size = size,
                    life = 0.45f,
                    maxLife = 0.45f
                )
            )
        }
    }

    private fun stepLocalVfxAndCamera(dt: Float) {
        recoilKick = (recoilKick - dt * 7.5f).coerceAtLeast(0f)
        shakeIntensity = (shakeIntensity - dt * 3.8f).coerceAtLeast(0f)
        muzzleFlashTimer = (muzzleFlashTimer - dt).coerceAtLeast(0f)
        hitmarkerTimer = (hitmarkerTimer - dt * 1.4f).coerceAtLeast(0f)
        damageFlash = (damageFlash - dt * 2.5f).coerceAtLeast(0f)

        val moving = sqrt(moveX * moveX + moveY * moveY) > 0.15f
        if (moving) walkBob += dt * (if (crouching) 6.5f else 11f)

        // Update tracers (safe on CopyOnWriteArrayList across all Android API levels)
        for (tr in tracers) {
            tr.life -= dt
            if (tr.life <= 0f) tracers.remove(tr)
        }
        // Update explosions
        for (ex in explosions) {
            ex.age += dt
            if (ex.age >= ex.duration) explosions.remove(ex)
        }
        // Update particles
        for (pt in particles) {
            pt.vy -= 14f * dt
            pt.x += pt.vx * dt
            pt.y += pt.vy * dt
            pt.z += pt.vz * dt
            if (pt.y < 0.05f) { pt.y = 0.05f; pt.vy = -pt.vy * 0.35f }
            pt.life -= dt
            if (pt.life <= 0f) particles.remove(pt)
        }
        // Update floating damage popups
        for (fd in floatingDamages) {
            fd.age += dt
            if (fd.age >= fd.duration) floatingDamages.remove(fd)
        }
        binding.hudOverlay.floatingDamages = floatingDamages.toList()

        // Smooth camera position following local player
        val snap = latestSnapshot ?: return
        val me = snap.players.firstOrNull { it.id == GameSession.localPlayerId } ?: return
        if (!initializedSpawnYaw) {
            aimYaw = me.yaw
            initializedSpawnYaw = true
        }
        val targetY = me.y + me.eyeHeight
        val lerp = (dt * 18f).coerceAtMost(1f)
        camX += (me.x - camX) * lerp
        camY += (targetY - camY) * lerp
        camZ += (me.z - camZ) * lerp

        if (me.hp < prevHp) {
            damageFlash = 0.85f
        }
        prevHp = me.hp
    }

    private fun updateHud() {
        val snap = latestSnapshot ?: return
        val me = snap.players.firstOrNull { it.id == GameSession.localPlayerId }

        binding.tvAliveCount.text = "ALIVE ${snap.aliveCount}"
        binding.tvZoneTimer.text = "Z${snap.zonePhase} ${snap.zoneTimerSec}s"
        binding.tvPing.text = if (GameSession.isHost) {
            if (GameSession.isSolo) "SOLO" else "HOST"
        } else {
            "${GameSession.client?.pingMs ?: 0}ms"
        }

        // Countdown banner
        if (snap.phase == 1) {
            binding.tvCenterBanner.visibility = View.VISIBLE
            binding.tvCenterBanner.text = "DEPLOY IN ${snap.countdownSec}"
        } else if (me != null && !me.alive && snap.phase == 2) {
            binding.tvCenterBanner.visibility = View.VISIBLE
            binding.tvCenterBanner.text = "ELIMINATED • SPECTATING"
        } else {
            binding.tvCenterBanner.visibility = View.GONE
        }

        if (me != null) {
            binding.tvKillsCount.text = "KILLS ${me.kills}"
            binding.pbHealth.progress = me.hp
            binding.pbArmor.progress = me.armor
            binding.tvHpText.text = "${me.hp}"
            binding.tvArmorText.text = "${me.armor}"
            binding.tvGrenadeCount.text = "${me.grenades}"
            binding.tvMedkitCount.text = "${me.medkits}"

            val w = me.weaponId.coerceIn(0, 3)
            val mag = me.ammoInMag[w]
            val res = me.ammoReserve[w]
            val reloading = me.reloadingUntilMs > snap.serverTimeMs
            binding.tvAmmo.text = if (reloading) "RELOADING..." else "$mag / $res"

            // Update crosshair & HUD overlay
            val distZone = sqrt((me.x - snap.zoneCenterX) * (me.x - snap.zoneCenterX) + (me.z - snap.zoneCenterZ) * (me.z - snap.zoneCenterZ))
            binding.hudOverlay.outsideZone = distZone > snap.zoneRadius
            binding.hudOverlay.lowHpFraction = me.hp.toFloat() / me.maxHp.toFloat()
            binding.hudOverlay.damageFlash = damageFlash
            binding.hudOverlay.hitmarkerTimer = hitmarkerTimer
            binding.hudOverlay.hitmarkerHeadshot = hitmarkerHeadshot
            binding.hudOverlay.isAds = ads
            binding.hudOverlay.isSniperScoped = ads && selectedWeaponId == WeaponType.AWM.id
            binding.hudOverlay.crosshairSpreadPx = 12f + recoilKick * 14f + (if (sqrt(moveX * moveX + moveY * moveY) > 0.2f) 6f else 0f)

            // Update circular minimap
            binding.minimapView.updateState(
                arena = arenaData,
                localId = me.id,
                x = me.x, z = me.z, yaw = aimYaw,
                zcx = snap.zoneCenterX, zcz = snap.zoneCenterZ,
                zr = snap.zoneRadius, tzr = snap.targetZoneRadius,
                players = snap.players,
                grenades = snap.grenades
            )
        }

        if (snap.phase == 3 && !endDialogShown) {
            showMatchOver(snap.winnerId, snap.winnerName)
        }
    }

    private fun buildRenderState(): RenderSceneState {
        val snap = latestSnapshot
        val me = snap?.players?.firstOrNull { it.id == GameSession.localPlayerId }
        val reloadProg = if (me != null && snap != null && me.reloadingUntilMs > snap.serverTimeMs) 0.5f else 0f
        return RenderSceneState(
            localPlayerId = GameSession.localPlayerId,
            camX = camX,
            camY = camY,
            camZ = camZ,
            yaw = aimYaw,
            pitch = aimPitch,
            ads = ads,
            weaponId = selectedWeaponId,
            recoilKick = recoilKick,
            walkBob = walkBob,
            shakeIntensity = shakeIntensity,
            zoneCenterX = snap?.zoneCenterX ?: 0f,
            zoneCenterZ = snap?.zoneCenterZ ?: 0f,
            zoneRadius = snap?.zoneRadius ?: arenaData.radius,
            players = snap?.players ?: emptyList(),
            grenades = snap?.grenades ?: emptyList(),
            activeLootIds = snap?.activeLootIds ?: IntArray(0),
            tracers = tracers.toList(),
            explosions = explosions.toList(),
            particles = particles.toList(),
            showMuzzleFlash = muzzleFlashTimer > 0f,
            reloadingProgress = reloadProg,
            ecoArenaMode = false,
            liveCameraOnlyOverlay = liveCameraPvpMode
        )
    }

    private fun showScoreboardDialog() {
        val snap = latestSnapshot ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 20)
        }
        val sorted = snap.players.sortedWith(compareBy<PlayerState> { if (it.alive) 0 else it.placement }.thenByDescending { it.kills })
        for (p in sorted) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_scoreboard_row, container, false)
            row.findViewById<View>(R.id.viewRowSkin).setBackgroundColor(OperatorSkins.byId(p.skinId).argb)
            row.findViewById<TextView>(R.id.tvRowName).text = "${p.name}${if (p.id == GameSession.localPlayerId) " (YOU)" else ""}"
            row.findViewById<TextView>(R.id.tvRowStatus).text = if (p.alive) "ALIVE" else "#${p.placement}"
            row.findViewById<TextView>(R.id.tvRowStatus).setTextColor(if (p.alive) 0xFF00E676.toInt() else 0xFFFF3B30.toInt())
            val acc = if (p.shotsFired > 0) (p.shotsHit * 100 / p.shotsFired) else 0
            row.findViewById<TextView>(R.id.tvRowStats).text = "K:${p.kills}  DMG:${p.damageDealt}  ACC:${acc}%"
            container.addView(row)
        }
        AlertDialog.Builder(this, R.style.Theme_ArBattle_Dialog)
            .setTitle("MATCH SCOREBOARD")
            .setView(container)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun showPauseDialog() {
        AlertDialog.Builder(this, R.style.Theme_ArBattle_Dialog)
            .setTitle("TACTICAL PAUSE")
            .setMessage("AR Mode: ${Preferences.arMode.label}\nTilt Aim: ${if (Preferences.tiltAimEnabled) "ON" else "OFF"}")
            .setPositiveButton("RESUME", null)
            .setNeutralButton(if (Preferences.tiltAimEnabled) "DISABLE TILT" else "ENABLE TILT") { _, _ ->
                Preferences.tiltAimEnabled = !Preferences.tiltAimEnabled
            }
            .setNegativeButton("LEAVE MATCH") { _, _ ->
                if (GameSession.isHost) GameSession.server?.returnToLobby()
                finish()
            }
            .show()
    }

    private fun showMatchOver(winnerId: Int, winnerName: String) {
        if (endDialogShown) return
        endDialogShown = true
        val won = winnerId == GameSession.localPlayerId
        if (won) sound?.playVictory()

        binding.layoutEndOverlay.visibility = View.VISIBLE
        binding.tvEndTitle.text = if (won) "VICTORY! LAST STANDING" else "MATCH OVER"
        binding.tvEndTitle.setTextColor(if (won) 0xFFFFB300.toInt() else 0xFFFF3B30.toInt())
        binding.tvEndSubtitle.text = "WINNER: $winnerName"
        binding.btnEndPlayAgain.text = if (GameSession.isHost) "PLAY AGAIN" else "BACK TO MENU"

        binding.layoutEndScoreboard.removeAllViews()
        val snap = latestSnapshot
        if (snap != null) {
            val sorted = snap.players.sortedWith(compareBy<PlayerState> { it.placement }.thenByDescending { it.kills })
            for (p in sorted) {
                val row = LayoutInflater.from(this).inflate(R.layout.item_scoreboard_row, binding.layoutEndScoreboard, false)
                row.findViewById<View>(R.id.viewRowSkin).setBackgroundColor(OperatorSkins.byId(p.skinId).argb)
                row.findViewById<TextView>(R.id.tvRowName).text = p.name
                row.findViewById<TextView>(R.id.tvRowStatus).text = "#${if (p.alive) 1 else p.placement}"
                row.findViewById<TextView>(R.id.tvRowStatus).setTextColor(if (p.alive) 0xFFFFB300.toInt() else 0xFF94A3B8.toInt())
                val acc = if (p.shotsFired > 0) (p.shotsHit * 100 / p.shotsFired) else 0
                row.findViewById<TextView>(R.id.tvRowStats).text = "K:${p.kills}  DMG:${p.damageDealt}  ${acc}%  ${p.survivalSeconds}s"
                binding.layoutEndScoreboard.addView(row)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!Preferences.tiltAimEnabled || event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val gx = event.values[1] // landscape tilt
        if (!accelBaselineReady) {
            accelBaselineX = gx
            accelBaselineReady = true
            return
        }
        val delta = (gx - accelBaselineX).coerceIn(-3.5f, 3.5f)
        if (kotlin.math.abs(delta) > 0.35f) {
            synchronized(lookLock) {
                aimYaw -= delta * 0.008f * Preferences.sensitivity
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun vibrate(ms: Long) {
        if (!Preferences.vibrationEnabled) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(ms)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        binding.glSurface.onResume()
        uiLoopActive = true
        lastUiTickMs = System.currentTimeMillis()
        uiHandler.post(uiTickRunnable)
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        uiLoopActive = false
        uiHandler.removeCallbacks(uiTickRunnable)
        sensorManager?.unregisterListener(this)
        binding.glSurface.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        inputLoopRunning.set(false)
        inputThread?.interrupt()
        cameraController?.stop()
        sound?.release()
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
