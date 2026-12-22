package com.example.mousetotouch.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.mousetotouch.OverlayService
import com.example.mousetotouch.databinding.ActivityMainBinding
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> updateShizukuStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnShizuku.setOnClickListener { requestShizukuPermission() }
        binding.btnAccessibility.setOnClickListener { openAccessibilitySettings() }
        binding.btnStart.setOnClickListener { startMouseCapture() }

        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        updateShizukuStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun requestShizukuPermission() {
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                updateShizukuStatus()
            } else {
                Shizuku.requestPermission(0)
            }
        } catch (_: Exception) {
            binding.tvStatus.text = "Shizuku não está rodando. Abra o Shizuku primeiro."
        }
    }

    private fun updateShizukuStatus() {
        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
        binding.tvStatus.text = if (granted) {
            "Shizuku: permissão concedida ✓"
        } else {
            "Shizuku: sem permissão. Inicie-o e autorize o Lala."
        }
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun startMouseCapture() {
        val hasShizukuPermission = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        if (!hasShizukuPermission) {
            Toast.makeText(this, "Inicie o Shizuku e conceda a permissão ao Lala.", Toast.LENGTH_LONG).show()
            requestShizukuPermission()
            return
        }

        val path = binding.editDevicePath.text.toString().trim()
        val intent = Intent(this, OverlayService::class.java).apply {
            if (path.isNotEmpty()) putExtra(OverlayService.EXTRA_DEVICE_PATH, path)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        Toast.makeText(
            this,
            if (path.isEmpty()) "Procurando o mouse automaticamente..." else "Iniciando captura em $path",
            Toast.LENGTH_SHORT
        ).show()
    }
}
