package com.arbattle.lansurvival.render

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.arbattle.lansurvival.core.ArenaId
import com.arbattle.lansurvival.core.ArenaMap
import com.arbattle.lansurvival.core.ArenaMapData
import com.arbattle.lansurvival.core.BulletTracer
import com.arbattle.lansurvival.core.ExplosionEffect
import com.arbattle.lansurvival.core.GrenadeEntity
import com.arbattle.lansurvival.core.LootType
import com.arbattle.lansurvival.core.OperatorSkins
import com.arbattle.lansurvival.core.Particle
import com.arbattle.lansurvival.core.PerformanceProfile
import com.arbattle.lansurvival.core.PlayerState
import com.arbattle.lansurvival.core.PropKind
import com.arbattle.lansurvival.core.ScreenTag
import com.arbattle.lansurvival.core.ScreenWarning
import com.arbattle.lansurvival.core.WeaponType
import com.arbattle.lansurvival.core.Weapons
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class RenderSceneState(
    val localPlayerId: Int = 0,
    val camX: Float = 0f,
    val camY: Float = 1.56f,
    val camZ: Float = 0f,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val ads: Boolean = false,
    val weaponId: Int = 0,
    val recoilKick: Float = 0f,
    val walkBob: Float = 0f,
    val shakeIntensity: Float = 0f,
    val zoneCenterX: Float = 0f,
    val zoneCenterZ: Float = 0f,
    val zoneRadius: Float = 24f,
    val players: List<PlayerState> = emptyList(),
    val grenades: List<GrenadeEntity> = emptyList(),
    val activeLootIds: IntArray = IntArray(0),
    val tracers: List<BulletTracer> = emptyList(),
    val explosions: List<ExplosionEffect> = emptyList(),
    val particles: List<Particle> = emptyList(),
    val showMuzzleFlash: Boolean = false,
    val reloadingProgress: Float = 0f,
    val ecoArenaMode: Boolean = false,
    val liveCameraOnlyOverlay: Boolean = false
)

/**
 * High-performance OpenGL ES 2.0 3D renderer for AR BATTLE: LAN SURVIVAL.
 * Renders seamlessly over live CameraX feed (transparent clear) OR as a full Tactical Arena
 * skybox mode for maximum FPS on Redmi A2.
 */
class BattleRenderer(
    private val sceneProvider: () -> RenderSceneState,
    private val onScreenProjections: (List<ScreenTag>, List<ScreenWarning>) -> Unit
) : GLSurfaceView.Renderer {

    private lateinit var shader: LitShaderProgram
    private lateinit var operator: CharacterMeshBuilder.OperatorMeshes
    private lateinit var arenaMesh: Mesh
    private lateinit var gridMesh: Mesh
    private lateinit var groundMesh: Mesh
    private lateinit var zoneWallMesh: Mesh
    private lateinit var shadowDiscMesh: Mesh
    private lateinit var grenadeMesh: Mesh
    private lateinit var lootCrateMesh: Mesh
    private lateinit var muzzleFlashMesh: Mesh
    private lateinit var explosionMesh: Mesh
    private lateinit var particleMesh: Mesh
    private lateinit var tracerUnitMesh: Mesh

    private var currentArenaId: ArenaId = ArenaId.URBAN_COURTYARD
    private var arenaData: ArenaMapData = ArenaMap.build(currentArenaId)
    @Volatile private var pendingArenaId: ArenaId? = null

    private var width = 1
    private var height = 1
    private var currentFov = 65f

    // Pre-allocated matrices to guarantee zero per-frame GC pauses
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val tempVec = FloatArray(4)
    private val clipVec = FloatArray(4)

    private val screenTagsOut = ArrayList<ScreenTag>(4)
    private val screenWarningsOut = ArrayList<ScreenWarning>(6)
    private var frameTimeSec = 0f
    private var lastFrameNs = 0L

    fun setArena(id: ArenaId) {
        if (id != currentArenaId) {
            pendingArenaId = id
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        shader = LitShaderProgram()
        operator = CharacterMeshBuilder.OperatorMeshes()
        buildStaticMeshes()
        buildArenaMeshes(currentArenaId)
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastFrameNs = nowNs
        frameTimeSec += dt

        pendingArenaId?.let {
            pendingArenaId = null
            currentArenaId = it
            buildArenaMeshes(it)
        }

        val state = sceneProvider()

        // Transparent clear keeps the live CameraX rear-camera feed 100% visible behind AR 3D elements!
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Smooth ADS zoom FOV interpolation
        val targetFov = if (state.ads) Weapons.spec(state.weaponId).adsFov else 66f
        currentFov += (targetFov - currentFov) * (dt * 12f).coerceAtMost(1f)
        val aspect = width.toFloat() / height.toFloat()
        Matrix.perspectiveM(projMatrix, 0, currentFov, aspect, 0.08f, 140f)

        // Camera shake on explosion/gunfire
        val sx = if (state.shakeIntensity > 0f) ((Math.random().toFloat() - 0.5f) * state.shakeIntensity * 0.14f) else 0f
        val sy = if (state.shakeIntensity > 0f) ((Math.random().toFloat() - 0.5f) * state.shakeIntensity * 0.14f) else 0f

        val forwardX = -sin(state.yaw) * cos(state.pitch)
        val forwardY = sin(state.pitch)
        val forwardZ = -cos(state.yaw) * cos(state.pitch)

        Matrix.setLookAtM(
            viewMatrix, 0,
            state.camX + sx, state.camY + sy, state.camZ,
            state.camX + sx + forwardX, state.camY + sy + forwardY, state.camZ + forwardZ,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        shader.use()
        GLES20.glUniform3f(shader.uLightDir, 0.45f, 0.85f, 0.35f)
        GLES20.glUniform1f(shader.uHitFlash, 0f)
        GLES20.glUniform1f(shader.uUnlit, 0f)

        // In Live Camera PvP mode, keep the real-world camera feed completely unobstructed
        // (no opaque walls blocking real friends in the camera!). Show subtle AR ground grid only.
        if (!state.liveCameraOnlyOverlay) {
            // 1. Ground & tactical AR grid
            Matrix.setIdentityM(modelMatrix, 0)
            setModelUniforms(1f, 1f, 1f, 0.24f, 0f, 1f)
            groundMesh.draw(shader)

            GLES20.glUniform1f(shader.uUnlit, 1f)
            GLES20.glLineWidth(1.8f)
            setModelUniforms(1f, 1f, 1f, 0.42f, 0f, 1f)
            gridMesh.draw(shader)
            GLES20.glUniform1f(shader.uUnlit, 0f)

            // 2. Arena cover objects
            Matrix.setIdentityM(modelMatrix, 0)
            setModelUniforms(1f, 1f, 1f, 0.88f, 0f, 0f)
            arenaMesh.draw(shader)

            // 3. Rotating loot pickups
            drawLoot(state)
        } else {
            // Faint AR horizon grid at bottom so player feels grounded without blocking friends
            GLES20.glUniform1f(shader.uUnlit, 1f)
            GLES20.glLineWidth(1.4f)
            Matrix.setIdentityM(modelMatrix, 0)
            setModelUniforms(0f, 0.9f, 1f, 0.22f, 0f, 1f)
            gridMesh.draw(shader)
            GLES20.glUniform1f(shader.uUnlit, 0f)
        }

        // 4. Articulated 3D players + build HUD screen tags
        drawPlayersAndProjectTags(state)

        // 5. Thrown frag grenades + HUD danger warnings
        drawGrenadesAndProjectWarnings(state)

        // 6. Bullet tracers, explosions & particles
        drawEffects(state)

        // 7. Shrinking Battle Royale safe zone electric wall
        drawZoneWall(state.zoneCenterX, state.zoneCenterZ, state.zoneRadius)

        // 8. First-person weapon viewmodel (hide when zoomed into AWM sniper scope)
        if (!(state.ads && state.weaponId == WeaponType.AWM.id)) {
            drawViewmodel(state)
        }

        // Dispatch crisp 2D tag/warning coordinates to HUD overlay
        onScreenProjections(screenTagsOut.toList(), screenWarningsOut.toList())
    }

    private fun drawLoot(state: RenderSceneState) {
        val activeSet = state.activeLootIds
        for (loot in arenaData.lootSpawns) {
            if (!activeSet.contains(loot.id)) continue
            val bob = sin(frameTimeSec * 3.2f + loot.id) * 0.12f + 0.45f
            val spin = (frameTimeSec * 65f + loot.id * 40f) % 360f
            val (r, g, b) = when (loot.type) {
                LootType.MEDKIT -> Triple(0.15f, 0.95f, 0.45f)
                LootType.ARMOR -> Triple(0.12f, 0.72f, 1.0f)
                LootType.GRENADE -> Triple(1.0f, 0.35f, 0.18f)
                LootType.AMMO -> Triple(1.0f, 0.82f, 0.16f)
            }
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, loot.x, bob, loot.z)
            Matrix.rotateM(modelMatrix, 0, spin, 0f, 1f, 0f)
            setModelUniforms(r, g, b, 0.95f, 0f, 0f)
            lootCrateMesh.draw(shader)
        }
    }

    private fun drawPlayersAndProjectTags(state: RenderSceneState) {
        screenTagsOut.clear()
        val drawShadows = PerformanceProfile.drawShadows

        for (p in state.players) {
            if (p.id == state.localPlayerId) continue
            if (!p.alive && p.deathTimer > 2.8f) continue

            val skin = OperatorSkins.byId(p.skinId)
            val crouchOffset = if (p.crouching) -0.30f else 0f
            val fallAngle = if (!p.alive) (p.deathTimer * 180f).coerceAtMost(88f) else 0f

            // Ground contact shadow
            if (drawShadows && p.alive) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, 0.02f, p.z)
                setModelUniforms(0f, 0f, 0f, 0.36f, 0f, 1f)
                shadowDiscMesh.draw(shader)
            }

            // Root transform for operator
            val hipY = p.y + 0.78f + crouchOffset
            val yawDeg = Math.toDegrees(p.yaw.toDouble()).toFloat()
            val swing = if (p.alive) sin(p.walkCycle) * 32f else 0f
            val hitFlash = p.hitFlash.coerceIn(0f, 1f)

            // Torso
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
            setModelUniforms(skin.r, skin.g, skin.b, if (p.alive) 1f else 0.7f, hitFlash, 0f)
            operator.torso.draw(shader)

            // Head + helmet
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY + 0.54f, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) {
                Matrix.translateM(modelMatrix, 0, 0f, -0.54f, 0f)
                Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
                Matrix.translateM(modelMatrix, 0, 0f, 0.54f, 0f)
            }
            setModelUniforms(skin.r * 0.92f + 0.08f, skin.g * 0.92f + 0.08f, skin.b * 0.92f + 0.08f, 1f, hitFlash, 0f)
            operator.head.draw(shader)

            // Left Leg
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
            Matrix.translateM(modelMatrix, 0, -0.105f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, swing, 1f, 0f, 0f)
            setModelUniforms(skin.r * 0.85f, skin.g * 0.85f, skin.b * 0.85f, 1f, hitFlash, 0f)
            operator.legLeft.draw(shader)

            // Right Leg
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
            Matrix.translateM(modelMatrix, 0, 0.105f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, -swing, 1f, 0f, 0f)
            setModelUniforms(skin.r * 0.85f, skin.g * 0.85f, skin.b * 0.85f, 1f, hitFlash, 0f)
            operator.legRight.draw(shader)

            // Right Arm (aims weapon forward!)
            val aimPitchDeg = if (p.alive) (72f + Math.toDegrees(p.pitch.toDouble()).toFloat() * 0.6f) else 0f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY + 0.44f, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
            Matrix.translateM(modelMatrix, 0, 0.25f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, aimPitchDeg, 1f, 0f, 0f)
            setModelUniforms(skin.r, skin.g, skin.b, 1f, hitFlash, 0f)
            operator.armRight.draw(shader)

            // Left Support Arm
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, p.x, hipY + 0.44f, p.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            if (fallAngle > 0f) Matrix.rotateM(modelMatrix, 0, fallAngle, 1f, 0f, 0f)
            Matrix.translateM(modelMatrix, 0, -0.24f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, aimPitchDeg - 6f, 1f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, 24f, 0f, 1f, 0f)
            setModelUniforms(skin.r, skin.g, skin.b, 1f, hitFlash, 0f)
            operator.armLeft.draw(shader)

            // Equipped 3D Weapon
            if (p.alive) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, p.x, hipY + 0.34f, p.z)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.translateM(modelMatrix, 0, 0.22f, 0f, -0.34f)
                Matrix.rotateM(modelMatrix, 0, Math.toDegrees(p.pitch.toDouble()).toFloat() * 0.6f, 1f, 0f, 0f)
                setModelUniforms(1f, 1f, 1f, 1f, 0f, 0f)
                operator.weaponMesh(p.currentWeapon).draw(shader)

                // Muzzle flash on enemy shooting
                if (p.firingFlag) {
                    Matrix.translateM(modelMatrix, 0, 0f, 0.02f, -0.62f)
                    val s = 0.7f + (Math.random().toFloat() * 0.55f)
                    Matrix.scaleM(modelMatrix, 0, s, s, s)
                    setModelUniforms(1f, 0.85f, 0.25f, 0.9f, 0f, 1f)
                    muzzleFlashMesh.draw(shader)
                }

                // Project overhead tag & mini health bar to 2D screen space
                val tagY = hipY + 1.18f
                if (projectToScreen(p.x, tagY, p.z)) {
                    val dx = p.x - state.camX
                    val dz = p.z - state.camZ
                    val dist = sqrt(dx * dx + dz * dz)
                    screenTagsOut.add(
                        ScreenTag(
                            playerId = p.id,
                            name = p.name,
                            screenX = clipVec[0],
                            screenY = clipVec[1],
                            hpFraction = (p.hp.toFloat() / p.maxHp.toFloat()).coerceIn(0f, 1f),
                            armorFraction = (p.armor.toFloat() / p.maxArmor.toFloat()).coerceIn(0f, 1f),
                            distanceM = dist,
                            skinArgb = skin.argb,
                            visible = true,
                            firing = p.firingFlag
                        )
                    )
                }
            }
        }
    }

    private fun drawGrenadesAndProjectWarnings(state: RenderSceneState) {
        screenWarningsOut.clear()
        for (g in state.grenades) {
            if (!g.active) continue
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, g.x, g.y, g.z)
            Matrix.rotateM(modelMatrix, 0, frameTimeSec * 220f, 1f, 1f, 0f)
            val blink = if (((g.fuseRemaining * 8f).toInt() % 2) == 0) 1f else 0.1f
            setModelUniforms(1f, 1f, 1f, 1f, blink * 0.65f, 0f)
            grenadeMesh.draw(shader)

            val dx = g.x - state.camX
            val dz = g.z - state.camZ
            val dist = sqrt(dx * dx + dz * dz)
            if (dist < 14f && projectToScreen(g.x, g.y + 0.35f, g.z)) {
                screenWarningsOut.add(
                    ScreenWarning(
                        screenX = clipVec[0],
                        screenY = clipVec[1],
                        distanceM = dist,
                        fuseSec = g.fuseRemaining.coerceAtLeast(0f)
                    )
                )
            }
        }
    }

    private fun drawEffects(state: RenderSceneState) {
        GLES20.glUniform1f(shader.uUnlit, 1f)

        // Bullet tracers
        GLES20.glLineWidth(3.0f)
        for (t in state.tracers) {
            val alpha = (t.life / t.maxLife).coerceIn(0f, 1f)
            val dx = t.x2 - t.x1
            val dy = t.y2 - t.y1
            val dz = t.z2 - t.z1
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
            // Build oriented tracer segment via basis scaling
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, (t.x1 + t.x2) * 0.5f, (t.y1 + t.y2) * 0.5f, (t.z1 + t.z2) * 0.5f)
            val yaw = Math.toDegrees(kotlin.math.atan2(-dx.toDouble(), -dz.toDouble())).toFloat()
            val pitch = Math.toDegrees(kotlin.math.asin((dy / len).toDouble().coerceIn(-1.0, 1.0))).toFloat()
            Matrix.rotateM(modelMatrix, 0, yaw, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitch, 1f, 0f, 0f)
            Matrix.scaleM(modelMatrix, 0, 1f, 1f, len)
            if (t.isHeadshot) {
                setModelUniforms(1f, 0.85f, 0.15f, alpha, 0f, 1f)
            } else {
                setModelUniforms(1f, 0.92f, 0.55f, alpha, 0f, 1f)
            }
            tracerUnitMesh.draw(shader)
        }

        // Explosions (expanding fireball + outer shockwave)
        GLES20.glDepthMask(false)
        for (ex in state.explosions) {
            val p = (ex.age / ex.duration).coerceIn(0f, 1f)
            val radius = ex.radius * (0.2f + p * 0.85f)
            val alpha = (1f - p) * 0.85f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, ex.x, ex.y + 0.4f, ex.z)
            Matrix.scaleM(modelMatrix, 0, radius, radius * 0.82f, radius)
            setModelUniforms(1.0f, 0.55f * (1f - p * 0.6f), 0.1f, alpha, 0f, 1f)
            explosionMesh.draw(shader)
        }

        // Particles (sparks, debris, blood bursts)
        for (pt in state.particles) {
            val alpha = (pt.life / pt.maxLife).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pt.x, pt.y, pt.z)
            Matrix.scaleM(modelMatrix, 0, pt.size, pt.size, pt.size)
            setModelUniforms(pt.r, pt.g, pt.b, alpha, 0f, 1f)
            particleMesh.draw(shader)
        }
        GLES20.glDepthMask(true)
        GLES20.glUniform1f(shader.uUnlit, 0f)
    }

    private fun drawZoneWall(cx: Float, cz: Float, radius: Float) {
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val pulse = 0.22f + sin(frameTimeSec * 4.5f) * 0.06f
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cx, 0f, cz)
        Matrix.scaleM(modelMatrix, 0, radius.coerceAtLeast(1f), 1f, radius.coerceAtLeast(1f))
        setModelUniforms(0.0f, 0.82f, 1.0f, pulse, 0f, 1f)
        zoneWallMesh.draw(shader)
        GLES20.glDepthMask(true)
    }

    private fun drawViewmodel(state: RenderSceneState) {
        // Render first-person gun in camera space by clearing depth buffer only
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        System.arraycopy(projMatrix, 0, vpMatrix, 0, 16)

        val adsT = if (state.ads) 1f else 0f
        val xOff = 0.25f * (1f - adsT) + 0.0f * adsT
        val yOff = -0.22f * (1f - adsT) + (-0.135f) * adsT
        val zOff = -0.44f + state.recoilKick * 0.09f
        val bobY = sin(state.walkBob) * 0.012f * (1f - adsT * 0.7f)
        val bobX = cos(state.walkBob * 0.5f) * 0.008f * (1f - adsT * 0.7f)
        val reloadTilt = if (state.reloadingProgress > 0f) sin(state.reloadingProgress * PI.toFloat()) * 42f else 0f

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, xOff + bobX, yOff + bobY - reloadTilt * 0.003f, zOff)
        Matrix.rotateM(modelMatrix, 0, state.recoilKick * 9f, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, -reloadTilt, 0f, 0f, 1f)
        Matrix.scaleM(modelMatrix, 0, 1.15f, 1.15f, 1.15f)

        setModelUniforms(1f, 1f, 1f, 1f, 0f, 0f)
        operator.weaponMesh(WeaponType.fromId(state.weaponId)).draw(shader)

        if (state.showMuzzleFlash) {
            Matrix.translateM(modelMatrix, 0, 0f, 0.02f, -0.62f)
            val s = 0.85f + Math.random().toFloat() * 0.45f
            Matrix.scaleM(modelMatrix, 0, s, s, s)
            setModelUniforms(1f, 0.88f, 0.28f, 0.92f, 0f, 1f)
            muzzleFlashMesh.draw(shader)
        }
    }

    private fun setModelUniforms(r: Float, g: Float, b: Float, alpha: Float, flash: Float, unlit: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(shader.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(shader.uModelMatrix, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(shader.uTintColor, r, g, b)
        GLES20.glUniform1f(shader.uAlpha, alpha)
        GLES20.glUniform1f(shader.uHitFlash, flash)
        GLES20.glUniform1f(shader.uUnlit, unlit)
    }

    private fun projectToScreen(wx: Float, wy: Float, wz: Float): Boolean {
        tempVec[0] = wx; tempVec[1] = wy; tempVec[2] = wz; tempVec[3] = 1f
        Matrix.multiplyMV(clipVec, 0, vpMatrix, 0, tempVec, 0)
        val w = clipVec[3]
        if (w <= 0.1f) return false
        val ndcX = clipVec[0] / w
        val ndcY = clipVec[1] / w
        if (ndcX < -1.1f || ndcX > 1.1f || ndcY < -1.1f || ndcY > 1.1f) return false
        clipVec[0] = (ndcX * 0.5f + 0.5f) * width
        clipVec[1] = (1f - (ndcY * 0.5f + 0.5f)) * height
        return true
    }

    private fun buildStaticMeshes() {
        shadowDiscMesh = MeshBuilder().apply {
            val segs = 12
            val step = (PI * 2.0 / segs).toFloat()
            val r = 0.48f
            for (i in 0 until segs) {
                val a0 = i * step
                val a1 = (i + 1) * step
                vert(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)
                vert(cos(a0) * r, 0f, sin(a0) * r, 0f, 1f, 0f, 0f, 0f, 0f)
                vert(cos(a1) * r, 0f, sin(a1) * r, 0f, 1f, 0f, 0f, 0f, 0f)
            }
        }.build()

        zoneWallMesh = MeshBuilder().apply {
            addCylinder(0f, 0f, 0f, 1f, 1f, 10f, 40, 0.0f, 0.9f, 1.0f, false)
        }.build()

        grenadeMesh = MeshBuilder().apply {
            addCylinder(0f, -0.09f, 0f, 0.075f, 0.075f, 0.16f, 8, 0.24f, 0.34f, 0.20f, true)
            addBox(0f, 0.09f, 0f, 0.025f, 0.03f, 0.035f, 0.72f, 0.72f, 0.75f)
            addBox(0f, 0.06f, -0.06f, 0.015f, 0.06f, 0.015f, 0.95f, 0.25f, 0.18f)
        }.build()

        lootCrateMesh = MeshBuilder().apply {
            addBox(0f, 0f, 0f, 0.28f, 0.20f, 0.28f, 0.92f, 0.92f, 0.92f)
            addBox(0f, 0.22f, 0f, 0.16f, 0.04f, 0.16f, 1.0f, 1.0f, 1.0f)
        }.build()

        muzzleFlashMesh = MeshBuilder().apply {
            addBox(0f, 0f, 0f, 0.14f, 0.04f, 0.04f, 1f, 0.92f, 0.45f)
            addBox(0f, 0f, 0f, 0.04f, 0.14f, 0.04f, 1f, 0.92f, 0.45f)
            addBox(0f, 0f, -0.04f, 0.05f, 0.05f, 0.16f, 1f, 0.72f, 0.22f)
        }.build()

        explosionMesh = MeshBuilder().apply {
            addCylinder(0f, -0.3f, 0f, 0.65f, 0.25f, 0.85f, 10, 1.0f, 0.55f, 0.12f, true)
            addCylinder(0f, -0.15f, 0f, 1.0f, 0.92f, 0.12f, 16, 1.0f, 0.78f, 0.35f, false)
        }.build()

        particleMesh = MeshBuilder().apply {
            addBox(0f, 0f, 0f, 0.5f, 0.5f, 0.5f, 1f, 1f, 1f)
        }.build()

        tracerUnitMesh = MeshBuilder().apply {
            addLine(0f, 0f, 0.5f, 0f, 0f, -0.5f, 1f, 1f, 1f)
        }.build(GLES20.GL_LINES)
    }

    private fun buildArenaMeshes(id: ArenaId) {
        arenaData = ArenaMap.build(id)
        val r = arenaData.radius + 4f

        groundMesh = MeshBuilder().apply {
            quad(
                -r, 0f, r, r, 0f, r, r, 0f, -r, -r, 0f, -r,
                0f, 1f, 0f,
                arenaData.groundTintR, arenaData.groundTintG, arenaData.groundTintB
            )
        }.build()

        gridMesh = MeshBuilder().apply {
            val step = 4f
            var p = -arenaData.radius
            while (p <= arenaData.radius + 0.1f) {
                addLine(p, 0.02f, -arenaData.radius, p, 0.02f, arenaData.radius, 0.0f, 0.82f, 0.96f)
                addLine(-arenaData.radius, 0.02f, p, arenaData.radius, 0.02f, p, 0.0f, 0.82f, 0.96f)
                p += step
            }
        }.build(GLES20.GL_LINES)

        arenaMesh = MeshBuilder().apply {
            for (b in arenaData.covers) {
                when (b.kind) {
                    PropKind.BARREL -> {
                        addCylinder(b.cx, b.minY, b.cz, b.halfW, b.halfW, b.halfH * 2f, 10, b.colorR, b.colorG, b.colorB, true)
                        addCylinder(b.cx, b.cy - 0.06f, b.cz, b.halfW + 0.015f, b.halfW + 0.015f, 0.12f, 10, 0.92f, 0.82f, 0.22f, false)
                    }
                    PropKind.CRATE -> {
                        addBox(b.cx, b.cy, b.cz, b.halfW, b.halfH, b.halfD, b.colorR, b.colorG, b.colorB)
                        // Wooden reinforcement frame
                        addBox(b.cx, b.maxY - 0.06f, b.cz, b.halfW + 0.02f, 0.06f, b.halfD + 0.02f, b.colorR * 0.72f, b.colorG * 0.72f, b.colorB * 0.72f)
                        addBox(b.cx, b.minY + 0.06f, b.cz, b.halfW + 0.02f, 0.06f, b.halfD + 0.02f, b.colorR * 0.72f, b.colorG * 0.72f, b.colorB * 0.72f)
                    }
                    PropKind.CONTAINER -> {
                        addBox(b.cx, b.cy, b.cz, b.halfW, b.halfH, b.halfD, b.colorR, b.colorG, b.colorB)
                        // Hazard top stripe
                        addBox(b.cx, b.maxY - 0.14f, b.cz, b.halfW + 0.02f, 0.07f, b.halfD + 0.02f, 0.92f, 0.72f, 0.15f)
                    }
                    else -> {
                        addBox(b.cx, b.cy, b.cz, b.halfW, b.halfH, b.halfD, b.colorR, b.colorG, b.colorB)
                        // Top tactical trim strip for readable silhouette on mobile screens
                        addBox(b.cx, b.maxY + 0.02f, b.cz, b.halfW + 0.01f, 0.04f, b.halfD + 0.01f, b.colorR * 0.85f, b.colorG * 0.85f, b.colorB * 0.85f)
                    }
                }
            }
        }.build()
    }
}
