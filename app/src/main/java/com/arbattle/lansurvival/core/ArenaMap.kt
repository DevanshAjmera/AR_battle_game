package com.arbattle.lansurvival.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class ArenaMapData(
    val id: ArenaId,
    val radius: Float,
    val covers: List<CoverBox>,
    val spawnPoints: List<Vec3>,
    val lootSpawns: List<LootSpawn>,
    val groundTintR: Float,
    val groundTintG: Float,
    val groundTintB: Float,
    val skyTopR: Float,
    val skyTopG: Float,
    val skyTopB: Float,
    val skyBotR: Float,
    val skyBotG: Float,
    val skyBotB: Float
)

object ArenaMap {

    fun build(id: ArenaId): ArenaMapData = when (id) {
        ArenaId.URBAN_COURTYARD -> buildUrbanCourtyard()
        ArenaId.DESERT_OUTPOST -> buildDesertOutpost()
        ArenaId.CARGO_DOCK -> buildCargoDock()
    }

    private fun spawnRing(radius: Float): List<Vec3> = listOf(
        Vec3(-radius * 0.68f, 0f, -radius * 0.68f),
        Vec3(radius * 0.68f, 0f, -radius * 0.68f),
        Vec3(radius * 0.68f, 0f, radius * 0.68f),
        Vec3(-radius * 0.68f, 0f, radius * 0.68f)
    )

    private fun buildUrbanCourtyard(): ArenaMapData {
        val covers = mutableListOf(
            // Central low bunker cross
            CoverBox(0f, 0.75f, 0f, 1.8f, 0.75f, 1.8f, PropKind.SANDBAG, 0.54f, 0.50f, 0.41f),
            CoverBox(0f, 1.6f, -5.8f, 2.8f, 1.6f, 0.45f, PropKind.CONCRETE_WALL, 0.56f, 0.59f, 0.62f),
            CoverBox(0f, 1.6f, 5.8f, 2.8f, 1.6f, 0.45f, PropKind.CONCRETE_WALL, 0.56f, 0.59f, 0.62f),
            CoverBox(-5.8f, 1.6f, 0f, 0.45f, 1.6f, 2.8f, PropKind.CONCRETE_WALL, 0.56f, 0.59f, 0.62f),
            CoverBox(5.8f, 1.6f, 0f, 0.45f, 1.6f, 2.8f, PropKind.CONCRETE_WALL, 0.56f, 0.59f, 0.62f),

            // Corner pillars & supply crates
            CoverBox(-10.5f, 2.2f, -10.5f, 1.1f, 2.2f, 1.1f, PropKind.PILLAR, 0.46f, 0.49f, 0.54f),
            CoverBox(10.5f, 2.2f, -10.5f, 1.1f, 2.2f, 1.1f, PropKind.PILLAR, 0.46f, 0.49f, 0.54f),
            CoverBox(-10.5f, 2.2f, 10.5f, 1.1f, 2.2f, 1.1f, PropKind.PILLAR, 0.46f, 0.49f, 0.54f),
            CoverBox(10.5f, 2.2f, 10.5f, 1.1f, 2.2f, 1.1f, PropKind.PILLAR, 0.46f, 0.49f, 0.54f),

            // Tactical crates
            CoverBox(-12.5f, 0.85f, -3.5f, 1.0f, 0.85f, 1.0f, PropKind.CRATE, 0.52f, 0.40f, 0.25f),
            CoverBox(12.5f, 0.85f, 3.5f, 1.0f, 0.85f, 1.0f, PropKind.CRATE, 0.52f, 0.40f, 0.25f),
            CoverBox(3.5f, 0.85f, -12.5f, 1.0f, 0.85f, 1.0f, PropKind.CRATE, 0.52f, 0.40f, 0.25f),
            CoverBox(-3.5f, 0.85f, 12.5f, 1.0f, 0.85f, 1.0f, PropKind.CRATE, 0.52f, 0.40f, 0.25f),

            // Mid barricades
            CoverBox(-15.5f, 0.7f, 6.0f, 0.5f, 0.7f, 2.1f, PropKind.SANDBAG, 0.52f, 0.48f, 0.39f),
            CoverBox(15.5f, 0.7f, -6.0f, 0.5f, 0.7f, 2.1f, PropKind.SANDBAG, 0.52f, 0.48f, 0.39f),

            // Red oil barrels
            CoverBox(-3.0f, 0.72f, -3.0f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.72f, 0.20f, 0.16f),
            CoverBox(3.0f, 0.72f, 3.0f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.22f, 0.44f, 0.62f)
        )
        return ArenaMapData(
            id = ArenaId.URBAN_COURTYARD,
            radius = ArenaId.URBAN_COURTYARD.radius,
            covers = covers,
            spawnPoints = spawnRing(ArenaId.URBAN_COURTYARD.radius),
            lootSpawns = standardLoot(),
            groundTintR = 0.24f, groundTintG = 0.27f, groundTintB = 0.31f,
            skyTopR = 0.08f, skyTopG = 0.15f, skyTopB = 0.26f,
            skyBotR = 0.34f, skyBotG = 0.46f, skyBotB = 0.60f
        )
    }

    private fun buildDesertOutpost(): ArenaMapData {
        val covers = mutableListOf(
            CoverBox(0f, 1.35f, 0f, 2.4f, 1.35f, 2.4f, PropKind.CONCRETE_WALL, 0.72f, 0.61f, 0.43f),
            CoverBox(-9f, 0.75f, -4f, 2.4f, 0.75f, 0.6f, PropKind.SANDBAG, 0.68f, 0.56f, 0.38f),
            CoverBox(9f, 0.75f, 4f, 2.4f, 0.75f, 0.6f, PropKind.SANDBAG, 0.68f, 0.56f, 0.38f),
            CoverBox(-4f, 0.75f, 9f, 0.6f, 0.75f, 2.4f, PropKind.SANDBAG, 0.68f, 0.56f, 0.38f),
            CoverBox(4f, 0.75f, -9f, 0.6f, 0.75f, 2.4f, PropKind.SANDBAG, 0.68f, 0.56f, 0.38f),

            CoverBox(-13f, 2.5f, -13f, 1.2f, 2.5f, 1.2f, PropKind.PILLAR, 0.66f, 0.54f, 0.36f),
            CoverBox(13f, 2.5f, -13f, 1.2f, 2.5f, 1.2f, PropKind.PILLAR, 0.66f, 0.54f, 0.36f),
            CoverBox(-13f, 2.5f, 13f, 1.2f, 2.5f, 1.2f, PropKind.PILLAR, 0.66f, 0.54f, 0.36f),
            CoverBox(13f, 2.5f, 13f, 1.2f, 2.5f, 1.2f, PropKind.PILLAR, 0.66f, 0.54f, 0.36f),

            CoverBox(-14f, 1.0f, 0f, 1.1f, 1.0f, 2.2f, PropKind.CRATE, 0.56f, 0.43f, 0.24f),
            CoverBox(14f, 1.0f, 0f, 1.1f, 1.0f, 2.2f, PropKind.CRATE, 0.56f, 0.43f, 0.24f),
            CoverBox(0f, 1.0f, -14f, 2.2f, 1.0f, 1.1f, PropKind.CRATE, 0.56f, 0.43f, 0.24f),
            CoverBox(0f, 1.0f, 14f, 2.2f, 1.0f, 1.1f, PropKind.CRATE, 0.56f, 0.43f, 0.24f),

            CoverBox(6.5f, 0.72f, -5.5f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.72f, 0.22f, 0.16f),
            CoverBox(-6.5f, 0.72f, 5.5f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.72f, 0.22f, 0.16f)
        )
        return ArenaMapData(
            id = ArenaId.DESERT_OUTPOST,
            radius = ArenaId.DESERT_OUTPOST.radius,
            covers = covers,
            spawnPoints = spawnRing(ArenaId.DESERT_OUTPOST.radius),
            lootSpawns = standardLoot(),
            groundTintR = 0.58f, groundTintG = 0.46f, groundTintB = 0.30f,
            skyTopR = 0.25f, skyTopG = 0.42f, skyTopB = 0.68f,
            skyBotR = 0.85f, skyBotG = 0.68f, skyBotB = 0.48f
        )
    }

    private fun buildCargoDock(): ArenaMapData {
        val covers = mutableListOf(
            // Shipping containers
            CoverBox(-7.5f, 1.35f, -5.5f, 1.35f, 1.35f, 3.6f, PropKind.CONTAINER, 0.16f, 0.38f, 0.58f),
            CoverBox(7.5f, 1.35f, 5.5f, 1.35f, 1.35f, 3.6f, PropKind.CONTAINER, 0.64f, 0.24f, 0.19f),
            CoverBox(7.5f, 1.35f, -7.0f, 3.6f, 1.35f, 1.35f, PropKind.CONTAINER, 0.22f, 0.48f, 0.34f),
            CoverBox(-7.5f, 1.35f, 7.0f, 3.6f, 1.35f, 1.35f, PropKind.CONTAINER, 0.68f, 0.49f, 0.18f),

            // Center pallet & crates
            CoverBox(0f, 0.78f, 0f, 1.2f, 0.78f, 1.2f, PropKind.CRATE, 0.52f, 0.40f, 0.26f),
            CoverBox(-14.5f, 1.35f, 0f, 1.25f, 1.35f, 3.1f, PropKind.CONTAINER, 0.42f, 0.46f, 0.52f),
            CoverBox(14.5f, 1.35f, 0f, 1.25f, 1.35f, 3.1f, PropKind.CONTAINER, 0.42f, 0.46f, 0.52f),

            CoverBox(0f, 0.75f, -13.5f, 2.6f, 0.75f, 0.55f, PropKind.SANDBAG, 0.52f, 0.49f, 0.40f),
            CoverBox(0f, 0.75f, 13.5f, 2.6f, 0.75f, 0.55f, PropKind.SANDBAG, 0.52f, 0.49f, 0.40f),

            CoverBox(-2.8f, 0.72f, 2.8f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.74f, 0.22f, 0.16f),
            CoverBox(2.8f, 0.72f, -2.8f, 0.48f, 0.72f, 0.48f, PropKind.BARREL, 0.20f, 0.52f, 0.66f)
        )
        return ArenaMapData(
            id = ArenaId.CARGO_DOCK,
            radius = ArenaId.CARGO_DOCK.radius,
            covers = covers,
            spawnPoints = spawnRing(ArenaId.CARGO_DOCK.radius),
            lootSpawns = standardLoot(),
            groundTintR = 0.22f, groundTintG = 0.25f, groundTintB = 0.28f,
            skyTopR = 0.10f, skyTopG = 0.18f, skyTopB = 0.28f,
            skyBotR = 0.40f, skyBotG = 0.52f, skyBotB = 0.64f
        )
    }

    private fun standardLoot(): List<LootSpawn> {
        val list = mutableListOf<LootSpawn>()
        val types = listOf(
            LootType.MEDKIT, LootType.ARMOR, LootType.GRENADE, LootType.AMMO,
            LootType.MEDKIT, LootType.ARMOR, LootType.GRENADE, LootType.AMMO
        )
        for (i in 0 until 8) {
            val angle = (i * (2.0 * PI / 8.0)).toFloat()
            val dist = if (i % 2 == 0) 8.8f else 15.2f
            list.add(
                LootSpawn(
                    id = i,
                    type = types[i],
                    x = cos(angle) * dist,
                    z = sin(angle) * dist,
                    active = true
                )
            )
        }
        return list
    }

    /** Safe zone phases: (durationSec, targetRadiusFraction, dmgPerSecOutside) */
    val ZONE_PHASES = listOf(
        Triple(28, 0.72f, 3),
        Triple(24, 0.46f, 6),
        Triple(22, 0.24f, 10),
        Triple(20, 0.08f, 16)
    )
}
