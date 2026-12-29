package com.arbattle.lansurvival

import android.app.Application
import com.arbattle.lansurvival.core.PerformanceProfile
import com.arbattle.lansurvival.core.Preferences

class ArBattleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Preferences.init(this)
        PerformanceProfile.detect(this)
    }
}
