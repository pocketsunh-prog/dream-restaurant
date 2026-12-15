package com.dreamrestaurant.ui

import android.graphics.Canvas
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 所有傢俱、桌椅、裝飾品、設備的程式化美術（暖色日式／台灣等角像素風）。
 *
 * 每一件物品只畫一次：烘焙成 sprite 後放進 [ItemArt] 的快取，之後每幀只是一個
 * `drawImage`。座標全部是「以物品底面中心為原點」的邏輯像素。
 */
object ItemArt {

    /** 椅子（已推出桌子）在物品座標系的位置：相對物品中心的格數 + 面向 + 是否有人坐。 */
    class LocalChair(val gx: Float, val gy: Float, val facing: String, val occupied: Boolean)

    class ItemSpec(
        val typeId: String,
        val w: Int,
        val h: Int,
        val style: String,
        val category: String,
        val broken: Boolean,
        val seed: Int,
        val chairs: List<LocalChair>,
    )

    private val cache = SpriteCache(240)

    fun clearCache() { cache.clear() }

    /* ------------------------------------------------------------ 尺寸 */

    fun heightOf(typeId: String, category: String): Float = when (typeId) {
        "pot_plant" -> 42f
        "flower_stand" -> 32f
        "painting_landscape" -> 44f
        "carpet_red" -> 2f
        "lantern_row" -> 52f
        "neon_sign" -> 38f
        "aquarium" -> 40f
        "wooden_screen" -> 36f
        "photo_wall" -> 36f
        "fountain_small" -> 26f
        "jukebox" -> 36f
        "ac_unit" -> 30f
        "stereo" -> 26f
        "ceiling_lamp" -> 52f
        "fridge" -> 54f
        "cctv" -> 38f
        "infrared_sensor" -> 36f
        "fire_extinguisher" -> 22f
        "fire_system" -> 42f
        "security_host" -> 36f
        "restroom_toilet" -> 22f
        "restroom_sink" -> 36f
        "kitchen_stove" -> 34f
        "kitchen_worktable" -> 34f
        "kitchen_dishwasher" -> 32f
        "counter_cashier" -> 32f
        "counter_bar" -> 34f
        else -> when (category) {
            "table" -> SeatArt.TABLE_H
            "kitchen", "equipment" -> 34f
            "restroom" -> 24f
            "decor" -> 20f
            "lighting" -> 26f
            "counter" -> 26f
            else -> 14f
        }
    }

    private fun bounds(spec: ItemSpec): FloatArray {
        val halfW = (spec.w + spec.h) * 16f
        val halfH = (spec.w + spec.h) * 8f
        var minX = -(halfW + 16f)
        var maxX = halfW + 16f
        var top = heightOf(spec.typeId, spec.category)
        if (spec.chairs.isNotEmpty()) top = max(top, SeatArt.CHAIR_BACK_TOP + 6f)
        var minY = -(halfH + top + 6f)
        var maxY = halfH + 14f
        for (c in spec.chairs) {
            val cx = ix(c.gx, c.gy)
            val cy = iy(c.gx, c.gy)
            minX = min(minX, cx - 32f)
            maxX = max(maxX, cx + 32f)
            minY = min(minY, cy - SeatArt.CHAIR_BACK_TOP - 12f)
            maxY = max(maxY, cy + 16f)
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    /* ------------------------------------------------------------ 入口 */

    fun keyOf(spec: ItemSpec): String {
        val sb = StringBuilder(64)
        sb.append(spec.typeId).append('|').append(spec.w).append('x').append(spec.h)
            .append('|').append(spec.style).append('|').append(if (spec.broken) 'B' else 'g')
            .append('|').append(spec.seed and 0xFF)
        for (c in spec.chairs) {
            sb.append('|').append(Math.round(c.gx * 100f)).append(',').append(Math.round(c.gy * 100f))
                .append(',').append(c.facing).append(if (c.occupied) 'O' else 'o')
        }
        return sb.toString()
    }

    fun sprite(spec: ItemSpec): ArtSprite {
        val key = keyOf(spec)
        return cache.get(key) {
            val b = bounds(spec)
            bakeSprite(b[0], b[1], b[2], b[3], 0f, 0f) { cv -> paint(cv, spec) }
        }
    }

    private fun paint(cv: Canvas, spec: ItemSpec) {
        val pen = Pen(cv)
        if (spec.broken) {
            pen.tintCol = 0xFFEF5350.toInt()
            pen.tintAmt = 0.45f
        }
        if (spec.category == "table" || spec.typeId.startsWith("table_set")) {
            paintTableSet(pen, spec)
        } else {
            paintItem(pen, spec)
        }
    }

    /* ------------------------------------------------------------ 等角小工具 */

    private fun ix(dx: Float, dy: Float): Float = (dx - dy) * 32f
    private fun iy(dx: Float, dy: Float): Float = (dx + dy) * 16f

    /** 一個等角矩形頂面的四角：n=上、e=右、s=下、w=左。 */
    private class Face(val n: V, val e: V, val s: V, val w: V) {
        val cx: Float get() = (n.x + s.x) / 2f
        val cy: Float get() = (n.y + s.y) / 2f
        fun at(u: Float, v: Float): V {
            val top = lerpV(n, e, u)
            val bot = lerpV(w, s, u)
            return lerpV(top, bot, v)
        }
    }

    private fun topFace(cx: Float, cy: Float, w: Float, h: Float, z: Float): Face {
        fun p(dx: Float, dy: Float) = V(ix(cx + dx, cy + dy), iy(cx + dx, cy + dy) - z)
        return Face(p(-w / 2f, -h / 2f), p(w / 2f, -h / 2f), p(w / 2f, h / 2f), p(-w / 2f, h / 2f))
    }

    /** 等角方塊：左面中等亮度、右面最暗、頂面最亮，底部加環境光遮蔽，頂面內縮高光。 */
    private fun Pen.box(
        cx: Float, cy: Float, w: Float, h: Float, z0: Float, z1: Float, base: Int,
        topMul: Float = 1.16f, leftMul: Float = 0.88f, rightMul: Float = 0.64f,
        outline: Boolean = true, ao: Float = 0.24f, inset: Boolean = true,
    ) {
        val t = topFace(cx, cy, w, h, z1)
        val b = topFace(cx, cy, w, h, z0)
        val top = Pal.shade(base, topMul)
        val lf = Pal.shade(base, leftMul)
        val rf = Pal.shade(base, rightMul)
        fillPolyGrad(pts4(b.w, b.s, t.s, t.w), 0f, t.s.y, 0f, b.s.y, lf, Pal.shade(lf, 1f - ao))
        fillPolyGrad(pts4(b.e, b.s, t.s, t.e), 0f, t.s.y, 0f, b.s.y, rf, Pal.shade(rf, 1f - ao * 1.3f))
        fillPoly(pts4(t.n, t.e, t.s, t.w), top)
        if (inset) topInset(t, top)
        if (outline) {
            val ol = Pal.OUTLINE
            strokePoly(pts4(t.n, t.e, t.s, t.w), Pal.alpha(ol, 0.85f), 1.0f)
            line(b.w.x, b.w.y, t.w.x, t.w.y, Pal.alpha(ol, 0.75f), 1.1f)
            line(b.s.x, b.s.y, t.s.x, t.s.y, Pal.alpha(ol, 0.85f), 1.1f)
            line(b.e.x, b.e.y, t.e.x, t.e.y, Pal.alpha(ol, 0.75f), 1.1f)
        }
    }

    /** 頂面內縮的倒角高光：靠上的兩邊亮、靠下的兩邊暗。 */
    private fun Pen.topInset(t: Face, top: Int, k: Float = 0.13f) {
        val c = V(t.cx, t.cy)
        val a = lerpV(t.w, c, k); val b = lerpV(t.n, c, k); val d = lerpV(t.e, c, k); val e = lerpV(t.s, c, k)
        line(a.x, a.y, b.x, b.y, Pal.hi(top, 0.45f), 1.15f)
        line(b.x, b.y, d.x, d.y, Pal.hi(top, 0.30f), 1.05f)
        line(d.x, d.y, e.x, e.y, Pal.alpha(0xFF000000.toInt(), 0.16f), 1.0f)
        line(e.x, e.y, a.x, a.y, Pal.alpha(0xFF000000.toInt(), 0.22f), 1.0f)
    }

    /** 在頂面畫出木板條（沿 x 方向的拼板）：明暗交錯、接縫、短木紋、節點。 */
    private fun Pen.planksOn(t: Face, base: Int, strips: Int, seed: Int, seamAlpha: Float = 0.30f) {
        val n = max(1, strips)
        val black = 0xFF000000.toInt()
        for (i in 0 until n) {
            val v0 = i.toFloat() / n
            val v1 = (i + 1).toFloat() / n
            val h = artHash(seed * 131 + i * 977 + 7)
            val tone = 1f + (((h ushr 7) and 255) / 255f - 0.5f) * 0.11f
            val col = if ((i + seed) and 1 == 0) Pal.shade(base, tone) else Pal.shade(base, tone * 0.955f)
            fillPoly(
                floatArrayOf(
                    t.at(0f, v0).x, t.at(0f, v0).y, t.at(1f, v0).x, t.at(1f, v0).y,
                    t.at(1f, v1).x, t.at(1f, v1).y, t.at(0f, v1).x, t.at(0f, v1).y
                ), col
            )
            if (i > 0) {
                val a = t.at(0f, v0); val b = t.at(1f, v0)
                line(a.x, a.y, b.x, b.y, Pal.alpha(black, seamAlpha), 0.9f)
                line(a.x, a.y + 0.9f, b.x, b.y + 0.9f, Pal.hi(col, 0.16f), 0.8f)
            }
            // 木紋
            for (g in 0 until 2) {
                val hh = artHash(h xor (g * 7919 + 31))
                val u0 = 0.08f + ((hh ushr 5) and 63) / 63f * 0.5f
                val u1 = (u0 + 0.16f + ((hh ushr 11) and 63) / 63f * 0.3f).coerceAtMost(0.94f)
                val vv = v0 + (v1 - v0) * (0.3f + 0.4f * (((hh ushr 17) and 31) / 31f))
                val p0 = t.at(u0, vv); val p1 = t.at(u1, vv)
                line(p0.x, p0.y, p1.x, p1.y, if (((hh ushr 4) and 1) == 0) Pal.hi(col, 0.2f) else Pal.lo(col, 0.22f), 0.85f)
            }
        }
        // 木板接頭（在某一條木板上畫一小段直紋，讓拼板不要像純條紋）
        val jv = 0.25f + 0.5f * ((seed and 3) / 3f)
        val jp0 = t.at(0.38f, jv); val jp1 = t.at(0.62f, jv)
        line(jp0.x, jp0.y, jp1.x, jp1.y, Pal.alpha(black, seamAlpha * 0.7f), 1.0f)
    }

    /** 木頭邊框高光（頂面靠上的兩條邊）。 */
    private fun Pen.topEdges(t: Face, top: Int, a: Float = 0.5f) {
        line(t.w.x, t.w.y, t.n.x, t.n.y, Pal.hi(top, a), 1.25f)
        line(t.n.x, t.n.y, t.e.x, t.e.y, Pal.hi(top, a * 0.75f), 1.15f)
        line(t.e.x, t.e.y, t.s.x, t.s.y, Pal.alpha(0xFF000000.toInt(), 0.22f), 1.1f)
        line(t.s.x, t.s.y, t.w.x, t.w.y, Pal.alpha(0xFF000000.toInt(), 0.28f), 1.1f)
    }

    /** 葉子：尖端朝 [ang] 的橢圓葉，含葉脈。 */
    private fun Pen.leaf(bx: Float, by: Float, len: Float, wid: Float, angDeg: Float, col: Int, hi: Int) {
        val a = deg(angDeg)
        val dx = cos(a); val dy = sin(a)
        val px = -dy; val py = dx
        val tip = V(bx + dx * len, by + dy * len)
        val mid = V(bx + dx * len * 0.45f, by + dy * len * 0.45f)
        fillPoly(
            floatArrayOf(
                bx, by,
                mid.x + px * wid, mid.y + py * wid,
                tip.x, tip.y,
                mid.x - px * wid, mid.y - py * wid
            ), col
        )
        fillPoly(
            floatArrayOf(
                bx, by,
                mid.x + px * wid, mid.y + py * wid,
                tip.x, tip.y
            ), Pal.alpha(hi, 0.55f)
        )
        line(bx, by, tip.x, tip.y, Pal.alpha(0xFF14301A.toInt(), 0.55f), 0.8f)
        line(bx, by, mid.x + px * wid * 0.7f, mid.y + py * wid * 0.7f, Pal.alpha(hi, 0.5f), 0.6f)
    }

    /* ============================================================ 桌椅套組 */

    private class ChairStyle(
        val kind: Int,          // 0 木椅、1 軟墊椅、2 宴會椅
        val cushion: Int,
        val cushionHi: Int,
        val frame: Int,
        val frameHi: Int,
        val frameLo: Int,
        val gold: Boolean = false,
    )

    private fun chairStyle(style: String, typeId: String): ChairStyle = when {
        style == "fashion" && typeId == "table_set_2b" ->
            ChairStyle(1, Pal.CUSHION_CREAM, 0xFFFBF0D8.toInt(), 0xFF4A301C.toInt(), 0xFF6E4C2E.toInt(), 0xFF2E1C0E.toInt())
        style == "fashion" ->
            ChairStyle(1, 0xFF1F8A82.toInt(), Pal.TEAL_HI, 0xFF432B1A.toInt(), 0xFF68482C.toInt(), 0xFF2A1A0E.toInt())
        style == "mall" ->
            ChairStyle(2, Pal.CUSHION_RED, 0xFFDE5B3C.toInt(), 0xFF4A2A14.toInt(), 0xFF8A6A2E.toInt(), 0xFF24140A.toInt(), gold = true)
        else ->
            ChairStyle(0, Pal.CUSHION_RED, 0xFFD3422F.toInt(), 0xFF7A5330.toInt(), 0xFF9C6E42.toInt(), 0xFF4E3118.toInt())
    }

    private fun paintTableSet(pen: Pen, spec: ItemSpec) {
        val cs = chairStyle(spec.style, spec.typeId)
        // 椅子依深度：面向 S/E 的椅子在桌子後面（先畫），面向 N/W 的椅子在桌子前面（後畫）
        val back = spec.chairs.filter { it.facing == "S" || it.facing == "E" }.sortedBy { it.gx + it.gy }
        val front = spec.chairs.filter { it.facing == "N" || it.facing == "W" }.sortedBy { it.gx + it.gy }
        for (c in back) pen.paintChair(c, cs, spec.seed)
        pen.paintTable(spec)
        for (c in front) pen.paintChair(c, cs, spec.seed)
    }

    private fun Pen.paintChair(c: LocalChair, st: ChairStyle, seed: Int) {
        val px = ix(c.gx, c.gy)
        val py = iy(c.gx, c.gy)
        val r = SeatArt.CHAIR_R
        val seatZ = SeatArt.CHAIR_SEAT_H
        val slab = SeatArt.CHAIR_SLAB
        val backTopZ = SeatArt.CHAIR_BACK_TOP
        val occupied = c.occupied
        val k = if (occupied) 0.88f else 1f
        val w = 2f * r * k
        val hw = (r + r) * 32f * k
        val hh = (r + r) * 16f * k
        val black = 0xFF000000.toInt()

        // 椅腳：四点內縮 0.78，先畫遠的
        val legW = 2.5f
        // 順序：N（後）、W、E、S（前）
        val legs = arrayOf(
            V(px, py - hh * 0.78f), V(px - hw * 0.78f, py), V(px + hw * 0.78f, py), V(px, py + hh * 0.78f)
        )
        for (l in legs) {
            val top = l.y - seatZ + slab * 0.4f
            fillRect(l.x - legW / 2f, top, l.x + legW / 2f, l.y, st.frameLo)
            fillRect(l.x - legW / 2f, top, l.x - legW / 2f + 0.9f, l.y, st.frameHi)
            fillRect(l.x + legW / 2f - 0.9f, top, l.x + legW / 2f, l.y, Pal.shade(st.frameLo, 0.72f))
            // 接地面
            fillRect(l.x - legW / 2f, l.y - 1.0f, l.x + legW / 2f, l.y + 0.3f, Pal.alpha(black, 0.45f))
        }
        // 橫撐（前側兩段）
        for (pair in arrayOf(intArrayOf(1, 3), intArrayOf(2, 3), intArrayOf(0, 1))) {
            val a = legs[pair[0]]; val b = legs[pair[1]]
            line(a.x, a.y - seatZ * 0.58f, b.x, b.y - seatZ * 0.58f, Pal.shade(st.frameLo, 0.75f), 1.6f)
            line(a.x, a.y - seatZ * 0.58f - 0.8f, b.x, b.y - seatZ * 0.58f - 0.8f, st.frameHi, 0.7f)
        }

        // 座板（木框）：左/右側面 + 頂面
        box(c.gx, c.gy, w, w, seatZ - slab, seatZ, st.frame, topMul = 1.20f, leftMul = 0.86f, rightMul = 0.60f, inset = false, ao = 0.22f)
        val t = topFace(c.gx, c.gy, w, w, seatZ)
        // 坐墊：內縮 0.83
        fun ins(p: V) = V(lerp(p.x, t.cx, 0.17f), lerp(p.y, t.cy, 0.17f))
        val cn = ins(t.n); val ce = ins(t.e); val cs = ins(t.s); val cw = ins(t.w)
        // 座墊厚度：下緣陰影
        fillPoly(pts4(V(cn.x, cn.y + 1.5f), ce.plus(0f, 1.5f), cs.plus(0f, 1.5f), cw.plus(0f, 1.5f)), Pal.shade(st.cushion, 0.55f))
        fillPoly(pts4(cn, ce, cs, cw), st.cushion)
        // 坐墊上緣受光、下緣壓暗
        line(cw.x, cw.y, cn.x, cn.y, Pal.mix(st.cushion, st.cushionHi, 0.85f), 1.5f)
        line(cn.x, cn.y, ce.x, ce.y, st.cushionHi, 1.5f)
        line(ce.x, ce.y, cs.x, cs.y, Pal.shade(st.cushion, 0.68f), 1.5f)
        line(cs.x, cs.y, cw.x, cw.y, Pal.shade(st.cushion, 0.62f), 1.5f)
        // 坐墊中央亮面
        val c2 = V(t.cx, t.cy)
        val kn = lerpV(cn, c2, 0.40f); val ke = lerpV(ce, c2, 0.40f); val ks = lerpV(cs, c2, 0.40f); val kw = lerpV(cw, c2, 0.40f)
        fillPoly(pts4(kn, ke, ks, kw), Pal.alpha(st.cushionHi, 0.28f))
        // 縫線：沿坐墊內緣的小虛線
        fun dash(a: V, b: V, col: Int) {
            val n = 4
            for (i in 0 until n) {
                val p0 = lerpV(a, b, (i + 0.15f) / n)
                val p1 = lerpV(a, b, (i + 0.6f) / n)
                line(lerp(p0.x, c2.x, 0.14f), lerp(p0.y, c2.y, 0.14f), lerp(p1.x, c2.x, 0.14f), lerp(p1.y, c2.y, 0.14f), Pal.alpha(col, 0.7f), 0.7f)
            }
        }
        dash(cw, cn, Pal.hi(st.cushionHi, 0.3f)); dash(cn, ce, Pal.hi(st.cushionHi, 0.3f))
        dash(ce, cs, Pal.shade(st.cushion, 0.45f)); dash(cs, cw, Pal.shade(st.cushion, 0.45f))
        strokePoly(pts4(cn, ce, cs, cw), Pal.alpha(Pal.OUTLINE, 0.55f), 0.9f)
        fillCircle(t.cx, t.cy - 0.6f, 0.9f, Pal.shade(st.cushion, 0.55f))
        if (occupied) {
            // 坐下壓出的凹痕
            fillOval(t.cx, t.cy + 0.4f, hw * 0.42f, hh * 0.46f, Pal.alpha(Pal.shade(st.cushion, 0.5f), 0.55f))
            line(t.cx - hw * 0.36f, t.cy + 1.0f, t.cx + hw * 0.36f, t.cy + 1.0f, Pal.shade(st.cushion, 0.4f), 1.5f)
            line(t.cx - hw * 0.28f, t.cy + 2.6f, t.cx + hw * 0.28f, t.cy + 2.6f, Pal.shade(st.cushion, 0.52f), 1.1f)
            line(t.cx - hw * 0.30f, t.cy - 1.6f, t.cx - hw * 0.42f, t.cy - 3.4f, Pal.shade(st.cushion, 0.5f), 0.9f)
            line(t.cx + hw * 0.30f, t.cy - 1.6f, t.cx + hw * 0.42f, t.cy - 3.4f, Pal.shade(st.cushion, 0.5f), 0.9f)
        }

        // 椅背：依背向桌心的方向決定在畫面上的位置
        val (bdx, bdy) = SeatArt.chairBackDir(c.facing)
        val shiftX = when { bdx > 0.5f -> 10.5f; bdx < -0.5f -> -10.5f; else -> 0f }
        val shiftY = when { bdy > 0.5f -> 4.5f; bdy < -0.5f -> -4.0f; else -> -1.0f }
        val bx = px + shiftX
        val botY = py + shiftY - seatZ + 0.8f
        val topY = py + shiftY - backTopZ + 1.2f
        val bh = botY - topY
        val blackOl = Pal.OUTLINE
        val cx = bx

        if (st.kind == 0) {
            // 木椅：兩根立柱 + 三根橫板條
            val postW = 3.2f
            val gap = 12.6f
            val slatL = cx - gap + postW * 0.4f
            val slatR = cx + gap - postW * 0.4f
            val rails = floatArrayOf(0.20f, 0.52f, 0.84f)
            for (ri in rails.indices) {
                val f = rails[ri]
                val y = lerp(botY, topY, f)
                // 板條底部陰影
                fillRRect(slatL - 0.6f, y - 3.4f - 0.8f, slatR + 0.6f, y + 0.8f, 1.6f, Pal.alpha(blackOl, 0.9f))
                fillRRectGrad(slatL, y - 3.4f, slatR, y, 1.4f, 0f, y - 3.4f, 0f, y, if (ri == 1) st.frameHi else st.frame, Pal.shade(st.frameLo, 0.9f))
                line(slatL + 0.8f, y - 3.0f, slatR - 0.8f, y - 3.0f, Pal.hi(st.frameHi, 0.35f), 0.8f)
                line(slatL + 0.8f, y - 0.5f, slatR - 0.8f, y - 0.5f, Pal.shade(st.frameLo, 0.7f), 0.8f)
                // 木紋
                line(slatL + 2.5f, y - 1.8f, slatL + 6.5f, y - 1.8f, Pal.alpha(Pal.shade(st.frameLo, 0.8f), 0.6f), 0.6f)
                line(slatR - 7.5f, y - 2.3f, slatR - 3.0f, y - 2.3f, Pal.alpha(Pal.hi(st.frame, 0.2f), 0.5f), 0.6f)
            }
            // 立柱
            for (pxs in floatArrayOf(cx - gap, cx + gap - postW)) {
                fillRRect(pxs - 0.7f, topY - 1.0f, pxs + postW + 0.7f, botY + 0.6f, 1.8f, Pal.alpha(blackOl, 0.92f))
                fillRRectGrad(pxs, topY, pxs + postW, botY, 1.5f, pxs, 0f, pxs + postW, 0f, st.frameHi, st.frameLo)
                fillRect(pxs + 0.5f, topY + 1.6f, pxs + 1.1f, botY - 1.2f, Pal.alpha(Pal.hi(st.frameHi, 0.4f), 0.8f))
                fillRect(pxs + postW - 1.0f, topY + 1.6f, pxs + postW, botY - 1.2f, Pal.shade(st.frameLo, 0.72f))
                // 柱頂亮點
                fillCircle(pxs + postW / 2f, topY + 1.2f, 1.0f, Pal.hi(st.frameHi, 0.45f))
            }
            // 榫接小點
            for (ri in rails.indices) {
                val y = lerp(botY, topY, rails[ri])
                fillCircle(cx - gap + postW * 0.7f, y - 1.7f, 0.55f, Pal.shade(st.frameLo, 0.6f))
                fillCircle(cx + gap - postW * 0.7f, y - 1.7f, 0.55f, Pal.shade(st.frameLo, 0.6f))
            }
            // 椅背底部與座面接合
            fillRRect(cx - gap - 0.5f, botY - 1.2f, cx + gap + 0.5f, botY + 1.0f, 1.0f, st.frame)
            fillRect(cx - gap, botY - 1.0f, cx + gap, botY - 0.4f, Pal.hi(st.frame, 0.22f))
        } else {
            // 軟墊椅／宴會椅：整片繃布靠背 + 木框立柱 + 鈕扣
            val panelL = cx - 10.6f
            val panelR = cx + 10.6f
            val panelT = topY + 1.5f
            val panelB = botY + 0.8f
            fillRRect(panelL - 1.0f, panelT - 1.0f, panelR + 1.0f, panelB + 1.0f, 4.5f, Pal.alpha(blackOl, 0.92f))
            fillRRectGrad(panelL, panelT, panelR, panelB, 3.8f, panelL, panelT, panelR, panelB, Pal.mix(st.cushion, st.cushionHi, 0.35f), Pal.shade(st.cushion, 0.62f))
            // 靠背上方受光
            fillRRect(panelL + 1.6f, panelT + 0.8f, panelR - 6.0f, panelT + 2.4f, 1.0f, Pal.alpha(st.cushionHi, 0.55f))
            // 橫向壓紋
            for (i in 0 until 3) {
                val y = panelT + 4.2f + i * ((panelB - panelT - 6f) / 2.8f)
                line(panelL + 1.8f, y, panelR - 1.8f, y, Pal.shade(st.cushion, 0.66f), 1.0f)
                line(panelL + 1.8f, y + 1.0f, panelR - 1.8f, y + 1.0f, Pal.alpha(st.cushionHi, 0.30f), 0.7f)
            }
            // 鈕扣
            for (r2 in 0 until 2) for (q in 0 until 2) {
                val btx = lerp(panelL + 5.0f, panelR - 5.0f, q.toFloat())
                val bty = lerp(panelT + 5.4f, panelB - 5.0f, r2.toFloat())
                fillCircle(btx, bty, 1.15f, Pal.shade(st.cushion, 0.5f))
                fillCircle(btx - 0.35f, bty - 0.35f, 0.45f, Pal.alpha(st.cushionHi, 0.7f))
            }
            // 木框立柱
            for (pxs in floatArrayOf(cx - 13.2f, cx + 10.2f)) {
                fillRRect(pxs - 0.7f, topY - 1.2f, pxs + 3.6f, botY + 0.6f, 1.8f, Pal.alpha(blackOl, 0.9f))
                fillRRectGrad(pxs, topY - 0.4f, pxs + 2.9f, botY, 1.3f, pxs, 0f, pxs + 2.9f, 0f, st.frameHi, st.frameLo)
                if (st.gold) {
                    fillRRect(pxs - 0.4f, topY - 2.2f, pxs + 3.3f, topY + 0.4f, 1.2f, Pal.LAMP_MD)
                    fillRect(pxs + 0.3f, topY - 1.8f, pxs + 2.2f, topY - 1.1f, Pal.LAMP_HI)
                }
            }
            if (st.gold) {
                // 椅背頂端的金色飾條
                line(panelL + 1.0f, panelT + 0.6f, panelR - 1.0f, panelT + 0.6f, Pal.LAMP_MD, 1.4f)
                line(panelL + 2.0f, panelT + 0.4f, panelR - 4.0f, panelT + 0.4f, Pal.LAMP_HI, 0.7f)
            }
        }
    }

    /** 桌子（桌腳／桌裙／桌板／桌面材質／餐具）。 */
    private fun Pen.paintTable(spec: ItemSpec) {
        val w = spec.w.toFloat()
        val h = spec.h.toFloat()
        val style = spec.style
        val topZ = SeatArt.TABLE_H
        val round = (style == "nightmarket" && spec.typeId == "table_set_4a") ||
            (style == "fashion" && spec.typeId == "table_set_2b") ||
            (style == "nightmarket" && spec.typeId == "table_set_6a")
        val cloth = style == "fashion" && spec.typeId == "table_set_2b"
        val dark = style == "mall" || (style == "fashion" && spec.typeId == "table_set_4b")
        val night = style == "nightmarket"

        val topBase = when {
            cloth -> Pal.CLOTH_WHITE
            dark -> 0xFF4A2E1A.toInt()
            else -> 0xFFB07E48.toInt()
        }
        val edgeBase = when {
            cloth -> Pal.CLOTH_HEM
            dark -> 0xFF2A180A.toInt()
            else -> 0xFF86592F.toInt()
        }
        val legBase = when {
            cloth -> 0xFF5A3A20.toInt()
            dark -> 0xFF2E1B0E.toInt()
            else -> 0xFF6B4526.toInt()
        }
        val apronBase = when {
            cloth -> 0xFFE3D6B8.toInt()
            dark -> 0xFF24150B.toInt()
            else -> 0xFF5E3B1E.toInt()
        }

        if (round) {
            // 圓桌：中央腳座 + 圓形桌板
            val rad = if (w <= 1f) 0.60f else 0.97f
            val rx = rad * 45.25f
            val ry = rx * 0.5f
            val cx = 0f
            val topY = -topZ

            // 腳座（圓柱 + 底盤）
            box(0f, 0f, 0.36f, 0.36f, 0f, topZ - 2.2f, legBase, topMul = 1.1f, leftMul = 0.86f, rightMul = 0.62f, inset = false)
            fillOval(cx, -1.0f, rx * 0.42f, ry * 0.42f, Pal.shade(legBase, 0.8f))
            fillOval(cx, -2.4f, rx * 0.38f, ry * 0.38f, legBase)
            line(cx - rx * 0.34f, -2.6f, cx + rx * 0.2f, -3.2f, Pal.hi(legBase, 0.3f), 1.0f)

            // 桌裙（布巾垂邊或木裙）
            fillOval(cx, topY + 3.4f, rx + 1.5f, ry + 1.2f, Pal.shade(edgeBase, 0.8f))
            fillOval(cx, topY + 2.2f, rx + 0.6f, ry + 0.5f, edgeBase)
            if (cloth) {
                // 布巾波浪邊
                for (i in 0 until 9) {
                    val a = Math.PI * (0.08 + i * 0.105)
                    val fx = cx + cos(a).toFloat() * (rx - 1f)
                    val fy = topY + 3.0f + sin(a).toFloat() * (ry - 0.5f)
                    line(fx, fy, fx + 0.6f, fy + 2.4f, Pal.shade(edgeBase, 0.86f), 1.3f)
                }
            } else {
                // 木裙的直向刻紋
                for (i in 0 until 7) {
                    val a = Math.PI * (0.12 + i * 0.125)
                    val fx = cx + cos(a).toFloat() * (rx + 0.2f)
                    val fy = topY + 2.6f + sin(a).toFloat() * (ry * 0.9f)
                    line(fx, fy, fx, fy + 2.4f, Pal.alpha(0xFF000000.toInt(), 0.25f), 1.0f)
                }
            }

            // 桌板：下層（厚側）→ 上層（頂面）
            fillOval(cx, topY + 2.2f, rx + 1.0f, ry + 0.8f, Pal.alpha(Pal.OUTLINE, 0.9f))
            fillOvalGrad(cx, topY + 2.0f, rx, ry, 0f, topY, 0f, topY + ry, Pal.shade(topBase, 0.86f), Pal.shade(edgeBase, 0.85f))
            // 若為木桌：側面帶木紋
            if (!cloth) {
                for (i in 0 until 5) {
                    val u = -0.7f + i * 0.35f
                    val fx = cx + u * rx
                    val fy = topY + 1.4f + sqrt(max(0f, 1f - u * u)) * ry
                    line(fx, fy - 0.8f, fx, fy + 1.2f, Pal.alpha(0xFF000000.toInt(), 0.28f), 1.0f)
                }
            }
            // 頂面
            fillOval(cx, topY, rx, ry, topBase)
            if (cloth) {
                // 桌布織紋（同心橢圓 + 滾邊）
                strokeOval(cx, topY, rx - 1.6f, ry - 0.9f, Pal.CLOTH_HEM, 1.3f)
                strokeOval(cx, topY, rx - 4.2f, ry - 2.2f, Pal.alpha(Pal.CLOTH_HEM, 0.55f), 0.8f)
                for (i in -2..2) {
                    val yy = topY + i * (ry * 0.26f)
                    val half = rx * sqrt(max(0f, 1f - (i * 0.26f) * (i * 0.26f))) * 0.72f
                    line(cx - half, yy, cx + half, yy, Pal.alpha(Pal.CLOTH_HEM, 0.35f), 0.8f)
                }
                // 布面高光
                line(cx - rx * 0.5f, topY - ry * 0.55f, cx + rx * 0.2f, topY - ry * 0.78f, Pal.alpha(Pal.WHITE, 0.8f), 1.8f)
            } else {
                // 木紋圓桌：同心木紋 + 高光
                clipOval(cx, topY, rx - 0.8f, ry - 0.5f) {
                    for (i in 0 until 5) {
                        val yy = topY - ry + (i + 0.6f) * (ry * 2f / 5.4f)
                        line(cx - rx, yy, cx + rx, yy, Pal.alpha(if (dark) 0xFF8A5A30.toInt() else 0xFFD0A064.toInt(), 0.45f), 1.4f)
                        line(cx - rx, yy + 1.3f, cx + rx, yy + 1.3f, Pal.alpha(0xFF000000.toInt(), 0.16f), 1.0f)
                    }
                    strokeOval(cx - rx * 0.12f, topY, rx * 0.34f, ry * 0.34f, Pal.alpha(0xFF000000.toInt(), 0.22f), 1.0f)
                    fillOval(cx - rx * 0.45f, topY + ry * 0.18f, 2.4f, 1.2f, Pal.alpha(0xFF000000.toInt(), 0.22f))
                }
                strokeOval(cx, topY, rx - 1.0f, ry - 0.6f, Pal.hi(topBase, 0.35f), 1.4f)
            }
            strokeOval(cx, topY, rx, ry, Pal.alpha(Pal.OUTLINE, 0.85f), 1.1f)
            line(cx - rx * 0.72f, topY - ry * 0.42f, cx - rx * 0.15f, topY - ry * 0.74f, Pal.hi(topBase, 0.55f), 1.2f)

            // 圓桌轉盤（六人桌）
            if (spec.typeId == "table_set_6a" || spec.typeId == "table_set_6b") {
                lazySusan(cx, topY - 1.0f, rx * 0.42f)
            }
            // 餐具：沿每個座位方向
            for (c in spec.chairs) {
                val dirX = c.gx; val dirY = c.gy
                val len = sqrt(dirX * dirX + dirY * dirY).coerceAtLeast(0.001f)
                val dx = dirX / len; val dy = dirY / len
                placementOnRound(dx, dy, rx * 0.62f, ry * 0.62f, topY, spec.seed, cloth || dark)
            }
            // 中央擺飾
            if (!dark) {
                if (cloth) {
                    candle(cx + 1.5f, topY - 2.0f, 4.2f)
                    rose(cx - 3.0f, topY - 0.6f)
                } else {
                    teapot(cx - 2.0f, topY - 1.0f, 5.0f)
                    cup(cx + 5.5f, topY - 1.5f, 0xFFE8E0D0.toInt())
                }
            }
            return
        }

        // ---------------- 方桌／長桌 ----------------
        val slabT = 2.6f
        val insetF = 0.10f
        // 桌腳：四角內縮
        val legs = listOf(
            (-w / 2f + 0.14f) to (-h / 2f + 0.14f), (w / 2f - 0.14f) to (-h / 2f + 0.14f),
            (-w / 2f + 0.14f) to (h / 2f - 0.14f), (w / 2f - 0.14f) to (h / 2f - 0.14f)
        ).sortedBy { it.first + it.second }
        for (l in legs) {
            val lx0 = ix(l.first, l.second)
            val ly0 = iy(l.first, l.second)
            val topYl = ly0 - topZ + slabT + 1.5f
            val lw = 3.4f
            // 腳底接地暗塊
            fillOval(lx0, ly0, 3.0f, 1.5f, Pal.alpha(0xFF000000.toInt(), 0.4f))
            fillRect(lx0 - lw / 2f, topYl, lx0 + lw / 2f, ly0, legBase)
            fillRect(lx0 - lw / 2f, topYl, lx0 - lw / 2f + 1.1f, ly0, Pal.hi(legBase, 0.28f))
            fillRect(lx0 + lw / 2f - 1.1f, topYl, lx0 + lw / 2f, ly0, Pal.shade(legBase, 0.68f))
            fillRect(lx0 - lw / 2f, topYl - 0.6f, lx0 + lw / 2f, topYl + 1.4f, Pal.shade(legBase, 0.85f))
        }
        // 桌裙
        box(0f, 0f, w - insetF * 2f, h - insetF * 2f, topZ - slabT - 4.6f, topZ - slabT, apronBase, topMul = 1.0f, leftMul = 0.84f, rightMul = 0.62f, inset = false, ao = 0.2f)
        // 桌裙上的裝飾線（嵌板）
        val sk = topFace(0f, 0f, w - insetF * 2f - 0.12f, h - insetF * 2f - 0.12f, topZ - slabT - 1.2f)
        line(sk.w.x + 4f, sk.w.y - 0.4f, sk.s.x - 4f, sk.s.y - 0.4f, Pal.alpha(Pal.hi(apronBase, 0.3f), 0.6f), 1.0f)
        line(sk.e.x - 4f, sk.e.y - 0.4f, sk.s.x + 4f, sk.s.y - 0.4f, Pal.alpha(Pal.hi(apronBase, 0.2f), 0.5f), 1.0f)
        // 桌板
        val tw = w - 0.07f
        val th = h - 0.07f
        val topC = if (dark) 0xFF3A2414.toInt() else topBase
        box(0f, 0f, tw, th, topZ - slabT, topZ, topC, topMul = 1.0f, leftMul = if (cloth) 0.82f else 0.78f, rightMul = if (cloth) 0.66f else 0.54f, inset = false, ao = 0.22f)
        val tf = topFace(0f, 0f, tw, th, topZ)
        // 桌面
        val surfBase = if (cloth) Pal.CLOTH_CREAM else topBase
        fillPoly(pts4(tf.n, tf.e, tf.s, tf.w), surfBase)
        when {
            cloth -> {
                // 白桌布：滾邊與織紋
                val hem = topFace(0f, 0f, tw - 0.10f, th - 0.10f, topZ)
                strokePoly(pts4(hem.n, hem.e, hem.s, hem.w), Pal.CLOTH_HEM, 1.4f)
                for (i in 1..4) {
                    val v = i / 5f
                    val a = tf.at(0.06f, v); val b = tf.at(0.94f, v)
                    line(a.x, a.y, b.x, b.y, Pal.alpha(Pal.CLOTH_HEM, 0.4f), 0.9f)
                    line(a.x, a.y + 1.2f, b.x, b.y + 1.2f, Pal.alpha(Pal.WHITE, 0.7f), 0.8f)
                }
                topEdges(tf, surfBase, 0.6f)
            }
            dark -> {
                // 深色木桌：木紋 + 亮面 + 桌旗
                planksOn(tf, topBase, max(3, Math.round(h * 4f)), spec.seed + 3, seamAlpha = 0.34f)
                topEdges(tf, topBase, 0.34f)
                // 桌旗（奶油色布條沿長邊）
                if (style == "fashion") {
                    val r0 = tf.at(0.03f, 0.38f); val r1 = tf.at(0.97f, 0.38f); val r2 = tf.at(0.97f, 0.62f); val r3 = tf.at(0.03f, 0.62f)
                    fillPoly(pts4(r0, r1, r2, r3), Pal.CLOTH_CREAM)
                    line(r0.x, r0.y, r1.x, r1.y, Pal.hi(Pal.CLOTH_CREAM, 0.5f), 1.0f)
                    line(r3.x, r3.y, r2.x, r2.y, Pal.CLOTH_HEM, 1.2f)
                    line(r0.x, r0.y + 1.6f, r1.x, r1.y + 1.6f, Pal.alpha(Pal.CLOTH_HEM, 0.8f), 0.8f)
                    line(r3.x, r3.y - 1.6f, r2.x, r2.y - 1.6f, Pal.alpha(Pal.CLOTH_HEM, 0.8f), 0.8f)
                    // 亮面反光
                    line(tf.at(0.16f, 0.80f).x, tf.at(0.16f, 0.80f).y, tf.at(0.42f, 0.84f).x, tf.at(0.42f, 0.84f).y, Pal.alpha(0xFFFFE6C0.toInt(), 0.35f), 1.6f)
                } else {
                    // 宴會桌：鏡面反光 + 金邊
                    line(tf.at(0.14f, 0.16f).x, tf.at(0.14f, 0.16f).y, tf.at(0.34f, 0.10f).x, tf.at(0.34f, 0.10f).y, Pal.alpha(0xFFFFE6C0.toInt(), 0.5f), 2.0f)
                    line(tf.at(0.62f, 0.86f).x, tf.at(0.62f, 0.86f).y, tf.at(0.86f, 0.78f).x, tf.at(0.86f, 0.78f).y, Pal.alpha(0xFFFFE6C0.toInt(), 0.28f), 1.4f)
                    val gold = topFace(0f, 0f, tw - 0.12f, th - 0.12f, topZ)
                    strokePoly(pts4(gold.n, gold.e, gold.s, gold.w), Pal.alpha(Pal.LAMP_MD, 0.75f), 1.1f)
                }
            }
            else -> {
                // 夜市木桌：暖色拼板 + 木紋 + 亮邊
                planksOn(tf, topBase, max(3, Math.round(h * 5f)), spec.seed + 1, seamAlpha = 0.34f)
                topEdges(tf, topBase, 0.42f)
                // 使用痕跡的深色刮痕
                val sc = tf.at(0.3f, 0.72f)
                line(sc.x, sc.y, tf.at(0.42f, 0.78f).x, tf.at(0.42f, 0.78f).y, Pal.alpha(0xFF000000.toInt(), 0.22f), 0.9f)
            }
        }
        strokePoly(pts4(tf.n, tf.e, tf.s, tf.w), Pal.alpha(Pal.OUTLINE, 0.85f), 1.1f)

        // 轉盤（宴會桌）
        if (spec.typeId == "table_set_6b" || spec.typeId == "table_set_8b") {
            lazySusan(0f, -topZ - 1f, if (spec.typeId == "table_set_8b") 21f else 27f)
        }

        // 餐具：依椅子方向擺在桌沿
        for ((i, c) in spec.chairs.withIndex()) {
            val len = sqrt(c.gx * c.gx + c.gy * c.gy).coerceAtLeast(0.001f)
            val dx = c.gx / len; val dy = c.gy / len
            val edgeDistX = (tw / 2f - 0.30f)
            val edgeDistY = (th / 2f - 0.30f)
            val tx = if (kotlin.math.abs(dx) > 0.01f) edgeDistX / kotlin.math.abs(dx) else 1e9f
            val ty = if (kotlin.math.abs(dy) > 0.01f) edgeDistY / kotlin.math.abs(dy) else 1e9f
            val tEdge = min(tx, ty)
            val gx = dx * tEdge
            val gy = dy * tEdge
            val sx = ix(gx, gy)
            val sy = iy(gx, gy) - topZ
            setting(sx, sy, dx, dy, spec.seed + i * 7, cloth || dark, spec.typeId)
        }
        // 桌面中央擺飾
        when {
            cloth -> { candle(0f, -topZ - 2f, 4.4f); rose(-4.5f, -topZ - 0.5f) }
            dark -> {
                // 只有不是轉盤的方桌才放中央花瓶
                if (spec.typeId != "table_set_6b" && spec.typeId != "table_set_8b") {
                    bottle(ix(-0.12f, 0.1f), iy(-0.12f, 0.1f) - topZ, 0xFF3A6E4A.toInt(), 8f)
                    fillCircle(ix(-0.12f, 0.1f), iy(-0.12f, 0.1f) - topZ - 9.5f, 2.4f, Pal.SHIRT_PNK)
                    fillCircle(ix(-0.12f, 0.1f) - 1.2f, iy(-0.12f, 0.1f) - topZ - 8.4f, 1.6f, Pal.LEAF)
                }
            }
            else -> {
                // 夜市桌：醬料瓶 + 面紙盒 + 小茶壺
                val bx = ix(0.10f, -0.12f); val by = iy(0.10f, -0.12f) - topZ
                condiment(bx - 3.5f, by, 0xFF6B2E14.toInt())
                condiment(bx + 0.2f, by + 1.4f, 0xFFFFE6B0.toInt())
                fillRRect(bx + 2.6f, by - 4.6f, bx + 8.2f, by + 0.6f, 1.2f, 0xFFF2E8D2.toInt())
                fillRect(bx + 2.6f, by - 4.6f, bx + 8.2f, by - 3.6f, Pal.alpha(Pal.WHITE, 0.9f))
                fillRect(bx + 5.0f, by - 4.2f, bx + 5.8f, by - 0.4f, 0xFF9A7148.toInt())
                fillRRect(bx - 9.0f, by - 1.0f, bx - 5.6f, by + 5.0f, 1.2f, 0xFF7A8A9A.toInt())
                line(bx - 9.5f, by - 2.0f, bx - 5.0f, by - 2.0f, 0xFF4A5662.toInt(), 1.6f)
                fillCircle(bx - 7.3f, by - 3.2f, 1.2f, 0xFF4A5662.toInt())
            }
        }
    }

    /** 轉盤（宴會桌）：同心橢圓 + 上緣高光 + 中央旋鈕，上面擺兩道菜。 */
    private fun Pen.lazySusan(cx: Float, cy: Float, r: Float) {
        val ry = r * 0.5f
        fillOval(cx, cy + 1.6f, r + 1.4f, ry + 0.8f, Pal.alpha(0xFF000000.toInt(), 0.35f))
        fillOval(cx, cy, r + 1.2f, ry + 0.8f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOval(cx, cy - 0.4f, r, ry, Pal.WOOD_MD)
        fillOval(cx, cy - 1.4f, r - 2.2f, ry - 1.2f, Pal.WOOD_HI)
        fillOval(cx, cy - 2.0f, r - 4.0f, ry - 2.0f, 0xFFD8B27C.toInt())
        fillOval(cx, cy - 2.2f, r * 0.52f, ry * 0.52f, Pal.WOOD)
        strokeOval(cx, cy - 1.2f, r - 2.4f, ry - 1.4f, Pal.alpha(Pal.WHITE, 0.55f), 1.2f)
        strokeOval(cx, cy - 2.2f, r * 0.52f, ry * 0.52f, Pal.alpha(Pal.OUTLINE, 0.4f), 0.9f)
        fillCircle(cx, cy - 2.2f, 1.8f, Pal.METAL_MD)
        fillCircle(cx - 0.5f, cy - 2.8f, 0.8f, Pal.METAL_HI)
        // 盤中菜色
        dish(cx - r * 0.34f, cy - 3.0f, 7.5f, 0xFFD8763A.toInt())
        dish(cx + r * 0.32f, cy - 1.4f, 7.0f, 0xFF6FA24A.toInt())
    }

    /** 桌上一盤菜。 */
    private fun Pen.dish(cx: Float, cy: Float, r: Float, food: Int) {
        fillOval(cx, cy + 0.9f, r, r * 0.5f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillOval(cx, cy, r, r * 0.5f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOval(cx, cy - 0.4f, r - 0.9f, r * 0.5f - 0.5f, 0xFFEDE6D6.toInt())
        fillOval(cx - 0.4f, cy - 0.9f, r * 0.62f, r * 0.3f, food)
        fillOval(cx - r * 0.22f, cy - 1.3f, r * 0.28f, r * 0.14f, Pal.hi(food, 0.5f))
        fillCircle(cx + r * 0.2f, cy - 0.7f, r * 0.12f, Pal.hi(food, 0.25f))
    }

    private fun Pen.condiment(x: Float, y: Float, col: Int) {
        fillOval(x, y + 0.6f, 2.6f, 1.2f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillRRect(x - 1.7f, y - 5.4f, x + 1.7f, y + 0.6f, 1.0f, col)
        fillRect(x - 1.2f, y - 5.0f, x - 0.4f, y, Pal.alpha(Pal.WHITE, 0.45f))
        fillRect(x - 1.2f, y - 7.2f, x + 1.2f, y - 5.0f, Pal.METAL_MD)
        fillRect(x - 1.2f, y - 7.2f, x + 0.2f, y - 6.4f, Pal.METAL_HI)
        fillRect(x - 1.6f, y - 3.2f, x + 1.6f, y - 1.4f, 0xFFF2E6C8.toInt())
    }

    private fun Pen.candle(x: Float, y: Float, h: Float) {
        fillOval(x, y + 0.6f, 3.6f, 1.7f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillOval(x, y, 3.2f, 1.5f, Pal.METAL_MD)
        fillOval(x, y - 0.6f, 2.6f, 1.1f, Pal.METAL_HI)
        fillRRect(x - 1.3f, y - 1.0f - h, x + 1.3f, y - 0.6f, 0.8f, Pal.CLOTH_WHITE)
        fillRect(x - 1.3f, y - 1.0f - h, x - 0.5f, y - 1.0f, 0xFFFFF6DC.toInt())
        // 火焰與光暈
        fillCircle(x, y - 2.2f - h, 3.6f, Pal.alpha(0xFFFFC45C.toInt(), 0.30f))
        fillCircle(x, y - 2.0f - h, 2.0f, Pal.alpha(0xFFFFE08A.toInt(), 0.55f))
        fillPoly(floatArrayOf(x, y - 4.4f - h, x + 1.0f, y - 2.0f - h, x - 1.0f, y - 2.0f - h), 0xFFFFE08A.toInt())
        fillCircle(x, y - 2.4f - h, 0.6f, 0xFFFFF8E0.toInt())
    }

    private fun Pen.rose(x: Float, y: Float) {
        fillOval(x, y + 0.4f, 1.8f, 0.9f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        line(x, y, x + 0.4f, y - 5.2f, Pal.LEAF_LO, 1.0f)
        leaf(x + 0.2f, y - 2.6f, 3.2f, 1.1f, -155f, Pal.LEAF, Pal.LEAF_HI)
        fillCircle(x + 0.4f, y - 5.6f, 2.3f, Pal.CLOTH_HEM)
        fillCircle(x + 0.1f, y - 5.8f, 1.9f, Pal.SHIRT_PNK)
        fillCircle(x + 0.7f, y - 6.2f, 1.0f, 0xFFF7B8D0.toInt())
        fillCircle(x + 0.2f, y - 5.7f, 0.6f, 0xFFD9558A.toInt())
    }

    private fun Pen.teapot(x: Float, y: Float, r: Float) {
        fillOval(x, y + 1.0f, r + 0.8f, r * 0.5f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillOval(x, y, r, r * 0.62f, 0xFF4A7C8A.toInt())
        fillRRect(x - r * 0.8f, y - r * 0.9f, x + r * 0.8f, y + r * 0.25f, r * 0.5f, 0xFF5E97A6.toInt())
        fillRRect(x - r * 0.5f, y - r * 0.8f, x - r * 0.1f, y, r * 0.2f, Pal.alpha(Pal.WHITE, 0.35f))
        fillOval(x, y - r * 0.88f, r * 0.55f, r * 0.22f, 0xFF3F6E7A.toInt())
        fillCircle(x, y - r * 1.05f, r * 0.16f, 0xFF3F6E7A.toInt())
        line(x + r * 0.75f, y - r * 0.35f, x + r * 1.25f, y - r * 0.6f, 0xFF3F6E7A.toInt(), 1.3f)
        arc(x - r * 0.9f, y - r * 0.25f, r * 0.4f, r * 0.45f, 80f, 200f, 0xFF3F6E7A.toInt(), 1.3f)
    }

    private fun Pen.cup(x: Float, y: Float, col: Int) {
        fillOval(x, y + 0.4f, 2.2f, 1.0f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillRRect(x - 1.9f, y - 3.6f, x + 1.9f, y + 0.4f, 1.0f, col)
        fillRect(x - 1.3f, y - 3.3f, x - 0.5f, y, Pal.alpha(Pal.WHITE, 0.55f))
        fillOval(x, y - 3.6f, 1.9f, 0.85f, Pal.hi(col, 0.2f))
        fillOval(x, y - 3.6f, 1.3f, 0.5f, 0xFF6B4526.toInt())
    }

    private fun Pen.bottle(x: Float, y: Float, col: Int, h: Float) {
        fillOval(x, y + 0.5f, 2.4f, 1.0f, Pal.alpha(0xFF000000.toInt(), 0.3f))
        fillRRect(x - 2.1f, y - h, x + 2.1f, y + 0.2f, 1.6f, col)
        fillRect(x - 1.4f, y - h + 1.2f, x - 0.6f, y - 1.0f, Pal.alpha(Pal.WHITE, 0.4f))
        fillRect(x - 1.0f, y - h - 2.4f, x + 1.0f, y - h + 0.5f, Pal.shade(col, 0.8f))
        fillRect(x - 1.2f, y - h * 0.55f, x + 1.2f, y - h * 0.3f, 0xFFF2E6C8.toInt())
    }

    /** 桌邊的一副餐具（方桌用）：盤子＋食物＋筷子＋杯子＋紙巾。 */
    private fun Pen.setting(x: Float, y: Float, dx: Float, dy: Float, seed: Int, fancy: Boolean, typeId: String) {
        val dark = typeId == "table_set_4b" || typeId == "table_set_6b" || typeId == "table_set_8b"
        if (fancy) {
            // 西式：墊紙 + 白盤 + 刀叉 + 高腳杯（深色桌才放亮杯）
            fillPoly(
                floatArrayOf(x - 6.4f, y - 0.2f, x - 0.8f, y - 3.4f, x + 5f, y - 0.8f, x - 0.6f, y + 2.6f),
                if (dark) Pal.CLOTH_CREAM else Pal.CLOTH_HEM
            )
            fillOval(x, y + 0.6f, 5.6f, 2.9f, Pal.alpha(0xFF000000.toInt(), 0.28f))
            fillOval(x, y, 5.0f, 2.6f, Pal.alpha(Pal.OUTLINE, 0.85f))
            fillOval(x, y - 0.3f, 4.4f, 2.2f, Pal.GRAY_90)
            fillOval(x, y - 0.3f, 3.1f, 1.5f, Pal.WHITE)
            val food = when (artHash(seed + 11) and 3) {
                0 -> 0xFFD8763A.toInt(); 1 -> 0xFFC86A4A.toInt(); 2 -> 0xFFE8C447.toInt(); else -> 0xFF8DB85A.toInt()
            }
            fillOval(x - 0.5f, y - 0.9f, 2.0f, 0.95f, food)
            fillOval(x - 1.0f, y - 1.2f, 0.7f, 0.35f, Pal.hi(food, 0.5f))
            // 刀叉
            line(x - 6.2f, y - 1.2f, x - 4.0f, y + 1.6f, Pal.METAL_HI, 1.2f)
            line(x - 5.4f, y - 1.8f, x - 3.2f, y + 1.0f, Pal.METAL_MD, 0.9f)
            // 杯
            if (!dark) {
                fillRRect(x + 5.2f, y - 5.4f, x + 8.6f, y - 0.4f, 1.2f, Pal.alpha(0xFFD6ECF2.toInt(), 0.8f))
                fillRect(x + 5.8f, y - 4.8f, x + 6.5f, y - 1.0f, Pal.alpha(Pal.WHITE, 0.7f))
                fillOval(x + 6.9f, y - 5.4f, 1.7f, 0.8f, 0xFFB8D8E2.toInt())
                fillOval(x + 6.9f, y - 5.4f, 1.2f, 0.5f, 0xFFE2C27A.toInt())
                line(x + 6.9f, y - 5.6f, x + 6.9f, y - 8.2f, Pal.alpha(Pal.WHITE, 0.7f), 0.9f)
            }
        } else {
            // 台式：小盤 + 筷子 + 杯子
            fillOval(x, y + 0.7f, 5.2f, 2.7f, Pal.alpha(0xFF000000.toInt(), 0.28f))
            fillOval(x, y, 4.6f, 2.4f, Pal.alpha(Pal.OUTLINE, 0.85f))
            fillOval(x, y - 0.3f, 4.0f, 2.0f, 0xFFE9E2D2.toInt())
            fillOval(x, y - 0.3f, 2.7f, 1.25f, 0xFFCFC6B4.toInt())
            val food = when (artHash(seed + 17) and 3) {
                0 -> 0xFFD8763A.toInt(); 1 -> 0xFFE8C447.toInt(); 2 -> 0xFFC86A4A.toInt(); else -> 0xFF8DB85A.toInt()
            }
            fillOval(x - 0.4f, y - 0.8f, 1.9f, 0.85f, food)
            fillOval(x - 0.8f, y - 1.0f, 0.6f, 0.3f, Pal.hi(food, 0.5f))
            // 筷子放在盤子旁邊（依座位方向轉 90 度）
            if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                line(x - 2.6f, y + 3.4f, x + 3.6f, y + 2.0f, 0xFF3A2418.toInt(), 0.95f)
                line(x - 2.4f, y + 4.1f, x + 3.8f, y + 2.7f, 0xFF5A3A22.toInt(), 0.95f)
            } else {
                line(x + 5.2f, y + 0.2f, x + 7.6f, y - 1.6f, 0xFF3A2418.toInt(), 0.95f)
                line(x + 5.8f, y + 0.8f, x + 8.2f, y - 1.0f, 0xFF5A3A22.toInt(), 0.95f)
            }
            // 杯子
            val cupX = x + (if (dx < -0.3f) -6.6f else 6.4f)
            val cupY = y - 3.2f
            fillOval(cupX, cupY + 3.4f, 2.1f, 0.95f, Pal.alpha(0xFF000000.toInt(), 0.26f))
            fillRRect(cupX - 1.8f, cupY - 3.4f, cupX + 1.8f, cupY + 1.4f, 1.0f, 0xFFD8CFBA.toInt())
            fillRect(cupX - 1.2f, cupY - 3.1f, cupX - 0.4f, cupY + 1.0f, Pal.alpha(Pal.WHITE, 0.6f))
            fillOval(cupX, cupY - 3.4f, 1.8f, 0.85f, 0xFFEDE6D6.toInt())
            fillOval(cupX, cupY - 3.4f, 1.2f, 0.5f, 0xFF8A5A2E.toInt())
        }
    }

    /** 圓桌上的餐具（以極座標直接定位）。 */
    private fun Pen.placementOnRound(dx: Float, dy: Float, rx: Float, ry: Float, topY: Float, seed: Int, fancy: Boolean) {
        val x = dx * rx
        val y = topY + dy * ry
        setting(x, y, dx, dy, seed + 3, fancy, if (fancy) "table_set_4b" else "")
    }

    /* ============================================================ 其他傢俱 */

    private fun paintItem(pen: Pen, spec: ItemSpec) {
        when (spec.typeId) {
            "pot_plant" -> pen.paintPotPlant(spec)
            "flower_stand" -> pen.paintFlowerStand(spec)
            "painting_landscape" -> pen.paintPainting(spec)
            "carpet_red" -> pen.paintCarpet(spec)
            "lantern_row" -> pen.paintLanternRow(spec)
            "neon_sign" -> pen.paintNeonSign(spec)
            "aquarium" -> pen.paintAquarium(spec)
            "wooden_screen" -> pen.paintScreen(spec)
            "photo_wall" -> pen.paintPhotoWall(spec)
            "fountain_small" -> pen.paintFountain(spec)
            "jukebox" -> pen.paintJukebox(spec)
            "ac_unit" -> pen.paintAcUnit(spec)
            "stereo" -> pen.paintStereo(spec)
            "ceiling_lamp" -> pen.paintCeilingLamp(spec)
            "fridge" -> pen.paintFridge(spec)
            "cctv" -> pen.paintCctv(spec)
            "infrared_sensor" -> pen.paintInfrared(spec)
            "fire_extinguisher" -> pen.paintExtinguisher(spec)
            "fire_system" -> pen.paintFireSystem(spec)
            "security_host" -> pen.paintSecurityHost(spec)
            "restroom_toilet" -> pen.paintToilet(spec)
            "restroom_sink" -> pen.paintSink(spec)
            "kitchen_stove" -> pen.paintStove(spec)
            "kitchen_worktable" -> pen.paintWorktable(spec)
            "kitchen_dishwasher" -> pen.paintDishwasher(spec)
            "counter_cashier" -> pen.paintCashier(spec)
            "counter_bar" -> pen.paintBar(spec)
            else -> pen.paintGeneric(spec)
        }
    }

    private fun Pen.paintGeneric(spec: ItemSpec) {
        val w = spec.w.toFloat(); val h = spec.h.toFloat()
        val z = heightOf(spec.typeId, spec.category)
        val base = when (spec.category) {
            "kitchen", "equipment" -> Pal.METAL
            "restroom" -> 0xFFD9E2E8.toInt()
            "decor" -> Pal.WOOD
            "lighting" -> Pal.LAMP
            "counter" -> Pal.WOOD_MD
            else -> 0xFF808A98.toInt()
        }
        box(0f, 0f, w - 0.12f, h - 0.12f, 0f, z, base)
        // 正面嵌板
        val c = topFace(0f, 0f, w - 0.26f, h - 0.26f, z * 0.55f)
        line(c.w.x + 3f, c.w.y, c.s.x, c.s.y, Pal.alpha(Pal.OUTLINE, 0.35f), 1.1f)
        line(c.e.x - 3f, c.e.y, c.s.x, c.s.y, Pal.alpha(Pal.OUTLINE, 0.35f), 1.1f)
    }

    /* ------------------------------------------------------------ 裝飾 */

    private fun Pen.paintPotPlant(spec: ItemSpec) {
        val potBase = Pal.POT_ORG
        // 花盆（上寬下窄的等角錐台）
        box(0f, 0f, 0.40f, 0.40f, 0f, 8.5f, Pal.shade(potBase, 0.86f), topMul = 1.0f, leftMul = 0.9f, rightMul = 0.62f, inset = false, ao = 0.3f)
        box(0f, 0f, 0.48f, 0.48f, 8.0f, 11.5f, potBase, topMul = 1.08f, leftMul = 0.94f, rightMul = 0.66f, inset = false, ao = 0.2f)
        val t = topFace(0f, 0f, 0.48f, 0.48f, 11.5f)
        // 盆口與泥土
        fillPoly(pts4(t.n, t.e, t.s, t.w), Pal.SOIL)
        topInset(t, potBase, 0.16f)
        // 盆身花紋
        line(-10f, -5.5f, 0f, 1.0f, Pal.alpha(Pal.POT_LO, 0.7f), 1.2f)
        line(-10f, -3.2f, 0f, 3.2f, Pal.alpha(Pal.POT_HI, 0.5f), 1.0f)
        line(10f, -5.5f, 0f, 1.0f, Pal.alpha(Pal.POT_LO, 0.7f), 1.2f)
        // 葉子：由盆口往上、往外層層散開，越外側越深
        val cx = 0f
        val cy = -11.5f
        val h1 = artHash(spec.seed * 17 + 3)
        val lean = ((h1 ushr 6) and 7) - 3.5f
        // 後層（深色）
        leaf(cx - 2f, cy, 21f, 5.0f, -126f, Pal.LEAF_LO, Pal.LEAF)
        leaf(cx + 2f, cy, 21f, 5.0f, -54f, Pal.LEAF_LO, Pal.LEAF)
        leaf(cx, cy, 26f, 6.0f, -90f + lean, Pal.LEAF_LO, Pal.LEAF)
        // 中層
        leaf(cx - 2f, cy, 24f, 5.2f, -142f, Pal.LEAF, Pal.LEAF_HI)
        leaf(cx + 2f, cy, 24f, 5.2f, -38f, Pal.LEAF, Pal.LEAF_HI)
        leaf(cx - 1f, cy, 23f, 4.8f, -104f, 0xFF6DB04A.toInt(), Pal.LEAF_HI)
        leaf(cx + 1f, cy, 23f, 4.8f, -76f, 0xFF6DB04A.toInt(), Pal.LEAF_HI)
        // 前層（亮）
        leaf(cx - 1f, cy + 1f, 17f, 4.4f, -158f, 0xFF77BC52.toInt(), 0xFFB6E884.toInt())
        leaf(cx + 1f, cy + 1f, 17f, 4.4f, -22f, 0xFF77BC52.toInt(), 0xFFB6E884.toInt())
        leaf(cx, cy + 1f, 16f, 4.0f, -90f, 0xFF8FD05E.toInt(), 0xFFD0F0A0.toInt())
        // 幾顆小果實／新芽
        fillCircle(cx - 6f, cy - 20f, 2.0f, Pal.LEAF_HI)
        fillCircle(cx - 6.5f, cy - 20.6f, 0.8f, 0xFFD8F2A8.toInt())
        fillCircle(cx + 7f, cy - 15f, 1.8f, Pal.LEAF_HI)
    }

    private fun Pen.paintFlowerStand(spec: ItemSpec) {
        // 木製花架：四腳 + 層板
        val wood = 0xFF8A5F38.toInt()
        for (lx in floatArrayOf(-14f, 14f)) {
            fillRect(lx - 1.5f, -12f, lx + 1.5f, 6f, Pal.WOOD_SH)
            fillRect(lx - 1.5f, -12f, lx - 0.4f, 6f, Pal.WOOD_MD)
        }
        box(0f, 0f, 0.62f, 0.62f, 12f, 15f, wood, topMul = 1.14f, leftMul = 0.86f, rightMul = 0.62f)
        // 下層板
        box(0f, 0f, 0.56f, 0.56f, 5f, 7f, Pal.shade(wood, 0.8f), topMul = 1.05f, inset = false)
        // 三盆花
        val cols = intArrayOf(Pal.SHIRT_PNK, 0xFFF2C14E.toInt(), 0xFFE85A4A.toInt())
        for (i in 0 until 3) {
            val fx = (i - 1) * 9.5f
            val fy = -15f - (if (i == 1) 3.0f else 0f)
            // 花盆
            fillRRect(fx - 3.2f, fy - 4.0f, fx + 3.2f, fy + 1.0f, 1.4f, if (i == 1) 0xFFE8E0D0.toInt() else Pal.POT_ORG)
            fillRect(fx - 2.4f, fy - 3.6f, fx - 1.4f, fy, Pal.alpha(Pal.WHITE, 0.35f))
            fillOval(fx, fy - 4.0f, 3.2f, 1.2f, Pal.LEAF_LO)
            // 花莖與花朵
            leaf(fx - 1f, fy - 4.5f, 7f, 1.7f, -140f, Pal.LEAF, Pal.LEAF_HI)
            leaf(fx + 1f, fy - 4.5f, 7f, 1.7f, -40f, Pal.LEAF, Pal.LEAF_HI)
            leaf(fx, fy - 4.5f, 8f, 1.8f, -90f, Pal.LEAF_LO, Pal.LEAF)
            for (k in 0 until 3) {
                val a = -90f + (k - 1) * 32f
                val px = fx + cos(deg(a)) * 6.2f
                val py = fy - 5.0f + sin(deg(a)) * 7.0f
                fillCircle(px, py, 3.0f, cols[i])
                fillCircle(px - 0.8f, py - 0.9f, 1.4f, Pal.hi(cols[i], 0.45f))
                fillCircle(px, py, 1.1f, 0xFFF2C14E.toInt())
            }
        }
        // 緞帶
        fillRRect(-16f, 1.0f, 16f, 3.6f, 1.0f, 0xFFD9534A.toInt())
        fillRect(-15f, 1.4f, 15f, 2.0f, Pal.alpha(Pal.WHITE, 0.3f))
    }

    private fun Pen.paintPainting(spec: ItemSpec) {
        // 畫架 + 山水掛軸
        val wood = 0xFF6B4526.toInt()
        // 畫架後腳
        line(-11f, 6f, -6f, -34f, Pal.WOOD_SH, 2.2f)
        line(11f, 6f, 6f, -34f, Pal.WOOD_SH, 2.2f)
        // 掛軸紙面
        val paperL = -13f; val paperR = 13f; val paperT = -40f; val paperB = -6f
        fillRect(paperL - 1.2f, paperT - 1.2f, paperR + 1.2f, paperB + 1.2f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRectGrad(paperL, paperT, paperR, paperB, 0xFFF4EAD0.toInt(), 0xFFE2D2AE.toInt())
        // 綾邊
        fillRect(paperL, paperT, paperL + 2.0f, paperB, 0xFF8C7A4E.toInt())
        fillRect(paperR - 2.0f, paperT, paperR, paperB, 0xFF8C7A4E.toInt())
        fillRect(paperL, paperB - 2.4f, paperR, paperB, 0xFF8C7A4E.toInt())
        // 山水：遠山、中山、近山與太陽
        fun mountain(baseY: Float, peakX: Float, peakY: Float, halfW: Float, col: Int) {
            fillPoly(
                floatArrayOf(paperL + 2.6f, baseY, peakX - halfW, baseY, peakX - halfW * 0.35f, lerp(baseY, peakY, 0.55f), peakX, peakY, peakX + halfW * 0.45f, lerp(baseY, peakY, 0.5f), peakX + halfW, baseY, paperR - 2.6f, baseY),
                col
            )
        }
        mountain(-18f, -3f, -31f, 9f, 0xFFB9C4C0.toInt())
        mountain(-16f, 5f, -27f, 8f, 0xFF8A9E9A.toInt())
        mountain(-14f, -5f, -23f, 8.5f, 0xFF5F7A74.toInt())
        mountain(-11f, 4f, -19f, 7f, 0xFF3E5A54.toInt())
        fillCircle(6f, -33f, 2.6f, 0xFFD9534A.toInt())
        fillCircle(5.4f, -33.6f, 1.1f, Pal.hi(0xFFD9534A.toInt(), 0.4f))
        // 雲
        fillOval(-5f, -25f, 4.5f, 1.2f, Pal.alpha(Pal.WHITE, 0.7f))
        fillOval(2f, -21f, 3.8f, 1.0f, Pal.alpha(Pal.WHITE, 0.55f))
        // 松樹剪影
        line(-9f, -6f, -8.5f, -14f, 0xFF2E3A2C.toInt(), 1.2f)
        fillOval(-8.6f, -14f, 3.2f, 1.5f, 0xFF2E3A2C.toInt())
        fillOval(-10.4f, -11.5f, 2.4f, 1.1f, 0xFF2E3A2C.toInt())
        // 落款紅印
        fillRect(7.5f, -12.5f, 10.5f, -9.5f, 0xFFB63A2A.toInt())
        fillRect(8.2f, -12.0f, 9.8f, -10.0f, 0xFFF0E4C8.toInt())
        // 上下木軸
        fillRRect(-16f, paperT - 3.8f, 16f, paperT - 0.4f, 1.8f, wood)
        fillRect(-15f, paperT - 3.4f, 14f, paperT - 2.5f, Pal.WOOD_HI)
        fillRRect(-16f, paperB - 0.4f, 16f, paperB + 3.2f, 1.8f, wood)
        fillRect(-15f, paperB + 0.2f, 14f, paperB + 1.0f, Pal.WOOD_HI)
        // 掛繩
        line(-15f, paperT - 3.0f, 0f, paperT - 8.5f, 0xFF4A3A26.toInt(), 1.0f)
        line(15f, paperT - 3.0f, 0f, paperT - 8.5f, 0xFF4A3A26.toInt(), 1.0f)
        // 畫架橫檔
        fillRRect(-17f, -6.4f, 17f, -3.6f, 1.2f, wood)
        fillRect(-16f, -6.0f, 15f, -5.2f, Pal.WOOD_HI)
        // 落地腳
        fillRRect(-16f, 3.5f, -9f, 6.5f, 1.2f, Pal.WOOD_SH)
        fillRRect(9f, 3.5f, 16f, 6.5f, 1.2f, Pal.WOOD_SH)
    }

    private fun Pen.paintCarpet(spec: ItemSpec) {
        val w = spec.w.toFloat(); val h = spec.h.toFloat()
        val t = topFace(0f, 0f, w - 0.14f, h - 0.14f, 1.5f)
        // 地毯底（深紅）＋外框
        val base = 0xFF8E2420.toInt()
        fillPoly(pts4(t.n, t.e, t.s, t.w), base)
        // 金色花邊
        val gold = 0xFFD9A441.toInt()
        val k = 0.90f
        val c = V(t.cx, t.cy)
        fun inner(p: V, kk: Float = k) = V(lerp(p.x, c.x, 1f - kk), lerp(p.y, c.y, 1f - kk))
        strokePoly(pts4(inner(t.n), inner(t.e), inner(t.s), inner(t.w)), gold, 1.6f)
        strokePoly(pts4(inner(t.n, 0.80f), inner(t.e, 0.80f), inner(t.s, 0.80f), inner(t.w, 0.80f)), Pal.alpha(gold, 0.55f), 0.9f)
        // 中央菱形花紋
        val innerK = 0.5f
        val med = pts4(inner(t.n, innerK), inner(t.e, innerK), inner(t.s, innerK), inner(t.w, innerK))
        fillPoly(med, 0xFFB23A2A.toInt())
        strokePoly(med, gold, 1.2f)
        val med2 = pts4(inner(t.n, 0.3f), inner(t.e, 0.3f), inner(t.s, 0.3f), inner(t.w, 0.3f))
        fillPoly(med2, 0xFFD9A441.toInt())
        fillPoly(pts4(inner(t.n, 0.18f), inner(t.e, 0.18f), inner(t.s, 0.18f), inner(t.w, 0.18f)), 0xFF8E2420.toInt())
        // 角落小花
        for (p in listOf(t.n, t.e, t.s, t.w)) {
            val q = inner(p, 0.76f)
            fillCircle(q.x, q.y, 1.7f, gold)
            fillCircle(q.x, q.y, 0.8f, 0xFF8E2420.toInt())
        }
        // 織紋（斜向淡線）
        for (i in 1..5) {
            val u = i / 6f
            val a = t.at(u, 0.02f); val b = t.at(u, 0.98f)
            line(a.x, a.y, b.x, b.y, Pal.alpha(0xFF000000.toInt(), 0.07f), 0.9f)
            val a2 = t.at(0.02f, u); val b2 = t.at(0.98f, u)
            line(a2.x, a2.y, b2.x, b2.y, Pal.alpha(Pal.WHITE, 0.05f), 0.9f)
        }
        // 兩端流蘇
        val f0 = t.at(0f, 0f); val f1 = t.at(0f, 1f)
        for (i in 0 until 7) {
            val a = lerpV(f0, f1, (i + 0.5f) / 7f)
            line(a.x - 1.5f, a.y, a.x - 4.0f, a.y + 1.2f, gold, 0.9f)
        }
        val g0 = t.at(1f, 0f); val g1 = t.at(1f, 1f)
        for (i in 0 until 7) {
            val a = lerpV(g0, g1, (i + 0.5f) / 7f)
            line(a.x + 1.5f, a.y, a.x + 4.0f, a.y + 1.2f, gold, 0.9f)
        }
        strokePoly(pts4(t.n, t.e, t.s, t.w), Pal.alpha(Pal.OUTLINE, 0.8f), 1.1f)
    }

    private fun Pen.paintLanternRow(spec: ItemSpec) {
        // 立桿 + 彎臂 + 兩顆紅燈籠
        val pole = 0xFF4A2E1A.toInt()
        val fx = -4f
        // 底座
        fillOval(fx, 3f, 8f, 3.4f, Pal.alpha(0xFF000000.toInt(), 0.35f))
        fillOval(fx, 1.5f, 6.2f, 2.8f, 0xFF3A2A1E.toInt())
        fillOval(fx, 0f, 5.2f, 2.2f, 0xFF5A4030.toInt())
        // 立桿
        fillRect(fx - 1.8f, -42f, fx + 1.8f, 1.5f, pole)
        fillRect(fx - 1.8f, -42f, fx - 0.7f, 1.5f, 0xFF7A5232.toInt())
        fillRect(fx + 0.7f, -42f, fx + 1.8f, 1.5f, 0xFF2E1B0E.toInt())
        fillCircle(fx, -43f, 2.2f, 0xFFD9A441.toInt())
        fillCircle(fx - 0.5f, -43.6f, 0.8f, Pal.LAMP_HI)
        // 彎臂
        strokePoly(floatArrayOf(fx, -40f, fx + 4f, -44.5f, fx + 18f, -45f, fx + 24f, -42f), pole, 2.0f, close = false)
        strokePoly(floatArrayOf(fx + 0.5f, -40.2f, fx + 4.5f, -44.0f, fx + 18f, -44.4f), 0xFF7A5232.toInt(), 0.7f, close = false)

        // 燈籠一（左，較高）
        lantern(fx + 8.5f, -43.5f, 6.4f, 13f)
        // 燈籠二（右，較低）
        lantern(fx + 22f, -41.0f, 7.0f, 14.5f)
    }

    private fun Pen.lantern(cx: Float, hangY: Float, rx: Float, ry: Float) {
        val cy = hangY + ry + 0.5f
        // 光暈
        fillOval(cx, cy, rx * 2.5f, rx * 2.1f, Pal.alpha(0xFFFFB74D.toInt(), 0.12f))
        fillOval(cx, cy, rx * 1.9f, rx * 1.5f, Pal.alpha(0xFFFFC45C.toInt(), 0.16f))
        // 吊繩
        line(cx, hangY, cx, cy - ry - 1.4f, 0xFF3A2A1E.toInt(), 1.0f)
        // 燈身
        fillOval(cx, cy, rx + 0.9f, ry + 0.9f, Pal.alpha(Pal.OUTLINE, 0.85f))
        fillOvalGrad(cx, cy, rx, ry, cx - rx, cy - ry, cx + rx, cy + ry, Pal.LANTERN_HI, Pal.RED_MD)
        // 紙條紋（縱向弧線）
        for (i in -2..2) {
            val f = i / 3f
            val half = rx * sqrt(max(0f, 1f - f * f))
            line(cx + f * rx, cy - half, cx + f * rx, cy + half, Pal.alpha(Pal.RED_LO, 0.45f), 0.9f)
        }
        // 橫向紙圈
        for (i in -1..1) {
            val y = cy + i * ry * 0.42f
            val half = rx * sqrt(max(0f, 1f - (i * 0.42f) * (i * 0.42f)))
            line(cx - half, y, cx + half, y, Pal.alpha(Pal.LANTERN_HI, 0.45f), 0.8f)
        }
        // 左側受光
        fillOvalGrad(cx - rx * 0.38f, cy - ry * 0.2f, rx * 0.32f, ry * 0.62f, cx - rx * 0.7f, cy, cx, cy, Pal.alpha(0xFFFFE0A0.toInt(), 0.75f), Pal.alpha(0xFFFFE0A0.toInt(), 0f))
        // 上下金蓋
        fillRRect(cx - rx * 0.55f, cy - ry - 2.4f, cx + rx * 0.55f, cy - ry + 0.6f, 1.2f, 0xFF8A6A2E.toInt())
        fillRect(cx - rx * 0.4f, cy - ry - 2.0f, cx + rx * 0.2f, cy - ry - 1.2f, Pal.LAMP_HI)
        fillRRect(cx - rx * 0.5f, cy + ry - 0.6f, cx + rx * 0.5f, cy + ry + 2.2f, 1.2f, 0xFF8A6A2E.toInt())
        fillRect(cx - rx * 0.34f, cy + ry + 0.2f, cx + rx * 0.16f, cy + ry + 0.9f, Pal.LAMP_HI)
        // 流蘇
        line(cx, cy + ry + 2.2f, cx, cy + ry + 6.5f, 0xFFD9A441.toInt(), 1.1f)
        fillPoly(floatArrayOf(cx, cy + ry + 5.0f, cx + 1.6f, cy + ry + 8.4f, cx - 1.6f, cy + ry + 8.4f), Pal.RED)
    }

    private fun Pen.paintNeonSign(spec: ItemSpec) {
        // 立式霓虹招牌：底座、兩根腳、圓角燈箱、霓虹文字與外框燈管
        // 光暈
        fillOval(0f, -24f, 30f, 23f, Pal.alpha(Pal.NEON_PINK, 0.10f))
        fillOval(2f, -26f, 24f, 19f, Pal.alpha(Pal.NEON_CYAN, 0.10f))
        // 腳
        fillRect(-11f, -12f, -8f, 4f, Pal.METAL_LO)
        fillRect(8f, -12f, 11f, 4f, Pal.METAL_LO)
        fillRect(-15f, 1.5f, -5f, 4f, Pal.METAL_SH)
        fillRect(5f, 1.5f, 15f, 4f, Pal.METAL_SH)
        fillRect(-13f, 0.2f, -7f, 1.8f, Pal.METAL_MD)
        fillRect(7f, 0.2f, 13f, 1.8f, Pal.METAL_MD)
        // 燈箱
        val l = -19f; val r = 19f; val t = -36f; val b = -10f
        fillRRect(l - 1.2f, t - 1.2f, r + 1.2f, b + 1.2f, 4.5f, Pal.alpha(Pal.OUTLINE, 0.95f))
        fillRRectGrad(l, t, r, b, 3.6f, l, t, r, b, 0xFF1A2238.toInt(), 0xFF10101C.toInt())
        fillRRect(l + 2.0f, t + 2.0f, r - 2.0f, t + 4.0f, 1.0f, Pal.alpha(0xFF5A6A9A.toInt(), 0.5f))
        // 霓虹外框燈管
        strokeRRect(l + 2.6f, t + 2.8f, r - 2.6f, b - 2.6f, 3.0f, Pal.alpha(Pal.NEON_PINK, 0.35f), 3.4f)
        strokeRRect(l + 2.6f, t + 2.8f, r - 2.6f, b - 2.6f, 3.0f, Pal.NEON_PINK, 1.5f)
        strokeRRect(l + 2.6f, t + 2.8f, r - 2.6f, b - 2.6f, 3.0f, Pal.alpha(0xFFFFD0E8.toInt(), 0.8f), 0.6f)
        // 霓虹文字「OPEN」
        text("OPEN", 0f, -19.4f, 9.6f, Pal.alpha(Pal.NEON_CYAN, 0.32f), bold = true)
        text("OPEN", 0f, -19.4f, 9.6f, Pal.NEON_CYAN, bold = true)
        text("OPEN", 0f, -19.4f, 9.6f, Pal.alpha(0xFFFFFFFF.toInt(), 0.35f), bold = true)
        // 小碗圖示（熱食）
        strokeOval(-3.2f, -0.2f, 0f, 0f, Pal.alpha(0, 0f), 0.1f)
        arc(0f, -16.2f, 6.0f, 3.0f, 0f, 180f, Pal.alpha(Pal.NEON_YEL, 0.35f), 2.6f)
        arc(0f, -16.2f, 6.0f, 3.0f, 0f, 180f, Pal.NEON_YEL, 1.2f)
        line(-5.2f, -16.2f, 5.2f, -16.2f, Pal.NEON_YEL, 1.2f)
        // 蒸氣
        line(-2.2f, -21.0f, -1.2f, -23.0f, Pal.alpha(Pal.NEON_CYAN, 0.7f), 1.0f)
        line(1.8f, -21.2f, 2.4f, -23.2f, Pal.alpha(Pal.NEON_CYAN, 0.7f), 1.0f)
        // 底部小燈
        fillCircle(-10f, -12.8f, 1.2f, Pal.NEON_GRN)
        fillCircle(10f, -12.8f, 1.2f, Pal.NEON_YEL)
    }

    private fun Pen.paintAquarium(spec: ItemSpec) {
        val w = 1.86f; val h = 0.8f
        // 底櫃（深木色）
        box(0f, 0f, w, h, 0f, 15f, 0xFF3A2414.toInt(), topMul = 1.14f, leftMul = 0.88f, rightMul = 0.62f, ao = 0.3f)
        // 櫃門線
        val door = topFace(0f, 0f, w - 0.12f, h - 0.08f, 8.5f)
        line(door.w.x + 4f, door.w.y, door.s.x - 3f, door.s.y, Pal.alpha(Pal.WOOD_HI, 0.35f), 1.0f)
        line(door.e.x - 4f, door.e.y, door.s.x + 3f, door.s.y, Pal.alpha(Pal.WOOD_HI, 0.25f), 1.0f)
        fillCircle(-8f, -4f, 1.2f, Pal.LAMP_MD)
        fillCircle(8f, -4f, 1.2f, Pal.LAMP_MD)
        // 玻璃缸：先畫後玻璃框，再畫水
        val gl = -28f; val gr = 28f; val gt = -37f; val gb = -16f
        // 水的體積（半透明、帶漸層）
        fillRectGrad(gl, gt + 2f, gr, gb - 1.4f, 0xFF3F8FB8.toInt(), 0xFF1F5272.toInt())
        // 底面沙石
        fillRect(gl, gb - 3.2f, gr, gb - 1.4f, 0xFFCDBB92.toInt())
        for (i in 0 until 9) {
            fillCircle(gl + 3f + i * 5.5f, gb - 2.6f + ((i * 7) % 3) * 0.4f, 1.0f, if (i % 2 == 0) 0xFFA8926A.toInt() else 0xFFE6D8B8.toInt())
        }
        // 水草
        leaf(-20f, gb - 3f, 12f, 2.2f, -80f, Pal.LEAF, Pal.LEAF_HI)
        leaf(-18f, gb - 3f, 9f, 1.8f, -55f, Pal.LEAF_LO, Pal.LEAF)
        leaf(19f, gb - 3f, 13f, 2.2f, -100f, Pal.LEAF, Pal.LEAF_HI)
        leaf(21f, gb - 3f, 8f, 1.8f, -125f, Pal.LEAF_LO, Pal.LEAF)
        // 魚
        val fishY = arrayOf(-31f, -25.5f, -21.5f, -28f, -23f, -33f)
        val fishX = arrayOf(-15f, 6f, -4f, 14f, -19f, 16f)
        val fishC = intArrayOf(0xFFFF8A3C.toInt(), 0xFFFFE08A.toInt(), 0xFFE85A4A.toInt(), 0xFFFFF2D8.toInt(), 0xFFF2B44E.toInt(), 0xFF6FD0E0.toInt())
        for (i in fishY.indices) {
            val fx = fishX[i]; val fy = fishY[i]
            val dir = if (i % 2 == 0) 1f else -1f
            fillOval(fx, fy, 3.3f, 1.7f, fishC[i])
            fillPoly(floatArrayOf(fx - dir * 3.0f, fy, fx - dir * 5.4f, fy - 1.8f, fx - dir * 5.4f, fy + 1.8f), fishC[i])
            fillCircle(fx + dir * 1.6f, fy - 0.3f, 0.55f, 0xFF1A1A22.toInt())
            fillCircle(fx + dir * 1.8f, fy - 0.5f, 0.22f, Pal.WHITE)
            line(fx - 0.4f, fy - 1.2f, fx + 0.8f, fy - 1.4f, Pal.alpha(Pal.WHITE, 0.5f), 0.7f)
        }
        // 氣泡
        for (i in 0 until 7) {
            fillCircle(-10f + i * 3.6f, -21f - (i * 5 + 2) % 12, 0.9f, Pal.alpha(0xFFE6F8FF.toInt(), 0.55f))
        }
        // 玻璃反光
        fillPoly(floatArrayOf(gl + 4f, gt + 2f, gl + 10f, gt + 2f, gl + 20f, gb - 1.4f, gl + 14f, gb - 1.4f), Pal.alpha(Pal.WHITE, 0.16f))
        fillPoly(floatArrayOf(gl + 13f, gt + 2f, gl + 16f, gt + 2f, gl + 26f, gb - 1.4f, gl + 23f, gb - 1.4f), Pal.alpha(Pal.WHITE, 0.10f))
        // 頂蓋與燈條
        fillRRect(gl - 2.6f, gt - 3.6f, gr + 2.6f, gt + 0.6f, 1.6f, 0xFF22262E.toInt())
        fillRect(gl - 0.6f, gt - 2.6f, gr + 0.6f, gt - 1.0f, 0xFF9AD8F0.toInt())
        fillRect(gl + 4f, gt - 2.6f, gl + 18f, gt - 1.4f, Pal.WHITE)
        // 玻璃框與外框
        strokeRect(gl, gt + 1.4f, gr, gb - 0.2f, Pal.alpha(Pal.OUTLINE, 0.9f), 1.6f)
        line(gl + 1.4f, gt + 2.6f, gl + 1.4f, gb - 2f, Pal.alpha(Pal.WHITE, 0.35f), 1.0f)
        line(gr - 1.4f, gt + 2.6f, gr - 1.4f, gb - 2f, Pal.alpha(Pal.SKY_HI, 0.25f), 1.0f)
    }

    private fun Pen.paintScreen(spec: ItemSpec) {
        // 三扇木雕屏風（鋸齒狀排列）
        val wood = 0xFF5A3A20.toInt()
        val woodHi = 0xFF8A5F38.toInt()
        val panelW = 18f; val panelH = 32f
        val baseY = 4f
        // 三片：左後、中前、右後（透視用不同 y）
        val xs = floatArrayOf(-20f, 0f, 18f)
        val ys = floatArrayOf(-10f, 0f, -9f)
        for (i in 0 until 3) {
            val x0 = xs[i] - panelW / 2f
            val x1 = xs[i] + panelW / 2f
            val top = ys[i] - panelH
            // 框
            fillRect(x0 - 1.2f, top - 1.2f, x1 + 1.2f, ys[i] + 2f, Pal.alpha(Pal.OUTLINE, 0.9f))
            fillRectGrad(x0, top, x1, ys[i], woodHi, wood)
            // 內板（糊紙）
            fillRectGrad(x0 + 2.2f, top + 2.2f, x1 - 2.2f, ys[i] - 4f, 0xFFF0E6CC.toInt(), 0xFFD9C8A2.toInt())
            // 格子
            for (k in 1..2) {
                val xx = x0 + 2.2f + (x1 - x0 - 4.4f) * k / 3f
                line(xx, top + 2.2f, xx, ys[i] - 4f, Pal.alpha(wood, 0.75f), 0.9f)
            }
            for (k in 1..3) {
                val yy = top + 2.2f + (ys[i] - 4f - top - 2.2f) * k / 4f
                line(x0 + 2.2f, yy, x1 - 2.2f, yy, Pal.alpha(wood, 0.65f), 0.9f)
            }
            // 木雕花紋（中央小梅花）
            val mx = (x0 + x1) / 2f
            val my = top + panelH * 0.42f
            fillCircle(mx, my, 2.4f, 0xFFB23A2A.toInt())
            fillCircle(mx, my, 1.0f, Pal.LAMP_MD)
            // 底部腳座
            fillRect(x0 - 1.8f, ys[i], x1 + 1.8f, ys[i] + 2.6f, Pal.WOOD_SH)
            fillRect(x0 - 1.4f, ys[i], x1 + 1.4f, ys[i] + 1.0f, woodHi)
            // 頂部亮邊
            fillRect(x0 - 0.6f, top - 0.4f, x1 + 0.6f, top + 0.6f, Pal.hi(woodHi, 0.3f))
        }
    }

    private fun Pen.paintPhotoWall(spec: ItemSpec) {
        // 直立相框牆：木底板 + 相框 + 金色星星
        val base = 0xFF3A2414.toInt()
        box(0f, 0f, 0.9f, 0.26f, 0f, 5f, Pal.WOOD_DARK, topMul = 1.1f, leftMul = 0.9f, rightMul = 0.66f)
        fillRect(-2f, -4f, 2f, 5f, Pal.WOOD_SH)
        val l = -21f; val r = 21f; val t = -34f; val b = -5f
        fillRRect(l - 1f, t - 1f, r + 1f, b + 1f, 2f, Pal.alpha(Pal.OUTLINE, 0.95f))
        fillRRectGrad(l, t, r, b, 1.5f, l, t, r, b, 0xFF6B4526.toInt(), base)
        // 相框 3x3
        val cols = intArrayOf(0xFF8FB6DD.toInt(), 0xFFE8B96A.toInt(), 0xFFD98A7A.toInt(), 0xFF9CCF9A.toInt(), 0xFFB0A6D8.toInt(), 0xFFF2D8A0.toInt(), 0xFF7FB4C8.toInt(), 0xFFE0A0C0.toInt(), 0xFFA8D8A0.toInt())
        for (i in 0 until 9) {
            val cx = -14f + (i % 3) * 14f
            val cy = -28.5f + (i / 3) * 8.0f
            fillRect(cx - 5.6f, cy - 3.3f, cx + 5.6f, cy + 3.3f, 0xFFEADFC2.toInt())
            fillRect(cx - 4.4f, cy - 2.2f, cx + 4.4f, cy + 2.2f, cols[i])
            // 照片裡的小人剪影
            fillCircle(cx - 0.8f, cy - 0.7f, 1.3f, 0xFF4A3A2A.toInt())
            fillRRect(cx - 2.2f, cy + 0.4f, cx + 0.8f, cy + 2.2f, 0.8f, 0xFF4A3A2A.toInt())
            fillRect(cx - 4.4f, cy - 2.2f, cx + 4.4f, cy - 1.6f, Pal.alpha(Pal.WHITE, 0.3f))
        }
        // 金色星星貼紙與簽名線
        star(16f, -31.5f, 3.4f, Pal.LAMP_MD)
        line(-16f, -7.8f, -2f, -7.8f, Pal.alpha(Pal.LAMP_HI, 0.7f), 0.9f)
        line(4f, -7.2f, 15f, -7.2f, Pal.alpha(Pal.LAMP_HI, 0.55f), 0.9f)
    }

    private fun Pen.star(cx: Float, cy: Float, r: Float, col: Int) {
        val pts = ArrayList<Float>(20)
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.45f
            val a = deg(-90f + i * 36f)
            pts.add(cx + cos(a) * rad); pts.add(cy + sin(a) * rad)
        }
        fillPoly(pts.toFloatArray(), col)
        fillCircle(cx - r * 0.2f, cy - r * 0.2f, r * 0.22f, Pal.alpha(Pal.WHITE, 0.7f))
    }

    private fun Pen.paintFountain(spec: ItemSpec) {
        // 兩層石盆噴水池
        val stone = 0xFF8C99A8.toInt()
        val stoneHi = 0xFFB6C2CE.toInt()
        fillOval(0f, 2f, 62f, 31f, Pal.alpha(0xFF000000.toInt(), 0.35f))
        // 外盆
        fillOval(0f, 0f, 58f, 29f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOvalGrad(0f, -1f, 56f, 27f, 0f, -28f, 0f, 26f, stoneHi, stone)
        fillOval(0f, -3.5f, 52f, 25f, Pal.shade(stone, 0.85f))
        // 水面
        fillOvalGrad(0f, -3.5f, 49f, 23f, 0f, -26f, 0f, 20f, 0xFF5BB0D4.toInt(), 0xFF2E6E96.toInt())
        // 水波紋
        strokeOval(0f, -3.5f, 40f, 18.5f, Pal.alpha(Pal.WHITE, 0.30f), 1.0f)
        strokeOval(2f, -3.5f, 27f, 12f, Pal.alpha(Pal.WHITE, 0.24f), 0.9f)
        strokeOval(-2f, -3.5f, 15f, 6.5f, Pal.alpha(Pal.WHITE, 0.2f), 0.8f)
        // 盆沿高光
        strokeOval(0f, -1.5f, 55.5f, 26.5f, Pal.alpha(Pal.WHITE, 0.35f), 1.3f)
        arc(0f, 14f, 55f, 24f, 20f, 140f, Pal.alpha(0xFF000000.toInt(), 0.25f), 2.0f)
        // 中央柱
        fillRRect(-5f, -18f, 5f, 2f, 2f, stone)
        fillRect(-5f, -18f, -2f, 2f, stoneHi)
        fillRect(2f, -18f, 5f, 2f, Pal.shade(stone, 0.74f))
        // 上層小盆
        fillOval(0f, -18f, 22f, 11f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOvalGrad(0f, -18.5f, 21f, 10f, 0f, -28f, 0f, -8f, stoneHi, stone)
        fillOval(0f, -20f, 18f, 8.2f, 0xFF4A9FC4.toInt())
        strokeOval(0f, -20f, 13f, 5.6f, Pal.alpha(Pal.WHITE, 0.3f), 0.8f)
        // 中央小柱與頂球
        fillRRect(-2.4f, -30f, 2.4f, -20f, 1f, stone)
        fillRect(-2.4f, -30f, -1.2f, -20f, stoneHi)
        fillCircle(0f, -31f, 3.0f, stoneHi)
        fillCircle(-0.8f, -31.8f, 1.0f, Pal.WHITE)
        // 水柱
        for (i in -2..2) {
            val a = deg(-90f + i * 14f)
            val ex = cos(a) * 26f
            val ey = -22f - sin(a) * 22f + 14f
            strokePoly(floatArrayOf(0f, -33f, cos(deg(-90f + i * 8f)).toFloat() * 12f, -42f, ex, ey), Pal.alpha(0xFFD6F0FF.toInt(), 0.65f), 1.3f, close = false)
        }
        // 水滴
        for (i in 0 until 10) {
            val h = artHash(i * 31 + 7)
            val u = ((h ushr 5) and 63) / 63f
            fillCircle((u - 0.5f) * 80f, -8f - ((h ushr 12) and 15), 0.9f + ((h ushr 20) and 3) * 0.3f, Pal.alpha(0xFFD6F0FF.toInt(), 0.6f))
        }
        // 池邊小燈
        for (i in 0 until 6) {
            val a = deg(i * 60f + 15f)
            val lx = cos(a) * 48f; val ly = 0.5f + sin(a) * 22f
            fillCircle(lx, ly, 2.2f, Pal.alpha(0xFFFFE08A.toInt(), 0.3f))
            fillCircle(lx, ly, 1.2f, Pal.LAMP_HI)
        }
    }

    private fun Pen.paintJukebox(spec: ItemSpec) {
        // 點唱機：木箱 + 拱頂 + 玻璃窗 + 霓虹
        fillOval(0f, 4f, 24f, 11f, Pal.alpha(0xFF000000.toInt(), 0.35f))
        // 底座
        box(0f, 0f, 0.62f, 0.5f, 0f, 6f, 0xFF3A2414.toInt())
        // 機身
        val body = 0xFF5A2E1E.toInt()
        fillRRect(-17f, -34f, 17f, 6f, 7f, Pal.alpha(Pal.OUTLINE, 0.95f))
        fillRRectGrad(-16f, -33f, 16f, 5.5f, 6.2f, -16f, -33f, 16f, 6f, 0xFF8A4A2A.toInt(), body)
        // 拱頂玻璃窗
        val wx = -11.5f; val wy = -28.5f; val wr = 11.5f; val wh = 17f
        fillRRect(wx - 1.2f, wy - 1.2f, wx + wr * 2 + 1.2f, wy + wh + 1.2f, 8f, Pal.alpha(Pal.LAMP_MD, 0.9f))
        fillRRectGrad(wx, wy, wx + wr * 2, wy + wh, 7f, wx, wy, wx + wr * 2, wy + wh, 0xFF223448.toInt(), 0xFF0E1826.toInt())
        // 唱片
        val vx = 0f; val vy = wy + 8.4f
        fillCircle(vx, vy, 6.6f, 0xFF16161E.toInt())
        strokeCircle(vx, vy, 5.2f, Pal.alpha(0xFF4A4A5A.toInt(), 0.8f), 0.7f)
        strokeCircle(vx, vy, 4.0f, Pal.alpha(0xFF4A4A5A.toInt(), 0.6f), 0.6f)
        fillCircle(vx, vy, 2.2f, 0xFFD9534A.toInt())
        fillCircle(vx, vy, 0.7f, 0xFF1A1A22.toInt())
        // 高光弧
        arc(vx, vy, 5.8f, 5.8f, 200f, 50f, Pal.alpha(Pal.WHITE, 0.5f), 1.0f)
        // 選曲按鈕列
        for (i in 0 until 6) {
            fillRRect(wx + 2.0f + i * 3.4f, wy + wh - 3.4f, wx + 4.4f + i * 3.4f, wy + wh - 1.0f, 0.8f, if (i % 2 == 0) Pal.NEON_ORG else Pal.NEON_CYAN)
        }
        // 喇叭網（下半部）
        for (r in 0 until 4) for (c in 0 until 8) {
            fillCircle(-12.6f + c * 3.6f, -5.0f + r * 2.6f, 0.8f, 0xFF1A1014.toInt())
            fillCircle(-12.6f + c * 3.6f - 0.3f, -5.2f + r * 2.6f, 0.3f, Pal.alpha(Pal.LAMP_MD, 0.6f))
        }
        // 側邊霓虹燈條
        fillRRect(-15.2f, -30f, -12.8f, 2f, 1.2f, Pal.alpha(Pal.NEON_PINK, 0.95f))
        fillRRect(12.8f, -30f, 15.2f, 2f, 1.2f, Pal.alpha(Pal.NEON_CYAN, 0.95f))
        fillRRect(-15.0f, -29.5f, -13.6f, 1.0f, 0.7f, Pal.alpha(Pal.WHITE, 0.45f))
        fillRRect(13.0f, -29.5f, 14.4f, 1.0f, 0.7f, Pal.alpha(Pal.WHITE, 0.4f))
        // 頂部小燈與光暈
        fillCircle(0f, -34.6f, 5.0f, Pal.alpha(Pal.NEON_YEL, 0.25f))
        fillCircle(0f, -34.8f, 2.0f, Pal.NEON_YEL)
        fillCircle(-0.5f, -35.3f, 0.7f, Pal.WHITE)
        // 鍍鉻飾條
        line(-16f, 3.4f, 16f, 3.4f, Pal.METAL_HI, 1.3f)
        line(-15f, -31.0f, 15f, -31.0f, Pal.alpha(Pal.METAL_HI, 0.6f), 1.1f)
    }

    private fun Pen.paintAcUnit(spec: ItemSpec) {
        // 分離式冷氣室內機（放在小腳架上）
        fillRect(-13f, -2f, -9f, 3f, Pal.METAL_LO)
        fillRect(9f, -2f, 13f, 3f, Pal.METAL_LO)
        fillRRect(-27f, -28f, 27f, -2f, 6f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(-26f, -27f, 26f, -3f, 5.4f, -26f, -27f, 26f, -3f, 0xFFF6F8F8.toInt(), 0xFFC4CCD4.toInt())
        // 出風口
        fillRRect(-21f, -12.5f, 21f, -5.0f, 2.4f, 0xFF7A868F.toInt())
        for (i in 0 until 5) {
            fillRect(-19f, -11.4f + i * 1.3f, 19f, -10.6f + i * 1.3f, 0xFF3E474E.toInt())
        }
        // 顯示燈與 logo 條
        fillRRect(12f, -22f, 20f, -18f, 1.2f, 0xFF1E2A32.toInt())
        fillCircle(17.4f, -20f, 1.0f, Pal.NEON_CYAN)
        fillCircle(14.2f, -20f, 0.7f, Pal.NEON_GRN)
        fillRect(-21f, -24.5f, -6f, -23.2f, Pal.alpha(Pal.GRAY_50, 0.5f))
        // 上方受光
        fillRRect(-23f, -26.2f, 15f, -24.6f, 0.7f, Pal.alpha(Pal.WHITE, 0.9f))
        // 冷風（淡藍弧線）
        for (i in 0 until 3) {
            val x = -14f + i * 13f
            strokePoly(floatArrayOf(x, -3f, x - 3f, 2f, x + 1f, 6.5f), Pal.alpha(0xFF9AD8F0.toInt(), 0.35f), 1.2f, close = false)
        }
    }

    private fun Pen.paintStereo(spec: ItemSpec) {
        fillRect(-15f, 1.5f, -10f, 5f, Pal.WOOD_DEEP)
        fillRect(10f, 1.5f, 15f, 5f, Pal.WOOD_DEEP)
        fillRRect(-20f, -23f, 20f, 3f, 2.5f, Pal.alpha(Pal.OUTLINE, 0.95f))
        fillRRectGrad(-19f, -22f, 19f, 2.4f, 2.0f, -19f, -22f, 19f, 2.4f, 0xFF7A5232.toInt(), Pal.WOOD_SH)
        // 喇叭單體
        for (sx in floatArrayOf(-9.6f, 9.6f)) {
            fillCircle(sx, -8f, 7.0f, 0xFF1A1418.toInt())
            fillCircle(sx, -8f, 6.0f, 0xFF2E2A30.toInt())
            fillCircle(sx, -8f, 4.0f, 0xFF46424A.toInt())
            fillCircle(sx - 1.2f, -9.2f, 1.5f, Pal.alpha(Pal.METAL_HI, 0.65f))
            fillCircle(sx, -8f, 1.6f, 0xFF1A1418.toInt())
            fillCircle(sx, -17.5f, 2.2f, 0xFF1A1418.toInt())
            fillCircle(sx, -17.5f, 1.4f, 0xFF46424A.toInt())
        }
        // 中央面板
        fillRRect(-4.5f, -21f, 4.5f, -3f, 1.2f, 0xFF20242C.toInt())
        fillRect(-3.2f, -19.4f, 3.2f, -16.4f, Pal.alpha(Pal.NEON_CYAN, 0.85f))
        line(-3.0f, -15.0f, 3.0f, -15.0f, Pal.alpha(Pal.METAL_HI, 0.6f), 0.7f)
        fillCircle(-2.2f, -11.5f, 1.0f, Pal.NEON_ORG)
        fillCircle(0.2f, -11.5f, 1.0f, Pal.NEON_GRN)
        fillCircle(2.4f, -11.5f, 1.0f, Pal.METAL_MD)
        fillRect(-3.2f, -8f, 3.2f, -5f, 0xFF12141A.toInt())
        for (i in 0 until 4) fillRect(-2.8f + i * 1.6f, -7.6f, -2.0f + i * 1.6f, -5.4f, Pal.GRAY_30)
        // 頂部高光
        fillRect(-17f, -21.4f, 17f, -20.2f, Pal.alpha(Pal.WOOD_HI, 0.55f))
    }

    private fun Pen.paintCeilingLamp(spec: ItemSpec) {
        // 吊燈：細線從上方垂下，燈罩 + 暖色光暈
        val cx = 0f
        val lampY = -34f
        // 光暈
        fillOval(cx, lampY + 16f, 30f, 24f, Pal.alpha(Pal.GLOW_WARM, 0.10f))
        fillOval(cx, lampY + 14f, 21f, 15f, Pal.alpha(Pal.GLOW_WARM, 0.18f))
        fillOval(cx, lampY + 12f, 12f, 9f, Pal.alpha(Pal.LAMP_HI, 0.28f))
        // 吊線
        line(cx, -52f, cx, lampY - 9f, 0xFF2E2A26.toInt(), 1.2f)
        fillCircle(cx, -52f, 2.0f, Pal.METAL_MD)
        // 燈罩（倒梯形碗）
        fillPolyGrad(floatArrayOf(cx - 16f, lampY + 5f, cx - 5f, lampY - 9f, cx + 5f, lampY - 9f, cx + 16f, lampY + 5f), 0f, lampY - 9f, 0f, lampY + 6f, 0xFFE8D9A0.toInt(), 0xFF9A7A3A.toInt())
        fillPolyGrad(floatArrayOf(cx - 16f, lampY + 5f, cx - 5f, lampY - 9f, cx + 5f, lampY - 9f, cx + 16f, lampY + 5f), 0f, lampY - 9f, 0f, lampY + 6f, Pal.alpha(0xFFFFF3C4.toInt(), 0.25f), Pal.alpha(0xFFFFF3C4.toInt(), 0f))
        // 燈罩內側亮面（底部橢圓）
        fillOval(cx, lampY + 5f, 16f, 4.2f, 0xFF7A5E2E.toInt())
        fillOval(cx, lampY + 5.2f, 13.6f, 3.2f, Pal.LAMP_HI)
        fillOval(cx, lampY + 5.2f, 8.0f, 1.9f, Pal.WHITE)
        // 燈罩上的裝飾環
        line(cx - 14.2f, lampY + 2.5f, cx + 14.2f, lampY + 2.5f, Pal.alpha(Pal.WHITE, 0.35f), 1.0f)
        // 玻璃小球
        fillCircle(cx, lampY + 3.5f, 2.4f, Pal.alpha(0xFFFFF8E0.toInt(), 0.9f))
        // 燈罩頂蓋
        fillRRect(cx - 4.5f, lampY - 12f, cx + 4.5f, lampY - 8.2f, 1.6f, Pal.METAL_MD)
        fillRect(cx - 3.4f, lampY - 11.4f, cx + 1f, lampY - 10.4f, Pal.METAL_HI)
        // 兩道下拉光線
        line(cx - 9f, lampY + 8f, cx - 12f, lampY + 18f, Pal.alpha(Pal.LAMP_HI, 0.16f), 1.6f)
        line(cx + 9f, lampY + 8f, cx + 12f, lampY + 18f, Pal.alpha(Pal.LAMP_HI, 0.14f), 1.6f)
    }

    private fun Pen.paintFridge(spec: ItemSpec) {
        // 商用玻璃門冰箱（1x2 格）：不鏽鋼外框 + 兩扇玻璃門 + 層架食材
        val w = 0.86f; val h = 1.86f; val top = 52f
        box(0f, 0f, w, h, 0f, 5f, 0xFF2E3238.toInt(), topMul = 1.1f, inset = false)
        box(0f, 0f, w, h, 5f, top, Pal.METAL, topMul = 1.12f, leftMul = 0.84f, rightMul = 0.62f, ao = 0.2f)
        // 頂部壓縮機箱
        box(0f, 0f, w - 0.04f, h - 0.04f, top, top + 3.2f, 0xFF4C545C.toInt(), topMul = 1.15f, inset = true)
        val t = topFace(0f, 0f, w - 0.10f, h - 0.10f, top + 3.2f)
        line(t.w.x + 3f, t.w.y, t.s.x - 3f, t.s.y, Pal.alpha(Pal.METAL_HI, 0.4f), 1.0f)
        // 正面（右面 SE）：兩扇玻璃門
        val fr = topFace(0f, 0f, w, h, top - 2f)
        // 右面的四個角：以 topFace 的 s, e 邊為上緣，往下延伸 top-2
        val px0 = fr.s.x; val py0 = fr.s.y
        val px1 = fr.e.x; val py1 = fr.e.y
        val faceH = top - 6f
        fun fp(u: Float, v: Float) = V(lerp(px0, px1, u), lerp(py0, py1, u) + v * faceH)
        // 玻璃門區
        val d0 = fp(0.06f, 0.06f); val d1 = fp(0.47f, 0.06f); val d2 = fp(0.47f, 0.94f); val d3 = fp(0.06f, 0.94f)
        val e0 = fp(0.51f, 0.06f); val e1 = fp(0.93f, 0.06f); val e2 = fp(0.93f, 0.94f); val e3 = fp(0.51f, 0.94f)
        for (quad in listOf(floatArrayOf(d0.x, d0.y, d1.x, d1.y, d2.x, d2.y, d3.x, d3.y), floatArrayOf(e0.x, e0.y, e1.x, e1.y, e2.x, e2.y, e3.x, e3.y))) {
            fillPoly(quad, 0xFF14222E.toInt())
        }
        // 門內冷光（漸層）
        fillPolyGrad(floatArrayOf(d0.x, d0.y, d1.x, d1.y, d2.x, d2.y, d3.x, d3.y), d0.x, d0.y, d3.x, d3.y, 0xFF6FB6D8.toInt(), 0xFF2E6A8A.toInt())
        fillPolyGrad(floatArrayOf(e0.x, e0.y, e1.x, e1.y, e2.x, e2.y, e3.x, e3.y), e0.x, e0.y, e3.x, e3.y, 0xFF6FB6D8.toInt(), 0xFF2E6A8A.toInt())
        // 層架與食材
        for (door in 0..1) {
            val u0 = if (door == 0) 0.08f else 0.53f
            val u1 = if (door == 0) 0.45f else 0.91f
            for (shelf in 0..2) {
                val v = 0.24f + shelf * 0.28f
                val a = fp(u0, v); val b = fp(u1, v)
                line(a.x, a.y, b.x, b.y, Pal.alpha(Pal.WHITE, 0.55f), 1.2f)
                // 食材：飲料瓶、蔬菜、水果
                for (k in 0 until 4) {
                    val u = lerp(u0 + 0.03f, u1 - 0.04f, k / 4f)
                    val p = fp(u, v - 0.02f)
                    val col = when ((shelf * 4 + k + door * 3) % 5) {
                        0 -> 0xFFD9534A.toInt(); 1 -> 0xFFF2C14E.toInt(); 2 -> 0xFF6FA24A.toInt(); 3 -> 0xFFF2E6C8.toInt(); else -> 0xFFE88A3A.toInt()
                    }
                    fillRRect(p.x - 2.1f, p.y - 6.2f, p.x + 2.1f, p.y, 1.0f, col)
                    fillRect(p.x - 1.5f, p.y - 5.6f, p.x - 0.7f, p.y - 0.8f, Pal.alpha(Pal.WHITE, 0.4f))
                    fillRect(p.x - 1.1f, p.y - 7.6f, p.x + 1.1f, p.y - 6.0f, Pal.shade(col, 0.75f))
                }
            }
        }
        // 玻璃反光斜線
        fillPoly(floatArrayOf(d0.x + 2f, d0.y + 2f, d0.x + 6f, d0.y + 2f, d0.x + 15f, d2.y - 4f, d0.x + 11f, d2.y - 4f), Pal.alpha(Pal.WHITE, 0.22f))
        fillPoly(floatArrayOf(e1.x - 9f, e0.y + 2f, e1.x - 5f, e0.y + 2f, e1.x - 3f, e1.y + 16f, e1.x - 7f, e1.y + 16f), Pal.alpha(Pal.WHITE, 0.16f))
        // 門框
        val frame = 0xFF59636C.toInt()
        strokePoly(floatArrayOf(d0.x, d0.y, d1.x, d1.y, d2.x, d2.y, d3.x, d3.y), frame, 1.6f)
        strokePoly(floatArrayOf(e0.x, e0.y, e1.x, e1.y, e2.x, e2.y, e3.x, e3.y), frame, 1.6f)
        // 門把
        line(d1.x - 1.0f, d1.y + 14f, d1.x - 1.0f, d1.y + 40f, Pal.METAL_HI, 1.8f)
        line(e0.x + 1.0f, e0.y + 14f, e0.x + 1.0f, e0.y + 40f, Pal.METAL_HI, 1.8f)
        // 溫度顯示
        val disp = fp(0.5f, -0.02f).let { it }
        fillRRect(disp.x - 5f, top - 1.2f - 50f + 48f - 9f, disp.x + 5f, top - 1.2f - 50f + 48f - 5.2f, 1.0f, 0xFF101820.toInt())
        // 左面：散熱孔
        val lf = topFace(0f, 0f, w, h, top - 3f)
        for (i in 0 until 4) {
            val y = lf.s.y - 10f - i * 3.2f
            line(lf.w.x + 5f, y, lf.s.x - 6f, y + 4.5f, Pal.alpha(Pal.METAL_SH, 0.6f), 1.2f)
        }
        // 底座腳輪
        fillCircle(-25f, 2f, 2.0f, 0xFF1A1C20.toInt())
        fillCircle(20f, 2f, 2.0f, 0xFF1A1C20.toInt())
        fillCircle(-25f, 2f, 0.8f, Pal.METAL_MD)
    }

    private fun Pen.paintCctv(spec: ItemSpec) {
        // 監視器：支架 + 攝影機 + 鏡頭 + 紅燈
        fillRRect(-4f, -24f, 4f, -4f, 1.5f, Pal.METAL_MD)
        fillRect(-4f, -24f, -2f, -4f, Pal.METAL_HI)
        fillRect(-9f, -4f, 9f, 0f, 0xFF3A4048.toInt())
        fillRect(-8f, -3.4f, 6f, -2.2f, Pal.METAL_MD)
        // 攝影機本體
        fillRRect(-15f, -32f, 15f, -20f, 4f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(-14f, -31f, 14f, -21f, 3.4f, -14f, -31f, 14f, -21f, 0xFFF0F2F2.toInt(), 0xFFAEB6BE.toInt())
        fillRect(-11f, -30f, 4f, -29f, Pal.alpha(Pal.WHITE, 0.8f))
        // 鏡頭
        fillCircle(7f, -26f, 4.4f, 0xFF1A1E26.toInt())
        fillCircle(7f, -26f, 3.1f, 0xFF2E4A66.toInt())
        fillCircle(7f, -26f, 1.6f, 0xFF0C1118.toInt())
        fillCircle(6.0f, -27.0f, 0.9f, Pal.alpha(Pal.SKY_HI, 0.9f))
        // 紅燈
        fillCircle(-11f, -28.4f, 1.1f, Pal.RED_HI)
        fillCircle(-11f, -28.4f, 2.2f, Pal.alpha(Pal.RED, 0.25f))
    }

    private fun Pen.paintInfrared(spec: ItemSpec) {
        fillRRect(-6f, -26f, 6f, -5f, 1.5f, Pal.METAL_MD)
        fillRect(-6f, -26f, -3.6f, -5f, Pal.METAL_HI)
        fillRRect(-12f, -38f, 12f, -24f, 3f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(-11f, -37f, 11f, -25f, 2.4f, -11f, -37f, 11f, -25f, 0xFF3E4652.toInt(), 0xFF1A1E26.toInt())
        // 感應窗
        fillRRect(-8f, -34.5f, 8f, -30f, 1.2f, 0xFF0C1018.toInt())
        fillRRect(-6f, -33.6f, 2f, -31.0f, 0.6f, Pal.alpha(Pal.RED_HI, 0.55f))
        fillCircle(6.5f, -32.4f, 0.9f, Pal.RED_HI)
        for (i in 0 until 3) {
            val y = -28.6f + i * 1.4f
            line(-6f, y, 6f, y, Pal.alpha(Pal.METAL_HI, 0.35f), 0.7f)
        }
        // 紅外線光束（淡紅虛線）
        for (i in 0 until 5) {
            val y = -2f - i * 3.0f
            line(-24f, y, 24f, y - 2f, Pal.alpha(Pal.RED_HI, 0.14f), 0.8f)
        }
    }

    private fun Pen.paintExtinguisher(spec: ItemSpec) {
        // 滅火器：紅色鋼瓶 + 黑色軟管 + 銀色閥 + 底座
        fillOval(0f, 3f, 12f, 5f, Pal.alpha(0xFF000000.toInt(), 0.35f))
        fillRRect(-9f, 1f, 9f, 4.4f, 1.4f, 0xFF2A2C30.toInt())
        val red = 0xFFD2372A.toInt()
        fillRRect(-6.4f, -18f, 6.4f, 2.2f, 5.2f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(-5.6f, -17.4f, 5.6f, 1.8f, 4.6f, -5.6f, -17f, 5.6f, 2f, 0xFFF0604A.toInt(), 0xFF8E1C14.toInt())
        fillRect(-4.0f, -16f, -2.2f, 0f, Pal.alpha(0xFFFFC0B0.toInt(), 0.55f))
        // 標籤
        fillRRect(-4.2f, -9.6f, 4.2f, -3.0f, 1.0f, 0xFFF2E8D2.toInt())
        fillRect(-3.2f, -8.4f, 3.2f, -7.2f, 0xFF3A3A42.toInt())
        fillRect(-3.2f, -6.4f, 1.6f, -5.6f, 0xFF3A3A42.toInt())
        // 閥與壓力表
        fillRRect(-3.4f, -22.5f, 3.4f, -17.4f, 1.2f, Pal.METAL_MD)
        fillRect(-2.6f, -21.8f, 0f, -20.2f, Pal.METAL_HI)
        fillCircle(2.2f, -24.0f, 1.8f, Pal.METAL_HI)
        fillCircle(2.2f, -24.0f, 1.1f, Pal.WHITE)
        line(2.2f, -24.0f, 3.0f, -24.6f, Pal.RED, 0.5f)
        // 壓把
        fillRRect(-6.0f, -25.6f, 3.6f, -23.6f, 1.0f, 0xFF3A3C42.toInt())
        fillRect(-5.4f, -25.2f, 2.0f, -24.8f, Pal.METAL_MD)
        // 軟管
        strokePoly(floatArrayOf(5.4f, -22.5f, 9.4f, -18f, 9.0f, -8f, 5.0f, -3.6f), 0xFF1E1E24.toInt(), 2.2f, close = false)
        strokePoly(floatArrayOf(5.0f, -22.2f, 8.8f, -18f, 8.4f, -8f), Pal.alpha(Pal.METAL_MD, 0.7f), 0.8f, close = false)
        fillRRect(3.4f, -5.6f, 7.2f, -1.8f, 1.0f, 0xFF2A2A30.toInt())
        // 高光
        fillCircle(-3.0f, -14.6f, 1.0f, Pal.alpha(Pal.WHITE, 0.6f))
    }

    private fun Pen.paintFireSystem(spec: ItemSpec) {
        // 消防主機：紅色壁掛控制箱 + 指示燈 + 警鈴
        fillRRect(-8f, -18f, 8f, -4f, 2f, Pal.METAL_MD)
        fillRect(-8f, -18f, -5f, -4f, Pal.METAL_HI)
        fillRRect(-16f, -40f, 16f, -16f, 3f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(-15f, -39f, 15f, -17f, 2.4f, -15f, -39f, 15f, -17f, 0xFFE24A38.toInt(), 0xFF8E1C14.toInt())
        fillRect(-12f, -37.6f, 12f, -36.4f, Pal.alpha(Pal.WHITE, 0.35f))
        // 顯示窗
        fillRRect(-11f, -35f, 1f, -28f, 1.2f, 0xFF10161C.toInt())
        fillRect(-9.4f, -33.2f, -2f, -32.2f, Pal.NEON_GRN)
        fillRect(-9.4f, -31.4f, -5f, -30.6f, Pal.alpha(Pal.NEON_GRN, 0.6f))
        // 燈列
        fillCircle(6f, -33.2f, 1.5f, Pal.NEON_GRN)
        fillCircle(10.4f, -33.2f, 1.5f, Pal.LAMP_MD)
        fillCircle(6f, -29.2f, 1.5f, Pal.RED_HI)
        fillCircle(10.4f, -29.2f, 1.5f, 0xFF6A6A70.toInt())
        // 警鈴
        fillCircle(0f, -23.2f, 4.6f, 0xFF8E1C14.toInt())
        fillCircle(0f, -23.6f, 3.8f, 0xFFE24A38.toInt())
        fillCircle(-1.2f, -24.8f, 1.2f, Pal.alpha(Pal.WHITE, 0.75f))
        fillCircle(0f, -23.2f, 1.0f, 0xFF8E1C14.toInt())
        // 按鈕
        fillRRect(9f, -24.6f, 13f, -20.6f, 1.0f, 0xFFF2E8D2.toInt())
        fillRect(10f, -23f, 12f, -22f, Pal.RED_MD)
        // 灑水頭（旁邊）
        line(-20f, -38f, -20f, -28f, Pal.METAL_MD, 1.6f)
        fillCircle(-20f, -26.6f, 2.2f, Pal.METAL_MD)
        fillCircle(-20f, -26.0f, 1.4f, Pal.METAL_HI)
    }

    private fun Pen.paintSecurityHost(spec: ItemSpec) {
        // 保全主機：灰白控制盒 + 綠色螢幕 + 按鍵 + 天線
        fillRRect(-3f, -8f, 3f, 0f, 1.4f, Pal.METAL_LO)
        fillRRect(-14f, 0f, 14f, 4f, 1.6f, 0xFF2E3238.toInt())
        fillRRect(-21f, -34f, 21f, -7f, 3.4f, Pal.alpha(Pal.OUTLINE, 0.92f))
        fillRRectGrad(-20f, -33f, 20f, -8f, 2.8f, -20f, -33f, 20f, -8f, 0xFFE6EAEC.toInt(), 0xFFA8B0B8.toInt())
        fillRect(-17f, -31.6f, 16f, -30.4f, Pal.alpha(Pal.WHITE, 0.85f))
        // 螢幕
        fillRRect(-17f, -28.6f, 6f, -19f, 1.6f, 0xFF0E1A14.toInt())
        fillRect(-15f, -26.8f, -2f, -25.6f, Pal.alpha(Pal.NEON_GRN, 0.9f))
        fillRect(-15f, -24.4f, -7f, -23.2f, Pal.alpha(Pal.NEON_GRN, 0.7f))
        fillRect(-15f, -22.0f, -10f, -20.8f, Pal.alpha(Pal.NEON_GRN, 0.5f))
        // 按鍵
        for (r in 0 until 3) for (c in 0 until 3) {
            fillRRect(8.4f + c * 3.8f, -28.4f + r * 3.2f, 11.2f + c * 3.8f, -26.2f + r * 3.2f, 0.7f, if ((r + c) == 0) Pal.RED_MD else 0xFF5A646C.toInt())
        }
        // 喇叭孔
        for (i in 0 until 4) fillCircle(-12f + i * 4.4f, -12.4f, 0.9f, 0xFF5A646C.toInt())
        // 天線 + 紅燈
        line(15f, -33f, 18f, -44f, Pal.METAL_LO, 1.4f)
        fillCircle(18f, -44.4f, 1.5f, Pal.RED_HI)
        fillCircle(18f, -44.4f, 3.0f, Pal.alpha(Pal.RED, 0.22f))
        fillCircle(15.4f, -31.0f, 1.2f, Pal.NEON_GRN)
    }

    private fun Pen.paintToilet(spec: ItemSpec) {
        // 馬桶：水箱 + 桶身 + 座圈 + 亮面
        val white = 0xFFF0F3F5.toInt()
        // 水箱（後方）
        box(0f, -0.22f, 0.42f, 0.22f, 8f, 24f, 0xFFD9DFE4.toInt(), topMul = 1.06f, leftMul = 0.9f, rightMul = 0.72f, inset = false)
        fillRect(-8f, -24f, 8f, -22.6f, 0xFFF6F8FA.toInt())
        // 沖水鈕
        fillRRect(-2.2f, -25.4f, 2.2f, -23.8f, 1.0f, Pal.METAL_MD)
        fillRect(-1.4f, -25.2f, 0.2f, -24.4f, Pal.METAL_HI)
        // 桶身（前方，橢圓碗）
        fillOval(0f, 1.6f, 11f, 5.2f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOvalGrad(0f, -1.0f, 10.4f, 5.4f, 0f, -6f, 0f, 4f, 0xFFF4F7F9.toInt(), 0xFFB8C2CC.toInt())
        fillRRect(-9.6f, -8f, 9.6f, 1.0f, 4.6f, Pal.alpha(Pal.OUTLINE, 0.85f))
        fillRRectGrad(-9f, -7.6f, 9f, 0.8f, 4.2f, -9f, -7f, 9f, 1f, 0xFFFFFFFF.toInt(), 0xFFC2CCD6.toInt())
        // 座圈（蓋上）
        fillOval(0f, -7.2f, 10.6f, 4.8f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOvalGrad(0f, -8.2f, 10f, 4.4f, 0f, -12f, 0f, -4f, 0xFFFFFFFF.toInt(), 0xFFD8E0E8.toInt())
        fillOval(0f, -8.6f, 6.6f, 2.6f, 0xFFE6ECF0.toInt())
        strokeOval(0f, -8.4f, 9.4f, 4.0f, Pal.alpha(Pal.WHITE, 0.9f), 1.0f)
        strokeOval(0f, -8.6f, 6.4f, 2.4f, Pal.alpha(0xFF9FB0BE.toInt(), 0.6f), 0.8f)
        // 鉸鏈
        fillRRect(-5f, -11.4f, 5f, -9.8f, 0.8f, 0xFFB8C2CC.toInt())
        // 高光
        fillCircle(-5.6f, -4.4f, 1.0f, Pal.alpha(Pal.WHITE, 0.9f))
        fillRect(-8f, 2.2f, -6.6f, 4.2f, Pal.alpha(Pal.WHITE, 0.4f))
        // 地上一點水光
        fillOval(6f, 4.6f, 4.0f, 1.6f, Pal.alpha(0xFF9AD0E8.toInt(), 0.25f))
    }

    private fun Pen.paintSink(spec: ItemSpec) {
        // 洗手台：櫃體 + 檯面 + 洗手盆 + 龍頭 + 鏡子
        box(0f, 0f, 0.84f, 0.56f, 0f, 20f, 0xFF8A6A48.toInt(), topMul = 1.0f, leftMul = 0.88f, rightMul = 0.64f, ao = 0.28f)
        // 櫃門
        val d = topFace(0f, 0f, 0.78f, 0.50f, 11f)
        line(d.w.x + 3f, d.w.y, d.s.x - 3f, d.s.y, Pal.alpha(Pal.WOOD_HI, 0.3f), 1.0f)
        fillCircle(-7f, -7f, 1.1f, Pal.LAMP_MD)
        fillCircle(7f, -7f, 1.1f, Pal.LAMP_MD)
        // 檯面
        box(0f, 0f, 0.88f, 0.60f, 20f, 24f, 0xFFDCE2E6.toInt(), topMul = 1.04f, leftMul = 0.86f, rightMul = 0.64f)
        val t = topFace(0f, 0f, 0.82f, 0.54f, 24f)
        // 洗手盆（橢圓凹槽）
        fillOval(0f, -26.5f, 12.5f, 6.4f, 0xFF9AA6B0.toInt())
        fillOval(0f, -27.0f, 11.4f, 5.6f, 0xFFF4F7F9.toInt())
        fillOval(0f, -26.4f, 9.2f, 4.2f, 0xFFD6E2EA.toInt())
        fillOval(0f, -25.6f, 6.0f, 2.3f, 0xFFB6CCD8.toInt())
        fillOval(0f, -27.8f, 8.0f, 3.0f, Pal.alpha(Pal.WHITE, 0.85f))
        // 排水孔
        fillCircle(0f, -25.2f, 1.2f, 0xFF7E8C96.toInt())
        // 水龍頭
        strokePoly(floatArrayOf(0f, -30f, 0f, -36f, 3.4f, -38.6f, 6.0f, -36.4f), Pal.METAL_HI, 2.0f, close = false)
        strokePoly(floatArrayOf(-0.4f, -30f, -0.4f, -35.6f, 2.8f, -38f), Pal.METAL_MD, 0.7f, close = false)
        fillCircle(0f, -30f, 2.0f, Pal.METAL_MD)
        fillCircle(-0.5f, -30.6f, 0.8f, Pal.METAL_HI)
        // 鏡子（後方牆上）
        val ml = -13f; val mr = 13f; val mt = -48f; val mb = -31f
        fillRRect(ml - 1.4f, mt - 1.4f, mr + 1.4f, mb + 1.4f, 2.4f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRect(ml, mt, mr, mb, 1.6f, 0xFFC9A66B.toInt())
        fillRRectGrad(ml + 2f, mt + 2f, mr - 2f, mb - 2f, 1.0f, ml, mt, mr, mb, 0xFFD6ECF4.toInt(), 0xFF8FB6D0.toInt())
        fillPoly(floatArrayOf(ml + 3f, mt + 4f, ml + 7f, mt + 4f, ml + 14f, mb - 3f, ml + 10f, mb - 3f), Pal.alpha(Pal.WHITE, 0.55f))
        fillPoly(floatArrayOf(ml + 13f, mt + 4f, ml + 15f, mt + 4f, ml + 21f, mb - 12f, ml + 19f, mb - 12f), Pal.alpha(Pal.WHITE, 0.35f))
        // 小盆栽
        fillRRect(13f, -46f, 19f, -41f, 1.2f, Pal.POT_ORG)
        leaf(16f, -45.5f, 6f, 1.6f, -120f, Pal.LEAF, Pal.LEAF_HI)
        leaf(16.5f, -45.5f, 6f, 1.6f, -60f, Pal.LEAF_LO, Pal.LEAF)
        // 肥皂瓶
        fillRRect(15f, -29.6f, 19f, -24f, 1.2f, 0xFFE8E0D0.toInt())
        fillRect(16.2f, -31f, 17.6f, -29.4f, Pal.METAL_MD)
        fillRect(15.6f, -28f, 18.4f, -26.6f, Pal.TEAL_MD)
    }

    private fun Pen.paintStove(spec: ItemSpec) {
        // 快速爐灶：不鏽鋼檯面 + 兩個爐口 + 鍋子 + 火焰
        val w = 1.86f; val h = 0.86f
        // 踢腳與機身
        box(0f, 0f, w, h, 0f, 6f, 0xFF2A3038.toInt(), topMul = 1.0f, inset = false)
        box(0f, 0f, w, h, 6f, 26f, Pal.METAL, topMul = 1.1f, leftMul = 0.84f, rightMul = 0.62f, ao = 0.25f)
        // 正面旋鈕（左面 SW 與右面 SE）
        for (i in 0 until 3) {
            val x = -22f + i * 11f
            fillCircle(x, -11f, 2.2f, 0xFF1E2228.toInt())
            fillCircle(x - 0.5f, -11.6f, 1.0f, Pal.METAL_HI)
            fillCircle(x + 12f, -12f + i * 0.8f, 2.0f, 0xFF1E2228.toInt())
            fillCircle(x + 11.4f, -12.6f + i * 0.8f, 0.9f, Pal.METAL_HI)
        }
        // 檯面
        box(0f, 0f, w, h, 26f, 29f, 0xFF9AA4AC.toInt(), topMul = 1.30f, leftMul = 0.8f, rightMul = 0.56f)
        val t = topFace(0f, 0f, w - 0.1f, h - 0.1f, 29f)
        // 後擋板
        fillRect(-27f, -40f, 27f, -31f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRectGrad(-26f, -39f, 26f, -32f, 0xFFC6CED4.toInt(), 0xFF7A8690.toInt())
        fillRect(-25f, -38.4f, 25f, -37.4f, Pal.alpha(Pal.WHITE, 0.6f))
        // 兩個爐口
        for ((i, gx) in floatArrayOf(-0.42f, 0.42f).withIndex()) {
            val cx = ix(gx, 0f)
            val cy = iy(gx, 0f) - 29f
            fillOval(cx, cy, 13f, 6.6f, 0xFF2A2E34.toInt())
            fillOval(cx, cy - 0.4f, 11.4f, 5.6f, 0xFF4A5058.toInt())
            // 爐架
            for (k in -1..1) {
                line(cx - 11f, cy - 0.4f + k * 2.6f, cx + 11f, cy - 0.4f + k * 2.6f, 0xFF1E2228.toInt(), 1.1f)
            }
            line(cx, cy - 6f, cx, cy + 5.6f, 0xFF1E2228.toInt(), 1.1f)
            // 火焰
            fillOval(cx, cy + 0.4f, 8.5f, 3.6f, Pal.alpha(Pal.FIRE, 0.85f))
            fillOval(cx, cy + 0.2f, 5.0f, 2.0f, Pal.alpha(Pal.FIRE_HI, 0.95f))
            fillOval(cx, cy + 0.6f, 9.5f, 4.2f, Pal.alpha(Pal.FIRE, 0.22f))
            fillOval(cx, cy, 15f, 7.6f, Pal.alpha(Pal.FIRE, 0.10f))
        }
        // 鍋子（左爐）
        val px = ix(-0.42f, 0f); val py = iy(-0.42f, 0f) - 29f - 7f
        fillOval(px, py, 15f, 7.6f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(px - 14f, py - 10f, px + 14f, py + 2f, 4f, px - 14f, py, px + 14f, py, 0xFFC6CCD2.toInt(), 0xFF5A646E.toInt())
        fillOval(px, py - 10f, 14f, 6.6f, 0xFF2E3640.toInt())
        fillOval(px, py - 10.4f, 12.4f, 5.6f, 0xFF6A7884.toInt())
        fillOval(px - 3f, py - 11.6f, 5f, 1.8f, Pal.alpha(Pal.WHITE, 0.35f))
        // 鍋蓋
        fillOval(px, py - 12f, 12.6f, 5.4f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOval(px, py - 12.8f, 11.8f, 4.8f, 0xFFB8C2CC.toInt())
        fillOval(px - 3f, py - 14f, 5f, 1.5f, Pal.alpha(Pal.WHITE, 0.7f))
        fillCircle(px, py - 17.4f, 1.8f, 0xFF2A3038.toInt())
        fillCircle(px - 0.5f, py - 18f, 0.7f, Pal.METAL_HI)
        // 蒸氣
        for (i in 0 until 3) {
            val sx2 = px - 6f + i * 6f
            strokePoly(floatArrayOf(sx2, py - 20f, sx2 - 3f, py - 26f, sx2 + 2f, py - 31f, sx2 - 1f, py - 37f), Pal.alpha(0xFFE8F0F4.toInt(), 0.35f), 1.6f, close = false)
        }
        // 平底鍋（右爐）
        val qx = ix(0.42f, 0f); val qy = iy(0.42f, 0f) - 29f
        fillOval(qx, qy - 2.5f, 14f, 6.6f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillOval(qx, qy - 3.2f, 13f, 5.6f, 0xFF2A2E34.toInt())
        fillOval(qx, qy - 3.8f, 11.4f, 4.6f, 0xFF3E4650.toInt())
        fillOval(qx - 1.5f, qy - 4.2f, 4.6f, 1.8f, 0xFFE8C447.toInt())
        fillOval(qx + 2.8f, qy - 3.4f, 3.0f, 1.2f, 0xFFD9534A.toInt())
        fillOval(qx - 3.4f, qy - 4.8f, 2.0f, 0.8f, 0xFF6FA24A.toInt())
        // 鍋柄
        line(qx + 12f, qy - 5f, qx + 24f, qy - 10f, 0xFF2A2E34.toInt(), 2.6f)
        line(qx + 22f, qy - 9.2f, qx + 27f, qy - 11f, 0xFF1E1E24.toInt(), 3.4f)
    }

    private fun Pen.paintWorktable(spec: ItemSpec) {
        // 不鏽鋼料理台：檯面 + 下層板 + 砧板 + 食材
        val w = 1.86f; val h = 0.82f
        // 四腳
        for (lx in floatArrayOf(-26f, 26f)) {
            fillRect(lx - 2.0f, -26f, lx + 2.0f, 8f, Pal.METAL_LO)
            fillRect(lx - 2.0f, -26f, lx - 1.0f, 8f, Pal.METAL_HI)
        }
        // 下層板
        box(0f, 0f, w - 0.14f, h - 0.12f, 8f, 10.5f, Pal.METAL, topMul = 1.16f, leftMul = 0.8f, rightMul = 0.58f, inset = false)
        // 檯面
        box(0f, 0f, w, h, 26f, 29.5f, Pal.METAL, topMul = 1.32f, leftMul = 0.8f, rightMul = 0.55f, ao = 0.3f)
        val t = topFace(0f, 0f, w - 0.06f, h - 0.06f, 29.5f)
        // 檯面不鏽鋼反光
        line(t.at(0.1f, 0.2f).x, t.at(0.1f, 0.2f).y, t.at(0.36f, 0.12f).x, t.at(0.36f, 0.12f).y, Pal.alpha(Pal.WHITE, 0.65f), 2.0f)
        line(t.at(0.64f, 0.84f).x, t.at(0.64f, 0.84f).y, t.at(0.86f, 0.74f).x, t.at(0.86f, 0.74f).y, Pal.alpha(Pal.WHITE, 0.3f), 1.4f)
        // 砧板
        val bx = -10f; val by = -32f
        fillPoly(floatArrayOf(bx - 17f, by, bx, by - 8.5f, bx + 17f, by, bx, by + 8.5f), Pal.alpha(Pal.OUTLINE, 0.9f))
        fillPoly(floatArrayOf(bx - 15.4f, by, bx, by - 7.2f, bx + 15.4f, by, bx, by + 7.2f), 0xFFC9965A.toInt())
        line(bx - 13f, by - 0.2f, bx, by - 6.4f, Pal.hi(0xFFC9965A.toInt(), 0.4f), 1.0f)
        // 食材：紅蘿蔔、青菜、番茄
        fillOval(bx - 6f, by - 1.4f, 4.2f, 2.0f, 0xFFE8743A.toInt())
        fillOval(bx - 7f, by - 2f, 1.4f, 0.7f, Pal.hi(0xFFE8743A.toInt(), 0.5f))
        leaf(bx + 3f, by - 1f, 8f, 2.4f, -150f, Pal.LEAF, Pal.LEAF_HI)
        leaf(bx + 4f, by - 1f, 8f, 2.4f, -35f, Pal.LEAF_LO, Pal.LEAF)
        fillCircle(bx + 5.6f, by + 1.4f, 2.3f, 0xFFD9433A.toInt())
        fillCircle(bx + 4.8f, by + 0.6f, 0.9f, Pal.alpha(Pal.WHITE, 0.6f))
        // 廚刀
        line(bx - 2f, by + 5.4f, bx + 9f, by + 1.6f, 0xFFDCE2E6.toInt(), 2.2f)
        line(bx - 2f, by + 5.8f, bx + 9f, by + 2.0f, Pal.alpha(Pal.OUTLINE, 0.5f), 0.7f)
        line(bx + 9f, by + 1.6f, bx + 13f, by + 0.2f, 0xFF3A2A1E.toInt(), 2.6f)
        // 鋼盆（右側）
        val qx = 22f; val qy = -33f
        fillOval(qx, qy + 1.4f, 10.4f, 5.0f, Pal.alpha(Pal.OUTLINE, 0.85f))
        fillOvalGrad(qx, qy, 9.6f, 4.6f, qx - 9f, qy, qx + 9f, qy, 0xFFD6DDE1.toInt(), 0xFF818C96.toInt())
        fillOval(qx, qy - 0.6f, 7.8f, 3.4f, 0xFF5A646E.toInt())
        fillOval(qx - 1f, qy - 1.0f, 5.4f, 2.0f, 0xFFE8F0F4.toInt())
        fillOval(qx - 1f, qy - 0.6f, 3.6f, 1.2f, 0xFF7FBF5A.toInt())
        // 布巾
        fillRRect(-30f, -33.5f, -21f, -28.5f, 1.4f, 0xFFF2E8D2.toInt())
        fillRect(-29f, -33.0f, -22f, -32.0f, Pal.alpha(Pal.WHITE, 0.8f))
        line(-25.5f, -33.5f, -25.5f, -28.5f, 0xFFD9534A.toInt(), 1.0f)
        // 掛勾上的湯杓
        line(16f, -24f, 20f, -16f, Pal.METAL_HI, 1.4f)
        fillOval(21f, -14.5f, 3.2f, 2.0f, Pal.METAL_MD)
        fillOval(20.4f, -15f, 1.6f, 0.9f, Pal.METAL_HI)
    }

    private fun Pen.paintDishwasher(spec: ItemSpec) {
        // 洗碗機：不鏽鋼箱體 + 圓窗 + 控制面板
        box(0f, 0f, 0.86f, 0.86f, 0f, 30f, Pal.METAL, topMul = 1.18f, leftMul = 0.86f, rightMul = 0.62f, ao = 0.26f)
        val t = topFace(0f, 0f, 0.86f, 0.86f, 30f)
        line(t.at(0.1f, 0.2f).x, t.at(0.1f, 0.2f).y, t.at(0.42f, 0.1f).x, t.at(0.42f, 0.1f).y, Pal.alpha(Pal.WHITE, 0.6f), 1.8f)
        // 右面（SE）控制面板與圓窗
        val a = V(t.s.x, t.s.y + 2f); val b = V(t.e.x, t.e.y + 2f)
        val faceH = 24f
        fun fp(u: Float, v: Float) = V(lerp(a.x, b.x, u), lerp(a.y, b.y, u) + v * faceH)
        // 控制列
        val p0 = fp(0.06f, 0.06f); val p1 = fp(0.94f, 0.06f); val p2 = fp(0.94f, 0.2f); val p3 = fp(0.06f, 0.2f)
        fillPoly(pts4(p0, p1, p2, p3), 0xFF343A42.toInt())
        for (i in 0 until 4) {
            val c = fp(0.13f + i * 0.11f, 0.13f)
            fillCircle(c.x, c.y, 1.2f, if (i == 0) Pal.NEON_GRN else Pal.METAL_HI)
        }
        val d = fp(0.68f, 0.13f)
        fillRRect(d.x - 5f, d.y - 1.8f, d.x + 5f, d.y + 1.8f, 0.8f, 0xFF0E1418.toInt())
        fillRect(d.x - 3.6f, d.y - 0.7f, d.x + 1.6f, d.y + 0.2f, Pal.alpha(Pal.NEON_CYAN, 0.85f))
        // 圓窗
        val wc = fp(0.5f, 0.58f)
        fillCircle(wc.x, wc.y, 9.6f, 0xFF2A3038.toInt())
        fillCircle(wc.x, wc.y, 8.2f, 0xFFC6CED4.toInt())
        fillCircle(wc.x, wc.y, 6.6f, 0xFF16222E.toInt())
        fillCircle(wc.x, wc.y, 5.2f, 0xFF2A5A7A.toInt())
        fillCircle(wc.x - 2.0f, wc.y - 2.0f, 2.2f, Pal.alpha(0xFF9AD0E8.toInt(), 0.6f))
        arc(wc.x, wc.y, 6.0f, 6.0f, 200f, 60f, Pal.alpha(Pal.WHITE, 0.6f), 1.1f)
        // 門把
        val h0 = fp(0.08f, 0.32f); val h1 = fp(0.08f, 0.86f)
        line(h0.x, h0.y, h1.x, h1.y, Pal.METAL_HI, 2.0f)
        line(h0.x + 1.2f, h0.y + 1f, h1.x + 1.2f, h1.y + 1f, Pal.alpha(Pal.OUTLINE, 0.5f), 0.8f)
        // 左面通風線
        for (i in 0 until 3) {
            line(-22f, -22f + i * 2.6f, -6f, -15.5f + i * 2.6f, Pal.alpha(Pal.METAL_SH, 0.55f), 1.1f)
        }
        // 底部踢腳板
        fillRect(-24f, -1.4f, 24f, 2.0f, 0xFF2A3038.toInt())
    }

    private fun Pen.paintCashier(spec: ItemSpec) {
        // 結帳櫃台（2x1）：木紋櫃體 + 檯面 + 收銀機 + 帳本 + 鈴
        val w = 1.86f; val h = 0.82f
        box(0f, 0f, w, h, 0f, 26f, 0xFF8A5F38.toInt(), topMul = 1.0f, leftMul = 0.90f, rightMul = 0.64f, ao = 0.32f)
        // 正面木條與嵌板
        for (i in 0 until 7) {
            val x = -26f + i * 8.6f
            line(x, -5f, x - 14f, -12f, Pal.alpha(Pal.WOOD_SH, 0.45f), 1.2f)
            line(x + 3f, -2f, x + 14f, -8.5f, Pal.alpha(Pal.WOOD_SH, 0.35f), 1.0f)
        }
        val fp1 = V(-29f, -6f); val fp2 = V(0f, 9f); val fp3 = V(29f, -6f)
        line(fp1.x + 4f, fp1.y + 5f, fp2.x, fp2.y + 7f, Pal.alpha(Pal.WOOD_HI, 0.35f), 1.2f)
        line(fp2.x, fp2.y + 7f, fp3.x - 4f, fp3.y + 5f, Pal.alpha(Pal.WOOD_HI, 0.25f), 1.2f)
        // 檯面
        box(0f, 0f, w + 0.06f, h + 0.10f, 26f, 30f, 0xFFC49A62.toInt(), topMul = 1.06f, leftMul = 0.82f, rightMul = 0.58f)
        val t = topFace(0f, 0f, w + 0.02f, h + 0.06f, 30f)
        // 檯面木紋
        for (i in 0 until 3) {
            val v = 0.25f + i * 0.22f
            val a = t.at(0.1f, v); val b = t.at(0.9f, v)
            line(a.x, a.y, b.x, b.y, Pal.alpha(0xFF8A5A30.toInt(), 0.35f), 1.0f)
        }
        // 收銀機（左側）
        val rx = -17f; val ry = -36f
        fillRRect(rx - 11f, ry - 7f, rx + 11f, ry + 4f, 1.8f, Pal.alpha(Pal.OUTLINE, 0.9f))
        fillRRectGrad(rx - 10.2f, ry - 6.2f, rx + 10.2f, ry + 3.4f, 1.4f, rx - 10f, ry - 6f, rx + 10f, ry + 3f, 0xFF4E5862.toInt(), 0xFF2A323A.toInt())
        // 顯示幕
        fillRRect(rx - 8.4f, ry - 4.8f, rx + 8.4f, ry - 1.4f, 1.0f, 0xFF0E1A14.toInt())
        fillRect(rx - 7f, ry - 3.8f, rx + 1f, ry - 3.0f, Pal.NEON_GRN)
        fillRect(rx - 7f, ry - 2.6f, rx - 2f, ry - 2.0f, Pal.alpha(Pal.NEON_GRN, 0.55f))
        // 按鍵
        for (r in 0 until 2) for (c in 0 until 6) {
            fillRect(rx - 8.4f + c * 2.9f, ry - 0.2f + r * 1.7f, rx - 6.4f + c * 2.9f, ry + 1.0f + r * 1.7f, if ((r + c) % 3 == 0) Pal.LAMP_MD else 0xFF8A96A2.toInt())
        }
        // 錢箱
        fillRRect(rx - 10f, ry + 4f, rx + 10f, ry + 9f, 1.2f, 0xFF2E3640.toInt())
        fillRect(rx - 9f, ry + 4.4f, rx + 9f, ry + 5.2f, Pal.alpha(Pal.METAL_HI, 0.4f))
        fillCircle(rx, ry + 6.8f, 1.0f, Pal.LAMP_MD)
        // 收據紙
        fillRect(rx + 6f, ry - 12f, rx + 11f, ry - 6f, 0xFFF6F2E8.toInt())
        for (i in 0 until 3) line(rx + 7f, ry - 10.6f + i * 1.4f, rx + 10f, ry - 10.6f + i * 1.4f, Pal.alpha(Pal.GRAY_30, 0.7f), 0.5f)
        // 帳本（右側）
        fillPoly(floatArrayOf(6f, -31f, 20f, -37f, 28f, -33.4f, 14f, -27.4f), Pal.alpha(Pal.OUTLINE, 0.85f))
        fillPoly(floatArrayOf(7.4f, -31.4f, 19.6f, -36.4f, 26.6f, -33.4f, 14.4f, -28.4f), 0xFF6E2A24.toInt())
        fillPoly(floatArrayOf(8.6f, -31.6f, 19.4f, -35.8f, 25.2f, -33.4f, 14.4f, -29.2f), 0xFFF2E8D2.toInt())
        line(11f, -31.6f, 21f, -35f, Pal.alpha(Pal.GRAY_30, 0.5f), 0.6f)
        // 服務鈴
        val bx = 25f; val by = -32f
        fillRRect(bx - 3.4f, by - 1.2f, bx + 3.4f, by + 1.2f, 1.0f, 0xFF2E3238.toInt())
        fillOval(bx, by - 1.4f, 3.2f, 2.2f, Pal.LAMP_MD)
        fillOval(bx - 0.8f, by - 2.2f, 1.2f, 0.7f, Pal.LAMP_HI)
        fillCircle(bx, by - 3.6f, 0.9f, 0xFF2E3238.toInt())
    }

    private fun Pen.paintBar(spec: ItemSpec) {
        // 時尚吧台（3x1）：深色木櫃 + 亮面檯面 + 酒瓶列 + 杯子 + 銅腳踏桿
        val w = 2.86f; val h = 0.82f
        // 櫃體（木紋）
        box(0f, 0f, w, h, 0f, 26f, 0xFF3E2A1E.toInt(), topMul = 1.0f, leftMul = 0.92f, rightMul = 0.64f, ao = 0.34f)
        // 正面嵌板（木紋線）
        for (i in 0 until 6) {
            val x = -40f + i * 16f
            line(x, -8f, x - 20f, -18f, Pal.alpha(0xFF6A4A34.toInt(), 0.35f), 1.1f)
            line(x, -12f, x - 18f, -21f, Pal.alpha(0xFF8A6A4A.toInt(), 0.25f), 0.9f)
        }
        // 檯面（亮面深色）
        box(0f, 0f, w + 0.04f, h + 0.12f, 26f, 31f, 0xFF2A1E18.toInt(), topMul = 1.22f, leftMul = 0.8f, rightMul = 0.52f)
        val t = topFace(0f, 0f, w, h + 0.08f, 31f)
        // 亮面反光
        line(t.at(0.12f, 0.22f).x, t.at(0.12f, 0.22f).y, t.at(0.4f, 0.12f).x, t.at(0.4f, 0.12f).y, Pal.alpha(0xFFFFE6C0.toInt(), 0.35f), 2.0f)
        line(t.at(0.6f, 0.86f).x, t.at(0.6f, 0.86f).y, t.at(0.88f, 0.74f).x, t.at(0.88f, 0.74f).y, Pal.alpha(0xFFFFE6C0.toInt(), 0.22f), 1.4f)
        // 銅腳踏桿
        val railY = -11f
        line(-34f, railY, 34f, railY - 9f, 0xFF8A6A2E.toInt(), 2.6f)
        line(-34f, railY - 1.0f, 34f, railY - 10.0f, Pal.LAMP_HI, 0.9f)
        line(-34f, railY + 1.0f, 34f, railY - 8.0f, 0xFF3A2A12.toInt(), 0.9f)
        // 酒瓶列（沿檯面後側）
        val bottles = intArrayOf(0xFF2E5A3A.toInt(), 0xFF6B2A1E.toInt(), 0xFF3A4E8A.toInt(), 0xFFC9973A.toInt(), 0xFF5A2A5A.toInt(), 0xFF2E7A7A.toInt(), 0xFF7A3A1E.toInt())
        for (i in 0 until 7) {
            val u = 0.10f + i * 0.115f
            val p = t.at(u, 0.2f + (i % 2) * 0.06f)
            bottle(p.x, p.y + 1.0f, bottles[i], 11f + (i % 3) * 1.2f)
        }
        // 玻璃杯與雪克杯（前側）
        for (i in 0 until 4) {
            val p = t.at(0.2f + i * 0.18f, 0.66f)
            cup(p.x, p.y + 1.0f, 0xFFD6ECF2.toInt())
        }
        val sh = t.at(0.86f, 0.62f)
        fillRRect(sh.x - 3.4f, sh.y - 15f, sh.x + 3.4f, sh.y - 4f, 1.4f, Pal.METAL_HI)
        fillRect(sh.x - 2.4f, sh.y - 14.4f, sh.x - 0.9f, sh.y - 4.6f, Pal.WHITE)
        fillRRect(sh.x - 2.4f, sh.y - 19f, sh.x + 2.4f, sh.y - 15f, 1.0f, Pal.METAL_MD)
        fillOval(sh.x, sh.y - 3.4f, 5.2f, 2.2f, Pal.alpha(Pal.OUTLINE, 0.8f))
        fillOval(sh.x, sh.y - 4.0f, 4.6f, 1.8f, Pal.METAL_MD)
        // 小蠟燭
        candle(t.at(0.05f, 0.72f).x, t.at(0.05f, 0.72f).y, 3.4f)
    }
}
