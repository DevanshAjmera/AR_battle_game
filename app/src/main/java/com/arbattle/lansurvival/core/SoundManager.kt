package com.arbattle.lansurvival.core

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.arbattle.lansurvival.R

/**
 * Low-latency offline SFX engine backed by SoundPool using compact bundled WAV assets.
 */
class SoundManager(context: Context) {
    private val pool: SoundPool
    private val rifleId: Int
    private val smgId: Int
    private val sniperId: Int
    private val pistolId: Int
    private val reloadId: Int
    private val hitId: Int
    private val headshotId: Int
    private val explosionId: Int
    private val pickupId: Int
    private val killId: Int
    private val victoryId: Int
    private val clickId: Int
    private var released = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()

        rifleId = pool.load(context, R.raw.sfx_rifle, 1)
        smgId = pool.load(context, R.raw.sfx_smg, 1)
        sniperId = pool.load(context, R.raw.sfx_sniper, 1)
        pistolId = pool.load(context, R.raw.sfx_pistol, 1)
        reloadId = pool.load(context, R.raw.sfx_reload, 1)
        hitId = pool.load(context, R.raw.sfx_hit, 1)
        headshotId = pool.load(context, R.raw.sfx_headshot, 1)
        explosionId = pool.load(context, R.raw.sfx_explosion, 1)
        pickupId = pool.load(context, R.raw.sfx_pickup, 1)
        killId = pool.load(context, R.raw.sfx_kill, 1)
        victoryId = pool.load(context, R.raw.sfx_victory, 1)
        clickId = pool.load(context, R.raw.sfx_click, 1)
    }

    fun playShot(weapon: WeaponType, volume: Float = 0.85f) {
        if (!Preferences.sfxEnabled || released) return
        val id = when (weapon) {
            WeaponType.M4A1 -> rifleId
            WeaponType.MP5K -> smgId
            WeaponType.AWM -> sniperId
            WeaponType.G18 -> pistolId
        }
        val pitch = 0.94f + (Math.random().toFloat() * 0.12f)
        pool.play(id, volume, volume, 2, 0, pitch)
    }

    fun playReload() = play(reloadId, 0.7f)
    fun playHit(headshot: Boolean) = play(if (headshot) headshotId else hitId, 0.85f, 3)
    fun playExplosion(volume: Float = 1.0f) = play(explosionId, volume.coerceIn(0.15f, 1.0f), 4)
    fun playPickup() = play(pickupId, 0.65f)
    fun playKill() = play(killId, 0.9f, 3)
    fun playVictory() = play(victoryId, 0.95f, 4)
    fun playClick() = play(clickId, 0.45f)

    private fun play(id: Int, vol: Float, prio: Int = 1) {
        if (!Preferences.sfxEnabled || released) return
        pool.play(id, vol, vol, prio, 0, 1.0f)
    }

    fun release() {
        if (!released) {
            released = true
            pool.release()
        }
    }
}
