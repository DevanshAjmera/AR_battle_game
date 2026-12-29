package com.arbattle.lansurvival.core

data class WeaponSpec(
    val type: WeaponType,
    val damage: Int,
    val headshotMult: Float,
    val fireIntervalMs: Long,
    val magSize: Int,
    val startingReserve: Int,
    val reloadMs: Long,
    val range: Float,
    val spreadHip: Float,
    val spreadAds: Float,
    val recoilPitch: Float,
    val adsFov: Float,
    val automatic: Boolean,
    val moveSpeedMult: Float
)

object Weapons {
    val M4A1 = WeaponSpec(
        type = WeaponType.M4A1,
        damage = 22,
        headshotMult = 1.85f,
        fireIntervalMs = 105L,
        magSize = 30,
        startingReserve = 150,
        reloadMs = 1650L,
        range = 65f,
        spreadHip = 0.024f,
        spreadAds = 0.007f,
        recoilPitch = 0.011f,
        adsFov = 50f,
        automatic = true,
        moveSpeedMult = 1.0f
    )

    val MP5K = WeaponSpec(
        type = WeaponType.MP5K,
        damage = 16,
        headshotMult = 1.65f,
        fireIntervalMs = 70L,
        magSize = 35,
        startingReserve = 175,
        reloadMs = 1350L,
        range = 38f,
        spreadHip = 0.030f,
        spreadAds = 0.012f,
        recoilPitch = 0.008f,
        adsFov = 54f,
        automatic = true,
        moveSpeedMult = 1.08f
    )

    val AWM = WeaponSpec(
        type = WeaponType.AWM,
        damage = 84,
        headshotMult = 2.0f,
        fireIntervalMs = 1150L,
        magSize = 5,
        startingReserve = 25,
        reloadMs = 2150L,
        range = 95f,
        spreadHip = 0.055f,
        spreadAds = 0.001f,
        recoilPitch = 0.048f,
        adsFov = 26f,
        automatic = false,
        moveSpeedMult = 0.90f
    )

    val G18 = WeaponSpec(
        type = WeaponType.G18,
        damage = 19,
        headshotMult = 1.75f,
        fireIntervalMs = 185L,
        magSize = 15,
        startingReserve = 75,
        reloadMs = 1050L,
        range = 42f,
        spreadHip = 0.026f,
        spreadAds = 0.010f,
        recoilPitch = 0.013f,
        adsFov = 58f,
        automatic = true,
        moveSpeedMult = 1.12f
    )

    val ALL = listOf(M4A1, MP5K, AWM, G18)

    fun spec(type: WeaponType): WeaponSpec = when (type) {
        WeaponType.M4A1 -> M4A1
        WeaponType.MP5K -> MP5K
        WeaponType.AWM -> AWM
        WeaponType.G18 -> G18
    }

    fun spec(id: Int): WeaponSpec = spec(WeaponType.fromId(id))

    fun falloffDamage(spec: WeaponSpec, distance: Float, headshot: Boolean): Int {
        val ratio = (distance / spec.range).coerceIn(0f, 1f)
        val falloff = if (spec.type == WeaponType.AWM) {
            1.0f - ratio * 0.12f
        } else {
            1.0f - ratio * 0.42f
        }
        val base = spec.damage * falloff * (if (headshot) spec.headshotMult else 1.0f)
        return base.toInt().coerceAtLeast(6)
    }
}
