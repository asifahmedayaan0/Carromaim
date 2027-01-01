package com.aim.carrom

import android.graphics.Bitmap
import android.util.Log
import java.io.File
import java.io.FileOutputStream

object AimEngine {
    const val TAG = "CarromAimDebug"
    @Volatile var enabled = false
    @Volatile var status: String = "idle"
    private val detector = ShotDetector()
    private var lastDebugSaveMs = 0L

    fun tick(bmp: Bitmap): Boolean {
        val debugOn = OverlayService.instance?.debug == true
        if (debugOn) {
            val now = System.currentTimeMillis()
            if (now - lastDebugSaveMs >= 2000L) {
                lastDebugSaveMs = now
                saveDebugFrame(bmp, now)
            }
        }
        if (!enabled && !debugOn) return false
        val blobs = detector.detect(bmp)
        val w = blobs.count { it.kind == "white" }
        val c = blobs.count { it.kind == "color" }
        val p = blobs.count { it.kind == "pocket" }
        Log.d(TAG, "white=$w color=$c pocket=$p total=${blobs.size}")
        if (!enabled) {
            status = "dbg ($w/$c/$p)"
            return false
        }

        val shot = detector.pickShot(blobs)
        if (shot == null) {
            status = "no shot ($w/$c/$p)"
            OverlayService.instance?.hideAimLine()
            return false
        }

        val white = blobs.filter { it.kind == "white" }.maxByOrNull { it.area }!!
        val pull = (40 + shot.dist * 0.25).toFloat().coerceIn(60f, 140f)

        val dx = shot.pocket.x - white.x
        val dy = shot.pocket.y - white.y
        val L = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        val endX = white.x + dx / L * L
        val endY = white.y + dy / L * L
        OverlayService.instance?.showAimLine(white.x, white.y, endX, endY, 0xFF00E5FF.toInt())

        status = "aim ${shot.color.x.toInt()},${shot.color.y.toInt()}"
        Log.d(TAG, "SHOT color=${shot.color.x},${shot.color.y} pocket=${shot.pocket.x},${shot.pocket.y} pull=$pull")

        SwipeService.instance?.swipe(white.x, white.y, shot.color.x, shot.color.y, pull)
        Thread.sleep(500)
        return true
    }

    private fun saveDebugFrame(bmp: Bitmap, timestampMs: Long) {
        val ctx = CaptureService.appContext ?: return
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        val outFile = File(dir, "debug_frame_$timestampMs.png")
        try {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            Log.d(TAG, "DEBUG_FRAME saved: ${outFile.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "saveDebugFrame failed: ${e.message}")
        }
    }
}
