package com.geunwon.notehelper

import android.content.Context
import android.content.SharedPreferences

/** 설정값. 화면 좌표는 가로 화면 기준 비율(0~1). */
object Prefs {
    private var sp: SharedPreferences? = null

    @Volatile var btnX = 0.916f      // 누를 버튼 X 위치
    @Volatile var btnY = 0.87f       // 누를 버튼 Y 위치
    @Volatile var leadMs = 150       // 타이밍 보정(미리 누르기, ms)
    @Volatile var hitDist = 0.40f    // 판정 거리(링 너비 대비)
    @Volatile var furySpam = true    // FURY(빨간 화면) 때 연타
    @Volatile var furyInterval = 130 // 연타 간격(ms)

    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        sp = p
        btnX = p.getFloat("btnX", btnX)
        btnY = p.getFloat("btnY", btnY)
        leadMs = p.getInt("leadMs2", leadMs)
        hitDist = p.getFloat("hitDist2", hitDist)
        furySpam = p.getBoolean("furySpam", furySpam)
        furyInterval = p.getInt("furyInterval", furyInterval)
    }

    fun save() {
        sp?.edit()
            ?.putFloat("btnX", btnX)
            ?.putFloat("btnY", btnY)
            ?.putInt("leadMs2", leadMs)
            ?.putFloat("hitDist2", hitDist)
            ?.putBoolean("furySpam", furySpam)
            ?.putInt("furyInterval", furyInterval)
            ?.apply()
    }
}
