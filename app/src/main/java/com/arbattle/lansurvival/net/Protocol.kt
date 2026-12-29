package com.arbattle.lansurvival.net

import com.arbattle.lansurvival.core.GrenadeEntity
import com.arbattle.lansurvival.core.InputPacket
import com.arbattle.lansurvival.core.MatchSnapshot
import com.arbattle.lansurvival.core.PlayerState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Compact binary UDP protocol for low-latency 20 Hz sync over Wi-Fi/Hotspot.
 * One full 4-player battle snapshot is under ~220 bytes.
 */
object Protocol {
    const val MAGIC: Short = 0x4152 // "AR"
    const val PKT_INPUT: Byte = 1
    const val PKT_SNAPSHOT: Byte = 2

    fun encodeInput(pkt: InputPacket): ByteArray {
        val baos = ByteArrayOutputStream(64)
        val dos = DataOutputStream(baos)
        dos.writeShort(MAGIC.toInt())
        dos.writeByte(PKT_INPUT.toInt())
        dos.writeByte(pkt.playerId)
        dos.writeInt(pkt.seq)
        dos.writeFloat(pkt.moveX)
        dos.writeFloat(pkt.moveY)
        dos.writeFloat(pkt.yaw)
        dos.writeFloat(pkt.pitch)
        var flags = 0
        if (pkt.crouching) flags = flags or 1
        if (pkt.ads) flags = flags or 2
        if (pkt.firing) flags = flags or 4
        if (pkt.wantJump) flags = flags or 8
        if (pkt.wantReload) flags = flags or 16
        if (pkt.wantGrenade) flags = flags or 32
        if (pkt.wantMedkit) flags = flags or 64
        dos.writeByte(flags)
        dos.writeByte(pkt.weaponId)
        dos.flush()
        return baos.toByteArray()
    }

    fun decodeInput(bytes: ByteArray, length: Int): InputPacket? {
        return try {
            val dis = DataInputStream(ByteArrayInputStream(bytes, 0, length))
            if (dis.readShort() != MAGIC) return null
            if (dis.readByte() != PKT_INPUT) return null
            val pid = dis.readUnsignedByte()
            val seq = dis.readInt()
            val moveX = dis.readFloat()
            val moveY = dis.readFloat()
            val yaw = dis.readFloat()
            val pitch = dis.readFloat()
            val flags = dis.readUnsignedByte()
            val weaponId = dis.readUnsignedByte()
            InputPacket(
                playerId = pid,
                seq = seq,
                moveX = moveX.coerceIn(-1f, 1f),
                moveY = moveY.coerceIn(-1f, 1f),
                yaw = yaw,
                pitch = pitch.coerceIn(-1.2f, 1.2f),
                crouching = (flags and 1) != 0,
                ads = (flags and 2) != 0,
                firing = (flags and 4) != 0,
                weaponId = weaponId.coerceIn(0, 3),
                wantJump = (flags and 8) != 0,
                wantReload = (flags and 16) != 0,
                wantGrenade = (flags and 32) != 0,
                wantMedkit = (flags and 64) != 0
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun encodeSnapshot(snap: MatchSnapshot): ByteArray {
        val baos = ByteArrayOutputStream(512)
        val dos = DataOutputStream(baos)
        dos.writeShort(MAGIC.toInt())
        dos.writeByte(PKT_SNAPSHOT.toInt())
        dos.writeLong(snap.serverTimeMs)
        dos.writeByte(snap.phase)
        dos.writeByte(snap.countdownSec.coerceIn(0, 255))
        dos.writeFloat(snap.zoneCenterX)
        dos.writeFloat(snap.zoneCenterZ)
        dos.writeFloat(snap.zoneRadius)
        dos.writeFloat(snap.targetZoneRadius)
        dos.writeByte(snap.zonePhase)
        dos.writeShort(snap.zoneTimerSec.coerceIn(0, 999))
        dos.writeByte(snap.aliveCount)
        dos.writeByte(snap.winnerId + 1) // 0 means none
        dos.writeUTF(snap.winnerName.take(18))

        // Players
        dos.writeByte(snap.players.size)
        for (p in snap.players) {
            dos.writeByte(p.id)
            dos.writeUTF(p.name.take(14))
            dos.writeByte(p.skinId)
            var flags = 0
            if (p.isBot) flags = flags or 1
            if (p.alive) flags = flags or 2
            if (p.crouching) flags = flags or 4
            if (p.ads) flags = flags or 8
            if (p.firingFlag) flags = flags or 16
            if (p.reloadingUntilMs > snap.serverTimeMs) flags = flags or 32
            dos.writeByte(flags)
            dos.writeFloat(p.x)
            dos.writeFloat(p.y)
            dos.writeFloat(p.z)
            dos.writeFloat(p.yaw)
            dos.writeFloat(p.pitch)
            dos.writeShort(p.hp.coerceIn(0, 200))
            dos.writeShort(p.armor.coerceIn(0, 200))
            dos.writeByte(p.weaponId)
            dos.writeByte(p.grenades.coerceIn(0, 20))
            dos.writeByte(p.medkits.coerceIn(0, 20))
            for (w in 0..3) {
                dos.writeByte(p.ammoInMag[w].coerceIn(0, 120))
                dos.writeShort(p.ammoReserve[w].coerceIn(0, 999))
            }
            dos.writeFloat(p.hitFlash)
            dos.writeFloat(p.deathTimer)
            dos.writeFloat(p.walkCycle)
            dos.writeByte(p.kills.coerceIn(0, 99))
            dos.writeShort(p.damageDealt.coerceIn(0, 9999))
            dos.writeShort(p.shotsFired.coerceIn(0, 9999))
            dos.writeShort(p.shotsHit.coerceIn(0, 9999))
            dos.writeShort(p.survivalSeconds.coerceIn(0, 9999))
            dos.writeByte(p.placement.coerceIn(1, 4))
            dos.writeShort(p.lastPingMs.coerceIn(0, 999))
        }

        // Grenades
        dos.writeByte(snap.grenades.size.coerceAtMost(12))
        for (g in snap.grenades.take(12)) {
            dos.writeInt(g.id)
            dos.writeByte(g.ownerId)
            dos.writeFloat(g.x)
            dos.writeFloat(g.y)
            dos.writeFloat(g.z)
            dos.writeFloat(g.fuseRemaining)
        }

        // Active loot IDs
        dos.writeByte(snap.activeLootIds.size.coerceAtMost(24))
        for (lid in snap.activeLootIds.take(24)) {
            dos.writeByte(lid)
        }

        dos.flush()
        return baos.toByteArray()
    }

    fun decodeSnapshot(bytes: ByteArray, length: Int): MatchSnapshot? {
        return try {
            val dis = DataInputStream(ByteArrayInputStream(bytes, 0, length))
            if (dis.readShort() != MAGIC) return null
            if (dis.readByte() != PKT_SNAPSHOT) return null
            val serverTimeMs = dis.readLong()
            val phase = dis.readUnsignedByte()
            val countdownSec = dis.readUnsignedByte()
            val zcx = dis.readFloat()
            val zcz = dis.readFloat()
            val zr = dis.readFloat()
            val tzr = dis.readFloat()
            val zPhase = dis.readUnsignedByte()
            val zTimer = dis.readUnsignedShort()
            val aliveCount = dis.readUnsignedByte()
            val winnerId = dis.readUnsignedByte() - 1
            val winnerName = dis.readUTF()

            val pCount = dis.readUnsignedByte()
            val players = ArrayList<PlayerState>(pCount)
            for (i in 0 until pCount) {
                val id = dis.readUnsignedByte()
                val name = dis.readUTF()
                val skinId = dis.readUnsignedByte()
                val flags = dis.readUnsignedByte()
                val x = dis.readFloat()
                val y = dis.readFloat()
                val z = dis.readFloat()
                val yaw = dis.readFloat()
                val pitch = dis.readFloat()
                val hp = dis.readUnsignedShort()
                val armor = dis.readUnsignedShort()
                val weaponId = dis.readUnsignedByte()
                val grenades = dis.readUnsignedByte()
                val medkits = dis.readUnsignedByte()
                val mags = IntArray(4)
                val res = IntArray(4)
                for (w in 0..3) {
                    mags[w] = dis.readUnsignedByte()
                    res[w] = dis.readUnsignedShort()
                }
                val hitFlash = dis.readFloat()
                val deathTimer = dis.readFloat()
                val walkCycle = dis.readFloat()
                val kills = dis.readUnsignedByte()
                val dmg = dis.readUnsignedShort()
                val fired = dis.readUnsignedShort()
                val hit = dis.readUnsignedShort()
                val surv = dis.readUnsignedShort()
                val placement = dis.readUnsignedByte()
                val ping = dis.readUnsignedShort()

                val isReloading = (flags and 32) != 0
                players.add(
                    PlayerState(
                        id = id,
                        name = name,
                        skinId = skinId,
                        isBot = (flags and 1) != 0,
                        alive = (flags and 2) != 0,
                        crouching = (flags and 4) != 0,
                        ads = (flags and 8) != 0,
                        firingFlag = (flags and 16) != 0,
                        x = x, y = y, z = z,
                        yaw = yaw, pitch = pitch,
                        hp = hp, armor = armor,
                        weaponId = weaponId,
                        grenades = grenades,
                        medkits = medkits,
                        ammoInMag = mags,
                        ammoReserve = res,
                        reloadingUntilMs = if (isReloading) serverTimeMs + 500L else 0L,
                        hitFlash = hitFlash,
                        deathTimer = deathTimer,
                        walkCycle = walkCycle,
                        kills = kills,
                        damageDealt = dmg,
                        shotsFired = fired,
                        shotsHit = hit,
                        survivalSeconds = surv,
                        placement = placement,
                        lastPingMs = ping
                    )
                )
            }

            val gCount = dis.readUnsignedByte()
            val grenades = ArrayList<GrenadeEntity>(gCount)
            for (i in 0 until gCount) {
                grenades.add(
                    GrenadeEntity(
                        id = dis.readInt(),
                        ownerId = dis.readUnsignedByte(),
                        x = dis.readFloat(),
                        y = dis.readFloat(),
                        z = dis.readFloat(),
                        vx = 0f, vy = 0f, vz = 0f,
                        fuseRemaining = dis.readFloat(),
                        active = true
                    )
                )
            }

            val lCount = dis.readUnsignedByte()
            val lootIds = IntArray(lCount)
            for (i in 0 until lCount) {
                lootIds[i] = dis.readUnsignedByte()
            }

            MatchSnapshot(
                serverTimeMs = serverTimeMs,
                phase = phase,
                countdownSec = countdownSec,
                zoneCenterX = zcx,
                zoneCenterZ = zcz,
                zoneRadius = zr,
                targetZoneRadius = tzr,
                zonePhase = zPhase,
                zoneTimerSec = zTimer,
                aliveCount = aliveCount,
                players = players,
                grenades = grenades,
                activeLootIds = lootIds,
                winnerId = winnerId,
                winnerName = winnerName
            )
        } catch (_: Throwable) {
            null
        }
    }
}
