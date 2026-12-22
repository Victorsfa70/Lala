package com.example.mousetotouch.ui

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.mousetotouch.OverlayService
import com.example.mousetotouch.databinding.ActivityMainBinding
import com.example.mousetotouch.input.MouseToTouchAccessibilityService
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "lala_mouse_fix"
        private const val PREF_DISPLAY_ID = "display_id"
        private const val PREF_SENSITIVITY = "sensitivity"
    }

    private lateinit var binding: ActivityMainBinding
    private var selectedDisplayId = OverlayService.NO_DISPLAY_OVERRIDE
    private var sensitivity = 1.2f

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> updateShizukuStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        selectedDisplayId = prefs.getInt(PREF_DISPLAY_ID, OverlayService.NO_DISPLAY_OVERRIDE)
        sensitivity = prefs.getFloat(PREF_SENSITIVITY, 1.2f).coerceIn(0.2f, 3.0f)

        binding.btnShizuku.setOnClickListener { requestShizukuPermission() }
        binding.btnAccessibility.setOnClickListener { openAccessibilitySettings() }
        binding.btnSelectDisplay.setOnClickListener { showDisplayPicker() }
        binding.btnStart.setOnClickListener { startMouseCapture() }
        binding.btnStop.setOnClickListener { stopMouseCapture() }

        binding.seekSensitivity.max = 280
        binding.seekSensitivity.progress = ((sensitivity - 0.2f) * 100f).toInt().coerceIn(0, 280)
        updateSensitivityLabel()
        binding.seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                sensitivity = (0.2f + progress / 100f).coerceIn(0.2f, 3.0f)
                updateSensitivityLabel()
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putFloat(PREF_SENSITIVITY, sensitivity)
                    .apply()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        updateShizukuStatus()
        updateDisplayButtonLabel()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                binding.tvStatus.text = "Shizuku não está ativo. Inicie-o pela Depuração sem fio."
                return
            }

            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                updateShizukuStatus()
            } else {
                Shizuku.requestPermission(0)
            }
        } catch (error: Exception) {
            binding.tvStatus.text = "Não foi possível consultar o Shizuku: ${error.message}"
        }
    }

    private fun updateShizukuStatus() {
        val granted = try {
            Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
        binding.tvStatus.text = if (granted) {
            "Shizuku: permissão concedida."
        } else {
            "Shizuku: inicie o serviço e conceda permissão ao Lala."
        }
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun isLalaAccessibilityEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = ComponentName(
            this,
            MouseToTouchAccessibilityService::class.java
        ).flattenToString()
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun showDisplayPicker() {
        val displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val displays = displayManager.displays.filter { it.state != android.view.Display.STATE_OFF }
        val options = mutableListOf<Pair<Int, String>>()
        options += OverlayService.NO_DISPLAY_OVERRIDE to "Automático (priorizar tela externa / DeX)"
        displays.forEach { display ->
            val label = if (display.displayId == android.view.Display.DEFAULT_DISPLAY) {
                "Tela do celular (display 0)"
            } else {
                "${display.name} (display ${display.displayId})"
            }
            options += display.displayId to label
        }

        val labels = options.map { it.second }.toTypedArray()
        val checked = options.indexOfFirst { it.first == selectedDisplayId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Tela onde o Roblox está aberto")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                selectedDisplayId = options[which].first
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putInt(PREF_DISPLAY_ID, selectedDisplayId)
                    .apply()
                updateDisplayButtonLabel()
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun updateDisplayButtonLabel() {
        binding.btnSelectDisplay.text = if (selectedDisplayId == OverlayService.NO_DISPLAY_OVERRIDE) {
            "Tela de destino: Automático"
        } else if (selectedDisplayId == android.view.Display.DEFAULT_DISPLAY) {
            "Tela de destino: Celular"
        } else {
            "Tela de destino: Display $selectedDisplayId"
        }
    }

    private fun updateSensitivityLabel() {
        binding.tvSensitivity.text = "Sensibilidade: %.1fx".format(sensitivity)
    }

    private fun startMouseCapture() {
        val hasShizukuPermission = try {
            Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        if (!hasShizukuPermission) {
            Toast.makeText(this, "Inicie o Shizuku e conceda a permissão ao Lala.", Toast.LENGTH_LONG).show()
            requestShizukuPermission()
            return
        }

        if (!isLalaAccessibilityEnabled()) {
            Toast.makeText(this, "Ative o serviço de Acessibilidade do Lala primeiro.", Toast.LENGTH_LONG).show()
            openAccessibilitySettings()
            return
        }

        val path = binding.editDevicePath.text.toString().trim()
        val intent = Intent(this, OverlayService::class.java).apply {
            if (path.isNotEmpty()) putExtra(OverlayService.EXTRA_DEVICE_PATH, path)
            putExtra(OverlayService.EXTRA_DISPLAY_ID, selectedDisplayId)
            putExtra(OverlayService.EXTRA_SENSITIVITY, sensitivity)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        Toast.makeText(this, "Iniciando o Lala Mouse Fix...", Toast.LENGTH_SHORT).show()
    }

    private fun stopMouseCapture() {
        stopService(Intent(this, OverlayService::class.java))
        Toast.makeText(this, "Captura do Lala parada.", Toast.LENGTH_SHORT).show()
    }
}
