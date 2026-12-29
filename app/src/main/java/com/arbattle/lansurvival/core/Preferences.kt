package com.arbattle.lansurvival.core

import android.content.Context
import android.content.SharedPreferences

object Preferences {
    private const val PREF_NAME = "ar_battle_prefs"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    var callsign: String
        get() = prefs.getString("callsign", defaultCallsign()) ?: defaultCallsign()
        set(value) = prefs.edit().putString("callsign", value.trim().take(14).ifEmpty { "RANGER" }).apply()

    var skinId: Int
        get() = prefs.getInt("skin_id", 0)
        set(value) = prefs.edit().putInt("skin_id", value.coerceIn(0, 3)).apply()

    var arMode: ArMode
        get() = ArMode.fromId(prefs.getInt("ar_mode", ArMode.CAMERA_AR_LITE.id))
        set(value) = prefs.edit().putInt("ar_mode", value.id).apply()

    var qualityTier: QualityTier
        get() = QualityTier.fromId(prefs.getInt("quality_tier", QualityTier.AUTO.id))
        set(value) {
            prefs.edit().putInt("quality_tier", value.id).apply()
            PerformanceProfile.apply(value)
        }

    var sensitivity: Float
        get() = prefs.getFloat("sensitivity", 1.0f).coerceIn(0.4f, 2.2f)
        set(value) = prefs.edit().putFloat("sensitivity", value.coerceIn(0.4f, 2.2f)).apply()

    var tiltAimEnabled: Boolean
        get() = prefs.getBoolean("tilt_aim", false)
        set(value) = prefs.edit().putBoolean("tilt_aim", value).apply()

    var sfxEnabled: Boolean
        get() = prefs.getBoolean("sfx_enabled", true)
        set(value) = prefs.edit().putBoolean("sfx_enabled", value).apply()

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean("vibration_enabled", true)
        set(value) = prefs.edit().putBoolean("vibration_enabled", value).apply()

    var lastJoinIp: String
        get() = prefs.getString("last_join_ip", "192.168.43.1") ?: "192.168.43.1"
        set(value) = prefs.edit().putString("last_join_ip", value.trim()).apply()

    var detectionMode: DetectionMode
        get() = DetectionMode.fromId(prefs.getInt("detection_mode", DetectionMode.SMART_AR.id))
        set(value) = prefs.edit().putInt("detection_mode", value.id).apply()

    private fun defaultCallsign(): String {
        val suffix = (100..999).random()
        return "SOLDIER-$suffix"
    }
}
