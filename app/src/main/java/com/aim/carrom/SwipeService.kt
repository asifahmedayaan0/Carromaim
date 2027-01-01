package com.aim.carrom

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlin.math.hypot

class SwipeService : AccessibilityService() {

    companion object {
        @Volatile var instance: SwipeService? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float, pullPx: Float, durMs: Long = 120) {
        val dx = toX - fromX
        val dy = toY - fromY
        val L = hypot(dx, dy).coerceAtLeast(1f)
        val ux = dx / L
        val uy = dy / L
        val startX = fromX - ux * pullPx
        val startY = fromY - uy * pullPx

        val path = Path()
        path.moveTo(startX, startY)
        path.lineTo(fromX, fromY)
        path.lineTo(fromX + ux * L * 0.35f, fromY + uy * L * 0.35f)

        val stroke = GestureDescription.StrokeDescription(path, 0, durMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }
}
