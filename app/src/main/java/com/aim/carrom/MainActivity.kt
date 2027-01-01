package com.aim.carrom

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.opencv.android.OpenCVLoader.initLocal()
        status = TextView(this).apply {
            text = "CarromAim\n\n" +
                    "1) Accessibility ON\n" +
                    "2) Display over other apps ON\n" +
                    "3) Tap here -> Allow screen capture\n" +
                    "4) Go back to the game"
            setPadding(48, 96, 48, 48)
            textSize = 15f
            setOnClickListener { requestCapture() }
        }
        setContentView(status)
    }

    override fun onResume() {
        super.onResume()
        if (!Settings.canDrawOverlays(this)) {
            runCatching {
                startActivity(Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            }
        }
    }

    private fun requestCapture() {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), 100)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req != 100 || res != RESULT_OK || data == null) return

        startForegroundService(Intent(this, CaptureService::class.java).apply {
            action = CaptureService.ACTION_START
            putExtra("code", res)
            putExtra("data", data)
        })
        startService(Intent(this, OverlayService::class.java))

        Thread {
            Thread.sleep(1500)
            Thread {
                while (true) {
                    try {
                        val bmp = CaptureService.lastBitmap
                        if (bmp != null && CaptureService.frameReady.getAndSet(false)) {
                            AimEngine.tick(bmp)
                        }
                    } catch (e: Exception) {
                        Log.e("CarromAimDebug", "loop: " + e.toString())
                    }
                    Thread.sleep(120)
                }
            }.start()
        }.start()

        status.text = "Running. Go back to the game."
    }
}
