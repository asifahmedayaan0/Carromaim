package com.aim.carrom

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MediaProjection ব্যবহার করে স্ক্রিন ক্যাপচার করে, ShotDetector দিয়ে বল/পকেট শনাক্ত করে
 * এবং Auto-Shot চালু থাকলে AimEngine + SwipeService এর মাধ্যমে শট খেলে।
 */
class CaptureService : Service() {

    companion object {
        private const val TAG = "CarromAimCapture"
        private const val CHANNEL_ID = "carrom_aim_capture_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.aim.carrom.ACTION_START"
        const val ACTION_STOP = "com.aim.carrom.ACTION_STOP"
        const val ACTION_SET_AUTO = "com.aim.carrom.ACTION_SET_AUTO"
        const val ACTION_DEBUG_DETECT = "com.aim.carrom.ACTION_DEBUG_DETECT"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_AUTO_ENABLED = "extra_auto_enabled"

        const val BROADCAST_STATUS = "com.aim.carrom.BROADCAST_STATUS"
        const val EXTRA_DEBUG_SUMMARY = "extra_debug_summary"
        const val EXTRA_IS_RUNNING = "extra_is_running"

        private const val SHOT_COOLDOWN_MS = 3800L
        private const val FRAME_INTERVAL_MS = 350L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isAutoEnabled: Boolean = false
            private set

        @Volatile
        var lastDebugSummary: String = "white=0 | color=0 | pocket=0 | striker=none"
            private set
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private val shotDetector = ShotDetector()
    private val aimEngine = AimEngine()

    private val debugOneShotPending = AtomicBoolean(false)
    private var lastFrameProcessMs = 0L
    private var lastShotTimeMs = 0L
    private var screenWidth = 1080
    private var screenHeight = 2400
    private var screenDensity = 420

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            super.onStop()
            Log.i(TAG, "MediaProjection বন্ধ হয়েছে")
            stopCaptureInternal()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        updateScreenMetrics()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    startForegroundWithProjectionType()
                    startCapture(resultCode, resultData)
                } else {
                    Log.e(TAG, "বৈধ MediaProjection অনুমতি পাওয়া যায়নি")
                    stopSelf()
                }
            }

            ACTION_SET_AUTO -> {
                isAutoEnabled = intent.getBooleanExtra(EXTRA_AUTO_ENABLED, false)
                Log.i(TAG, "Auto-Shot অবস্থা: $isAutoEnabled")
                broadcastStatus()
            }

            ACTION_DEBUG_DETECT -> {
                if (isRunning) {
                    debugOneShotPending.set(true)
                    Log.i(ShotDetector.DEBUG_TAG, "DEBUG অনুরোধ গৃহীত — পরবর্তী ফ্রেম বিশ্লেষণ করা হবে...")
                } else {
                    Log.w(ShotDetector.DEBUG_TAG, "DEBUG ব্যর্থ: স্ক্রিন ক্যাপচার এখনো চালু নয়")
                }
            }

            ACTION_STOP -> {
                stopCaptureInternal()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopCaptureInternal()
        super.onDestroy()
    }

    private fun startForegroundWithProjectionType() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        if (isRunning) {
            Log.i(TAG, "ক্যাপচার ইতিমধ্যে চালু আছে")
            return
        }
        updateScreenMetrics()

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, data)
        if (projection == null) {
            Log.e(TAG, "MediaProjection তৈরি করা যায়নি")
            stopSelf()
            return
        }

        captureThread = HandlerThread("CarromAimCaptureThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        mediaProjection = projection
        projection.registerCallback(projectionCallback, captureHandler)

        val reader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            2
        )
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "CarromAimVirtualDisplay",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )

        reader.setOnImageAvailableListener({ r ->
            processNextImage(r)
        }, captureHandler)

        isRunning = true
        Log.i(TAG, "স্ক্রিন ক্যাপচার শুরু হয়েছে: ${screenWidth}x${screenHeight} @${screenDensity}dpi")
        broadcastStatus()
    }

    private fun processNextImage(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return

        try {
            val now = System.currentTimeMillis()
            val forceDebug = debugOneShotPending.compareAndSet(true, false)
            if (!forceDebug && (!isAutoEnabled || now - lastFrameProcessMs < FRAME_INTERVAL_MS)) {
                return
            }
            lastFrameProcessMs = now

            val bitmap = imageToBitmap(image) ?: return
            try {
                val result = shotDetector.detect(bitmap, verboseLog = forceDebug)
                lastDebugSummary = result.debugSummary()
                if (forceDebug) {
                    broadcastStatus()
                }

                if (isAutoEnabled && now - lastShotTimeMs >= SHOT_COOLDOWN_MS) {
                    val swipeService = SwipeService.instance
                    if (swipeService == null) {
                        Log.w(TAG, "Auto-Shot অপেক্ষায়: AccessibilityService সংযুক্ত নয়")
                        return
                    }
                    val plan = aimEngine.computeBestShot(result)
                    if (plan != null) {
                        lastShotTimeMs = now
                        Log.i(
                            ShotDetector.DEBUG_TAG,
                            "SHOT => start=(${plan.strikerStartX.toInt()},${plan.strikerStartY.toInt()}) " +
                                "dragEnd=(${plan.dragEndX.toInt()},${plan.dragEndY.toInt()}) " +
                                "target=(${plan.targetBall.x.toInt()},${plan.targetBall.y.toInt()},${plan.targetBall.kind}) " +
                                "pocket=(${plan.pocket.x.toInt()},${plan.pocket.y.toInt()}) " +
                                "power=%.2f score=%.2f".format(plan.power, plan.score)
                        )
                        swipeService.performSwipe(
                            startX = plan.strikerStartX,
                            startY = plan.strikerStartY,
                            endX = plan.dragEndX,
                            endY = plan.dragEndY,
                            durationMs = (260L + (plan.power * 220f).toLong())
                        )
                    } else if (forceDebug) {
                        Log.i(ShotDetector.DEBUG_TAG, "কোনো পরিষ্কার শট পাওয়া যায়নি")
                    }
                }
            } finally {
                bitmap.recycle()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "ফ্রেম বিশ্লেষণে ত্রুটি: ${t.message}", t)
        } finally {
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val paddedWidth = image.width + if (pixelStride > 0) rowPadding / pixelStride else 0
        val tempBitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        tempBitmap.copyPixelsFromBuffer(buffer)

        return if (paddedWidth == image.width) {
            tempBitmap
        } else {
            val cropped = Bitmap.createBitmap(tempBitmap, 0, 0, image.width, image.height)
            tempBitmap.recycle()
            cropped
        }
    }

    private fun updateScreenMetrics() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels.coerceAtLeast(320)
        screenHeight = metrics.heightPixels.coerceAtLeast(480)
        screenDensity = metrics.densityDpi.coerceAtLeast(120)
    }

    private fun stopCaptureInternal() {
        isRunning = false
        isAutoEnabled = false
        debugOneShotPending.set(false)

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            virtualDisplay?.release()
            imageReader?.close()
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "ক্যাপচার রিসোর্স মুক্ত করার সময় সতর্কতা: ${e.message}")
        } finally {
            virtualDisplay = null
            imageReader = null
            mediaProjection = null
        }

        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null

        broadcastStatus()
    }

    private fun broadcastStatus() {
        val intent = Intent(BROADCAST_STATUS).apply {
            setPackage(packageName)
            putExtra(EXTRA_IS_RUNNING, isRunning)
            putExtra(EXTRA_DEBUG_SUMMARY, lastDebugSummary)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
