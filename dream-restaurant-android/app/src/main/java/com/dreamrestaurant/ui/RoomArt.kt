package com.dreamrestaurant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.dreamrestaurant.core.Customer
import com.dreamrestaurant.core.GameState
import com.dreamrestaurant.core.HiredStaff
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.data.getDish
import com.dreamrestaurant.sim.Layout
import com.dreamrestaurant.sim.tileAt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * 店內場景的等角繪製（GameScreen.kt 的繪圖部分搬到這裡，改用 ArtCore / ItemArt / FigureArt /
 * GroundArt / FigureArt 的離屏 sprite 快取）。
 *
 * 深度排序、桌椅套組的 LAY_* 疊放規則、近側座位（facing S/E）的坐姿顧客排在桌板之後、
 * 標籤與徽章都保持原樣；只有「怎麼畫」升級，沒有改動「誰先畫」。
 */

/*
 * 可繪製物件的排序鍵 RObj / 疊放層 LAY_* / 比較器 objCompare 留在 GameScreen.kt
 * （改成 internal 讓這裡共用），語意完全沒動。
 */

/* ------------------------------------------------------------ 畫布（原 RoomCanvas） */

@Composable
internal fun RoomCanvas(runner: GameRunner, state: GameState, modifier: Modifier = Modifier) {
    // 讀一次 frame：每次 tick 都會重繪
    val frame = runner.frame
    val zoom = runner.zoom
    val panX = runner.panX
    val panY = runner.panY
    val textMeasurer = rememberTextMeasurer()

    Canvas(
        modifier
            .onSizeChanged {
                runner.canvasW = it.width.toFloat()
                runner.canvasH = it.height.toFloat()
            }
            // 雙擊＝回適合畫面
            .pointerInput(runner) {
                detectTapGestures(onDoubleTap = { runner.resetView() })
            }
            // 捏合縮放＋拖曳平移
            .pointerInput(runner) {
                detectTransformGestures { centroid, panDelta, zoomDelta, _ ->
                    val fitted = runner.fitTransform() ?: return@detectTransformGestures
                    runner.applyGesture(
                        fitted.first, fitted.second, zoomDelta,
                        centroid, panDelta, runner.roomCenter()
                    )
                }
            }
    ) {
        val layout = state.layout
        val box = Iso.contentBox(layout)
        val fitted = Iso.fit(box, size.width, size.height, 10f)
        val scale = fitted.first * zoom
        val tx = fitted.second.x + panX
        val ty = fitted.second.y + panY
        drawRect(Color(0xFF0b1020))
        withTransform({
            translate(tx, ty)
            scale(scale, scale, Offset.Zero)
        }) {
            drawRoom(state, frame, textMeasurer)
        }
        // 房間剪影（螢幕座標）：降水要繞開室內，才不會在店裡下雨
        val sil = Iso.roomSilhouette(layout.gridW, layout.gridH)
        val roomPath = Path().apply {
            moveTo(sil[0].x * scale + tx, sil[0].y * scale + ty)
            for (i in 1 until sil.size) {
                lineTo(sil[i].x * scale + tx, sil[i].y * scale + ty)
            }
            close()
        }
        drawAtmosphere(state.minute, state.sim.weather, frame, roomPath)
    }
}

internal fun DrawScope.drawRoom(state: GameState, frame: Long, tm: TextMeasurer) {
    val layout = state.layout
    val gw = layout.gridW
    val gh = layout.gridH
    val wallBase = Pal.parse(state.settings.wallColor, 0xFFC9A26B.toInt())

    // 外景（深色底）
    drawRect(Color(0xFF0E1426.toInt()), topLeft = Offset(-900f, -900f), size = Size(3600f, 2800f))

    // 地面（人行道＋馬路＋地磚＋牆腳 AO＋燈下光池）離屏烘焙，改色／改格局／換燈才重畫
    val ground = GroundArt.ground(state)
    drawImage(
        ground.image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(ground.image.width, ground.image.height),
        dstOffset = IntOffset(Math.round(ground.ox), Math.round(ground.oy)),
        dstSize = IntSize(Math.round(ground.w), Math.round(ground.h))
    )

    // 雨天積水
    if (state.sim.weather == "rain" || state.sim.weather == "storm") {
        drawPuddles(layout, frame)
    }

    // 依深度排序的物件（牆 → 傢俱 → 人物）
    val objs = ArrayList<RObj>(gw * 4 + layout.items.size + 48)
    for (sum in 0..(gw + gh - 2)) {
        val x0 = max(0, sum - (gh - 1))
        val x1 = min(gw - 1, sum)
        for (x in x0..x1) {
            val y = sum - x
            if (layout.tiles[y * gw + x] == "wall") objs.add(RObj(sum.toFloat(), KIND_WALL, y * gw + x))
        }
    }
    val occupiedSeats = occupiedSeatPositions(state)
    for ((i, item) in layout.items.withIndex()) {
        val depth = (item.x + item.w / 2f) + (item.y + item.h / 2f)
        val layer = if (furnitureById(item.typeId)?.category == "table") LAY_TABLE else LAY_MID
        objs.add(RObj(depth, KIND_ITEM, i, layer))
    }
    for ((i, c) in state.sim.customers.withIndex()) {
        if (isSeatedState(c.state)) {
            val seat = seatOfCustomer(state, c)
            val near = seat != null && SeatArt.occupantDrawsAfterTable(seat.facing)
            objs.add(RObj(seatedAnchorDepth(seat, c), KIND_CUSTOMER, i, if (near) LAY_FRONT else LAY_MID))
        } else {
            objs.add(RObj((c.x + c.y).toFloat(), KIND_CUSTOMER, i, LAY_MID))
        }
    }
    for ((i, s) in state.staff.withIndex()) objs.add(RObj((s.x + s.y).toFloat(), KIND_STAFF, i, LAY_MID))
    for ((i, w) in state.sim.walkers.withIndex()) objs.add(RObj((w.x + w.y).toFloat(), KIND_WALKER, i, LAY_MID))
    objs.sortWith { a, b -> objCompare(a, b) }

    // 接地陰影先畫一輪（只畫傢俱；人物的柔邊陰影已烘焙在人物 sprite 裡）
    for (o in objs) if (o.kind == KIND_ITEM) {
        val item = layout.items[o.idx]
        val cx = Iso.at(item.x - 0.5f + item.w / 2f, item.y - 0.5f + item.h / 2f)
        val rx = (item.w + item.h) * Iso.HALF_W * 0.42f + 4f
        softShadow(cx.x, cx.y + 1.5f, rx, rx * 0.42f, 0.95f)
        if (furnitureById(item.typeId)?.category == "table") {
            for (st in chairStagesOf(item)) {
                val c = Iso.at(st.cx.toFloat(), st.cy.toFloat())
                softShadow(c.x, c.y + 1.0f, 14f, 6.5f, 0.8f)
            }
        }
    }

    for (o in objs) {
        when (o.kind) {
            KIND_WALL -> {
                val x = o.idx % gw
                val y = o.idx / gw
                val parity = ((x + y) and 1) == 0
                // 外牆才開窗，且隔一格開一扇（與原本規則相同）
                val winRight = parity && tileAt(layout, x + 1, y) == "void"
                val winLeft = parity && tileAt(layout, x, y + 1) == "void"
                val spr = GroundArt.wallSprite(wallBase, winLeft, winRight)
                val c = Iso.at(x.toFloat(), y.toFloat())
                drawSprite(spr, c.x, c.y)
            }
            KIND_ITEM -> {
                val item = layout.items[o.idx]
                val def = furnitureById(item.typeId)
                val cat = def?.category ?: ""
                val seed = (item.x * 31 + item.y * 17) and 0xFF
                val cxm = item.x - 0.5f + item.w / 2f
                val cym = item.y - 0.5f + item.h / 2f
                val ch = chairStagesOf(item)
                val chairs = if (ch.isEmpty()) emptyList() else ch.map { st ->
                    val back = chairBackDir(st.facing)
                    ItemArt.LocalChair(
                        st.cx + back.x * CHAIR_PUSH - cxm,
                        st.cy + back.y * CHAIR_PUSH - cym,
                        st.facing,
                        occupiedSeats.contains(seatKey(st.cx, st.cy))
                    )
                }
                val spec = ItemArt.ItemSpec(
                    item.typeId, item.w, item.h, def?.style ?: "", cat, item.broken, seed, chairs
                )
                val spr = ItemArt.sprite(spec)
                val c = Iso.at(cxm, cym)
                drawSprite(spr, c.x, c.y)
            }
            KIND_CUSTOMER -> drawCustomer(state, state.sim.customers[o.idx], o.idx, frame, tm)
            KIND_STAFF -> drawStaff(state.staff[o.idx], o.idx, frame)
            KIND_WALKER -> drawWalker(state.sim.walkers[o.idx], frame)
        }
    }
}

/* ------------------------------------------------------- 椅子／座位（沿用原本規則） */

private class ChairStage(val cx: Int, val cy: Int, val facing: String)

/** 這件傢俱要畫的椅子（只有桌椅套組會有；其他傢俱回空清單） */
private fun chairStagesOf(item: com.dreamrestaurant.sim.Item): List<ChairStage> {
    val list = item.chairs ?: return emptyList()
    if (list.isEmpty()) return emptyList()
    return list.map { ChairStage(it.x, it.y, it.facing) }
}

private fun seatKey(x: Int, y: Int): Long = x.toLong() shl 32 or (y.toLong() and 0xFFFFFFFFL)

private fun isSeatedState(state: String): Boolean =
    state == "ordering" || state == "waitingFood" || state == "eating" || state == "paying"

private fun seatHipUp(): Float = SeatArt.seatHipUp()

private fun occupiedSeatPositions(state: GameState): HashSet<Long> {
    val out = HashSet<Long>()
    for (c in state.sim.customers) {
        if (!isSeatedState(c.state)) continue
        out.add(seatKey(Math.round(c.x).toInt(), Math.round(c.y).toInt()))
    }
    return out
}

private fun seatOfCustomer(state: GameState, c: Customer): ChairStage? {
    val x = Math.round(c.x).toInt()
    val y = Math.round(c.y).toInt()
    for (item in state.layout.items) {
        val st = chairStagesOf(item).firstOrNull { it.cx == x && it.cy == y }
        if (st != null) return st
    }
    return null
}

private fun chairBackDir(facing: String): Offset {
    val (bx, by) = SeatArt.chairBackDir(facing)
    return Offset(bx, by)
}

private fun chairPushOf(seat: ChairStage?): Offset {
    if (seat == null) return Offset.Zero
    val back = chairBackDir(seat.facing)
    return Offset(back.x * CHAIR_PUSH, back.y * CHAIR_PUSH)
}

private fun seatedAnchorDepth(seat: ChairStage?, c: Customer): Float {
    if (seat == null) return (c.x + c.y).toFloat()
    val base = seat.cx + seat.cy.toFloat()
    return if (SeatArt.occupantDrawsAfterTable(seat.facing)) base + CHAIR_OCCUPANT_LIFT else base + 0.1f
}

private val CHAIR_PUSH = SeatArt.CHAIR_PUSH
private val CHAIR_OCCUPANT_LIFT = SeatArt.CHAIR_OCCUPANT_LIFT
private val SEATED_SCALE = SeatArt.SEATED_SCALE
private val SEAT_TORSO_UP = SeatArt.SEAT_TORSO_UP
private val SEAT_NECK_UP = SeatArt.SEAT_NECK_UP
private val HEAD_R = SeatArt.HEAD_R
private val STAND_TOP_UP = SeatArt.STAND_TOP_UP

/* ------------------------------------------------------------ 人物 */

private val CUSTOMER_PANTS = intArrayOf(
    0xFF242A3A.toInt(), 0xFF4A3524.toInt(), 0xFF2C3F60.toInt(), 0xFF4E525C.toInt(), 0xFF6B4A2E.toInt()
)
private val CAP_COLS = intArrayOf(
    0xFFC0392B.toInt(), 0xFF2F8F86.toInt(), 0xFF3A6EA5.toInt(), 0xFFE8C447.toInt(), 0xFF6B4A2E.toInt(), 0xFF5A5F6A.toInt()
)

/** 外觀的頭髮顏色：以 seed 決定髮型（0 短、1 長、2 丸子、3 光頭），讓客人看起來有變化。 */
private fun hairStyleFor(seed: Int): Int = when ((seed shr 2) % 4) { 0 -> 0; 1 -> 1; 2 -> 2; else -> 0 }

/** 顧客類型 → 配件種類（0 一般、1 學生、2 上班族、3 家庭、4 觀光客、5 評論、6 VIP）。 */
private fun customerKindOf(type: String): Int = when (type) {
    "student" -> 1
    "office" -> 2
    "family" -> 3
    "tourist", "tour_group" -> 4
    "critic", "blogger" -> 5
    "vip" -> 6
    else -> 0
}

private fun moodOf(mood: Double): Int = when {
    mood >= 40 -> 0
    mood >= 10 -> 1
    mood >= -10 -> 2
    else -> 3
}

private fun appearanceInt(hex: String?, fallback: Int): Int = Pal.parse(hex, fallback)

internal fun DrawScope.drawCustomer(state: GameState, c: Customer, idx: Int, frame: Long, tm: TextMeasurer) {
    val seated = isSeatedState(c.state)
    val seat = if (seated) seatOfCustomer(state, c) else null
    val base = Iso.at(c.x, c.y)
    val push = chairPushOf(seat)
    val p = Offset(base.x + push.x * Iso.HALF_W, base.y + push.y * Iso.HALF_H)
    val walking = c.state == "arriving" || c.state == "leaving" ||
        c.state == "angry" || c.state == "toSeat"
    val scale = if (seated) SEATED_SCALE else 0.95f
    val app = c.appearance
    val kind = customerKindOf(c.type)
    val hat = if (app.hat != 0) 1 else 0
    val spec = FigureArt.Spec(
        skin = appearanceInt(app.skin, 0xFFE8B98C.toInt()),
        hair = appearanceInt(app.hair, 0xFF2A2731.toInt()),
        shirt = appearanceInt(app.shirt, 0xFF3A6EA5.toInt()),
        pants = CUSTOMER_PANTS[(idx + kind) % CUSTOMER_PANTS.size],
        shoes = 0xFF2A2520.toInt(),
        hairStyle = hairStyleFor(idx * 13 + kind * 5),
        hat = hat,
        hatCol = CAP_COLS[(idx + kind) % CAP_COLS.size],
        kind = kind,
        uniform = 0,
        mood = moodOf(c.mood),
        pose = when {
            seated && c.state == "eating" -> 3
            seated -> 2
            walking -> 1
            else -> 0
        },
        carry = 0,
        scale = scale,
        dim = false,
        seed = idx and 7,
        phase = if (walking) ((frame + idx * 5) % 12).toInt() else 0
    )
    val spr = FigureArt.sprite(spec)
    drawSprite(spr, p.x, p.y)

    // 坐姿頭頂：髖部 + 肩線 + 頭心 + 頭半徑，全部由椅面高推導（見 SeatArt）
    val headTopY = p.y - if (seated) {
        (seatHipUp() + SEAT_TORSO_UP + SEAT_NECK_UP + HEAD_R) * scale
    } else {
        STAND_TOP_UP * scale + if (hat != 0) 2.5f else 0f
    }
    if (c.bubble != null) {
        drawCircle(
            Color(0xFFFFC107.toInt()),
            radius = 9.5f * scale,
            center = Offset(p.x, headTopY - 8f),
            style = Stroke(1.6f)
        )
    }

    // 頭頂資訊：由下往上堆疊（訂單 → 同伴人數）— 原樣保留
    var top = headTopY - 3f
    if (c.state in ORDER_LABEL_STATES && c.order.isNotEmpty()) {
        val label = orderLabel(c)
        if (label.isNotEmpty()) {
            val res = tm.measure(label, orderLabelStyle())
            val w = res.size.width + 9f
            val h = res.size.height + 5f
            val tl = Offset(p.x - w / 2f, top - h)
            drawRoundRect(Color(0xF2141B2E.toInt()), topLeft = tl, size = Size(w, h), cornerRadius = CornerRadius(4f, 4f))
            drawRoundRect(
                Color(0xFF64B5F6.toInt()), topLeft = tl, size = Size(w, h),
                cornerRadius = CornerRadius(4f, 4f), style = Stroke(1f)
            )
            drawText(res, topLeft = Offset(tl.x + 4.5f, tl.y + 2.5f))
            top = tl.y - 3f
        }
    }
    if (c.partySize > 1) {
        val res = tm.measure("${c.partySize}", partyBadgeStyle())
        val w = res.size.width + 7f
        val h = res.size.height + 4f
        val tl = Offset(p.x - w / 2f, top - h)
        drawRoundRect(Color(0xFF64B5F6.toInt()), topLeft = tl, size = Size(w, h), cornerRadius = CornerRadius(3.5f, 3.5f))
        drawRoundRect(
            Color(0xFF0e1426.toInt()).copy(alpha = 0.55f), topLeft = tl, size = Size(w, h),
            cornerRadius = CornerRadius(3.5f, 3.5f), style = Stroke(1f)
        )
        drawText(res, topLeft = Offset(tl.x + 3.5f, tl.y + 2f))
    }
}

/** 顯示訂單的狀態（點完餐 → 用餐 → 付帳） */
private val ORDER_LABEL_STATES = setOf("waitingFood", "eating", "paying")

private fun orderLabel(c: Customer): String {
    val counts = LinkedHashMap<String, Int>()
    for (line in c.order) {
        val name = getDish(line.dishId)?.name ?: continue
        counts[name] = (counts[name] ?: 0) + 1
    }
    if (counts.isEmpty()) return ""
    val lines = ArrayList<String>(4)
    for ((name, n) in counts.entries.take(3)) {
        val base = if (name.length > 6) name.take(6) + "…" else name
        lines += if (n > 1) "$base×$n" else base
    }
    if (counts.size > 3) lines += "+${counts.size - 3}"
    return lines.joinToString("\n")
}

private fun DrawScope.orderLabelStyle() =
    TextStyle(color = Color(0xFFEDEFF7.toInt()), fontSize = 9f.toSp(), fontWeight = FontWeight.Medium)

private fun DrawScope.partyBadgeStyle() =
    TextStyle(color = Color(0xFF0e1426.toInt()), fontSize = 9f.toSp(), fontWeight = FontWeight.Bold)

internal fun DrawScope.drawStaff(s: HiredStaff, idx: Int, frame: Long) {
    val p = Iso.at(s.x, s.y)
    val chef = s.role == "chef"
    val walking = s.state == "toTask"
    val app = s.appearance
    val carry = if (s.state == "toTask" && s.task != null) {
        when (s.task) { "deliver" -> 1; "bus" -> 2; else -> 0 }
    } else 0
    val spec = FigureArt.Spec(
        skin = appearanceInt(app.skin, 0xFFE8B98C.toInt()),
        hair = appearanceInt(app.hair, 0xFF2A2731.toInt()),
        shirt = if (chef) 0xFFF5F3EA.toInt() else 0xFFF0EDE0.toInt(),
        pants = if (chef) 0xFF2C303A.toInt() else 0xFF2A3140.toInt(),
        shoes = 0xFF1A1B22.toInt(),
        hairStyle = if (chef) 0 else hairStyleFor(idx * 7 + 3),
        hat = if (chef) 2 else 1,
        hatCol = if (chef) 0xFFF8F7F0.toInt() else Pal.TEAL_MD,
        kind = 0,
        uniform = if (chef) 2 else 1,
        mood = if (s.mood >= 45) 0 else 1,
        pose = if (walking) 1 else 0,
        carry = carry,
        scale = 1.15f,
        dim = s.state == "off",
        seed = (idx + 31) and 7,
        phase = if (walking) ((frame + idx * 4) % 12).toInt() else 0
    )
    val spr = FigureArt.sprite(spec)
    drawSprite(spr, p.x, p.y)
    if (s.state == "off") {
        drawLine(Color(0xFF90A4AE.toInt()), p - Offset(7f, 30f), p - Offset(-7f, 7f), strokeWidth = 2f)
    }
}

internal fun DrawScope.drawWalker(w: com.dreamrestaurant.core.Walker, frame: Long) {
    val p = Iso.at(w.x, w.y)
    val app = w.appearance
    val kind = customerKindOf(w.type)
    val idx = w.uid.hashCode() and 0x7FFFFFFF
    val spec = FigureArt.Spec(
        skin = appearanceInt(app.skin, 0xFFE8B98C.toInt()),
        hair = appearanceInt(app.hair, 0xFF2A2731.toInt()),
        shirt = appearanceInt(app.shirt, 0xFF3A6EA5.toInt()),
        pants = CUSTOMER_PANTS[(idx + kind) % CUSTOMER_PANTS.size],
        shoes = 0xFF2A2520.toInt(),
        hairStyle = hairStyleFor(idx * 3 + kind),
        hat = if (app.hat != 0) 1 else 0,
        hatCol = CAP_COLS[(idx + kind) % CAP_COLS.size],
        kind = kind,
        uniform = 0,
        mood = 1,
        pose = 1,
        carry = 0,
        scale = 0.95f,
        dim = false,
        seed = idx and 7,
        phase = ((frame * 2 + idx) % 12).toInt()
    )
    val spr = FigureArt.sprite(spec)
    drawSprite(spr, p.x, p.y)
}

/* ------------------------------------------------------------ 雨天積水（原樣） */

private fun DrawScope.drawPuddles(layout: Layout, frame: Long) {
    val lane = layout.sidewalk
    val ly = lane.y.toFloat()
    val x0 = (lane.x0 - 1).toFloat()
    val x1 = (lane.x1 + 1).toFloat()
    val span = (x1 - x0).coerceAtLeast(1f)
    for (i in 0 until 5) {
        val h = artHash(i * 977 + 13)
        val fx = x0 + (((h ushr 4) and 1023) / 1023f) * span
        val fy = ly - 0.85f + (((h ushr 14) and 255) / 255f) * 1.7f
        val p = Iso.at(fx, fy)
        val rx = 14f + ((h ushr 22) and 31)
        val ripple = (1f + kotlin.math.sin(frame * 0.18 + i) * 0.04).toFloat()
        drawOval(
            Color(0xFF6f9cd8.toInt()).copy(alpha = 0.26f),
            topLeft = Offset(p.x - rx * ripple, p.y - rx * 0.42f * ripple),
            size = Size(rx * 2f * ripple, rx * 0.84f * ripple)
        )
        drawOval(
            Color(0xFFa9c8f2.toInt()).copy(alpha = 0.30f),
            topLeft = Offset(p.x - rx * 0.62f * ripple, p.y - rx * 0.34f * ripple),
            size = Size(rx * 1.24f * ripple, rx * 0.5f * ripple)
        )
    }
}
