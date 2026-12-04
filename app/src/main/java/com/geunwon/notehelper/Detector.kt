package com.geunwon.notehelper

import java.nio.ByteBuffer
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 화면(축소본, RGBA)에서
 *  - 검은 구멍(움직이는 커서)과
 *  - 흰 링(노트)
 * 을 찾아, 구멍이 링 중심에 가장 가까워지는 순간 true 를 반환한다.
 * FURY(가장자리가 빨갛게 변함) 상태에서는 일정 간격으로 연타한다.
 */
class Detector {

    private class Ring(
        var x: Float, var y: Float, var w: Int, var last: Long,
        var maxW: Int, var hit: Boolean = false, var prevD: Float = 9f
    )

    private class Comp(var minX: Int, var minY: Int, var maxX: Int, var maxY: Int) {
        var count = 0
        var sx = 0L
        var sy = 0L
        val w get() = maxX - minX + 1
        val h get() = maxY - minY + 1
    }

    private val rings = ArrayList<Ring>()
    private var v = IntArray(0)
    private var s = IntArray(0)
    private var mask = BooleanArray(0)
    private var seen = BooleanArray(0)
    private var queue = IntArray(0)
    private var lastTap = 0L
    private var prevHoleT = 0L
    private var prevHoleX = 0f
    private var prevHoleY = 0f

    @Volatile var lastStatus = ""

    // 게임 화면 영역(검은 띠 제외), 캡처 프레임 기준 비율
    @Volatile var cTop = 0f
    @Volatile var cBot = 1f
    @Volatile var cLeft = 0f
    @Volatile var cRight = 1f
    private var rowMax = IntArray(0)
    private var colMax = IntArray(0)

    fun reset() {
        rings.clear()
        prevHoleT = 0L
    }

    fun process(buf: ByteBuffer, rowStride: Int, pixStride: Int, W: Int, H: Int, now: Long): Boolean {
        val n = W * H
        if (v.size != n) {
            v = IntArray(n); s = IntArray(n)
            mask = BooleanArray(n); seen = BooleanArray(n); queue = IntArray(n)
        }
        if (rowMax.size != H) rowMax = IntArray(H)
        if (colMax.size != W) colMax = IntArray(W)
        java.util.Arrays.fill(rowMax, 0); java.util.Arrays.fill(colMax, 0)

        // 1) 밝기(V), 채도(S) 계산
        for (y in 0 until H) {
            val ro = y * rowStride
            for (x in 0 until W) {
                val o = ro + x * pixStride
                val r = buf.get(o).toInt() and 0xff
                val g = buf.get(o + 1).toInt() and 0xff
                val b = buf.get(o + 2).toInt() and 0xff
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val i = y * W + x
                v[i] = mx
                s[i] = if (mx == 0) 0 else (mx - mn) * 255 / mx
                if (x > W / 4 && x < W * 3 / 4 && mx > rowMax[y]) rowMax[y] = mx
                if (y > H / 4 && y < H * 3 / 4 && mx > colMax[x]) colMax[x] = mx
            }
        }

        // 2) 검은 띠를 뺀 실제 게임 화면 영역 찾기
        var top = 0; while (top < H - 1 && rowMax[top] <= 25) top++
        var bot = H; while (bot > top + 1 && rowMax[bot - 1] <= 25) bot--
        var left = 0; while (left < W - 1 && colMax[left] <= 25) left++
        var right = W; while (right > left + 1 && colMax[right - 1] <= 25) right--
        if (bot - top < H * 0.4f) { top = 0; bot = H }
        if (right - left < W * 0.4f) { left = 0; right = W }
        cTop = top.toFloat() / H; cBot = bot.toFloat() / H
        cLeft = left.toFloat() / W; cRight = right.toFloat() / W
        val CH = (bot - top).toFloat()
        val CW = right - left

        // 가장자리 붉은기 측정 (FURY)
        val ew = max(1, (CW * 0.04f).toInt())
        var edgeR = 0L; var edgeB = 0L; var edgeN = 0
        for (y in top until bot step 2) {
            val ro = y * rowStride
            for (x in left until right) {
                if (x >= left + ew && x < right - ew) continue
                val o = ro + x * pixStride
                edgeR += buf.get(o).toInt() and 0xff
                edgeB += buf.get(o + 2).toInt() and 0xff
                edgeN++
            }
        }

        // 3) FURY 연타
        val fury = edgeN > 0 && (edgeR - edgeB) / edgeN > 20
        if (fury && Prefs.furySpam) {
            lastStatus = "FURY 연타"
            if (now - lastTap >= Prefs.furyInterval) { lastTap = now; return true }
            return false
        }

        val x0 = left + (CW * 0.08f).toInt(); val x1 = left + (CW * 0.97f).toInt()
        val y0 = top + (CH * 0.12f).toInt(); val y1 = top + (CH * 0.62f).toInt()

        // 3) 검은 구멍 찾기 (가장 큰 어두운 덩어리)
        for (i in 0 until n) mask[i] = v[i] < 50
        var holeX = -1f; var holeY = -1f; var best = 0
        for (c in comps(W, x0, y0, x1, y1)) {
            if (c.count > CH * CH * 0.0008f && c.w < CH * 0.2f && c.count > best) {
                best = c.count
                holeX = c.sx.toFloat() / c.count
                holeY = c.sy.toFloat() / c.count
            }
        }

        // 4) 흰 링 찾기 (속이 파란 타원)
        for (i in 0 until n) mask[i] = v[i] > 190 && s[i] < 80
        for (c in comps(W, x0, y0, x1, y1)) {
            val bw = c.w; val bh = c.h
            if (bw <= CH * 0.065f || bw >= CH * 0.18f) continue
            val ar = bh.toFloat() / bw
            if (ar <= 0.35f || ar >= 0.9f) continue
            val cx = c.minX + bw / 2; val cy = c.minY + bh / 2
            var sum = 0; var cnt = 0
            for (yy in max(cy - 1, 0)..min(cy + 1, H - 1))
                for (xx in max(cx - 2, 0)..min(cx + 2, W - 1)) { sum += v[yy * W + xx]; cnt++ }
            val inner = sum.toFloat() / max(cnt, 1)
            if (inner < 60f || inner > 170f) continue
            val gx = cx.toFloat(); val gy = cy.toFloat()
            var m: Ring? = null
            for (r in rings) if (kotlin.math.abs(r.x - gx) < bw * 0.3f && kotlin.math.abs(r.y - gy) < bw * 0.3f) m = r
            if (m != null) {
                m.x = gx; m.y = gy; m.w = bw; m.last = now; m.maxW = max(m.maxW, bw)
            } else {
                rings.add(Ring(gx, gy, bw, now, bw))
            }
        }
        rings.removeAll { now - it.last > 700 }

        if (holeX < 0) { lastStatus = "링 ${rings.size}개 / 구멍 없음"; prevHoleT = 0L; return false }

        // 5) 속도로 앞으로의 위치 예측(지연 보정)
        var px = holeX; var py = holeY
        if (prevHoleT != 0L && (now - prevHoleT) in 1L..150L) {
            val dt = (now - prevHoleT).toFloat()
            px += (holeX - prevHoleX) / dt * Prefs.leadMs
            py += (holeY - prevHoleY) / dt * Prefs.leadMs
        }
        prevHoleT = now; prevHoleX = holeX; prevHoleY = holeY

        // 6) 링 중심에 가장 가까워진 순간 누르기
        lastStatus = "링 ${rings.size}개 / 구멍 감지"
        for (r in rings) {
            if (r.hit || r.maxW < CH * 0.08f) continue
            val d = hypot(px - r.x, py - r.y) / r.maxW
            val pd = r.prevD
            r.prevD = d
            if (d < Prefs.hitDist && (d > pd || d < 0.1f)) {
                r.hit = true
                if (now - lastTap > 130) { lastTap = now; return true }
                return false
            }
        }
        return false
    }

    /** 8방향 연결 덩어리 찾기 (mask 사용) */
    private fun comps(W: Int, x0: Int, y0: Int, x1: Int, y1: Int): List<Comp> {
        java.util.Arrays.fill(seen, false)
        val out = ArrayList<Comp>()
        for (y in y0 until y1) for (x in x0 until x1) {
            val start = y * W + x
            if (!mask[start] || seen[start]) continue
            seen[start] = true
            var qh = 0; var qt = 0
            queue[qt++] = start
            val c = Comp(x, y, x, y)
            while (qh < qt) {
                val p = queue[qh++]
                val px = p % W; val py = p / W
                c.count++; c.sx += px; c.sy += py
                if (px < c.minX) c.minX = px
                if (px > c.maxX) c.maxX = px
                if (py < c.minY) c.minY = py
                if (py > c.maxY) c.maxY = py
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = px + dx; val ny = py + dy
                    if (nx < x0 || nx >= x1 || ny < y0 || ny >= y1) continue
                    val q = ny * W + nx
                    if (mask[q] && !seen[q]) { seen[q] = true; queue[qt++] = q }
                }
            }
            out.add(c)
        }
        return out
    }
}
