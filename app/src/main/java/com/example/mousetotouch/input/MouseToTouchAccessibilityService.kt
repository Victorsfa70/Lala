package com.example.mousetotouch.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent

/**
 * Envia um toque contínuo pelo serviço de Acessibilidade.
 * Continuações começam no último ponto do traço anterior.
 */
class MouseToTouchAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MouseToTouchAccessibilityService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var dragInProgress = false
    @Volatile private var targetDisplayId = Display.DEFAULT_DISPLAY
    private var lastStrokeId: GestureDescription.StrokeDescription? = null
    private var lastX = 0f
    private var lastY = 0f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        dragInProgress = false
        lastStrokeId = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // O serviço só é usado para dispatchGesture().
    }

    override fun onInterrupt() {
        dragInProgress = false
        lastStrokeId = null
    }

    fun setTargetDisplayId(displayId: Int) {
        targetDisplayId = displayId
    }

    @Synchronized
    fun startDrag(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 16, true)
        lastStrokeId = stroke
        lastX = x
        lastY = y
        dragInProgress = true
        dispatch(stroke)
    }

    @Synchronized
    fun continueDrag(x: Float, y: Float) {
        val previous = lastStrokeId ?: return
        if (!dragInProgress || (x == lastX && y == lastY)) return

        val path = Path().apply {
            moveTo(lastX, lastY)
            lineTo(x, y)
        }

        val stroke = previous.continueStroke(path, 0, 16, true)
        lastStrokeId = stroke
        lastX = x
        lastY = y
        dispatch(stroke)
    }

    @Synchronized
    fun endDrag(x: Float, y: Float) {
        val previous = lastStrokeId
        if (!dragInProgress || previous == null) {
            dragInProgress = false
            lastStrokeId = null
            return
        }

        val path = Path().apply {
            moveTo(lastX, lastY)
            if (x != lastX || y != lastY) lineTo(x, y)
        }

        val finalStroke = previous.continueStroke(path, 0, 16, false)
        lastX = x
        lastY = y
        dragInProgress = false
        lastStrokeId = null
        dispatch(finalStroke)
    }

    fun isDragInProgress(): Boolean = dragInProgress

    private fun dispatch(stroke: GestureDescription.StrokeDescription) {
        val builder = GestureDescription.Builder().addStroke(stroke)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setDisplayId(targetDisplayId)
        }
        val gesture = builder.build()

        mainHandler.post {
            dispatchGesture(gesture, null, null)
        }
    }
}
