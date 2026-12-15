package com.dreamrestaurant.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.max

/**
 * 美術快取的核心：把每個傢俱／人物預先「烘焙」成一張小點陣圖（像網頁版 sprites.js 的
 * sprite cache），每幀只畫一次 `drawImage`，而不是即時重畫幾十個多邊形。
 *
 * 取樣倍率 [ART_SS]：烘焙時用 2 倍解析度，畫回邏輯座標時縮小，放大看也保持乾淨。
 */
const val ART_SS = 2f

class ArtSprite(
    val bmp: ImageBitmap,
    val nw: Int,
    val nh: Int,
    val w: Float,
    val h: Float,
    /** 錨點（例如傢俱底面中心、人物腳底）在 sprite 內、以邏輯像素計的位置 */
    val ax: Float,
    val ay: Float,
)

/** 烘焙一張 sprite：座標為邏輯像素，錨點 (ax, ay)。 */
fun bakeSprite(
    minX: Float, minY: Float, maxX: Float, maxY: Float, ax: Float, ay: Float,
    alpha: Boolean = true,
    paint: (Canvas) -> Unit
): ArtSprite {
    val w = (maxX - minX).coerceAtLeast(1f)
    val h = (maxY - minY).coerceAtLeast(1f)
    val bw = max(1, ceil(w * ART_SS).toInt())
    val bh = max(1, ceil(h * ART_SS).toInt())
    val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    if (!alpha) bmp.eraseColor(0)
    val cv = Canvas(bmp)
    cv.scale(ART_SS, ART_SS)
    cv.translate(-minX, -minY)
    paint(cv)
    return ArtSprite(bmp.asImageBitmap(), bw, bh, w, h, ax - minX, ay - minY)
}

/** 簡單的 LRU sprite 快取。 */
open class SpriteCache(private val cap: Int) {
    private val map = object : LinkedHashMap<String, ArtSprite>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtSprite>?): Boolean = size > cap
    }

    fun get(key: String, build: () -> ArtSprite): ArtSprite {
        map[key]?.let { return it }
        val s = build()
        map[key] = s
        return s
    }

    fun clear() { map.clear() }
    val size: Int get() = map.size
}

/** 在 Compose DrawScope 裡畫一張 sprite（[x],[y] 是錨點在邏輯座標的位置，支援小數平移）。 */
fun DrawScope.drawSprite(s: ArtSprite, x: Float, y: Float) {
    withTransform({ translate(x - s.ax, y - s.ay) }) {
        drawImage(
            s.bmp,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(s.nw, s.nh),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(max(1, ceil(s.w).toInt()), max(1, ceil(s.h).toInt())),
            filterQuality = FilterQuality.Low
        )
    }
}

/** 柔和接觸陰影（徑向漸層橢圓）：只烘焙一次，所有物件共用。 */
object SoftShadow {
    val sprite: ArtSprite by lazy {
        val w = 64f
        val h = 32f
        val bmp = Bitmap.createBitmap((w * ART_SS).toInt(), (h * ART_SS).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.scale(ART_SS, ART_SS)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(0x8C000000.toInt(), 0x56000000, 0x1F000000, 0x00000000),
            floatArrayOf(0f, 0.42f, 0.75f, 1f), Shader.TileMode.CLAMP
        )
        cv.save()
        cv.scale(1f, h / w, w / 2f, h / 2f)
        cv.drawCircle(w / 2f, h / 2f, w / 2f, p)
        cv.restore()
        ArtSprite(bmp.asImageBitmap(), bmp.width, bmp.height, w, h, w / 2f, h / 2f)
    }
}

/** 畫柔邊橢圓陰影：中心 (x,y)，半軸 rx, ry（邏輯像素）。 */
fun DrawScope.softShadow(x: Float, y: Float, rx: Float, ry: Float, alpha: Float = 1f) {
    val s = SoftShadow.sprite
    drawImage(
        s.bmp,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(s.nw, s.nh),
        dstOffset = IntOffset((x - rx).roundToInt(), (y - ry).roundToInt()),
        dstSize = IntSize(max(1, (rx * 2f).roundToInt()), max(1, (ry * 2f).roundToInt())),
        alpha = alpha.coerceIn(0f, 1f),
        filterQuality = FilterQuality.Low
    )
}

/* ------------------------------------------------------------ 畫筆（原生 Canvas） */

/**
 * 原生 Canvas 的繪圖小工具。座標一律是「邏輯像素」（sprite 烘焙時 Canvas 已套好縮放），
 * 顏色是 ARGB Int。
 *
 * [tintCol] / [tintAmt]：整件傢俱壞掉時把它整體染紅（保留原本的明暗）。
 * [darken]：打烊員工變暗用。
 */
class Pen(val c: Canvas) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val rect = RectF()

    var tintCol: Int? = null
    var tintAmt: Float = 0f
    var darken: Float = 1f

    fun resolve(col: Int): Int {
        var v = col
        val t = tintCol
        if (t != null && tintAmt > 0f) v = Pal.mix(v, t, tintAmt)
        if (darken != 1f) v = Pal.shade(v, darken)
        return v
    }

    private fun buildPoly(pts: FloatArray): Path {
        path.reset()
        path.moveTo(pts[0], pts[1])
        var i = 2
        while (i + 1 < pts.size) {
            path.lineTo(pts[i], pts[i + 1])
            i += 2
        }
        path.close()
        return path
    }

    /** 多邊形填色。pts = x0,y0,x1,y1,... */
    fun fillPoly(pts: FloatArray, col: Int) {
        fill.color = resolve(col)
        c.drawPath(buildPoly(pts), fill)
    }

    /** 多邊形填色 + 線性漸層（由 (x0,y0) 到 (x1,y1)，顏色 col0 → col1）。 */
    fun fillPolyGrad(pts: FloatArray, x0: Float, y0: Float, x1: Float, y1: Float, col0: Int, col1: Int) {
        fill.color = resolve(0xFFFFFFFF.toInt())
        fill.shader = LinearGradient(x0, y0, x1, y1, resolve(col0), resolve(col1), Shader.TileMode.CLAMP)
        c.drawPath(buildPoly(pts), fill)
        fill.shader = null
    }

    fun strokePoly(pts: FloatArray, col: Int, w: Float, close: Boolean = true) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        val p = buildPoly(pts)
        if (!close) p.close()
        c.drawPath(p, stroke)
    }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, col: Int, w: Float) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        c.drawLine(x0, y0, x1, y1, stroke)
    }

    fun fillRect(l: Float, t: Float, r: Float, b: Float, col: Int) {
        fill.color = resolve(col)
        fill.shader = null
        c.drawRect(l, t, r, b, fill)
    }

    fun fillRectGrad(l: Float, t: Float, r: Float, b: Float, colTop: Int, colBot: Int) {
        fill.color = resolve(0xFFFFFFFF.toInt())
        fill.shader = LinearGradient(0f, t, 0f, b, resolve(colTop), resolve(colBot), Shader.TileMode.CLAMP)
        c.drawRect(l, t, r, b, fill)
        fill.shader = null
    }

    fun fillRRect(l: Float, t: Float, r: Float, b: Float, rad: Float, col: Int) {
        fill.color = resolve(col)
        fill.shader = null
        c.drawRoundRect(l, t, r, b, rad, rad, fill)
    }

    fun fillRRectGrad(l: Float, t: Float, r: Float, b: Float, rad: Float, x0: Float, y0: Float, x1: Float, y1: Float, col0: Int, col1: Int) {
        fill.shader = LinearGradient(x0, y0, x1, y1, resolve(col0), resolve(col1), Shader.TileMode.CLAMP)
        c.drawRoundRect(l, t, r, b, rad, rad, fill)
        fill.shader = null
    }

    fun strokeRRect(l: Float, t: Float, r: Float, b: Float, rad: Float, col: Int, w: Float) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        c.drawRoundRect(l, t, r, b, rad, rad, stroke)
    }

    fun strokeRect(l: Float, t: Float, r: Float, b: Float, col: Int, w: Float) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        c.drawRect(l, t, r, b, stroke)
    }

    fun fillOval(cx: Float, cy: Float, rx: Float, ry: Float, col: Int) {
        fill.color = resolve(col)
        fill.shader = null
        c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill)
    }

    fun fillOvalGrad(cx: Float, cy: Float, rx: Float, ry: Float, x0: Float, y0: Float, x1: Float, y1: Float, col0: Int, col1: Int) {
        fill.shader = LinearGradient(x0, y0, x1, y1, resolve(col0), resolve(col1), Shader.TileMode.CLAMP)
        c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill)
        fill.shader = null
    }

    fun strokeOval(cx: Float, cy: Float, rx: Float, ry: Float, col: Int, w: Float) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, stroke)
    }

    fun fillCircle(cx: Float, cy: Float, r: Float, col: Int) {
        fill.color = resolve(col)
        fill.shader = null
        c.drawCircle(cx, cy, r, fill)
    }

    fun strokeCircle(cx: Float, cy: Float, r: Float, col: Int, w: Float) {
        stroke.color = resolve(col)
        stroke.strokeWidth = w
        c.drawCircle(cx, cy, r, stroke)
    }

    /** 圓弧（角度：0° = 3 點鐘方向，順時針為正）。useCenter=false 為描邊弧。 */
    fun arc(cx: Float, cy: Float, rx: Float, ry: Float, start: Float, sweep: Float, col: Int, w: Float, useCenter: Boolean = false) {
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
        if (useCenter) {
            fill.color = resolve(col)
            fill.shader = null
            c.drawArc(rect, start, sweep, true, fill)
        } else {
            stroke.color = resolve(col)
            stroke.strokeWidth = w
            c.drawArc(rect, start, sweep, false, stroke)
        }
    }

    /** 文字（置中）。 */
    fun text(s: String, x: Float, y: Float, size: Float, col: Int, bold: Boolean = true, align: Paint.Align = Paint.Align.CENTER) {
        txt.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        txt.textAlign = align
        txt.textSize = size
        txt.color = resolve(col)
        c.drawText(s, x, y, txt)
    }

    fun withClip(l: Float, t: Float, r: Float, b: Float, block: () -> Unit) {
        c.save()
        c.clipRect(l, t, r, b)
        block()
        c.restore()
    }

    fun clipOval(cx: Float, cy: Float, rx: Float, ry: Float, block: () -> Unit) {
        path.reset()
        path.addOval(cx - rx, cy - ry, cx + rx, cy + ry, Path.Direction.CW)
        c.save()
        c.clipPath(path)
        block()
        c.restore()
    }
}

/** 小型可變的 2D 點（避免到處配置 Offset）。 */
class V(var x: Float, var y: Float) {
    fun up(z: Float) = V(x, y - z)
    fun plus(dx: Float, dy: Float) = V(x + dx, y + dy)
}

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
fun lerpV(a: V, b: V, t: Float): V = V(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

/** 由四個點組出扁平座標陣列。 */
fun pts4(a: V, b: V, c: V, d: V): FloatArray = floatArrayOf(a.x, a.y, b.x, b.y, c.x, c.y, d.x, d.y)
fun pts3(a: V, b: V, c: V): FloatArray = floatArrayOf(a.x, a.y, b.x, b.y, c.x, c.y)
fun pts3(a: Offset, b: Offset, c: Offset): FloatArray =
    floatArrayOf(a.x, a.y, b.x, b.y, c.x, c.y)

/** 角度 → 弧度小工具。 */
fun deg(d: Float): Float = d * (Math.PI.toFloat() / 180f)
