package com.aim.carrom

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class OverlayService : Service() {

    companion object {
        const val TAG = "CarromAimDebug"
        @Volatile var instance: OverlayService? = null
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var panel: View? = null
    private var aimLayer: View? = null
    private var statusView: TextView? = null

    var autoLine = true
    var autoPlay = false
    var debug = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showPanel()
        startAimLoop()
        return START_STICKY
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        if (panel != null) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xCC101014.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        root.addView(TextView(this).apply {
            text = "CarromAim"
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        root.addView(makeSwitch("Auto Line", autoLine) { autoLine = it })
        root.addView(makeSwitch("Auto Play", autoPlay) { autoPlay = it })
        root.addView(makeSwitch("DEBUG", debug) { debug = it })

        val st = TextView(this).apply {
            text = "idle"
            setTextColor(0xFF8FE388.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        root.addView(st)
        statusView = st

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12); y = dp(120)
        }

        panel = root
        wm.addView(root, params)

        root.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { v.x = params.x.toFloat(); v.y = params.y.toFloat(); true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (v.x + ev.rawX - ev.x).toInt()
                    params.y = (v.y + ev.rawY - ev.y).toInt()
                    wm.updateViewLayout(root, params); true
                }
                else -> false
            }
        }
    }

    private fun makeSwitch(label: String, init: Boolean, onChange: (Boolean) -> Unit): View =
        Switch(this).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            isChecked = init
            setOnCheckedChangeListener { _, b -> onChange(b) }
        }

    fun showAimLine(x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        handler.post {
            if (!autoLine) { hideAimLine(); return@post }
            if (aimLayer == null) {
                val v = AimLineView(this)
                val p = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    if (Build.VERSION.SDK_INT >= 26)
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    else WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                )
                wm.addView(v, p)
                aimLayer = v
            }
            (aimLayer as AimLineView).setLine(x1, y1, x2, y2, color)
        }
    }

    fun hideAimLine() {
        handler.post {
            (aimLayer as? AimLineView)?.setLine(0f, 0f, 0f, 0f, 0)
        }
    }

    private fun startAimLoop() {
        handler.post(object : Runnable {
            override fun run() {
                try {
                    AimEngine.enabled = autoPlay
                    statusView?.text = AimEngine.status
                } catch (e: Exception) {
                    Log.e(TAG, e.toString())
                }
                handler.postDelayed(this, 300)
            }
        })
    }

    inner class AimLineView(ctx: android.content.Context) : View(ctx) {
        private var x1 = 0f; private var y1 = 0f
        private var x2 = 0f; private var y2 = 0f
        private var c = 0

        fun setLine(a: Float, b: Float, cc: Float, d: Float, color: Int) {
            x1 = a; y1 = b; x2 = cc; y2 = d; c = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (c == 0) return
            val p = Paint().apply {
                color = c
                strokeWidth = 5f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            canvas.drawLine(x1, y1, x2, y2, p)
            canvas.drawCircle(x2, y2, 18f, Paint().apply {
                color = c; style = Paint.Style.FILL
            })
        }
    }

    override fun onDestroy() {
        panel?.let { runCatching { wm.removeView(it) } }
        aimLayer?.let { runCatching { wm.removeView(it) } }
        instance = null
        super.onDestroy()
    }
}
