package com.arbattle.lansurvival.render

import com.arbattle.lansurvival.core.WeaponType

/**
 * Procedural articulated 3D tactical operator models and realistic weapon silhouettes.
 * Multi-part limbs allow smooth walking, crouching, aiming, recoil, and elimination fall animations.
 */
object CharacterMeshBuilder {

    class OperatorMeshes {
        val torso: Mesh      // Armored vest, chest rig pouches, tactical backpack, belt
        val head: Mesh       // Head + tactical ballistic helmet + reflective cyan visor + mic boom
        val armLeft: Mesh    // Shoulder pad + sleeve + tactical glove
        val armRight: Mesh   // Trigger arm
        val legLeft: Mesh    // Thigh + knee pad + shin + combat boot
        val legRight: Mesh
        val weapons: Array<Mesh>

        init {
            // Torso (origin at hip y=0, top at y=0.58)
            torso = MeshBuilder().apply {
                // Core jacket
                addBox(0f, 0.29f, 0f, 0.21f, 0.28f, 0.13f, 0.85f, 0.85f, 0.85f)
                // Tactical plate carrier vest (darker charcoal)
                addBox(0f, 0.31f, 0.01f, 0.22f, 0.22f, 0.148f, 0.24f, 0.27f, 0.30f)
                // Chest mag pouches (3x)
                addBox(-0.11f, 0.24f, -0.155f, 0.042f, 0.07f, 0.028f, 0.32f, 0.30f, 0.24f)
                addBox(0.0f, 0.24f, -0.155f, 0.042f, 0.07f, 0.028f, 0.32f, 0.30f, 0.24f)
                addBox(0.11f, 0.24f, -0.155f, 0.042f, 0.07f, 0.028f, 0.32f, 0.30f, 0.24f)
                // Back tactical pack
                addBox(0f, 0.32f, 0.18f, 0.15f, 0.19f, 0.07f, 0.26f, 0.28f, 0.25f)
                // Utility belt + buckle
                addBox(0f, 0.04f, 0f, 0.225f, 0.04f, 0.145f, 0.18f, 0.18f, 0.20f)
                addBox(0f, 0.04f, -0.15f, 0.04f, 0.032f, 0.018f, 0.80f, 0.68f, 0.25f)
                // Shoulder armor pads
                addBox(-0.26f, 0.49f, 0f, 0.065f, 0.07f, 0.095f, 0.25f, 0.28f, 0.31f)
                addBox(0.26f, 0.49f, 0f, 0.065f, 0.07f, 0.095f, 0.25f, 0.28f, 0.31f)
            }.build()

            // Head & Helmet (origin at neck base y=0)
            head = MeshBuilder().apply {
                // Neck
                addCylinder(0f, 0f, 0f, 0.065f, 0.065f, 0.09f, 8, 0.78f, 0.62f, 0.50f, false)
                // Head
                addBox(0f, 0.20f, 0f, 0.115f, 0.125f, 0.118f, 0.82f, 0.65f, 0.52f)
                // Face balaclava lower half
                addBox(0f, 0.15f, -0.008f, 0.119f, 0.062f, 0.122f, 0.18f, 0.20f, 0.22f)
                // Tactical visor / goggles (facing -Z!)
                addBox(0f, 0.225f, -0.124f, 0.105f, 0.036f, 0.018f, 0.10f, 0.85f, 0.96f)
                // Ballistic helmet shell
                addBox(0f, 0.31f, 0.01f, 0.138f, 0.068f, 0.145f, 0.92f, 0.92f, 0.92f)
                // Helmet NVG mount
                addBox(0f, 0.305f, -0.14f, 0.032f, 0.032f, 0.02f, 0.22f, 0.24f, 0.26f)
                // Side headset rail
                addBox(-0.142f, 0.23f, 0.0f, 0.018f, 0.055f, 0.055f, 0.18f, 0.20f, 0.22f)
                addBox(0.142f, 0.23f, 0.0f, 0.018f, 0.055f, 0.055f, 0.18f, 0.20f, 0.22f)
            }.build()

            // Arm (pivot at shoulder y=0, hangs down to -0.52)
            fun buildArm(): Mesh = MeshBuilder().apply {
                addBox(0f, -0.12f, 0f, 0.062f, 0.12f, 0.062f, 0.88f, 0.88f, 0.88f)
                addBox(0f, -0.31f, 0f, 0.052f, 0.11f, 0.052f, 0.26f, 0.28f, 0.30f)
                // Glove
                addBox(0f, -0.45f, 0f, 0.048f, 0.05f, 0.048f, 0.15f, 0.16f, 0.18f)
            }.build()

            armLeft = buildArm()
            armRight = buildArm()

            // Leg (pivot at hip y=0, extends down to -0.78)
            fun buildLeg(): Mesh = MeshBuilder().apply {
                // Thigh
                addBox(0f, -0.18f, 0f, 0.088f, 0.18f, 0.092f, 0.78f, 0.78f, 0.78f)
                // Knee pad
                addBox(0f, -0.36f, -0.095f, 0.068f, 0.055f, 0.022f, 0.20f, 0.22f, 0.24f)
                // Shin
                addBox(0f, -0.52f, 0f, 0.072f, 0.16f, 0.074f, 0.62f, 0.62f, 0.62f)
                // Combat boot
                addBox(0f, -0.72f, -0.035f, 0.076f, 0.065f, 0.125f, 0.14f, 0.14f, 0.15f)
            }.build()

            legLeft = buildLeg()
            legRight = buildLeg()

            weapons = arrayOf(
                buildM4A1(),
                buildMP5K(),
                buildAWM(),
                buildG18()
            )
        }

        private fun buildM4A1(): Mesh = MeshBuilder().apply {
            // Receiver (gun points toward -Z!)
            addBox(0f, 0f, 0f, 0.038f, 0.055f, 0.22f, 0.18f, 0.19f, 0.21f)
            // Handguard rail
            addBox(0f, 0.005f, -0.30f, 0.033f, 0.040f, 0.13f, 0.26f, 0.24f, 0.21f)
            // Barrel + flash hider
            addBox(0f, 0.015f, -0.50f, 0.014f, 0.014f, 0.11f, 0.12f, 0.13f, 0.15f)
            addBox(0f, 0.015f, -0.60f, 0.019f, 0.019f, 0.028f, 0.10f, 0.10f, 0.11f)
            // Buttstock
            addBox(0f, -0.01f, 0.30f, 0.030f, 0.058f, 0.12f, 0.22f, 0.23f, 0.24f)
            // Pistol grip & angled magazine
            addBox(0f, -0.085f, 0.08f, 0.026f, 0.065f, 0.032f, 0.14f, 0.15f, 0.16f)
            addBox(0f, -0.11f, -0.08f, 0.024f, 0.095f, 0.038f, 0.24f, 0.24f, 0.26f)
            // Holographic optic
            addBox(0f, 0.075f, -0.02f, 0.030f, 0.030f, 0.055f, 0.15f, 0.16f, 0.18f)
            addBox(0f, 0.075f, -0.078f, 0.020f, 0.020f, 0.008f, 0.10f, 0.88f, 0.96f)
        }.build()

        private fun buildMP5K(): Mesh = MeshBuilder().apply {
            addBox(0f, 0f, 0f, 0.036f, 0.054f, 0.17f, 0.16f, 0.17f, 0.19f)
            addBox(0f, 0.012f, -0.24f, 0.018f, 0.018f, 0.08f, 0.11f, 0.12f, 0.14f)
            addBox(0f, -0.08f, 0.07f, 0.024f, 0.058f, 0.028f, 0.13f, 0.14f, 0.15f)
            // Foregrip
            addBox(0f, -0.075f, -0.13f, 0.022f, 0.050f, 0.022f, 0.18f, 0.19f, 0.20f)
            // Long curved-look SMG mag
            addBox(0f, -0.125f, -0.05f, 0.020f, 0.105f, 0.028f, 0.22f, 0.22f, 0.24f)
            // Compact red-dot
            addBox(0f, 0.068f, 0.0f, 0.024f, 0.022f, 0.038f, 0.15f, 0.16f, 0.17f)
            addBox(0f, 0.068f, -0.04f, 0.016f, 0.016f, 0.006f, 0.96f, 0.25f, 0.20f)
        }.build()

        private fun buildAWM(): Mesh = MeshBuilder().apply {
            // Olive green sniper chassis
            addBox(0f, 0f, 0.02f, 0.040f, 0.058f, 0.28f, 0.29f, 0.38f, 0.24f)
            // Long heavy fluted barrel + muzzle brake
            addBox(0f, 0.022f, -0.50f, 0.016f, 0.016f, 0.28f, 0.14f, 0.15f, 0.16f)
            addBox(0f, 0.022f, -0.78f, 0.026f, 0.024f, 0.042f, 0.10f, 0.11f, 0.12f)
            // Heavy stock
            addBox(0f, -0.015f, 0.38f, 0.034f, 0.066f, 0.15f, 0.27f, 0.35f, 0.22f)
            // Grip & sniper mag
            addBox(0f, -0.085f, 0.14f, 0.025f, 0.062f, 0.032f, 0.16f, 0.17f, 0.18f)
            addBox(0f, -0.088f, -0.04f, 0.028f, 0.060f, 0.048f, 0.18f, 0.19f, 0.20f)
            // Big telescopic scope
            addBox(0f, 0.095f, -0.08f, 0.026f, 0.026f, 0.19f, 0.12f, 0.13f, 0.14f)
            addBox(0f, 0.095f, -0.275f, 0.032f, 0.032f, 0.025f, 0.10f, 0.85f, 0.95f)
            // Scope mounts
            addBox(0f, 0.068f, -0.01f, 0.018f, 0.018f, 0.018f, 0.20f, 0.20f, 0.22f)
            addBox(0f, 0.068f, -0.16f, 0.018f, 0.018f, 0.018f, 0.20f, 0.20f, 0.22f)
        }.build()

        private fun buildG18(): Mesh = MeshBuilder().apply {
            // Slide
            addBox(0f, 0.022f, -0.05f, 0.024f, 0.026f, 0.115f, 0.24f, 0.26f, 0.28f)
            // Frame
            addBox(0f, -0.008f, -0.04f, 0.022f, 0.018f, 0.105f, 0.14f, 0.15f, 0.16f)
            // Grip
            addBox(0f, -0.072f, 0.03f, 0.022f, 0.062f, 0.028f, 0.13f, 0.14f, 0.15f)
            // Glow front sight
            addBox(0f, 0.052f, -0.15f, 0.008f, 0.008f, 0.008f, 0.20f, 0.98f, 0.45f)
        }.build()

        fun weaponMesh(type: WeaponType): Mesh = weapons[type.id]
    }
}
