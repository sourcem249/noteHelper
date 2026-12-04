package com.geunwon.notehelper

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private val reqCapture = 100
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        fun text(s: String, size: Float = 16f) = TextView(this).apply {
            text = s; textSize = size; setPadding(0, 16, 0, 16)
        }.also { col.addView(it) }
        fun button(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s; textSize = 18f; minHeight = 160
            setOnClickListener { onClick() }
        }.also { col.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        fun slider(label: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit, fmt: (Int) -> String) {
            val t = text("$label: ${fmt(get())}")
            val sb = SeekBar(this).apply {
                this.max = max - min
                progress = get() - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        set(p + min); t.text = "$label: ${fmt(p + min)}"; Prefs.save()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            col.addView(sb)
        }

        text("노트 도우미", 26f)
        status = text("")

        button("① 접근성 설정 열기 (노트 도우미 켜기)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("② 화면 감지 시작") {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), reqCapture)
        }
        button("감지 중지") {
            startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            col.postDelayed({ updateStatus() }, 300)
        }

        text("③ 게임에서 화면 왼쪽에 뜨는 [자동 OFF] 버튼을 누르면 [자동 ON]이 되고, 흰 노트에 맞춰 오른쪽 아래 버튼을 대신 눌러요. 다시 누르면 꺼져요. 버튼은 끌어서 옮길 수 있어요.")

        text("— 세부 조정 —", 18f)
        slider("누를 위치 가로(%)", 50, 100, { (Prefs.btnX * 100).toInt() }, { Prefs.btnX = it / 100f }) { "$it%" }
        slider("누를 위치 세로(%)", 50, 100, { (Prefs.btnY * 100).toInt() }, { Prefs.btnY = it / 100f }) { "$it%" }
        slider("타이밍 (늦으면 올리고, 빠르면 내리기)", 0, 400, { Prefs.leadMs }, { Prefs.leadMs = it }) { "${it}ms 일찍" }
        slider("판정 범위", 10, 60, { (Prefs.hitDist * 100).toInt() }, { Prefs.hitDist = it / 100f }) { "$it" }
        slider("FURY 연타 간격", 60, 300, { Prefs.furyInterval }, { Prefs.furyInterval = it }) { "${it}ms" }
        val sw = Switch(this).apply {
            text = "FURY(화면이 빨개질 때) 자동 연타"
            textSize = 16f
            isChecked = Prefs.furySpam
            setOnCheckedChangeListener { _, c -> Prefs.furySpam = c; Prefs.save() }
        }
        col.addView(sw)
        text("※ 자동 입력은 게임 약관에 따라 제재될 수 있어요. 본인 책임 하에 사용해 주세요.", 13f)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val a = if (TapService.instance != null) "✅ 접근성 켜짐" else "❌ 접근성 꺼짐 (①번 먼저)"
        val c = if (CaptureService.running) "✅ 화면 감지 중" else "❌ 화면 감지 꺼짐 (②번)"
        status.text = "$a\n$c"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_CODE, resultCode)
                .putExtra(CaptureService.EXTRA_DATA, data)
            startForegroundService(i)
            status.postDelayed({ updateStatus() }, 500)
        }
    }
}
