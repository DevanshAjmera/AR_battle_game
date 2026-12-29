package com.arbattle.lansurvival.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Automatically tunes graphics, CameraX resolution, and particle budgets
 * for budget Android Go devices such as the Redmi A2 (Helio G36, 2GB-3GB RAM,
 * IMG PowerVR GE8320, no gyroscope, no ARCore).
 */
object PerformanceProfile {
    @Volatile var isLowRamDevice: Boolean = false
        private set
    @Volatile var totalRamMb: Long = 4096L
        private set
    @Volatile var effectiveTier: QualityTier = QualityTier.MEDIUM
        private set
    @Volatile var cameraWidth: Int = 640
        private set
    @Volatile var cameraHeight: Int = 480
        private set
    @Volatile var maxParticles: Int = 80
        private set
    @Volatile var drawShadows: Boolean = true
        private set
    @Volatile var drawDetailedProps: Boolean = true
        private set

    fun detect(context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        totalRamMb = info.totalMem / (1024L * 1024L)
        isLowRamDevice = (am?.isLowRamDevice == true) || totalRamMb <= 3400L ||
            Build.MODEL.contains("Redmi A", ignoreCase = true) ||
            Build.DEVICE.contains("water", ignoreCase = true) // Redmi A2 codename

        apply(Preferences.qualityTier)
    }

    fun apply(selected: QualityTier) {
        effectiveTier = when (selected) {
            QualityTier.AUTO -> when {
                isLowRamDevice -> QualityTier.LOW
                totalRamMb < 5500L -> QualityTier.MEDIUM
                else -> QualityTier.HIGH
            }
            else -> selected
        }

        when (effectiveTier) {
            QualityTier.LOW -> {
                cameraWidth = 640
                cameraHeight = 480
                maxParticles = 45
                drawShadows = false
                drawDetailedProps = false
            }
            QualityTier.MEDIUM -> {
                cameraWidth = 960
                cameraHeight = 540
                maxParticles = 85
                drawShadows = true
                drawDetailedProps = true
            }
            QualityTier.HIGH, QualityTier.AUTO -> {
                cameraWidth = 1280
                cameraHeight = 720
                maxParticles = 140
                drawShadows = true
                drawDetailedProps = true
            }
        }
    }

    fun deviceSummary(): String {
        val tag = if (isLowRamDevice) "Android Go / Low-RAM Optimized" else "Standard Performance"
        return "${Build.MANUFACTURER} ${Build.MODEL} • ${totalRamMb}MB RAM • $tag"
    }
}
