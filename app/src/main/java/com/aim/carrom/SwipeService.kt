package com.aim.carrom

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * স্বয়ংক্রিয় সোয়াইপ গেস্চার ইনজেক্ট করার জন্য AccessibilityService।
 * এই সার্ভিস চালু থাকলে AimEngine থেকে পাওয়া টানাটানির পথ স্ক্রিনে পাঠানো যায়।
 */
class SwipeService : AccessibilityService() {

    companion object {
        private const val TAG = "CarromAimSwipe"

        @Volatile
        var instance: SwipeService? = null
            private set

        fun isServiceConnected(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "SwipeService সংযুক্ত হয়েছে")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // এই অ্যাপের জন্য আলাদা কোনো UI ইভেন্ট ট্র্যাকিং প্রয়োজন নেই
    }

    override fun onInterrupt() {
        Log.w(TAG, "SwipeService বাধাপ্রাপ্ত হয়েছে")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        Log.i(TAG, "SwipeService বন্ধ হয়েছে")
    }

    /**
     * (startX, startY) থেকে (endX, endY) পর্যন্ত মসৃণ সোয়াইপ গেস্চার পাঠায়।
     */
    fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L,
        onComplete: ((Boolean) -> Unit)? = null
    ): Boolean {
        val safeDuration = durationMs.coerceIn(80L, 1200L)
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    super.onCompleted(gestureDescription)
                    Log.d(
                        TAG,
                        "সোয়াইপ সম্পন্ন: (%.1f, %.1f) -> (%.1f, %.1f) [%dms]".format(
                            startX, startY, endX, endY, safeDuration
                        )
                    )
                    onComplete?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    super.onCancelled(gestureDescription)
                    Log.w(TAG, "সোয়াইপ বাতিল হয়েছে")
                    onComplete?.invoke(false)
                }
            },
            null
        )

        if (!dispatched) {
            Log.e(TAG, "dispatchGesture ব্যর্থ হয়েছে")
            onComplete?.invoke(false)
        }
        return dispatched
    }
}
