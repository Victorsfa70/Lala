package com.example.mousetotouch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.mousetotouch.input.MouseToTouchAccessibilityService
import com.example.mousetotouch.input.RawMouseReader

/**
 * Faz a ponte entre o mouse físico e um gesto de toque contínuo.
 * O botão direito inicia/encerra o gesto usado para movimentar a câmera.
 * Não desenha overlay: o antigo quadrado vermelho era apenas decorativo.
 */
class OverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "mouse_to_touch_channel"
        const val NOTIFICATION_ID = 1
        const val EXTRA_DEVICE_PATH = "device_path"
    }

    private var mouseReader: RawMouseReader? = null
    private var rightButtonDown = false
    private var cameraGestureStarted = false

    private var virtualX = 0f
    private var virtualY = 0f
    private var screenWidth = 0
    private var screenHeight = 0

    private val sensitivity = 1.2f
    private val edgeMargin = 120f

    override fun onCreate() {
        super.onCreate()
        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels.coerceAtLeast(1)
        screenHeight = metrics.heightPixels.coerceAtLeast(1)
        resetVirtualPointer()
        startForegroundNotification("Preparando captura do mouse...")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestedPath = intent?.getStringExtra(EXTRA_DEVICE_PATH)
        startMouseCapture(requestedPath)
        return START_STICKY
    }

    private fun startMouseCapture(devicePath: String?) {
        mouseReader?.stop()
        rightButtonDown = false
        cameraGestureStarted = false

        mouseReader = RawMouseReader(
            requestedDevicePath = devicePath,
            onDelta = { dx, dy -> handleDelta(dx, dy) },
            onButton = { button, pressed -> handleButton(button, pressed) },
            onStatus = { message -> updateNotification(message) }
        )
        mouseReader?.start()
    }

    private fun handleDelta(dx: Int, dy: Int) {
        if (!rightButtonDown) return

        val accessibility = MouseToTouchAccessibilityService.instance
        if (accessibility == null) {
            updateNotification("Ative o serviço de Acessibilidade do Lala.")
            cameraGestureStarted = false
            return
        }

        if (!cameraGestureStarted) {
            resetVirtualPointer()
            accessibility.startDrag(virtualX, virtualY)
            cameraGestureStarted = true
        }

        val nextX = virtualX + dx * sensitivity
        val nextY = virtualY + dy * sensitivity
        val nearEdge = nextX < edgeMargin ||
            nextX > screenWidth - edgeMargin ||
            nextY < edgeMargin ||
            nextY > screenHeight - edgeMargin

        if (nearEdge) {
            // Reinicia o toque no centro para o dedo virtual não ficar preso
            // nos limites físicos da tela.
            accessibility.endDrag(virtualX, virtualY)
            resetVirtualPointer()
            accessibility.startDrag(virtualX, virtualY)
        } else {
            virtualX = nextX.coerceIn(0f, screenWidth.toFloat())
            virtualY = nextY.coerceIn(0f, screenHeight.toFloat())
            accessibility.continueDrag(virtualX, virtualY)
        }
    }

    private fun handleButton(button: RawMouseReader.MouseButton, pressed: Boolean) {
        val accessibility = MouseToTouchAccessibilityService.instance

        when (button) {
            RawMouseReader.MouseButton.RIGHT -> {
                if (pressed && !rightButtonDown) {
                    rightButtonDown = true
                    cameraGestureStarted = false
                    resetVirtualPointer()
                    updateNotification("Botão direito pressionado: controlando a câmera.")
                } else if (!pressed && rightButtonDown) {
                    rightButtonDown = false
                    if (cameraGestureStarted) {
                        accessibility?.endDrag(virtualX, virtualY)
                    }
                    cameraGestureStarted = false
                    updateNotification("Mouse conectado. Segure o botão direito para mover a câmera.")
                }
            }

            // O clique esquerdo continua sendo tratado nativamente pelo Android/jogo.
            // Não simulamos um toque no centro porque o Lala não rastreia o cursor nativo.
            RawMouseReader.MouseButton.LEFT -> Unit

            RawMouseReader.MouseButton.MIDDLE -> Unit
        }
    }

    private fun resetVirtualPointer() {
        virtualX = screenWidth / 2f
        virtualY = screenHeight / 2f
    }

    private fun startForegroundNotification(message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Mouse to Touch",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lala: Mouse to Touch")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun updateNotification(message: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lala: Mouse to Touch")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        if (cameraGestureStarted) {
            MouseToTouchAccessibilityService.instance?.endDrag(virtualX, virtualY)
        }
        cameraGestureStarted = false
        rightButtonDown = false
        mouseReader?.stop()
        mouseReader = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
