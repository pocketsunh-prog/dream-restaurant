package com.dreamrestaurant.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.dreamrestaurant.core.GameState
import com.dreamrestaurant.sim.Sidewalk
import com.dreamrestaurant.sim.tileAt
import kotlin.math.max
import kotlin.math.min

/**
 * 地面（磁磚／木地板／騎樓／柏油路）與牆面的美術。
 *
 * 地面跟以前一樣是「離屏烘焙一張圖」，但改成 2 倍取樣（ART_SS）並加上：
 * 木紋拼板、和紙纖維點、磁磚倒角、牆腳環境光遮蔽（AO）、燈下暖色光池、
 * 騎樓地磚與路緣石、柏油路與車道線。
 */

/** 固定雜訊（與 GameScreen 的 texHash 同一組常數）。 */
internal fun artHash(n: Int): Int {
    var h = n
    h = h xor (h ushr 16)
    h *= 0x7feb352d
    h = h xor (h ushr 15)
    h *= 0x846ca68b.toInt()
    h = h xor (h ushr 16)
    return h
}

internal fun artUnit(i: Int, salt: Int): Float {
    val h = artHash(i * 374761393 + salt * 668265263)
    return ((h ushr 8) and 0xFFFFFF) / 16777216f
}

class GroundImage(
    val key: String,
    val image: ImageBitmap,
    val ox: Float,
    val oy: Float,
    val w: Float,
    val h: Float,
)

object GroundArt {
    private var cache: GroundImage? = null

    fun clear() { cache = null }

    private fun groundKey(state: GameState): String {
        val l = state.layout
        val lamps = StringBuilder()
        for (it in l.items) {
            when (it.typeId) {
                "ceiling_lamp", "lantern_row", "neon_sign" -> lamps.append(it.typeId).append('@')
                    .append(it.x).append(',').append(it.y).append(';')
            }
        }
        return "${l.gridW}x${l.gridH}|${state.settings.floorColor}|${l.tiles.joinToString("")}|${l.sidewalk.y},${l.sidewalk.x0},${l.sidewalk.x1}|$lamps"
    }

    fun ground(state: GameState): GroundImage {
        val key = groundKey(state)
        val hit = cache
        if (hit != null && hit.key == key) return hit
        val made = bake(state, key)
        cache = made
        return made
    }

    /* ------------------------------------------------------------ 烘焙 */

    private fun bake(state: GameState, key: String): GroundImage {
        val l = state.layout
        val gw = l.gridW
        val gh = l.gridH
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        fun acc(x: Float, y: Float) {
            val p = Iso.at(x, y)
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (l.tiles.getOrNull(y * gw + x) == "void") continue
                acc(x - 0.5f, y - 0.5f)
                acc(x + 0.5f, y - 0.5f)
                acc(x + 0.5f, y + 0.5f)
                acc(x - 0.5f, y + 0.5f)
            }
        }
        val lane = l.sidewalk
        val laneY = lane.y.toFloat()
        acc(lane.x0 - 1.2f, laneY - 1.1f)
        acc(lane.x1 + 1.2f, laneY - 1.1f)
        acc(lane.x1 + 1.2f, laneY + 2.8f)
        acc(lane.x0 - 1.2f, laneY + 2.8f)
        if (minX > maxX) {
            minX = 0f; maxX = 1f; minY = 0f; maxY = 1f
        }

        val ox = minX - 6f
        val oy = minY - 6f
        val w = (maxX - minX).toInt() + 13
        val h = (maxY - minY).toInt() + 13
        val bw = max(1, (w * ART_SS).toInt())
        val bh = max(1, (h * ART_SS).toInt())
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.scale(ART_SS, ART_SS)
        cv.translate(-ox, -oy)
        val pen = Pen(cv)

        paintRoadAndSidewalk(pen, lane)

        val floor = Pal.parse(state.settings.floorColor, 0xFF8C6A44.toInt())
        for (sum in 0..(gw + gh - 2)) {
            val x0 = max(0, sum - (gh - 1))
            val x1 = min(gw - 1, sum)
            for (x in x0..x1) {
                val y = sum - x
                val tile = l.tiles.getOrNull(y * gw + x) ?: continue
                if (tile == "wall" || tile == "void") continue
                paintTile(pen, l, x, y, tile, floor)
            }
        }

        // 牆腳、牆面與外面的環境光遮蔽
        paintAmbientOcclusion(pen, l)
        // 燈下暖色光池
        paintLightPools(pen, state)

        return GroundImage(key, bmp.asImageBitmap(), ox, oy, w.toFloat(), h.toFloat())
    }

    /* ------------------------------------------------------------ 磁磚 */

    private fun tileBase(tile: String, floor: Int, x: Int, y: Int): Int {
        val h = artHash(x * 73856093 xor y * 19349663)
        val vary = 1f + (((h ushr 9) and 255) / 255f - 0.5f) * 0.07f
        return when (tile) {
            "kitchen" -> Pal.shade(0xFF3E4658.toInt(), vary)
            "restroom" -> Pal.shade(0xFF566175.toInt(), vary)
            "pass" -> Pal.shade(0xFF6A4E2D.toInt(), vary)
            "door" -> Pal.shade(0xFF96703F.toInt(), vary)
            else -> Pal.shade(if ((x + y) and 1 == 0) floor else Pal.shade(floor, 0.93f), vary)
        }
    }

    private fun paintTile(pen: Pen, l: com.dreamrestaurant.sim.Layout, x: Int, y: Int, tile: String, floor: Int) {
        val cx = Iso.ORIGIN_X + (x - y) * Iso.HALF_W
        val cy = Iso.ORIGIN_Y + (x + y) * Iso.HALF_H
        val base = tileBase(tile, floor, x, y)
        val black = 0xFF000000.toInt()

        pen.fillPoly(
            floatArrayOf(cx, cy - 16f, cx + 32f, cy, cx, cy + 16f, cx - 32f, cy), base
        )

        when (tile) {
            "kitchen", "restroom" -> subtiles(pen, x, y, cx, cy, base, tile == "kitchen")
            "pass" -> planks(pen, x, y, cx, cy, base, 0.5f, dark = true)
            "door" -> planks(pen, x, y, cx, cy, base, 0.5f, dark = false)
            else -> {
                planks(pen, x, y, cx, cy, base, 0.34f, dark = false)
                // 和紙纖維：固定位置的小亮點／暗點
                for (i in 0 until 3) {
                    val h = artHash(x * 7919 + y * 104729 + i * 31)
                    val u = ((h ushr 4) and 255) / 255f
                    val v = ((h ushr 13) and 255) / 255f
                    val px = cx + (u - v) * 28f
                    val py = cy + (u + v - 1f) * 14f
                    pen.fillCircle(px, py, 0.8f + 0.6f * ((h ushr 22) and 7) / 7f, if (i == 0) Pal.hi(base, 0.16f) else Pal.lo(base, 0.18f))
                }
            }
        }

        // 外框溝縫
        pen.strokePoly(floatArrayOf(cx, cy - 16f, cx + 32f, cy, cx, cy + 16f, cx - 32f, cy), Pal.alpha(black, 0.36f), 1.3f)
        // 倒角：上方兩邊受光、下方兩邊背光
        pen.line(cx, cy - 16f, cx + 32f, cy, Pal.hi(base, 0.16f), 1.1f)
        pen.line(cx, cy - 16f, cx - 32f, cy, Pal.hi(base, 0.10f), 1.1f)
        pen.line(cx - 32f, cy, cx, cy + 16f, Pal.alpha(black, 0.20f), 1.3f)
        pen.line(cx + 32f, cy, cx, cy + 16f, Pal.alpha(black, 0.28f), 1.3f)

        when (tile) {
            "kitchen", "restroom" -> {
                // 不鏽鋼／濕磁磚反光
                pen.line(cx - 14f, cy - 2f, cx - 2f, cy - 8f, Pal.alpha(0xFFFFFFFF.toInt(), 0.10f), 2f)
                pen.line(cx + 4f, cy + 3f, cx + 14f, cy - 2f, Pal.alpha(0xFFFFFFFF.toInt(), 0.06f), 1.4f)
            }
            "door" -> {
                // 門墊：內縮的深色菱形 + 金邊
                val k = 0.62f
                pen.fillPoly(
                    floatArrayOf(cx, cy - 16f * k, cx + 32f * k, cy, cx, cy + 16f * k, cx - 32f * k, cy),
                    Pal.lo(base, 0.28f)
                )
                pen.strokePoly(
                    floatArrayOf(cx, cy - 16f * k + 2f, cx + 32f * k - 4f, cy, cx, cy + 16f * k - 2f, cx - 32f * k + 4f, cy),
                    Pal.mix(Pal.LAMP_MD, base, 0.35f), 1.3f
                )
            }
        }

        if (tile == "door") {
            // 門口地磚稍微提亮，像被外面的光照到
            pen.fillPoly(floatArrayOf(cx, cy - 16f, cx + 32f, cy, cx, cy + 16f, cx - 32f, cy), Pal.alpha(0xFFFFE0A8.toInt(), 0.06f))
        }
    }

    /** 拼板木紋：沿 x 軸方向切成 n 條，每條略有明暗差、接縫與短木紋。 */
    private fun planks(pen: Pen, x: Int, y: Int, cx: Float, cy: Float, base: Int, n: Float, dark: Boolean) {
        val strips = Math.round(1f / n)
        val black = 0xFF000000.toInt()
        // 每條木板（k 由北到南）
        for (i in 0 until strips) {
            val k0 = i * n
            val k1 = k0 + n
            val h = artHash(x * 251 + y * 733 + i * 97)
            val tone = 1f + (((h ushr 6) and 255) / 255f - 0.5f) * 0.10f
            val col = if ((i + x + y) and 1 == 0) Pal.shade(base, tone) else Pal.shade(base, tone * 0.96f)
            // 四角：k 由北邊往南邊
            val a = V(cx - 32f, cy + (k0 - 0.5f) * 32f)
            val b = V(cx, cy - 16f + k0 * 32f)
            val c2 = V(cx, cy - 16f + k1 * 32f)
            val d = V(cx - 32f, cy + (k1 - 0.5f) * 32f)
            pen.fillPoly(pts4(a, b, c2, d), col)
            // 接縫
            pen.line(b.x, b.y, c2.x, c2.y, Pal.alpha(black, if (dark) 0.34f else 0.24f), 1.0f)
            // 短木紋
            for (g in 0 until 2) {
                val hh = artHash(h xor (g * 7919 + 13))
                val u0 = 0.12f + (((hh ushr 5) and 63) / 63f) * 0.5f
                val u1 = (u0 + 0.18f + (((hh ushr 12) and 63) / 63f) * 0.3f).coerceAtMost(0.92f)
                val kk = k0 + n * (0.3f + 0.4f * (((hh ushr 18) and 31) / 31f))
                val x0 = cx + u0 * 64f - 32f
                val y0 = cy - 16f + (u0 + kk) * 32f
                val x1 = cx + u1 * 64f - 32f
                val y1 = cy - 16f + (u1 + kk) * 32f
                pen.line(x0, y0, x1, y1, if (((hh ushr 4) and 1) == 0) Pal.hi(col, 0.14f) else Pal.lo(col, 0.2f), 1.0f)
            }
        }
        // 木紋節點
        if (artUnit(x * 31 + y * 17, 3) < 0.18f) {
            val kx = cx + (artUnit(x + y, 5) - 0.5f) * 28f
            val ky = cy + (artUnit(x - y, 7) - 0.5f) * 12f
            pen.fillOval(kx, ky, 2.4f, 1.2f, Pal.lo(base, 0.3f))
            pen.fillOval(kx, ky, 1.1f, 0.6f, Pal.hi(base, 0.12f))
        }
    }

    /** 廚房／廁所的小磁磚：每格再切 2×2，交錯明暗＋溝縫。 */
    private fun subtiles(pen: Pen, x: Int, y: Int, cx: Float, cy: Float, base: Int, kitchen: Boolean) {
        val black = 0xFF000000.toInt()
        val n = 2
        for (j in 0 until n) {
            for (i in 0 until n) {
                // 子磁磚在 (u,v) 的範圍 [i/n,(i+1)/n] x [j/n,(j+1)/n]
                fun P(u: Float, v: Float) = V(cx + (u - v) * 32f, cy - 16f + (u + v) * 16f)
                val a = P(i / 2f, j / 2f)
                val b = P((i + 1) / 2f, j / 2f)
                val c2 = P((i + 1) / 2f, (j + 1) / 2f)
                val d = P(i / 2f, (j + 1) / 2f)
                val tone = if ((i + j + x + y) and 1 == 0) 1.08f else 0.93f
                val col = Pal.shade(base, tone)
                val h = artHash(x * 911 + y * 577 + i * 13 + j * 7)
                pen.fillPoly(pts4(a, b, c2, d), Pal.shade(col, 1f + (((h ushr 8) and 31) / 31f - 0.5f) * 0.05f))
                pen.strokePoly(pts4(a, b, c2, d), Pal.alpha(black, 0.30f), 0.9f)
                pen.line(a.x, a.y, b.x, b.y, Pal.hi(col, 0.2f), 0.9f)
                pen.line(a.x, a.y, d.x, d.y, Pal.hi(col, 0.12f), 0.9f)
                if (kitchen && (i + j) == 0 && (x + y) and 1 == 0) {
                    pen.fillPoly(pts4(a, b, c2, d), Pal.alpha(black, 0.30f))
                }
            }
        }
    }

    /* ------------------------------------------------------------ 騎樓與馬路 */

    private fun paintRoadAndSidewalk(pen: Pen, lane: Sidewalk) {
        val ly = lane.y.toFloat()
        val x0 = (lane.x0 - 1).toFloat()
        val x1 = (lane.x1 + 1).toFloat()
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()

        fun polyAt(ya: Float, yb: Float, a: Float = x0, b: Float = x1): FloatArray {
            val p0 = Iso.at(a, ya); val p1 = Iso.at(b, ya); val p2 = Iso.at(b, yb); val p3 = Iso.at(a, yb)
            return floatArrayOf(p0.x, p0.y, p1.x, p1.y, p2.x, p2.y, p3.x, p3.y)
        }

        // 柏油路（比騎樓暗）
        pen.fillPoly(polyAt(ly + 1f, ly + 2.8f), 0xFF2A2B33.toInt())
        pen.fillPolyGrad(polyAt(ly + 1f, ly + 2.8f), 0f, Iso.at(0f, ly + 1f).y, 0f, Iso.at(0f, ly + 2.8f).y, 0xFF33353F.toInt(), 0xFF23242B.toInt())
        // 柏油顆粒
        for (i in 0 until 340) {
            val u = artUnit(i, 15)
            val v = artUnit(i, 16)
            val p = Iso.at(x0 + u * (x1 - x0), ly + 1.05f + v * 1.7f)
            pen.fillCircle(p.x, p.y, 0.5f + v * 1.2f, if (u < 0.5f) Pal.alpha(black, 0.25f) else Pal.alpha(0xFF9AA6C0.toInt(), 0.10f))
        }
        // 車道虛線（靠路中央）
        val dashY = ly + 1.95f
        var dx = x0 + 0.2f
        while (dx < x1 - 0.6f) {
            val a = Iso.at(dx, dashY)
            val b = Iso.at(dx + 0.55f, dashY)
            pen.line(a.x, a.y, b.x, b.y, Pal.alpha(0xFFE8DFC0.toInt(), 0.32f), 3.2f)
            dx += 1.5f
        }

        // 騎樓底（暖色鋪面）
        pen.fillPoly(polyAt(ly - 1f, ly + 1f), Pal.PAVE)
        pen.fillPolyGrad(polyAt(ly - 1f, ly + 1f), 0f, Iso.at(0f, ly - 1f).y, 0f, Iso.at(0f, ly + 1f).y, 0xFF4E4433.toInt(), 0xFF3A3226.toInt())

        // 騎樓地磚：0.5 格見方的磚，交錯明暗
        val step = 0.5f
        var gx = x0
        var ix = 0
        while (gx < x1 - 0.01f) {
            var gy = ly - 1f
            var iy = 0
            while (gy < ly + 1f - 0.01f) {
                val xa = max(gx, x0); val xb = min(gx + step, x1)
                val ya = gy; val yb = min(gy + step, ly + 1f)
                val tone = if ((ix + iy) and 1 == 0) 1.06f else 0.93f
                val col = Pal.shade(if ((ix + iy) and 1 == 0) 0xFF473D2E.toInt() else 0xFF3E3528.toInt(), tone)
                val a = Iso.at(xa, ya); val b = Iso.at(xb, ya); val c2 = Iso.at(xb, yb); val d = Iso.at(xa, yb)
                pen.fillPoly(floatArrayOf(a.x, a.y, b.x, b.y, c2.x, c2.y, d.x, d.y), col)
                // 磚縫
                pen.line(a.x, a.y, b.x, b.y, Pal.alpha(0xFF231D14.toInt(), 0.55f), 0.9f)
                pen.line(a.x, a.y, d.x, d.y, Pal.alpha(0xFF231D14.toInt(), 0.55f), 0.9f)
                // 每塊磚的一點高光
                pen.line(a.x + 2f, a.y + 1.2f, (a.x + b.x) / 2f, (a.y + b.y) / 2f, Pal.alpha(0xFFB9A98A.toInt(), 0.13f), 1f)
                gy += step
                iy++
            }
            gx += step
            ix++
        }

        // 路緣石（靠馬路一側）：上亮下暗的立體邊
        val ra = Iso.at(x0, ly + 1f); val rb = Iso.at(x1, ly + 1f)
        pen.line(ra.x, ra.y, rb.x, rb.y, 0xFF1A1712.toInt(), 4.2f)
        pen.line(ra.x, ra.y - 1.4f, rb.x, rb.y - 1.4f, 0xFF8A7A62.toInt(), 1.6f)
        pen.line(ra.x, ra.y + 1.2f, rb.x, rb.y + 1.2f, 0xFF2A251D.toInt(), 1.4f)
        // 路緣石分節
        var sx = x0
        var si = 0
        while (sx <= x1 + 0.01f) {
            val p = Iso.at(sx, ly + 1f)
            pen.line(p.x, p.y - 1.6f, p.x, p.y + 1.6f, Pal.alpha(black, 0.5f), 1.0f)
            sx += 0.75f
            si++
        }
        // 騎樓裡側（靠店面）的陰影
        val ba = Iso.at(x0, ly - 1f); val bb = Iso.at(x1, ly - 1f)
        pen.line(ba.x, ba.y, bb.x, bb.y, Pal.alpha(black, 0.42f), 3.4f)
        pen.line(ba.x, ba.y + 2.2f, bb.x, bb.y + 2.2f, Pal.alpha(black, 0.18f), 4f)

        // 少數磚上的小水漬／落葉
        for (i in 0 until 14) {
            val u = artUnit(i, 21); val v = artUnit(i, 22)
            val p = Iso.at(x0 + u * (x1 - x0), ly - 0.8f + v * 1.6f)
            if (i % 3 == 0) {
                pen.fillOval(p.x, p.y, 3.2f, 1.3f, Pal.alpha(0xFF8FC8E8.toInt(), 0.20f))
            } else {
                pen.fillOval(p.x, p.y, 1.6f, 0.9f, Pal.alpha(0xFF7A5A2A.toInt(), 0.35f))
            }
        }
    }

    /* ------------------------------------------------------------ 環境光遮蔽 */

    private fun paintAmbientOcclusion(pen: Pen, l: com.dreamrestaurant.sim.Layout) {
        val gw = l.gridW
        val gh = l.gridH
        val dark = 0xCC0E0906.toInt()
        val clear = 0x000E0906
        fun strip(ax: Float, ay: Float, bx: Float, by: Float, dx: Float, dy: Float) {
            val a = V(ax, ay); val b = V(bx, by)
            val c = V(bx + dx, by + dy); val d = V(ax + dx, ay + dy)
            pen.fillPolyGrad(
                pts4(a, b, c, d),
                (a.x + b.x) / 2f, (a.y + b.y) / 2f,
                (c.x + d.x) / 2f, (c.y + d.y) / 2f, dark, clear
            )
        }
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val tile = l.tiles.getOrNull(y * gw + x) ?: continue
                if (tile == "wall" || tile == "void") continue
                val cx = Iso.ORIGIN_X + (x - y) * Iso.HALF_W
                val cy = Iso.ORIGIN_Y + (x + y) * Iso.HALF_H
                val wallW = tileAt(l, x - 1, y) == "wall"
                val wallN = tileAt(l, x, y - 1) == "wall"
                val wallE = tileAt(l, x + 1, y) == "wall"
                val wallS = tileAt(l, x, y + 1) == "wall"
                // 每條邊往格子中心內縮約 15px；靠牆那側最暗、往內淡出
                if (wallW) strip(cx - 2f, cy - 14.5f, cx - 30f, cy - 0.5f, 14f, 7f)
                if (wallN) strip(cx + 2f, cy - 14.5f, cx + 30f, cy - 0.5f, -14f, 7f)
                if (wallE) strip(cx + 30f, cy + 0.5f, cx + 2f, cy + 14.5f, -14f, -7f)
                if (wallS) strip(cx - 30f, cy + 0.5f, cx - 2f, cy + 14.5f, 14f, -7f)
            }
        }
    }

    /** 燈下暖色光池（徑向漸層，疊在地板上）。 */
    private fun paintLightPools(pen: Pen, state: GameState) {
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val c = pen.c
        for (it in state.layout.items) {
            val rx: Float; val ry: Float; val col: Int; val a: Float
            when (it.typeId) {
                "ceiling_lamp" -> { rx = 104f; ry = 52f; col = 0xFFFFD9A0.toInt(); a = 0.30f }
                "lantern_row" -> { rx = 72f; ry = 36f; col = 0xFFFF8A3C.toInt(); a = 0.22f }
                "neon_sign" -> { rx = 66f; ry = 33f; col = 0xFFFF5AA8.toInt(); a = 0.14f }
                else -> continue
            }
            val p = Iso.at(it.x - 0.5f + it.w / 2f, it.y - 0.5f + it.h / 2f)
            fill.shader = RadialGradient(
                p.x, p.y, rx,
                intArrayOf(Pal.alpha(col, a * 0.95f), Pal.alpha(col, a * 0.55f), Pal.alpha(col, 0f)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.save()
            c.scale(1f, ry / rx, p.x, p.y)
            c.drawCircle(p.x, p.y, rx, fill)
            c.restore()
            // 內圈更亮的暖光
            fill.shader = RadialGradient(
                p.x, p.y, rx * 0.45f,
                intArrayOf(Pal.alpha(0xFFFFF3C4.toInt(), a * 0.75f), Pal.alpha(0xFFFFF3C4.toInt(), 0f)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            c.save()
            c.scale(1f, ry / rx, p.x, p.y)
            c.drawCircle(p.x, p.y, rx * 0.45f, fill)
            c.restore()
        }
    }

    /* ------------------------------------------------------------ 牆面 */

    private val wallCache = SpriteCache(48)

    /**
     * 牆面（含牆頂、踢腳板、窗戶）。以「牆的底面中心」為錨點。
     * 只有 [winLeft]/[winRight] 與底色不同時才需要重烘焙，所以四面牆共用少數幾張 sprite。
     */
    fun wallSprite(base: Int, winLeft: Boolean, winRight: Boolean): ArtSprite {
        val key = "$base|$winLeft|$winRight"
        return wallCache.get(key) {
            bakeSprite(-40f, -Iso.WALL_H - 22f, 40f, 22f, 0f, 0f) { cv ->
                paintWall(cv, base, winLeft, winRight)
            }
        }
    }

    private fun paintWall(cv: Canvas, base: Int, winLeft: Boolean, winRight: Boolean) {
        val pen = Pen(cv)
        val h = Iso.WALL_H
        val top = Pal.mix(base, Pal.WALL_HI, 0.30f)
        val left = Pal.shade(base, 0.88f)
        val right = Pal.shade(base, 0.64f)
        val black = 0xFF000000.toInt()

        // 底面四角
        val n0 = V(0f, -16f); val e0 = V(32f, 0f); val s0 = V(0f, 16f); val w0 = V(-32f, 0f)
        val n1 = n0.up(h); val e1 = e0.up(h); val s1 = s0.up(h); val w1 = w0.up(h)

        // 左面（W-S）與右面（S-E）帶底部 AO 的漸層
        pen.fillPolyGrad(pts4(w0, s0, s1, w1), 0f, s1.y, 0f, s0.y, left, Pal.shade(left, 0.74f))
        pen.fillPolyGrad(pts4(e0, s0, s1, e1), 0f, s1.y, 0f, s0.y, right, Pal.shade(right, 0.70f))

        // 灰泥橫紋（淡淡的不規則抹痕）
        for (i in 0 until 4) {
            val y = 12f + i * 11f
            pen.line(-32f + 4f, -y - 4f, 0f, -y - 12f, Pal.alpha(black, 0.05f), 1.4f)
            pen.line(0f, -y - 12f, 32f - 4f, -y - 4f, Pal.alpha(black, 0.07f), 1.4f)
        }

        // 踢腳板（深色木條）＋上緣亮線
        val skirt = 7f
        pen.fillPolyGrad(pts4(w0, s0, s0.up(skirt), w0.up(skirt)), 0f, s0.y, 0f, s0.y - skirt, 0xFF2E2318.toInt(), 0xFF3E3020.toInt())
        pen.fillPolyGrad(pts4(e0, s0, s0.up(skirt), e0.up(skirt)), 0f, s0.y, 0f, s0.y - skirt, 0xFF2A2016.toInt(), 0xFF382B1C.toInt())
        pen.line(w0.x, w0.y - skirt, s0.x, s0.y - skirt, Pal.alpha(0xFFD6B27A.toInt(), 0.45f), 1.2f)
        pen.line(s0.x, s0.y - skirt, e0.x, e0.y - skirt, Pal.alpha(0xFFA98B5C.toInt(), 0.35f), 1.2f)
        pen.line(w0.x, w0.y - skirt + 1.4f, s0.x, s0.y - skirt + 1.4f, Pal.alpha(black, 0.3f), 1.2f)
        pen.line(s0.x, s0.y - skirt + 1.4f, e0.x, e0.y - skirt + 1.4f, Pal.alpha(black, 0.35f), 1.2f)

        // 腰線（牆面中段的木壓條）
        val rail = 20f
        pen.line(w0.x, w0.y - rail - 1.5f, s0.x, s0.y - rail - 1.5f, Pal.alpha(black, 0.25f), 3f)
        pen.line(w0.x, w0.y - rail, s0.x, s0.y - rail, Pal.alpha(Pal.WOOD_HI, 0.4f), 1.6f)
        pen.line(s0.x, s0.y - rail, e0.x, e0.y - rail, Pal.alpha(Pal.WOOD_MD, 0.4f), 1.6f)

        // 窗戶
        if (winLeft) paintWindow(pen, w0, s0, h, shaded = true)
        if (winRight) paintWindow(pen, e0, s0, h, shaded = false)

        // 牆頂（厚板）
        pen.fillPoly(pts4(n1, e1, s1, w1), top)
        // 牆頂亮邊與內縮裝飾線
        pen.line(w1.x + 1f, w1.y, n1.x, n1.y + 1f, Pal.hi(top, 0.4f), 1.6f)
        pen.line(n1.x, n1.y + 1f, e1.x - 1f, e1.y, Pal.hi(top, 0.28f), 1.4f)
        pen.line(e1.x - 1f, e1.y, s1.x, s1.y - 1f, Pal.alpha(black, 0.2f), 1.6f)
        pen.line(s1.x, s1.y - 1f, w1.x + 1f, w1.y, Pal.alpha(black, 0.28f), 1.6f)
        pen.strokePoly(pts4(n1.plus(0f, 3f), e1.plus(-3f, 0f), s1.plus(0f, -3f), w1.plus(3f, 0f)), Pal.alpha(black, 0.13f), 1f)

        // 外輪廓
        val ol = Pal.alpha(0xFF1B1208.toInt(), 0.55f)
        pen.line(w0.x, w0.y, s0.x, s0.y, ol, 1.1f)
        pen.line(s0.x, s0.y, e0.x, e0.y, ol, 1.1f)
        pen.line(w0.x, w0.y, w1.x, w1.y, ol, 1.1f)
        pen.line(s0.x, s0.y, s1.x, s1.y, ol, 1.1f)
        pen.line(e0.x, e0.y, e1.x, e1.y, ol, 1.1f)
    }

    /** 在 [p0]→[p1] 的牆面底邊上畫一扇窗（含窗框、玻璃漸層、窗格與反光）。 */
    private fun paintWindow(pen: Pen, p0: V, p1: V, h: Float, shaded: Boolean) {
        val black = 0xFF000000.toInt()
        fun lp(t: Float, up: Float) = V(p0.x + (p1.x - p0.x) * t, p0.y + (p1.y - p0.y) * t - up)
        val v0 = h * 0.36f
        val v1 = h * 0.86f
        // 窗框外框（深木色，帶下方陰影）
        pen.fillPoly(pts4(lp(0.16f, v0 - 3f), lp(0.84f, v0 - 3f), lp(0.84f, v1 + 2f), lp(0.16f, v1 + 2f)), Pal.alpha(black, 0.28f))
        pen.fillPoly(pts4(lp(0.18f, v0), lp(0.82f, v0), lp(0.82f, v1), lp(0.18f, v1)), 0xFF4A3B28.toInt())
        // 玻璃
        val g0 = lp(0.185f, v0 + 2.6f); val g1 = lp(0.815f, v0 + 2.6f); val g2 = lp(0.815f, v1 - 2.6f); val g3 = lp(0.185f, v1 - 2.6f)
        pen.fillPolyGrad(pts4(g0, g1, g2, g3), 0f, g0.y, 0f, g3.y, if (shaded) 0xFF9CC4E8.toInt() else 0xFF86B2DA.toInt(), if (shaded) 0xFF4E7EAD.toInt() else 0xFF3F6C99.toInt())
        // 玻璃上半的天光帶
        val m0 = lp(0.185f, (v0 + v1) / 2f + 1f); val m1 = lp(0.815f, (v0 + v1) / 2f + 1f)
        pen.fillPoly(pts4(g0, g1, m1, m0), Pal.alpha(0xFFD6EEFF.toInt(), 0.35f))
        // 反光斜線
        pen.fillPoly(pts4(lp(0.28f, v0 + 6f), lp(0.40f, v0 + 6f), lp(0.52f, v1 - 5f), lp(0.40f, v1 - 5f)), Pal.alpha(0xFFFFFFFF.toInt(), 0.40f))
        pen.fillPoly(pts4(lp(0.47f, v0 + 8f), lp(0.52f, v0 + 8f), lp(0.62f, v1 - 5f), lp(0.57f, v1 - 5f)), Pal.alpha(0xFFFFFFFF.toInt(), 0.22f))
        pen.fillPoly(pts4(lp(0.66f, v0 + 8f), lp(0.70f, v0 + 8f), lp(0.72f, v0 + 16f), lp(0.68f, v0 + 16f)), Pal.alpha(0xFFFFFFFF.toInt(), 0.3f))
        // 窗格（十字）
        val mv0 = lp(0.5f, v0 + 2.6f); val mv1 = lp(0.5f, v1 - 2.6f)
        pen.line(mv0.x, mv0.y, mv1.x, mv1.y, 0xFF4A3B28.toInt(), 2.0f)
        val mh0 = lp(0.185f, (v0 + v1) / 2f + 1f); val mh1 = lp(0.815f, (v0 + v1) / 2f + 1f)
        pen.line(mh0.x, mh0.y, mh1.x, mh1.y, 0xFF4A3B28.toInt(), 1.8f)
        // 窗框上緣受光、下緣窗台
        val s0 = lp(0.18f, v1); val s1 = lp(0.82f, v1)
        pen.line(s0.x, s0.y, s1.x, s1.y, Pal.hi(0xFF4A3B28.toInt(), 0.35f), 1.6f)
        val s2 = lp(0.14f, v1 - 2.2f); val s3 = lp(0.86f, v1 - 2.2f)
        pen.line(s2.x, s2.y, s3.x, s3.y, Pal.hi(Pal.WOOD_HI, 0.1f), 2.0f)
        val s4 = lp(0.14f, v1 - 3.4f); val s5 = lp(0.86f, v1 - 3.4f)
        pen.line(s4.x, s4.y, s5.x, s5.y, Pal.alpha(black, 0.35f), 1.2f)
        pen.strokePoly(pts4(g0, g1, g2, g3), Pal.alpha(black, 0.4f), 1.0f)
        // 窗台上的小盆栽剪影（少數窗戶才有的細節）
        if (shaded) {
            val bx = lp(0.70f, v1).x
            val by = lp(0.70f, v1).y
            pen.fillRRect(bx - 2.4f, by - 3.2f, bx + 2.4f, by, 0.8f, Pal.POT_ORG)
            pen.fillCircle(bx - 1.4f, by - 4.2f, 1.5f, Pal.LEAF)
            pen.fillCircle(bx + 1.2f, by - 4.8f, 1.7f, Pal.LEAF_HI)
            pen.fillCircle(bx + 0.2f, by - 3.8f, 1.3f, Pal.LEAF_LO)
        }
    }
}
