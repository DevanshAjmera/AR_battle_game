package com.arbattle.lansurvival.ar

import android.content.Context
import android.content.pm.PackageManager
import com.google.ar.core.ArCoreApk

/**
 * Safely detects ARCore and hardware gyroscope support.
 * On Redmi A2 (no gyroscope, not ARCore-certified), this cleanly reports false
 * and selects Tactical AR Camera Lite (CameraX + Touch/Accel aim).
 */
object ArCoreSupportChecker {
    fun hasGyroscope(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE)
    }

    fun isArCoreSupported(context: Context): Boolean {
        return try {
            val availability = ArCoreApk.getInstance().checkAvailability(context)
            availability == ArCoreApk.Availability.SUPPORTED_INSTALLED ||
                availability == ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD ||
                availability == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED
        } catch (_: Throwable) {
            false
        }
    }

    fun modeDescription(context: Context): String {
        val gyro = hasGyroscope(context)
        val arCore = isArCoreSupported(context)
        return when {
            arCore && gyro -> "ARCore Supported • Gyroscope Ready"
            gyro -> "AR Camera Lite • Gyroscope Available"
            else -> "AR Camera Lite • Touch Aim (No Gyro — Redmi A2 Ready)"
        }
    }
}
