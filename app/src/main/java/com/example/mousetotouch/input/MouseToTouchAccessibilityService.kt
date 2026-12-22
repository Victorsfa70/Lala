package com.example.mousetotouch.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent

/**
 * Sends a touch drag as a sequence of continued Accessibility strokes.
 *
 * All state is confined to the main thread. A new continuation is dispatched only
 * after the previous dispatch reports completion. This is important because
 * dispatchGesture() cancels gestures that are still in progress.
 *
 * This is a touch-emulation workaround. It does not capture or replace the
 * physical mouse input inside another application's window.
 */
class MouseToTouchAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MouseToTouchAccessibilityService? = null
            private set

        private const val TAG = "LalaAccessibility"
        private const val STROKE_DURATION_MS = 16L
    }

    private data class Point(val x: Float, val y: Float)
    private data class RestartRequest(val start: Point, val firstTarget: Point?)

    private val mainHandler = Handler(Looper.getMainLooper())

    // The following fields are accessed only on the main thread.
    private var targetDisplayId = Display.DEFAULT_DISPLAY
    private var pendingDisplayId: Int? = null
    private var statusListener: ((String) -> Unit)? = null

    private var dragActive = false
    private var endRequested = false
    private var dispatchInFlight = false
    private var lastStroke: GestureDescription.StrokeDescription? = null
    private var inFlightStroke: GestureDescription.StrokeDescription? = null
    private var inFlightTarget: Point? = null
    private var pendingTarget: Point? = null
    private var pendingRestart: RestartRequest? = null

    private var lastX = 0f
    private var lastY = 0f
    private var sessionGeneration = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        publishStatus("Serviço de Acessibilidade do Lala conectado.")
    }

    override fun onDestroy() {
        sessionGeneration++
        clearSession()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // This service is used only for dispatchGesture().
    }

    override fun onInterrupt() {
        abortSession("O Android interrompeu o serviço de gestos. Solte e pressione o botão direito novamente.")
    }

    fun setStatusListener(listener: ((String) -> Unit)?) {
        mainHandler.post { statusListener = listener }
    }

    fun setTargetDisplayId(displayId: Int) {
        mainHandler.post {
            if (dragActive && displayId != targetDisplayId) {
                // Never move a continued stroke between displays.
                pendingDisplayId = displayId
                publishStatus("A tela de destino mudou. Solte o botão direito para aplicar a nova tela.")
            } else {
                targetDisplayId = displayId
                pendingDisplayId = null
            }
        }
    }

    fun startDrag(x: Float, y: Float) {
        mainHandler.post {
            val point = Point(x, y)
            if (dragActive) {
                pendingRestart = RestartRequest(point, null)
                endRequested = true
                pendingTarget = null
                pumpGestureQueue()
            } else {
                beginSession(point)
            }
        }
    }

    fun continueDrag(x: Float, y: Float) {
        mainHandler.post {
            if (!dragActive || endRequested) return@post
            pendingTarget = Point(x, y)
            pumpGestureQueue()
        }
    }

    fun endDrag(x: Float, y: Float) {
        mainHandler.post {
            if (!dragActive) return@post
            val target = Point(x, y)
            if (target.x != lastX || target.y != lastY) {
                pendingTarget = target
            }
            endRequested = true
            pumpGestureQueue()
        }
    }

    /**
     * Ends the current stroke, then starts a new one at [startX]/[startY].
     * The target of the first segment in the new stroke is [targetX]/[targetY].
     * This is used when the virtual finger approaches the edge of the display.
     */
    fun restartDrag(
        oldEndX: Float,
        oldEndY: Float,
        startX: Float,
        startY: Float,
        targetX: Float,
        targetY: Float
    ) {
        mainHandler.post {
            val restart = RestartRequest(Point(startX, startY), Point(targetX, targetY))
            if (!dragActive) {
                beginSession(restart.start)
                pendingTarget = restart.firstTarget
                pumpGestureQueue()
                return@post
            }

            pendingRestart = restart
            val oldEnd = Point(oldEndX, oldEndY)
            if (oldEnd.x != lastX || oldEnd.y != lastY) {
                pendingTarget = oldEnd
            } else {
                pendingTarget = null
            }
            endRequested = true
            pumpGestureQueue()
        }
    }

    fun isDragInProgress(): Boolean = dragActive

    private fun beginSession(start: Point) {
        sessionGeneration++
        dragActive = true
        endRequested = false
        dispatchInFlight = false
        lastStroke = null
        inFlightStroke = null
        inFlightTarget = null
        pendingTarget = null
        lastX = start.x
        lastY = start.y
    }

    /**
     * Serializes continued strokes. While a dispatch is running, incoming mouse
     * movements are coalesced into one latest target instead of creating
     * overlapping dispatchGesture() calls.
     */
    private fun pumpGestureQueue() {
        if (!dragActive || dispatchInFlight) return

        val target = pendingTarget
        if (lastStroke == null && target == null) {
            if (endRequested) finishSession()
            return
        }
        if (lastStroke != null && target == null && !endRequested) return

        val path = Path().apply {
            moveTo(lastX, lastY)
            if (target != null && (target.x != lastX || target.y != lastY)) {
                lineTo(target.x, target.y)
            }
        }

        val willContinue = !endRequested
        val stroke = try {
            val previous = lastStroke
            if (previous == null) {
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    STROKE_DURATION_MS,
                    willContinue
                )
            } else {
                previous.continueStroke(
                    path,
                    0L,
                    STROKE_DURATION_MS,
                    willContinue
                )
            }
        } catch (error: RuntimeException) {
            abortSession("Não foi possível continuar o gesto: ${error.message ?: error.javaClass.simpleName}")
            return
        }

        pendingTarget = null
        dispatchInFlight = true
        inFlightStroke = stroke
        inFlightTarget = target ?: Point(lastX, lastY)
        val generation = sessionGeneration

        val builder = GestureDescription.Builder().addStroke(stroke)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setDisplayId(targetDisplayId)
        }

        val gesture = try {
            builder.build()
        } catch (error: RuntimeException) {
            abortSession("Não foi possível montar o gesto: ${error.message ?: error.javaClass.simpleName}")
            return
        }

        val accepted = try {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (generation != sessionGeneration) return
                        dispatchInFlight = false
                        lastStroke = inFlightStroke
                        inFlightStroke = null
                        inFlightTarget?.let {
                            lastX = it.x
                            lastY = it.y
                        }
                        inFlightTarget = null

                        if (lastStroke?.willContinue() == false) {
                            finishSession()
                        } else {
                            pumpGestureQueue()
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (generation != sessionGeneration) return
                        abortSession("O Android cancelou o gesto. Verifique se o Roblox continua em primeiro plano.")
                    }
                },
                mainHandler
            )
        } catch (error: RuntimeException) {
            abortSession("Falha ao enviar gesto: ${error.message ?: error.javaClass.simpleName}")
            return
        }

        if (!accepted) {
            abortSession("O Android recusou o gesto no display $targetDisplayId.")
        }
    }

    private fun finishSession() {
        dragActive = false
        endRequested = false
        dispatchInFlight = false
        lastStroke = null
        inFlightStroke = null
        inFlightTarget = null
        pendingTarget = null

        pendingDisplayId?.let {
            targetDisplayId = it
            pendingDisplayId = null
        }

        val restart = pendingRestart
        pendingRestart = null
        if (restart != null) {
            beginSession(restart.start)
            pendingTarget = restart.firstTarget
            pumpGestureQueue()
        }
    }

    private fun abortSession(message: String) {
        sessionGeneration++
        clearSession()
        pendingDisplayId?.let {
            targetDisplayId = it
            pendingDisplayId = null
        }
        publishStatus(message)
    }

    private fun clearSession() {
        dragActive = false
        endRequested = false
        dispatchInFlight = false
        lastStroke = null
        inFlightStroke = null
        inFlightTarget = null
        pendingTarget = null
        pendingRestart = null
    }

    private fun publishStatus(message: String) {
        Log.i(TAG, message)
        statusListener?.invoke(message)
    }
}
