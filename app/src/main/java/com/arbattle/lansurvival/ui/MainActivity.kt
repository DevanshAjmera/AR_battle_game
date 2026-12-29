package com.arbattle.lansurvival.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.arbattle.lansurvival.R
import com.arbattle.lansurvival.ar.ArCoreSupportChecker
import com.arbattle.lansurvival.core.ArMode
import com.arbattle.lansurvival.core.DetectionMode
import com.arbattle.lansurvival.core.OperatorSkins
import com.arbattle.lansurvival.core.PerformanceProfile
import com.arbattle.lansurvival.core.Preferences
import com.arbattle.lansurvival.core.QualityTier
import com.arbattle.lansurvival.core.SoundManager
import com.arbattle.lansurvival.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var sound: SoundManager? = null
    private var pendingMode: String? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Camera permission is required to see and shoot players in AR BATTLE!",
                Toast.LENGTH_LONG
            ).show()
            pendingMode = null
            return@registerForActivityResult
        }
        pendingMode?.let { mode ->
            pendingMode = null
            launchLobby(mode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveMode()

        sound = SoundManager(this)
        refreshProfileUi()

        binding.btnEditProfile.setOnClickListener {
            sound?.playClick()
            showProfileDialog()
        }
        binding.btnSettings.setOnClickListener {
            sound?.playClick()
            showSettingsDialog()
        }
        binding.btnHostLan.setOnClickListener {
            sound?.playClick()
            ensureCameraThenLaunch(LobbyActivity.MODE_HOST)
        }
        binding.btnJoinLan.setOnClickListener {
            sound?.playClick()
            ensureCameraThenLaunch(LobbyActivity.MODE_JOIN)
        }
        binding.btnSoloBots.setOnClickListener {
            sound?.playClick()
            ensureCameraThenLaunch(LobbyActivity.MODE_SOLO)
        }

        // Skin quick swatches on main screen
        val swatches = listOf(binding.swatch0, binding.swatch1, binding.swatch2, binding.swatch3)
        swatches.forEachIndexed { idx, view ->
            view.setBackgroundColor(OperatorSkins.ALL[idx].argb)
            view.setOnClickListener {
                sound?.playClick()
                Preferences.skinId = idx
                refreshProfileUi()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        refreshProfileUi()
    }

    private fun refreshProfileUi() {
        val skin = OperatorSkins.byId(Preferences.skinId)
        binding.tvCallsign.text = Preferences.callsign
        binding.tvSkinName.text = skin.name
        binding.viewSkinBadge.setBackgroundColor(skin.argb)
        binding.tvDeviceStatus.text = "${ArCoreSupportChecker.modeDescription(this)}  •  ${PerformanceProfile.effectiveTier.label}"

        val swatches = listOf(binding.swatch0, binding.swatch1, binding.swatch2, binding.swatch3)
        swatches.forEachIndexed { idx, v ->
            v.alpha = if (idx == Preferences.skinId) 1.0f else 0.48f
            v.scaleX = if (idx == Preferences.skinId) 1.15f else 1.0f
            v.scaleY = if (idx == Preferences.skinId) 1.15f else 1.0f
        }
    }

    private fun ensureCameraThenLaunch(mode: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchLobby(mode)
        } else {
            pendingMode = mode
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchLobby(mode: String) {
        val intent = Intent(this, LobbyActivity::class.java).apply {
            putExtra(LobbyActivity.EXTRA_MODE, mode)
        }
        startActivity(intent)
    }

    private fun showProfileDialog() {
        val input = EditText(this).apply {
            setText(Preferences.callsign)
            hint = "Enter Callsign (max 14 chars)"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0x88FFFFFF.toInt())
            setPadding(40, 28, 40, 28)
        }
        AlertDialog.Builder(this, R.style.Theme_ArBattle_Dialog)
            .setTitle("OPERATOR CALLSIGN")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                Preferences.callsign = input.text.toString()
                refreshProfileUi()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val spArMode = view.findViewById<Spinner>(R.id.spArMode)
        val spQuality = view.findViewById<Spinner>(R.id.spQuality)
        val spDetection = view.findViewById<Spinner>(R.id.spDetectionMode)
        val sbSens = view.findViewById<SeekBar>(R.id.sbSensitivity)
        val tvSensVal = view.findViewById<TextView>(R.id.tvSensValue)
        val swTilt = view.findViewById<SwitchCompat>(R.id.swTiltAim)
        val swSfx = view.findViewById<SwitchCompat>(R.id.swSfx)
        val swVib = view.findViewById<SwitchCompat>(R.id.swVibration)
        val tvDeviceInfo = view.findViewById<TextView>(R.id.tvDeviceInfo)

        spArMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Live AR Camera (Always On)", "ARCore (If Supported)")
        )
        spArMode.setSelection(if (Preferences.arMode == ArMode.ARCORE_AUTO) 1 else 0)

        spDetection.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            DetectionMode.entries.map { it.label }
        )
        spDetection.setSelection(Preferences.detectionMode.id)

        spQuality.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            QualityTier.entries.map { it.label }
        )
        spQuality.setSelection(Preferences.qualityTier.id)

        val sensProgress = ((Preferences.sensitivity - 0.4f) / 1.8f * 100f).toInt().coerceIn(0, 100)
        sbSens.progress = sensProgress
        tvSensVal.text = String.format("%.1fx", Preferences.sensitivity)
        sbSens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val valF = 0.4f + (progress / 100f) * 1.8f
                tvSensVal.text = String.format("%.1fx", valF)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        swTilt.isChecked = Preferences.tiltAimEnabled
        swSfx.isChecked = Preferences.sfxEnabled
        swVib.isChecked = Preferences.vibrationEnabled
        tvDeviceInfo.text = "${PerformanceProfile.deviceSummary()}\n${ArCoreSupportChecker.modeDescription(this)}"

        AlertDialog.Builder(this, R.style.Theme_ArBattle_Dialog)
            .setTitle("GAME SETTINGS")
            .setView(view)
            .setPositiveButton("APPLY") { _, _ ->
                Preferences.arMode = if (spArMode.selectedItemPosition == 1) ArMode.ARCORE_AUTO else ArMode.CAMERA_AR_LITE
                Preferences.detectionMode = DetectionMode.fromId(spDetection.selectedItemPosition)
                Preferences.qualityTier = QualityTier.fromId(spQuality.selectedItemPosition)
                Preferences.sensitivity = 0.4f + (sbSens.progress / 100f) * 1.8f
                Preferences.tiltAimEnabled = swTilt.isChecked
                Preferences.sfxEnabled = swSfx.isChecked
                Preferences.vibrationEnabled = swVib.isChecked
                refreshProfileUi()
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
    }

    override fun onDestroy() {
        sound?.release()
        super.onDestroy()
    }
}
