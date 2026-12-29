package com.arbattle.lansurvival.core

import kotlin.math.sqrt

data class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun copyOf(): Vec3 = Vec3(x, y, z)
    fun set(nx: Float, ny: Float, nz: Float) {
        x = nx; y = ny; z = nz
    }
    fun distXZ(other: Vec3): Float {
        val dx = x - other.x
        val dz = z - other.z
        return sqrt(dx * dx + dz * dz)
    }
    fun dist(other: Vec3): Float {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
    fun normalize(): Vec3 {
        val len = sqrt(x * x + y * y + z * z)
        return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, -1f)
    }
}

enum class WeaponType(val id: Int, val displayName: String, val shortName: String) {
    M4A1(0, "M4A1 Tactical", "M4A1"),
    MP5K(1, "MP5-K SMG", "MP5-K"),
    AWM(2, "AWM Sniper", "AWM"),
    G18(3, "G18 Sidearm", "G18");

    companion object {
        fun fromId(id: Int): WeaponType = entries.firstOrNull { it.id == id } ?: M4A1
    }
}

enum class ArenaId(val id: Int, val title: String, val subtitle: String, val radius: Float) {
    URBAN_COURTYARD(0, "URBAN COURTYARD", "Tight cover & center plaza", 24f),
    DESERT_OUTPOST(1, "DESERT OUTPOST", "Long sightlines & bunkers", 26f),
    CARGO_DOCK(2, "CARGO DOCK", "Container lanes & ambush crates", 25f);

    companion object {
        fun fromId(id: Int): ArenaId = entries.firstOrNull { it.id == id } ?: URBAN_COURTYARD
    }
}

enum class ArMode(val id: Int, val label: String) {
    CAMERA_AR_LITE(0, "AR Camera (Lite)"),
    ECO_ARENA(1, "Tactical Arena (Max FPS)"),
    ARCORE_AUTO(2, "ARCore (If Supported)");

    companion object {
        fun fromId(id: Int): ArMode = entries.firstOrNull { it.id == id } ?: CAMERA_AR_LITE
    }
}

enum class QualityTier(val id: Int, val label: String) {
    AUTO(0, "Auto"),
    LOW(1, "Smooth (Redmi A2)"),
    MEDIUM(2, "Balanced"),
    HIGH(3, "Ultra");

    companion object {
        fun fromId(id: Int): QualityTier = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class LootType(val id: Int, val label: String) {
    MEDKIT(0, "+40 HP"),
    ARMOR(1, "+50 ARMOR"),
    GRENADE(2, "+1 FRAG"),
    AMMO(3, "+AMMO");

    companion object {
        fun fromId(id: Int): LootType = entries.firstOrNull { it.id == id } ?: MEDKIT
    }
}

enum class PropKind {
    CONCRETE_WALL,
    CRATE,
    SANDBAG,
    PILLAR,
    CONTAINER,
    BARREL
}

data class CoverBox(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val halfW: Float,
    val halfH: Float,
    val halfD: Float,
    val kind: PropKind,
    val colorR: Float,
    val colorG: Float,
    val colorB: Float
) {
    val minX: Float get() = cx - halfW
    val maxX: Float get() = cx + halfW
    val minY: Float get() = cy - halfH
    val maxY: Float get() = cy + halfH
    val minZ: Float get() = cz - halfD
    val maxZ: Float get() = cz + halfD
}

data class LootSpawn(
    val id: Int,
    val type: LootType,
    val x: Float,
    val z: Float,
    @Volatile var active: Boolean = true
)

data class PlayerColorOption(
    val id: Int,
    val name: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val argb: Int
)

object OperatorSkins {
    val ALL = listOf(
        PlayerColorOption(0, "Ranger Green", 0.24f, 0.49f, 0.30f, 0xFF3D7D4C.toInt()),
        PlayerColorOption(1, "Desert Tan", 0.72f, 0.59f, 0.37f, 0xFFB8965E.toInt()),
        PlayerColorOption(2, "Urban Cyan", 0.16f, 0.55f, 0.68f, 0xFF298CAD.toInt()),
        PlayerColorOption(3, "Crimson Ops", 0.72f, 0.22f, 0.22f, 0xFFB83838.toInt())
    )

    fun byId(id: Int): PlayerColorOption = ALL.firstOrNull { it.id == id } ?: ALL[0]
}

data class LobbyPlayer(
    val id: Int,
    var name: String,
    var skinId: Int,
    var isHost: Boolean = false,
    var isBot: Boolean = false,
    var isReady: Boolean = false,
    var pingMs: Int = 0
)

data class PlayerState(
    val id: Int,
    var name: String,
    var skinId: Int,
    var isBot: Boolean = false,
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var yaw: Float = 0f,      // radians, 0 faces -Z
    var pitch: Float = 0f,    // radians
    var vx: Float = 0f,
    var vz: Float = 0f,
    var hp: Int = 100,
    var maxHp: Int = 100,
    var armor: Int = 25,
    var maxArmor: Int = 100,
    var alive: Boolean = true,
    var crouching: Boolean = false,
    var ads: Boolean = false,
    var weaponId: Int = WeaponType.M4A1.id,
    var grenades: Int = 3,
    var medkits: Int = 1,
    var ammoInMag: IntArray = intArrayOf(30, 35, 5, 15),
    var ammoReserve: IntArray = intArrayOf(120, 140, 20, 60),
    var reloadingUntilMs: Long = 0L,
    var firingFlag: Boolean = false,
    var lastFireMs: Long = 0L,
    var hitFlash: Float = 0f,
    var deathTimer: Float = 0f,
    var walkCycle: Float = 0f,
    var kills: Int = 0,
    var damageDealt: Int = 0,
    var shotsFired: Int = 0,
    var shotsHit: Int = 0,
    var survivalSeconds: Int = 0,
    var placement: Int = 1,
    var lastPingMs: Int = 0
) {
    val eyeHeight: Float get() = if (crouching) 1.12f else 1.56f
    val capsuleHeight: Float get() = if (crouching) 1.32f else 1.82f
    val currentWeapon: WeaponType get() = WeaponType.fromId(weaponId)
}

data class GrenadeEntity(
    val id: Int,
    val ownerId: Int,
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var fuseRemaining: Float = 2.2f,
    var active: Boolean = true
)

data class BulletTracer(
    val x1: Float,
    val y1: Float,
    val z1: Float,
    val x2: Float,
    val y2: Float,
    val z2: Float,
    var life: Float = 0.14f,
    val maxLife: Float = 0.14f,
    val isHeadshot: Boolean = false
)

data class ExplosionEffect(
    val x: Float,
    val y: Float,
    val z: Float,
    var age: Float = 0f,
    val duration: Float = 0.72f,
    val radius: Float = 5.5f
)

data class Particle(
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var r: Float,
    var g: Float,
    var b: Float,
    var size: Float,
    var life: Float,
    var maxLife: Float
)

data class KillFeedEntry(
    val killer: String,
    val victim: String,
    val weaponName: String,
    val headshot: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ScoreRow(
    val playerId: Int,
    val name: String,
    val skinId: Int,
    val isBot: Boolean,
    val alive: Boolean,
    val placement: Int,
    val kills: Int,
    val damage: Int,
    val accuracyPct: Int,
    val survivalSec: Int
)

data class MatchSnapshot(
    val serverTimeMs: Long,
    val phase: Int,             // 0=WAITING, 1=COUNTDOWN, 2=ACTIVE, 3=OVER
    val countdownSec: Int,
    val zoneCenterX: Float,
    val zoneCenterZ: Float,
    val zoneRadius: Float,
    val targetZoneRadius: Float,
    val zonePhase: Int,
    val zoneTimerSec: Int,
    val aliveCount: Int,
    val players: List<PlayerState>,
    val grenades: List<GrenadeEntity>,
    val activeLootIds: IntArray,
    val winnerId: Int,
    val winnerName: String
)

data class InputPacket(
    val playerId: Int,
    val seq: Int,
    val moveX: Float,     // -1..1 strafe
    val moveY: Float,     // -1..1 forward
    val yaw: Float,
    val pitch: Float,
    val crouching: Boolean,
    val ads: Boolean,
    val firing: Boolean,
    val weaponId: Int,
    val wantJump: Boolean,
    val wantReload: Boolean,
    val wantGrenade: Boolean,
    val wantMedkit: Boolean
)

data class DiscoveredRoom(
    val hostIp: String,
    val tcpPort: Int,
    val roomName: String,
    val hostName: String,
    val arenaId: Int,
    val playerCount: Int,
    val maxPlayers: Int,
    val inMatch: Boolean,
    val lastSeenMs: Long
)

data class ScreenTag(
    val playerId: Int,
    val name: String,
    val screenX: Float,
    val screenY: Float,
    val hpFraction: Float,
    val armorFraction: Float,
    val distanceM: Float,
    val skinArgb: Int,
    val visible: Boolean,
    val firing: Boolean
)

data class ScreenWarning(
    val screenX: Float,
    val screenY: Float,
    val distanceM: Float,
    val fuseSec: Float
)

data class CameraTargetBox(
    val playerId: Int,
    val label: String,
    val normLeft: Float,
    val normTop: Float,
    val normRight: Float,
    val normBottom: Float,
    val confidence: Float,
    val distanceM: Float,
    val skinArgb: Int,
    val hpFraction: Float,
    val lockedOnCrosshair: Boolean,
    val isHeadZoneInCrosshair: Boolean,
    val detectionKind: String // "COLOR" or "PERSON"
)

data class FloatingDamageText(
    val text: String,
    val colorArgb: Int,
    var age: Float = 0f,
    val duration: Float = 0.75f
)

enum class DetectionMode(val id: Int, val label: String) {
    SMART_AR(0, "Smart AR (Color + Any Person)"),
    COLOR_VEST(1, "Color Vest Match Only");

    companion object {
        fun fromId(id: Int): DetectionMode = entries.firstOrNull { it.id == id } ?: SMART_AR
    }
}
