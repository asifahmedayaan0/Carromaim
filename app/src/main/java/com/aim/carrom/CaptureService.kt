package com.aim.carrom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class CaptureService : Service() {

    companion object {
        const val ACTION_START = "START_CAPTURE"
        const val TAG = "CarromAimDebug"
        @Volatile var lastBitmap: Bitmap? = null
        @Volatile var appContext: Context? = null
        val frameReady = AtomicBoolean(false)
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ch = NotificationChannel("cap", "Capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            val n = Notification.Builder(this, "cap")
                .setContentTitle("CarromAim running")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .build()
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) {
            val code = intent.getIntExtra("code", -1)
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>("data")
            if (code != -1 && data != null) startProjection(code, data)
        }
        return START_STICKY
    }

    private fun startProjection(code: Int, data: Intent) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        if (projection == null) { Log.e(TAG, "projection null"); return }

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                runCatching { virtualDisplay?.release() }
                runCatching { reader?.close() }
            }
        }, null)

        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)

        reader?.setOnImageAvailableListener({ r ->
            try {
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val plane = img.planes[0]
                val buf = ByteArray(plane.buffer.remaining())
                plane.buffer.get(buf)
                val rowPadding = plane.rowStride - plane.pixelStride * img.width
                val bmpWidth = img.width + if (plane.pixelStride > 0) rowPadding / plane.pixelStride else 0
                val rawBmp = Bitmap.createBitmap(bmpWidth, img.height, Bitmap.Config.ARGB_8888)
                rawBmp.copyPixelsFromBuffer(ByteBuffer.wrap(buf))
                val bmp = if (bmpWidth == img.width) {
                    rawBmp
                } else {
                    Bitmap.createBitmap(rawBmp, 0, 0, img.width, img.height).also { rawBmp.recycle() }
                }
                lastBitmap = bmp
                frameReady.set(true)
                img.close()
            } catch (e: Exception) {
                Log.e(TAG, "frame: " + e.toString())
            }
        }, null)

        virtualDisplay = projection?.createVirtualDisplay(
            "aim", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, null
        )
        Log.d(TAG, "projection started ${w}x${h}")
    }

    override fun onDestroy() {
        runCatching { virtualDisplay?.release() }
        runCatching { projection?.stop() }
        super.onDestroy()
    }
}
