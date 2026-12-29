package com.arbattle.lansurvival.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Tactical Battle Royale AI bot controller so Solo Practice and Bot-Filled LAN
 * lobbies feel lively, fair, and exciting on one or more devices.
 */
class BotAI(private val botId: Int) {
    private var strafeDir = if (Random.nextBoolean()) 1f else -1f
    private var nextStrafeSwitchMs = 0L
    private var roamX = 0f
    private var roamZ = 0f
    private var nextRoamPickMs = 0L
    private var nextGrenadeMs = 8000L
    private var fireBurstUntilMs = 0L
    private var fireCooldownUntilMs = 0L
    private val aimJitter = (Random.nextFloat() * 0.04f) + 0.035f

    fun decide(
        self: PlayerState,
        players: Collection<PlayerState>,
        arena: ArenaMapData,
        zoneCenterX: Float,
        zoneCenterZ: Float,
        zoneRadius: Float,
        nowMs: Long
    ): InputPacket {
        if (!self.alive) {
            return InputPacket(botId, 0, 0f, 0f, self.yaw, 0f, false, false, false, self.weaponId, false, false, false, false)
        }

        // Find closest living enemy
        var target: PlayerState? = null
        var bestDist = Float.MAX_VALUE
        for (p in players) {
            if (!p.alive || p.id == self.id) continue
            val d = hypotXZ(p.x - self.x, p.z - self.z)
            if (d < bestDist) {
                bestDist = d
                target = p
            }
        }

        // Check if outside safe zone
        val distToZone = hypotXZ(self.x - zoneCenterX, self.z - zoneCenterZ)
        val mustRotateToZone = distToZone > zoneRadius * 0.82f

        // Choose weapon based on range
        val chosenWeapon = when {
            bestDist < 10f -> WeaponType.MP5K.id
            bestDist > 26f && self.ammoInMag[WeaponType.AWM.id] > 0 -> WeaponType.AWM.id
            self.ammoInMag[WeaponType.M4A1.id] > 0 -> WeaponType.M4A1.id
            else -> WeaponType.G18.id
        }

        val wantReload = self.ammoInMag[chosenWeapon] == 0 && self.reloadingUntilMs <= nowMs
        val wantMedkit = self.hp < 52 && self.medkits > 0

        var moveX = 0f
        var moveY = 0f
        var yaw = self.yaw
        var pitch = 0f
        var firing = false
        var wantGrenade = false
        var crouching = false

        if (mustRotateToZone) {
            val dx = zoneCenterX - self.x
            val dz = zoneCenterZ - self.z
            yaw = atan2(-dx, -dz)
            moveY = 1.0f
            moveX = if (nowMs % 3000L < 1500L) 0.25f else -0.25f
        } else if (target != null) {
            val dx = target.x - self.x
            val dz = target.z - self.z
            val targetYaw = atan2(-dx, -dz)
            val hasLos = Physics.hasLineOfSight(
                self.x, self.y + 1.4f, self.z,
                target.x, target.y + 1.3f, target.z,
                arena
            )

            // Smooth yaw turn
            yaw = lerpAngle(self.yaw, targetYaw, 0.22f)
            val dy = (target.y + 1.15f) - (self.y + self.eyeHeight)
            pitch = atan2(dy, bestDist.coerceAtLeast(1f)).coerceIn(-0.45f, 0.45f)

            if (nowMs >= nextStrafeSwitchMs) {
                strafeDir = -strafeDir
                nextStrafeSwitchMs = nowMs + Random.nextLong(900L, 2200L)
            }

            if (hasLos && bestDist < 36f) {
                // Tactical strafe + hold mid-range
                moveX = strafeDir * 0.72f
                moveY = when {
                    bestDist > 18f -> 0.55f
                    bestDist < 7.5f -> -0.55f
                    else -> 0.0f
                }
                crouching = bestDist > 22f && Random.nextFloat() < 0.02f

                // Fair burst fire with brief pauses so humans can outplay bots
                if (nowMs >= fireCooldownUntilMs) {
                    if (nowMs > fireBurstUntilMs) {
                        fireBurstUntilMs = nowMs + Random.nextLong(420L, 950L)
                        fireCooldownUntilMs = fireBurstUntilMs + Random.nextLong(380L, 780L)
                    }
                }
                if (nowMs < fireBurstUntilMs && !wantReload) {
                    yaw += (Random.nextFloat() - 0.5f) * aimJitter
                    pitch += (Random.nextFloat() - 0.5f) * aimJitter * 0.6f
                    firing = true
                }

                // Occasional frag grenade
                if (self.grenades > 0 && bestDist in 8f..20f && nowMs >= nextGrenadeMs) {
                    wantGrenade = true
                    nextGrenadeMs = nowMs + Random.nextLong(9500L, 15000L)
                }
            } else {
                // Advance toward target with flank offset
                val flankAngle = targetYaw + strafeDir * 0.35f
                yaw = lerpAngle(self.yaw, flankAngle, 0.16f)
                moveY = 0.88f
                moveX = strafeDir * 0.25f
            }
        } else {
            // Roam
            if (nowMs >= nextRoamPickMs || hypotXZ(roamX - self.x, roamZ - self.z) < 2f) {
                val a = Random.nextFloat() * (2f * PI.toFloat())
                val r = Random.nextFloat() * (zoneRadius * 0.7f)
                roamX = zoneCenterX + cos(a) * r
                roamZ = zoneCenterZ + sin(a) * r
                nextRoamPickMs = nowMs + Random.nextLong(3500L, 6000L)
            }
            yaw = lerpAngle(self.yaw, atan2(-(roamX - self.x), -(roamZ - self.z)), 0.15f)
            moveY = 0.75f
        }

        return InputPacket(
            playerId = botId,
            seq = 0,
            moveX = moveX,
            moveY = moveY,
            yaw = yaw,
            pitch = pitch,
            crouching = crouching,
            ads = firing && bestDist > 16f,
            firing = firing,
            weaponId = chosenWeapon,
            wantJump = false,
            wantReload = wantReload,
            wantGrenade = wantGrenade,
            wantMedkit = wantMedkit
        )
    }

    private fun hypotXZ(x: Float, z: Float): Float = sqrt(x * x + z * z)

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var diff = b - a
        while (diff > PI.toFloat()) diff -= (2f * PI.toFloat())
        while (diff < -PI.toFloat()) diff += (2f * PI.toFloat())
        return a + diff * t
    }
}
