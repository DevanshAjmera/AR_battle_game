package com.arbattle.lansurvival.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class RayHit(
    val hit: Boolean,
    val distance: Float,
    val hx: Float,
    val hy: Float,
    val hz: Float,
    val headshot: Boolean = false,
    val targetPlayerId: Int = -1
)

object Physics {
    const val PLAYER_RADIUS = 0.46f
    const val GRAVITY = 17.5f

    /** Resolves player circle-vs-AABB slide collision and keeps player inside arena radius. */
    fun resolvePlayerPosition(
        x: Float,
        z: Float,
        arena: ArenaMapData,
        radius: Float = PLAYER_RADIUS
    ): Pair<Float, Float> {
        var px = x
        var pz = z
        for (i in arena.covers.indices) {
            val b = arena.covers[i]
            val closestX = px.coerceIn(b.minX, b.maxX)
            val closestZ = pz.coerceIn(b.minZ, b.maxZ)
            val dx = px - closestX
            val dz = pz - closestZ
            val distSq = dx * dx + dz * dz
            if (distSq < radius * radius) {
                if (distSq > 1e-6f) {
                    val dist = sqrt(distSq)
                    val push = radius - dist
                    px += (dx / dist) * push
                    pz += (dz / dist) * push
                } else {
                    val penLeft = abs(px - b.minX)
                    val penRight = abs(b.maxX - px)
                    val penTop = abs(pz - b.minZ)
                    val penBottom = abs(b.maxZ - pz)
                    val minPen = min(min(penLeft, penRight), min(penTop, penBottom))
                    when (minPen) {
                        penLeft -> px = b.minX - radius
                        penRight -> px = b.maxX + radius
                        penTop -> pz = b.minZ - radius
                        else -> pz = b.maxZ + radius
                    }
                }
            }
        }
        val maxR = arena.radius - radius
        val rSq = px * px + pz * pz
        if (rSq > maxR * maxR) {
            val r = sqrt(rSq)
            px = (px / r) * maxR
            pz = (pz / r) * maxR
        }
        return px to pz
    }

    /** Slab-method ray-vs-AABB intersection returning distance >= 0 or -1f on miss. */
    fun rayAABB(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        box: CoverBox,
        maxDist: Float
    ): Float {
        var tMin = 0f
        var tMax = maxDist

        if (abs(dx) < 1e-6f) {
            if (ox < box.minX || ox > box.maxX) return -1f
        } else {
            val inv = 1f / dx
            var t1 = (box.minX - ox) * inv
            var t2 = (box.maxX - ox) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        if (abs(dy) < 1e-6f) {
            if (oy < box.minY || oy > box.maxY) return -1f
        } else {
            val inv = 1f / dy
            var t1 = (box.minY - oy) * inv
            var t2 = (box.maxY - oy) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        if (abs(dz) < 1e-6f) {
            if (oz < box.minZ || oz > box.maxZ) return -1f
        } else {
            val inv = 1f / dz
            var t1 = (box.minZ - oz) * inv
            var t2 = (box.maxZ - oz) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        return if (tMin >= 0f && tMin <= maxDist) tMin else -1f
    }

    /** Line-of-sight check between two points against cover boxes. */
    fun hasLineOfSight(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        arena: ArenaMapData
    ): Boolean {
        val dx = bx - ax
        val dy = by - ay
        val dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 0.05f) return true
        val nx = dx / len
        val ny = dy / len
        val nz = dz / len
        for (i in arena.covers.indices) {
            val t = rayAABB(ax, ay, az, nx, ny, nz, arena.covers[i], len - 0.1f)
            if (t >= 0f) return false
        }
        return true
    }

    /** Full weapon raycast against arena cover + enemy hitboxes (body + head sphere). */
    fun raycastShot(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxRange: Float,
        shooterId: Int,
        arena: ArenaMapData,
        players: Collection<PlayerState>
    ): RayHit {
        var bestDist = maxRange
        var bestPlayerId = -1
        var isHeadshot = false

        // Ground plane intersection
        if (dy < -1e-4f) {
            val tGround = -oy / dy
            if (tGround in 0.05f..bestDist) {
                bestDist = tGround
            }
        }

        // Cover boxes
        for (i in arena.covers.indices) {
            val t = rayAABB(ox, oy, oz, dx, dy, dz, arena.covers[i], bestDist)
            if (t in 0.05f..bestDist) {
                bestDist = t
            }
        }

        // Players (generous tactical hitboxes so mobile touch aiming feels crisp)
        for (p in players) {
            if (!p.alive || p.id == shooterId) continue

            // Head sphere check first
            val headY = p.y + (if (p.crouching) 1.15f else 1.58f)
            val tHead = raySphere(ox, oy, oz, dx, dy, dz, p.x, headY, p.z, 0.28f, bestDist)
            if (tHead >= 0f && tHead < bestDist) {
                bestDist = tHead
                bestPlayerId = p.id
                isHeadshot = true
                continue
            }

            // Body vertical cylinder/box check
            val bodyBox = CoverBox(
                cx = p.x,
                cy = p.y + (if (p.crouching) 0.56f else 0.72f),
                cz = p.z,
                halfW = 0.44f,
                halfH = if (p.crouching) 0.56f else 0.72f,
                halfD = 0.44f,
                kind = PropKind.CRATE,
                colorR = 0f, colorG = 0f, colorB = 0f
            )
            val tBody = rayAABB(ox, oy, oz, dx, dy, dz, bodyBox, bestDist)
            if (tBody >= 0f && tBody < bestDist) {
                bestDist = tBody
                bestPlayerId = p.id
                isHeadshot = false
            }
        }

        return RayHit(
            hit = bestPlayerId >= 0,
            distance = bestDist,
            hx = ox + dx * bestDist,
            hy = oy + dy * bestDist,
            hz = oz + dz * bestDist,
            headshot = isHeadshot,
            targetPlayerId = bestPlayerId
        )
    }

    private fun raySphere(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        cx: Float, cy: Float, cz: Float,
        r: Float,
        maxDist: Float
    ): Float {
        val lx = ox - cx
        val ly = oy - cy
        val lz = oz - cz
        val b = lx * dx + ly * dy + lz * dz
        val c = lx * lx + ly * ly + lz * lz - r * r
        val disc = b * b - c
        if (disc < 0f) return -1f
        val sqrtD = sqrt(disc)
        var t = -b - sqrtD
        if (t < 0.05f) t = -b + sqrtD
        return if (t in 0.05f..maxDist) t else -1f
    }

    /** Steps a parabolic grenade with ground bounce and cover wall reflection. */
    fun stepGrenade(g: GrenadeEntity, dt: Float, arena: ArenaMapData) {
        g.vy -= GRAVITY * dt
        var nx = g.x + g.vx * dt
        var ny = g.y + g.vy * dt
        var nz = g.z + g.vz * dt

        // Ground bounce
        if (ny < 0.14f) {
            ny = 0.14f
            g.vy = -g.vy * 0.42f
            g.vx *= 0.70f
            g.vz *= 0.70f
            if (abs(g.vy) < 0.7f) g.vy = 0f
        }

        // Cover box bounce
        for (i in arena.covers.indices) {
            val b = arena.covers[i]
            if (ny < b.maxY + 0.12f && nx in (b.minX - 0.16f)..(b.maxX + 0.16f) &&
                nz in (b.minZ - 0.16f)..(b.maxZ + 0.16f)
            ) {
                val dxLeft = abs(nx - b.minX)
                val dxRight = abs(b.maxX - nx)
                val dzMin = abs(nz - b.minZ)
                val dzMax = abs(b.maxZ - nz)
                val m = min(min(dxLeft, dxRight), min(dzMin, dzMax))
                when (m) {
                    dxLeft -> { nx = b.minX - 0.17f; g.vx = -g.vx * 0.55f }
                    dxRight -> { nx = b.maxX + 0.17f; g.vx = -g.vx * 0.55f }
                    dzMin -> { nz = b.minZ - 0.17f; g.vz = -g.vz * 0.55f }
                    else -> { nz = b.maxZ + 0.17f; g.vz = -g.vz * 0.55f }
                }
            }
        }

        g.x = nx
        g.y = ny
        g.z = nz
        g.fuseRemaining -= dt
    }
}
