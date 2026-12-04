package com.geunwon.notehelper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import kotlin.math.abs

/** 접근성 서비스: 실제 터치를 대신 해주고, 화면에 ON/OFF 버튼을 띄운다. */
class TapService : AccessibilityService() {

    companion object {
        @Volatile var instance: TapService? = null
        @Volatile var autoOn = false
    }

    private var overlay: TextView? = null
    private lateinit var wm: WindowManager

    override fun onServiceConnected() {
        Prefs.init(this)
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        autoOn = false
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun screen(): Point {
        val p = Point()
        wm.defaultDisplay.getRealSize(p)
        return p
    }

    fun tapButton() {
        val sz = screen()
        // 가로 화면 기준 좌표
        val wLong = maxOf(sz.x, sz.y).toFloat()
        val hShort = minOf(sz.x, sz.y).toFloat()
        // 검은 띠를 뺀 게임 화면 안에서의 위치로 변환
        val d = CaptureService.detector
        val x = (d.cLeft + Prefs.btnX * (d.cRight - d.cLeft)) * wLong
        val y = (d.cTop + Prefs.btnY * (d.cBot - d.cTop)) * hShort
        tap(x, y)
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 30))
            .build()
        dispatchGesture(g, null, null)
    }

    fun refreshOverlay() {
        overlay?.post {
            val o = overlay ?: return@post
            val running = CaptureService.running
            o.text = when {
                !running -> "감지 꺼짐"
                autoOn -> "자동 ON"
                else -> "자동 OFF"
            }
            o.setBackgroundColor(if (autoOn && running) Color.rgb(46, 160, 67) else Color.rgb(230, 120, 20))
        }
    }

    fun showStatus(msg: String) {
        overlay?.post {
            val o = overlay ?: return@post
            if (autoOn && CaptureService.running) o.text = "자동 ON\n$msg"
        }
    }

    private fun addOverlay() {
        val tv = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(36, 24, 36, 24)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = (minOf(screen().x, screen().y) * 0.72f).toInt()
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - downX).toInt()
                    lp.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(tv, lp)
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.rawX - downX) < 15 && abs(e.rawY - downY) < 15) {
                        autoOn = !autoOn
                        refreshOverlay()
                    }
                }
            }
            true
        }
        wm.addView(tv, lp)
        overlay = tv
        refreshOverlay()
    }
}
