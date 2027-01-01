package com.aim.carrom

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.opencv.android.OpenCVLoader

/**
 * CarromAim এর প্রধান কন্ট্রোল স্ক্রিন।
 * এখান থেকে Accessibility চালু, স্ক্রিন ক্যাপচার অনুমতি, Auto-Shot এবং DEBUG লগ নিয়ন্ত্রণ করা হয়।
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "CarromAimMain"
    }

    private lateinit var tvOpenCvStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvCaptureStatus: TextView
    private lateinit var tvDebugStats: TextView
    private lateinit var btnAccessibility: Button
    private lateinit var btnToggleCapture: Button
    private lateinit var btnToggleAuto: Button
    private lateinit var btnDebug: Button

    private var openCvLoaded = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = Intent(this, CaptureService::class.java).apply {
                action = CaptureService.ACTION_START
                putExtra(CaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(CaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, startIntent)
            Toast.makeText(this, "স্ক্রিন ক্যাপচার চালু হচ্ছে — এখন গেমে ফিরে যান", Toast.LENGTH_LONG).show()
            updateStatusUi()
        } else {
            Toast.makeText(this, "স্ক্রিন ক্যাপচার অনুমতি বাতিল হয়েছে", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, "নোটিফিকেশন অনুমতি না দিলে সার্ভিস স্ট্যাটাস দেখা যাবে না", Toast.LENGTH_SHORT).show()
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val summary = intent?.getStringExtra(CaptureService.EXTRA_DEBUG_SUMMARY)
            if (!summary.isNullOrBlank()) {
                tvDebugStats.text = "Debug: $summary"
            }
            updateStatusUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOpenCvStatus = findViewById(R.id.tvOpenCvStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvCaptureStatus = findViewById(R.id.tvCaptureStatus)
        tvDebugStats = findViewById(R.id.tvDebugStats)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnToggleCapture = findViewById(R.id.btnToggleCapture)
        btnToggleAuto = findViewById(R.id.btnToggleAuto)
        btnDebug = findViewById(R.id.btnDebug)

        initOpenCv()
        requestNotificationPermissionIfNeeded()
        setupButtons()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(CaptureService.BROADCAST_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(statusReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatusUi()
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(statusReceiver)
        } catch (_: IllegalArgumentException) {
            // রিসিভার আগে থেকেই আনরেজিস্টার থাকলে উপেক্ষা করা হবে
        }
    }

    private fun initOpenCv() {
        openCvLoaded = OpenCVLoader.initLocal()
        if (openCvLoaded) {
            Log.i(TAG, "OpenCV 4.9.0 সফলভাবে লোড হয়েছে")
            tvOpenCvStatus.text = "OpenCV 4.9.0: প্রস্তুত"
            tvOpenCvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            Log.e(TAG, "OpenCV লোড করা যায়নি")
            tvOpenCvStatus.text = "OpenCV: লোড ব্যর্থ"
            tvOpenCvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun setupButtons() {
        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "তালিকা থেকে 'CarromAim Swipe Service' চালু করুন",
                Toast.LENGTH_LONG
            ).show()
        }

        btnToggleCapture.setOnClickListener {
            if (CaptureService.isRunning) {
                val stopIntent = Intent(this, CaptureService::class.java).apply {
                    action = CaptureService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
                if (!openCvLoaded) {
                    Toast.makeText(this, "OpenCV লোড হয়নি — পুনরায় চেষ্টা করুন", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
            }
        }

        btnToggleAuto.setOnClickListener {
            if (!CaptureService.isRunning) {
                Toast.makeText(this, "আগে স্ক্রিন ক্যাপচার চালু করুন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val newState = !CaptureService.isAutoEnabled
            val intent = Intent(this, CaptureService::class.java).apply {
                action = CaptureService.ACTION_SET_AUTO
                putExtra(CaptureService.EXTRA_AUTO_ENABLED, newState)
            }
            startService(intent)
            updateAutoButton(newState)
        }

        // DEBUG বাটন: বল/পকেট ডিটেকশন গণনা logcat-এ (CarromAimDebug ট্যাগ) পাঠায়
        btnDebug.setOnClickListener {
            if (!CaptureService.isRunning) {
                val msg = "DEBUG ব্যর্থ: আগে স্ক্রিন ক্যাপচার চালু করুন"
                Log.w(ShotDetector.DEBUG_TAG, msg)
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val debugIntent = Intent(this, CaptureService::class.java).apply {
                action = CaptureService.ACTION_DEBUG_DETECT
            }
            startService(debugIntent)
            Toast.makeText(
                this,
                "DEBUG স্ক্যান পাঠানো হয়েছে — logcat ট্যাগ: CarromAimDebug",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun updateStatusUi() {
        val accOn = SwipeService.isServiceConnected()
        tvAccessibilityStatus.text = if (accOn) {
            "Accessibility Service: চালু"
        } else {
            "Accessibility Service: বন্ধ"
        }
        tvAccessibilityStatus.setTextColor(
            ContextCompat.getColor(this, if (accOn) R.color.accent_green else R.color.accent_red)
        )

        val captureOn = CaptureService.isRunning
        tvCaptureStatus.text = if (captureOn) {
            "Screen Capture: চালু"
        } else {
            "Screen Capture: বন্ধ"
        }
        tvCaptureStatus.setTextColor(
            ContextCompat.getColor(this, if (captureOn) R.color.accent_green else R.color.accent_red)
        )

        btnToggleCapture.text = if (captureOn) {
            getString(R.string.btn_stop_capture)
        } else {
            getString(R.string.btn_start_capture)
        }
        btnToggleCapture.backgroundTintList = ContextCompat.getColorStateList(
            this,
            if (captureOn) R.color.accent_red else R.color.accent_green
        )

        updateAutoButton(CaptureService.isAutoEnabled)
        tvDebugStats.text = "Debug: ${CaptureService.lastDebugSummary}"
    }

    private fun updateAutoButton(enabled: Boolean) {
        btnToggleAuto.text = if (enabled) {
            getString(R.string.btn_auto_on)
        } else {
            getString(R.string.btn_auto_off)
        }
        btnToggleAuto.backgroundTintList = ContextCompat.getColorStateList(
            this,
            if (enabled) R.color.accent_green else R.color.card_dark
        )
        btnToggleAuto.setTextColor(
            ContextCompat.getColor(this, if (enabled) R.color.bg_dark else R.color.text_primary)
        )
    }
}
