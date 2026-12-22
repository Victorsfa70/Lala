package com.example.mousetotouch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import androidx.core.app.NotificationCompat
import com.example.mousetotouch.input.MouseToTouchAccessibilityService
import com.example.mousetotouch.input.RawMouseReader
import kotlin.math.max
import kotlin.math.min

/**
 * Bridges relative mouse deltas to a continuous synthetic touch drag.
 *
 * This does not grab the evdev device exclusively and does not replace Android's
 * native mouse pointer. The physical mouse continues to be delivered normally.
 */
class OverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "mouse_to_touch_channel"
        const val NOTIFICATION_ID = 1
        const val EXTRA_DEVICE_PATH = "device_path"
        const val EXTRA_DISPLAY_ID = "display_id"
        const val EXTRA_SENSITIVITY = "sensitivity"
        const val ACTION_STOP = "com.example.mousetotouch.action.STOP"
        const val NO_DISPLAY_OVERRIDE = -1
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var displayManager: DisplayManager
    private var mouseReader: RawMouseReader? = null

    // All service state below is confined to the main thread.
    private var rightButtonDown = false
    private var cameraGestureStarted = false
    private var virtualX = 0f
    private var virtualY = 0f
    private var screenWidth = 1
    private var screenHeight = 1
    private var targetDisplayId = Display.DEFAULT_DISPLAY
    private var targetDisplayLabel = "tela principal"
    private var preferredDisplayId = NO_DISPLAY_OVERRIDE
    private var pendingDisplayRefresh = false
    private var sensitivity = 1.2f

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            configureTargetDisplay()
        }

        override fun onDisplayRemoved(displayId: Int) {
            configureTargetDisplay()
        }

        override fun onDisplayChanged(displayId: Int) {
            configureTargetDisplay()
        }
    }

    override fun onCreate() {
        super.onCreate()
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, mainHandler)
        startForegroundNotification("Procurando mouse e tela de destino...")
        configureTargetDisplay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        preferredDisplayId = intent?.getIntExtra(
            EXTRA_DISPLAY_ID,
            NO_DISPLAY_OVERRIDE
        ) ?: NO_DISPLAY_OVERRIDE
        sensitivity = (intent?.getFloatExtra(EXTRA_SENSITIVITY, 1.2f) ?: 1.2f)
            .coerceIn(0.2f, 3.0f)

        configureTargetDisplay()
        val requestedPath = intent?.getStringExtra(EXTRA_DEVICE_PATH)
        startMouseCapture(requestedPath)
        return START_NOT_STICKY
    }

    private fun configureTargetDisplay() {
        val activeDisplays = displayManager.displays.filter {
            it.state != Display.STATE_OFF
        }
        val defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY)

        val selected = if (preferredDisplayId != NO_DISPLAY_OVERRIDE) {
            activeDisplays.firstOrNull { it.displayId == preferredDisplayId }
                ?: defaultDisplay
        } else {
            val presentation = displayManager
                .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
                .firstOrNull {
                    it.displayId != Display.DEFAULT_DISPLAY && it.state != Display.STATE_OFF
                }
            presentation
                ?: activeDisplays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
                ?: defaultDisplay
        } ?: run {
            updateNotification("Nenhuma tela ativa foi encontrada.")
            return
        }

        if (cameraGestureStarted && selected.displayId != targetDisplayId) {
            pendingDisplayRefresh = true
            updateNotification("A tela mudou. Solte o botão direito para aplicar o novo destino.")
            return
        }

        applyTargetDisplay(selected)
    }

    private fun applyTargetDisplay(display: Display) {
        targetDisplayId = display.displayId
        targetDisplayLabel = if (targetDisplayId == Display.DEFAULT_DISPLAY) {
            "tela principal"
        } else {
            "tela externa / DeX (display $targetDisplayId)"
        }

        @Suppress("DEPRECATION")
        val metrics = DisplayMetrics().also { display.getRealMetrics(it) }
        screenWidth = metrics.widthPixels.coerceAtLeast(1)
        screenHeight = metrics.heightPixels.coerceAtLeast(1)

        MouseToTouchAccessibilityService.instance?.let { accessibility ->
            accessibility.setTargetDisplayId(targetDisplayId)
            accessibility.setStatusListener { message -> updateNotification(message) }
        }

        resetVirtualPointer()
        updateNotification("Destino: $targetDisplayLabel (${screenWidth}x${screenHeight}).")
    }

    private fun startMouseCapture(devicePath: String?) {
        mouseReader?.stop()
        rightButtonDown = false
        cameraGestureStarted = false

        mouseReader = RawMouseReader(
            requestedDevicePath = devicePath,
            onDelta = { dx, dy ->
                // getevent reads on a background thread; keep service and display
                // state on the main thread.
                mainHandler.post { handleDelta(dx, dy) }
            },
            onButton = { button, pressed ->
                mainHandler.post { handleButton(button, pressed) }
            },
            onStatus = { message ->
                mainHandler.post { updateNotification(message) }
            }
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

        accessibility.setTargetDisplayId(targetDisplayId)
        accessibility.setStatusListener { message -> updateNotification(message) }

        if (!cameraGestureStarted) {
            resetVirtualPointer()
            accessibility.startDrag(virtualX, virtualY)
            cameraGestureStarted = true
        }

        val minX = max(1f, screenWidth * 0.55f)
        val maxX = min(screenWidth - 1f, screenWidth * 0.95f)
        val minY = max(1f, screenHeight * 0.08f)
        val maxY = min(screenHeight - 1f, screenHeight * 0.92f)

        val nextX = virtualX + dx * sensitivity
        val nextY = virtualY + dy * sensitivity
        val outsideSafeArea = nextX < minX || nextX > maxX ||
            nextY < minY || nextY > maxY

        if (outsideSafeArea) {
            val oldX = virtualX
            val oldY = virtualY
            val anchorX = screenWidth * 0.72f
            val anchorY = screenHeight * 0.50f
            val recenteredX = (anchorX + dx * sensitivity).coerceIn(minX, maxX)
            val recenteredY = (anchorY + dy * sensitivity).coerceIn(minY, maxY)

            accessibility.restartDrag(
                oldX,
                oldY,
                anchorX,
                anchorY,
                recenteredX,
                recenteredY
            )
            virtualX = recenteredX
            virtualY = recenteredY
        } else {
            virtualX = nextX.coerceIn(minX, maxX)
            virtualY = nextY.coerceIn(minY, maxY)
            accessibility.continueDrag(virtualX, virtualY)
        }
    }

    private fun handleButton(button: RawMouseReader.MouseButton, pressed: Boolean) {
        when (button) {
            RawMouseReader.MouseButton.RIGHT -> {
                if (pressed && !rightButtonDown) {
                    rightButtonDown = true
                    cameraGestureStarted = false
                    resetVirtualPointer()
                    updateNotification("Segure o botão direito para mover a câmera em $targetDisplayLabel.")
                } else if (!pressed && rightButtonDown) {
                    rightButtonDown = false
                    if (cameraGestureStarted) {
                        MouseToTouchAccessibilityService.instance?.endDrag(virtualX, virtualY)
                    }
                    cameraGestureStarted = false

                    if (pendingDisplayRefresh) {
                        pendingDisplayRefresh = false
                        configureTargetDisplay()
                    } else {
                        updateNotification("Mouse ativo. Destino: $targetDisplayLabel.")
                    }
                }
            }

            // O clique esquerdo continua sendo entregue nativamente pelo Android.
            RawMouseReader.MouseButton.LEFT -> Unit
            RawMouseReader.MouseButton.MIDDLE -> Unit
        }
    }

    private fun resetVirtualPointer() {
        // Start on the right half, where Roblox mobile normally accepts camera drags.
        virtualX = (screenWidth * 0.72f).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
        virtualY = screenHeight * 0.50f
    }

    private fun startForegroundNotification(message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lala Mouse Fix",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        startForeground(NOTIFICATION_ID, buildNotification(message))
    }

    private fun updateNotification(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lala Mouse Fix")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Parar",
                PendingIntent.getService(
                    this,
                    10,
                    Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    override fun onDestroy() {
        try {
            displayManager.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {
            // DisplayManager may already be shutting down.
        }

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
