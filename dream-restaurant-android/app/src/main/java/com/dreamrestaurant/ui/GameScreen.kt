package com.dreamrestaurant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dreamrestaurant.core.B
import com.dreamrestaurant.core.GameAction
import com.dreamrestaurant.core.GameState
import com.dreamrestaurant.core.UiMsg
import com.dreamrestaurant.core.round
import com.dreamrestaurant.core.starProgress
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.data.getDish
import com.dreamrestaurant.sim.Layout
import com.dreamrestaurant.sim.seatCount
import com.dreamrestaurant.sim.tileAt
import com.dreamrestaurant.ui.audio.GameAudio
import com.dreamrestaurant.ui.panels.PanelBar
import com.dreamrestaurant.ui.panels.PanelOverlay
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val KIND_WALL = 0
private const val KIND_ITEM = 1
private const val KIND_CUSTOMER = 2
private const val KIND_STAFF = 3
private const val KIND_WALKER = 4

/** toast 通知停留時間（與修正前一致） */
private const val TOAST_HOLD_MS = 3000L

/**
 * 需要玩家按「知道了」的通知（事件／打烊／週結算／破產…）最多停留多久。
 *
 * 網頁版把這些做成 modal，沒按就不會前進；手機版是橫幅，如果玩家不理它，
 * 佇列後面的通知（含打烊結算）就全部堵住。給一個上限當安全網 ——
 * 正常情況下玩家會先按掉，不會看到它自動消失。
 */
private const val NOTICE_STUCK_MS = 20_000L

/**
 * 一件可繪製物件的排序鍵。
 *
 * [depth] 是桌心／人物座標的 (x + y)，決定前後；[layer] 是「同一件傢俱內部」的
 * 疊放序（桌椅套組把桌子的上半部排在最前面，見 [LAY]），同 depth 時由它決定。
 */
private class RObj(val depth: Float, val kind: Int, val idx: Int, val layer: Int = 0)

/**
 * 桌椅套組的內部疊放層。桌椅合併成一件傢俱之後，桌子與自己的椅子不可能靠
 * 「items 的順序」分開了，所以改用這個明確的層級：
 *
 *  1. [LAY_BACK]：先畫（＝在後面／桌板下）
 *  2. [LAY_TABLE]：桌腳、桌板側面
 *  3. [LAY_MID]：椅子、坐在遠側座位的人、桌板底下的東西
 *  4. [LAY_FRONT]：最後畫（＝在最前面）——坐著的人的「身體」，以及被桌子
 *     遮住會很難看的部分；近側（facing S/E）的桌子會把自己排到這一層之後
 *
 * 這樣就保留了先前修好的規則：**近側座位的坐姿顧客畫在桌板之後（前面）**、
 * 遠側座位的顧客畫在桌板之前（被桌板擋住下半身）。
 */
private const val LAY_BACK = 0
private const val LAY_MID = 1
private const val LAY_TABLE = 2
private const val LAY_FRONT = 3

private fun objCompare(a: RObj, b: RObj): Int {
    if (a.depth != b.depth) return if (a.depth < b.depth) -1 else 1
    if (a.layer != b.layer) return a.layer - b.layer
    if (a.kind != b.kind) return a.kind - b.kind
    return a.idx - b.idx
}

/* ------------------------------------------------------------------ 畫面 */

@Composable
fun GameScreen(runner: GameRunner) {
    val frame = runner.frame
    val state = runner.state()

    // 模擬主迴圈：每 50ms 一個 tick，dt 用實際經過的秒數
    LaunchedEffect(runner) {
        var last = System.nanoTime()
        while (true) {
            delay(50)
            val now = System.nanoTime()
            val dt = ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.25)
            last = now
            runner.tick(dt)
        }
    }

    /**
     * 通知橫幅顯示的是 `uiQueue` 的最前面那一則。
     *
     * `UiMsg` 是一般 class（**身分相等**，不是 data class），所以佇列只要有任何增減，
     * `firstOrNull()` 拿到的就是另一個實例 —— 這是我們要的：`LaunchedEffect(uiMsg)`
     * 只會在看到「不同的一則通知」時重啟，上一則的計時器自然作廢，
     * 不會因為佇列其他變動而被誤取消。
     *
     * 每一則通知都有自己的生命週期：toast 3 秒自動關閉（與原本一致），
     * 其餘類型等玩家按「知道了」，但都給一個上限（[NOTICE_STUCK_MS]），
     * 因此任何通知都不可能永遠卡在佇列最前面把後面全部堵住。
     */
    val uiMsg = state.uiQueue.firstOrNull()
    LaunchedEffect(uiMsg) {
        if (uiMsg == null) return@LaunchedEffect
        // 對齊 main.js 的 processUiQueue() 音效分支
        when (uiMsg.type) {
            "dayEnd", "settle" -> GameAudio.sfx("settle")
            "starUp", "annualAward" -> GameAudio.sfx("star")
            "gameover" -> GameAudio.sfx("alarm")
            "event" -> GameAudio.sfx(if (uiMsg.kind == "negative") "alarm" else "coin")
            else -> when (uiMsg.kind) {
                "bad" -> GameAudio.sfx("error")
                "good" -> GameAudio.sfx("coin")
                else -> GameAudio.sfx("click")
            }
        }
        delay(if (uiMsg.type == "toast") TOAST_HOLD_MS else NOTICE_STUCK_MS)
        runner.dispatch(GameAction.DismissUi)
    }

    // 音訊：AudioTrack 在第一次互動（首次 sfx）時才建立，跟 Web 版等使用者手勢才開聲一樣
    LaunchedEffect(runner) {
        var lastMusic: String? = null
        var lastSound: Boolean? = null
        while (true) {
            delay(250)
            val s = runner.state()
            if (s.settings.music != lastMusic) {
                lastMusic = s.settings.music
                GameAudio.setMusic(s.settings.music)
            }
            if (runner.soundOn != lastSound) {
                lastSound = runner.soundOn
                GameAudio.setEnabled(runner.soundOn)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0e1426))
    ) {
        Column(Modifier.fillMaxSize()) {
            HudBar(runner, state)
            PanelBar(runner)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
            RoomCanvas(runner, state, Modifier.fillMaxSize())
            if (uiMsg != null) {
                NoticeBanner(uiMsg, runner, state, Modifier.align(Alignment.Center))
            }
            val logLine = state.log.lastOrNull()
            if (logLine != null) {
                Text(
                    logLine.text,
                    color = Color(0xFF9fb0d0),
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            runner.lastError?.let { err ->
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(err, color = Color(0xFFFF8A80), fontSize = 11.sp, maxLines = 2)
                    TextButton(onClick = { runner.clearError() }) { Text("關閉", fontSize = 11.sp) }
                }
            }
            ZoomControls(runner)
            SaveControls(runner)
        }
            ControlBar(runner, state)
        }
        if (runner.openPanel != null) {
            PanelOverlay(runner)
        }
    }
}

@Composable
@Suppress("UNUSED_PARAMETER")
private fun HudBar(runner: GameRunner, state: GameState) {
    // GameState 欄位不是 snapshot state：必須在這裡讀 frame，HUD 才會每 tick 重繪
    @Suppress("UNUSED_VARIABLE")
    val frame = runner.frame
    val today = state.stats.today
    val phaseText = when (state.phase) {
        "build" -> "準備中"
        "open" -> "營業中"
        "closing" -> "打烊中"
        "closed" -> "已打烊"
        "settle" -> "結算中"
        "gameover" -> "破產"
        else -> state.phase
    }
    val phaseColor = when (state.phase) {
        "open" -> Color(0xFF66BB6A)
        "closing" -> Color(0xFFFFB74D)
        "closed" -> Color(0xFF90A4AE)
        "gameover" -> Color(0xFFEF5350)
        else -> Color(0xFF64B5F6)
    }
    val queue = state.sim.customers.count { it.state == "queueing" }

    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF151c36))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Stat(label = "天", value = "${state.day}")
        Stat(label = "時間", value = String.format(Locale.US, "%02d:%02d", state.minute / 60, state.minute % 60))
        Text(
            phaseText,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(phaseColor.copy(alpha = 0.25f))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
        Stat(label = "天氣", value = B.WEATHER_NAME[state.sim.weather] ?: state.sim.weather)
        Stat(label = "現金", value = String.format(Locale.US, "NT$ %,d", state.cash.toLong()))
        Stat(label = "社區", value = "${round(state.reputation.community).toInt()}")
        Stat(label = "區外", value = "${round(state.reputation.outside).toInt()}")
        Stat(label = "星級", value = "${state.stars}")
        Stat(label = "來客", value = "${today.guests}")
        Stat(label = "服務", value = "${today.served}")
        Stat(label = "生氣", value = "${today.angry}")
        Stat(label = "座位", value = "${seatCount(state.sim.tables)}")
        Stat(label = "候位", value = "$queue")
        Stat(label = "員工", value = "${state.staff.size}")
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(label, color = Color(0xFF8494b8), fontSize = 11.sp)
        Spacer(Modifier.width(4.dp))
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ControlBar(runner: GameRunner, state: GameState) {
    // 同 HudBar：讀 frame 觸發重繪（速度鈕的選取狀態）
    @Suppress("UNUSED_VARIABLE")
    val frame = runner.frame
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF151c36))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (state.phase) {
            "build" -> Button(onClick = { runner.dispatch(GameAction.StartDay) }) {
                Text("▶ 開始營業", fontSize = 13.sp)
            }
            "open" -> OutlinedButton(onClick = { runner.dispatch(GameAction.EndDay) }) {
                Text("提前打烊", fontSize = 13.sp)
            }
            "closed" -> Button(onClick = { runner.dispatch(GameAction.NextDay) }) {
                Text("⏭ 隔日", fontSize = 13.sp)
            }
            else -> {}
        }

        Label("速度")
        for (sp in B.SPEEDS) {
            val text = if (sp == 0) "暫停" else "${sp}x"
            Chip(text, selected = state.speed == sp) {
                runner.dispatch(GameAction.SetSpeed(sp))
            }
        }

        Label("快轉")
        for (mul in listOf(1, 5, 20)) {
            Chip("×$mul", selected = runner.demoMul == mul) { runner.setFastForward(mul) }
        }

        Label("音效")
        Chip(if (runner.soundOn) "開" else "關", selected = runner.soundOn) { runner.toggleSound() }

        Label("語音")
        Chip(if (runner.voiceOn) "日" else "關", selected = runner.voiceOn) { runner.toggleVoice() }

        Label("曲風")
        val musicOrder = listOf("lazy", "tropical", "classic1", "classic2", "pop", "off")
        Chip(musicLabel(state.settings.music), selected = state.settings.music != "off") {
            val cur = musicOrder.indexOf(state.settings.music)
            runner.dispatch(GameAction.SetMusic(musicOrder[(cur + 1) % musicOrder.size]))
        }

    }
}

/** 畫布上的縮放控制（捏合／雙擊也能操作） */
@Composable
private fun BoxScope.ZoomControls(runner: GameRunner) {
    Column(
        Modifier
            .align(Alignment.TopEnd)
            .padding(8.dp)
            .background(Color(0xB0101728), RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Chip("＋", selected = false) { runner.zoomByButton(1.25f) }
        Text("${Math.round(runner.zoom * 100)}%", color = Color(0xFFc8d4ee), fontSize = 12.sp)
        Chip("－", selected = false) { runner.zoomByButton(1f / 1.25f) }
        Chip("適合", selected = false) { runner.resetView() }
    }
}

/** 畫布上的快速存讀檔 */
@Composable
private fun BoxScope.SaveControls(runner: GameRunner) {
    Row(
        Modifier
            .align(Alignment.TopStart)
            .padding(8.dp)
            .background(Color(0xB0101728), RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Chip("存檔", selected = false) { runner.dispatch(GameAction.SaveGame("auto")) }
        Chip("讀檔", selected = false) { runner.dispatch(GameAction.LoadGame("auto")) }
    }
}

private fun musicLabel(id: String): String = when (id) {
    "off" -> "靜音"
    "lazy" -> "悠閒"
    "tropical" -> "熱帶"
    "classic1" -> "古典一"
    "classic2" -> "古典二"
    "pop" -> "流行"
    else -> id
}

@Composable
private fun Label(text: String) {
    Text(text, color = Color(0xFF8494b8), fontSize = 11.sp)
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (selected) Color(0xFF0e1426) else Color(0xFFc8d4ee)
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) Color(0xFF64B5F6) else Color(0xFF3a466b)
        ),
        modifier = if (selected) Modifier.background(Color(0xFF64B5F6)) else Modifier
    ) {
        Text(text, fontSize = 12.sp)
    }
}

@Composable
private fun NoticeBanner(msg: UiMsg, runner: GameRunner, state: GameState, modifier: Modifier = Modifier) {
    val title = describeMsg(msg, state)
    Row(
        modifier
            .background(Color(0xFF1f2a4d))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color(0xFFe6ecff), fontSize = 13.sp, maxLines = 4)
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            if (msg.type == "settle") runner.dispatch(GameAction.AckSettle)
            runner.dispatch(GameAction.DismissUi)
        }) { Text("知道了", fontSize = 12.sp) }
    }
}

private fun describeMsg(msg: UiMsg, state: GameState): String = when (msg.type) {
    "dayEnd" -> {
        val r = msg.record
        val base = if (r != null) "第 ${msg.day} 天打烊：營業額 NT$ ${String.format(Locale.US, "%,d", r.revenue)}、淨利 NT$ ${String.format(Locale.US, "%,d", r.profit)}、來客 ${r.guests} 人"
        else "第 ${msg.day} 天打烊"
        val sp = starProgress(state)
        val reqLines = mutableListOf<String>()
        reqLines.add("下一星需求（${sp.nextStar} 星）：")
        val cOk = if (sp.community.third) "✓" else "✗"
        reqLines.add("  社區評價 ${sp.community.first.toInt()}/${sp.community.second} $cOk")
        val oOk = if (sp.outside.third) "✓" else "✗"
        reqLines.add("  區外評價 ${sp.outside.first.toInt()}/${sp.outside.second} $oOk")
        val dOk = if (sp.days.second) "✓" else "✗"
        reqLines.add("  營業天數 ${sp.days.first}/${B.STAR_REQS[sp.nextStar!!].days} $dOk")
        if (sp.rank != null) {
            val rOk = if (sp.rank.third) "✓" else "✗"
            reqLines.add("  週排名 ${sp.rank.first ?: "-"}/前${sp.rank.second} $rOk")
        }
        if (sp.bestRank1 != null) {
            val bOk = if (sp.bestRank1.second) "✓" else "✗"
            reqLines.add("  曾排名第一 ${bOk}")
        }
        if (sp.firstTwice != null) {
            val fOk = if (sp.firstTwice.second) "✓" else "✗"
            reqLines.add("  連兩週第一 ${sp.firstTwice.first}/2 $fOk")
        }
        if (sp.firstThrice != null) {
            val fOk = if (sp.firstThrice.second) "✓" else "✗"
            reqLines.add("  連三週第一 ${sp.firstThrice.first}/3 $fOk")
        }
        base + "\n" + reqLines.joinToString("\n")
    }
    "settle" -> "第 ${msg.week} 週雜誌結算完成"
    "gameover" -> "現金見底，餐廳倒閉了"
    else -> msg.message.ifEmpty { msg.type }
}

/* ------------------------------------------------------------ 等角繪製 */

@Composable
private fun RoomCanvas(runner: GameRunner, state: GameState, modifier: Modifier = Modifier) {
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

@Suppress("UNUSED_PARAMETER")
private fun DrawScope.drawRoom(state: GameState, frame: Long, tm: TextMeasurer) {
    val layout = state.layout
    val gw = layout.gridW
    val gh = layout.gridH
    val wallBase = parseHex(state.settings.wallColor, Color(0xFFc9a26b))

    // 外景
    drawRect(Color(0xFF0e1426), topLeft = Offset(-900f, -900f), size = Size(3600f, 2800f))

    // 地面（人行道＋地磚）離屏烘焙，改色／改格局才重畫
    val ground = ensureGround(state)
    drawImage(
        ground.image,
        dstOffset = IntOffset(Math.round(ground.ox), Math.round(ground.oy))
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
        // 桌椅套組是一件傢俱：桌板最後畫（見 LAY_*），才不會蓋掉自己的椅子與人
        val layer = if (furnitureById(item.typeId)?.category == "table") LAY_TABLE else LAY_MID
        objs.add(RObj(depth, KIND_ITEM, i, layer))
    }
    for ((i, c) in state.sim.customers.withIndex()) {
        if (isSeatedState(c.state)) {
            val seat = seatOfCustomer(state, c)
            // 近側座位的人要排在桌板之後（前面）；遠側的人排在桌板之前（被擋住下半身）
            val near = seat != null && SeatArt.occupantDrawsAfterTable(seat.facing)
            objs.add(RObj(seatedAnchorDepth(seat, c), KIND_CUSTOMER, i, if (near) LAY_FRONT else LAY_MID))
        } else {
            objs.add(RObj((c.x + c.y).toFloat(), KIND_CUSTOMER, i, LAY_MID))
        }
    }
    for ((i, s) in state.staff.withIndex()) objs.add(RObj((s.x + s.y).toFloat(), KIND_STAFF, i, LAY_MID))
    for ((i, w) in state.sim.walkers.withIndex()) objs.add(RObj((w.x + w.y).toFloat(), KIND_WALKER, i, LAY_MID))
    objs.sortWith { a, b -> objCompare(a, b) }

    // 接地陰影先畫一輪，才不會蓋到別的物件
    for (o in objs) when (o.kind) {
        KIND_ITEM -> {
            val item = layout.items[o.idx]
            val cx = Iso.at(item.x - 0.5f + item.w / 2f, item.y - 0.5f + item.h / 2f)
            val rx = (item.w + item.h) * Iso.HALF_W * 0.40f + 3f
            contactShadow(cx, rx, rx * 0.42f, 0.30f)
            // 桌椅套組的每張椅子都有自己的接地陰影（椅腳小橢圓）
            if (furnitureById(item.typeId)?.category == "table") {
                for (st in chairStagesOf(item)) {
                    val c = Iso.at(st.cx.toFloat(), st.cy.toFloat())
                    contactShadow(c, 11f, 4.6f, 0.30f)
                }
            }
        }
        KIND_CUSTOMER -> {
            val c = state.sim.customers[o.idx]
            // 坐著的人由椅子自己畫接地陰影，這裡只畫站著／走動的
            if (!isSeatedState(c.state)) contactShadow(Iso.at(c.x, c.y), 8f + c.partySize * 0.8f, 4f, 0.34f)
        }        KIND_STAFF -> {
            val s = state.staff[o.idx]
            contactShadow(Iso.at(s.x, s.y), 9f, 4.2f, 0.34f)
        }
        KIND_WALKER -> {
            val w = state.sim.walkers[o.idx]
            contactShadow(Iso.at(w.x, w.y), 7f, 3.2f, 0.30f)
        }
    }

    for (o in objs) {
        when (o.kind) {
            KIND_WALL -> {
                val x = o.idx % gw
                val y = o.idx / gw
                drawWallPiece(layout, x, y, wallBase, gw, gh)
            }
            KIND_ITEM -> {
                val item = layout.items[o.idx]
                val def = furnitureById(item.typeId)
                val palette = paletteFor(def?.category)
                val h = heightFor(def?.category)
                val top = if (item.broken) Color(0xFFef5350) else palette.first
                // 桌椅套組：每張椅子都坐在自己的格子上、面向母桌（木頭色系）
                for (st in chairStagesOf(item)) {
                    drawChair(st, occupied = occupiedSeats.contains(seatKey(st.cx, st.cy)), pal = CHAIR_PAL)
                }
                drawBox(item.x, item.y, item.w, item.h, h, top, palette.second, palette.third)
            }
            KIND_CUSTOMER -> drawCustomer(state, state.sim.customers[o.idx], o.idx, frame, tm)
            KIND_STAFF -> drawStaff(state.staff[o.idx], o.idx, frame)
            KIND_WALKER -> drawWalker(state.sim.walkers[o.idx])
        }
    }
}

/* --------------------------------------------------- 地面：離屏烘焙一張 */

private class GroundBake(val key: String, val image: ImageBitmap, val ox: Float, val oy: Float)

private var groundCache: GroundBake? = null

private fun groundKey(state: GameState): String {
    val l = state.layout
    return "${l.gridW}x${l.gridH}|${state.settings.floorColor}|${l.tiles.joinToString("")}"
}

private fun ensureGround(state: GameState): GroundBake {
    val key = groundKey(state)
    val cached = groundCache
    if (cached != null && cached.key == key) return cached
    val made = bakeGround(state)
    groundCache = made
    return made
}

private fun bakeGround(state: GameState): GroundBake {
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
    acc(lane.x0 - 1f, laneY - 1f)
    acc(lane.x1 + 1f, laneY - 1f)
    acc(lane.x1 + 1f, laneY + 1f)
    acc(lane.x0 - 1f, laneY + 1f)
    if (minX > maxX) {
        minX = 0f
        maxX = 1f
        minY = 0f
        maxY = 1f
    }

    val ox = minX - 6f
    val oy = minY - 6f
    val w = (maxX - minX).toInt() + 13
    val h = (maxY - minY).toInt() + 13
    val bmp = android.graphics.Bitmap.createBitmap(
        w.coerceAtLeast(1), h.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888
    )
    val cv = android.graphics.Canvas(bmp)
    cv.translate(-ox, -oy)

    paintSidewalk(cv, lane)
    for (sum in 0..(gw + gh - 2)) {
        val x0 = max(0, sum - (gh - 1))
        val x1 = min(gw - 1, sum)
        for (x in x0..x1) {
            val y = sum - x
            val tile = l.tiles.getOrNull(y * gw + x) ?: continue
            if (tile == "wall" || tile == "void") continue
            paintFloorTile(cv, x, y, tile, state.settings.floorColor)
        }
    }
    return GroundBake(groundKey(state), bmp.asImageBitmap(), ox, oy)
}

private fun paintSidewalk(cv: android.graphics.Canvas, lane: com.dreamrestaurant.sim.Sidewalk) {
    val ly = lane.y.toFloat()
    val x0 = (lane.x0 - 1).toFloat()
    val x1 = (lane.x1 + 1).toFloat()
    val a = Iso.at(x0, ly - 1f)
    val b = Iso.at(x1, ly - 1f)
    val c = Iso.at(x1, ly + 1f)
    val d = Iso.at(x0, ly + 1f)
    cv.drawPath(nativePoly(a, b, c, d), nativeFill(0xFF2b3350.toInt()))

    // 柏油顆粒
    val speck = nativeFill(0xFF000000.toInt())
    speck.alpha = 26
    val lite = nativeFill(0xFF8fa0c8.toInt())
    lite.alpha = 24
    for (i in 0 until 420) {
        val u = texHashF(i, 5)
        val v = texHashF(i, 6)
        val p = Iso.at(x0 + u * (x1 - x0), (ly - 1f) + v * 2f)
        cv.drawCircle(p.x, p.y, 0.7f + v * 1.6f, if (u < 0.5f) speck else lite)
    }

    // 路緣石：前後兩條描邊＋一道亮邊
    val curbDark = nativeStroke(0xFF1a2036.toInt(), 2.4f)
    val curbLite = nativeStroke(0xFF454f78.toInt(), 1.6f)
    cv.drawLine(a.x, a.y, b.x, b.y, curbDark)
    cv.drawLine(d.x, d.y, c.x, c.y, curbDark)
    cv.drawLine(d.x, d.y + 1.5f, c.x, c.y + 1.5f, curbLite)
    // 人行道磚縫
    val seam = nativeStroke(0xFF161d33.toInt(), 1.1f)
    seam.alpha = 120
    var x = x0
    while (x <= x1) {
        val p0 = Iso.at(x, ly - 1f)
        val p1 = Iso.at(x, ly + 1f)
        cv.drawLine(p0.x, p0.y, p1.x, p1.y, seam)
        x += 1f
    }
}

private fun paintFloorTile(
    cv: android.graphics.Canvas, x: Int, y: Int, tile: String, floorColor: String
) {
    val floorBase = parseHex(floorColor, Color(0xFF8c6a44))
    val color = when (tile) {
        "kitchen" -> Color(0xFF454c60)
        "restroom" -> Color(0xFF5f6a7d)
        "pass" -> Color(0xFF7a5a33)
        "door" -> Color(0xFFa5793f)
        else -> if ((x + y) % 2 == 0) floorBase else multiply(floorBase, 0.93f)
    }
    val c = Iso.at(x.toFloat(), y.toFloat())
    val t = Offset(c.x, c.y - Iso.HALF_H)
    val r = Offset(c.x + Iso.HALF_W, c.y)
    val b = Offset(c.x, c.y + Iso.HALF_H)
    val l = Offset(c.x - Iso.HALF_W, c.y)

    cv.drawPath(nativePoly(t, r, b, l), nativeFill(color.toArgb()))

    // 陰溝縫（整圈）＋ 立體倒角：上方兩邊打亮、下方兩邊壓暗
    val grout = nativeStroke(0xFF000000.toInt(), 1.2f)
    grout.alpha = 70
    cv.drawPath(nativePoly(t, r, b, l), grout)
    val hi = nativeStroke(multiply(color, 1.12f).toArgb(), 1.3f)
    val lo = nativeStroke(multiply(color, 0.84f).toArgb(), 1.3f)
    cv.drawLine(t.x, t.y, r.x, r.y, hi)
    cv.drawLine(t.x, t.y, l.x, l.y, hi)
    cv.drawLine(l.x, l.y, b.x, b.y, lo)
    cv.drawLine(r.x, r.y, b.x, b.y, lo)

    // 依座標決定的固定紋理（磁磚顆粒）
    val grain = nativeFill(0xFF000000.toInt())
    grain.alpha = 30
    for (i in 0 until 2) {
        val h = texHash(x * 7919 + y * 104729 + i)
        val u = ((h ushr 3) and 255) / 255f
        val v = ((h ushr 11) and 255) / 255f
        val p = Offset(c.x + (u - 0.5f) * Iso.HALF_W * 1.4f, c.y + (v - 0.5f) * Iso.HALF_H * 1.4f)
        cv.drawCircle(p.x, p.y, 0.9f + v, grain)
    }

    when (tile) {
        "kitchen", "restroom" -> {
            val g = nativeStroke(0xFF000000.toInt(), 1.0f)
            g.alpha = 90
            val step = if (tile == "kitchen") 0.5f else 0.34f
            var k = step
            while (k < 1f) {
                val p0 = Iso.at(x - 0.5f + k, y - 0.5f)
                val p1 = Iso.at(x - 0.5f + k, y + 0.5f)
                cv.drawLine(p0.x, p0.y, p1.x, p1.y, g)
                val q0 = Iso.at(x - 0.5f, y - 0.5f + k)
                val q1 = Iso.at(x + 0.5f, y - 0.5f + k)
                cv.drawLine(q0.x, q0.y, q1.x, q1.y, g)
                k += step
            }
        }
        "pass", "door" -> {
            val g = nativeStroke(0xFF3a2513.toInt(), 1.1f)
            g.alpha = 150
            val p0 = Iso.at(x - 0.5f, y - 0.16f)
            val p1 = Iso.at(x + 0.5f, y - 0.16f)
            val q0 = Iso.at(x - 0.5f, y + 0.22f)
            val q1 = Iso.at(x + 0.5f, y + 0.22f)
            cv.drawLine(p0.x, p0.y, p1.x, p1.y, g)
            cv.drawLine(q0.x, q0.y, q1.x, q1.y, g)
        }
    }

    if (tile == "door") {
        val inner = Offset(c.x, c.y + Iso.HALF_H * 0.35f)
        cv.drawPath(nativePoly(inner + Offset(0f, -Iso.HALF_H * 0.45f), inner + Offset(Iso.HALF_W * 0.45f, 0f), inner + Offset(0f, Iso.HALF_H * 0.45f), inner + Offset(-Iso.HALF_W * 0.45f, 0f)), nativeFill(0xFF3d2a14.toInt()).apply { alpha = 190 })
    }
}

private fun DrawScope.drawPuddles(layout: com.dreamrestaurant.sim.Layout, frame: Long) {
    val lane = layout.sidewalk
    val ly = lane.y.toFloat()
    val x0 = (lane.x0 - 1).toFloat()
    val x1 = (lane.x1 + 1).toFloat()
    val span = (x1 - x0).coerceAtLeast(1f)
    for (i in 0 until 5) {
        val h = texHash(i * 977 + 13)
        val fx = x0 + (((h ushr 4) and 1023) / 1023f) * span
        val fy = ly - 0.85f + (((h ushr 14) and 255) / 255f) * 1.7f
        val p = Iso.at(fx, fy)
        val rx = 14f + ((h ushr 22) and 31)
        val ripple = (1f + kotlin.math.sin(frame * 0.18 + i) * 0.04).toFloat()
        drawOval(
            Color(0xFF6f9cd8).copy(alpha = 0.26f),
            topLeft = Offset(p.x - rx * ripple, p.y - rx * 0.42f * ripple),
            size = Size(rx * 2f * ripple, rx * 0.84f * ripple)
        )
        drawOval(
            Color(0xFFa9c8f2).copy(alpha = 0.30f),
            topLeft = Offset(p.x - rx * 0.62f * ripple, p.y - rx * 0.34f * ripple),
            size = Size(rx * 1.24f * ripple, rx * 0.5f * ripple)
        )
    }
}

/* ------------------------------------------------------- 椅子（等角小件） */

/**
 * 椅子與桌椅套組的尺寸（邏輯像素）。
 *
 * 格子是 64×32，一格塞一張椅子會太小（約桌子寬的 1/4），
 * 所以視覺上讓椅子超出自己的格子到 [SeatArt.CHAIR_R]（＝半個椅子寬 0.72 格），
 * 邏輯 footprint 仍是 1×1，不影響走道與座位判定。
 *
 * **所有尺寸都集中在 [SeatArt]，而且全部由同一把尺（每公尺幾個邏輯像素）
 * 推導**（桌子 0.75 m、椅面 0.45 m、椅背 0.88 m、站姿 1.44 m）。這裡只用別名
 * 讓繪圖程式碼保持簡短；`SeatArtTest` 會釘住這些數字之間的關係。
 */
private val CHAIR_R = SeatArt.CHAIR_R          // 椅子半寬（格）
private val CHAIR_LEG = SeatArt.CHAIR_LEG      // 椅腳粗
private val CHAIR_SEAT_H = SeatArt.CHAIR_SEAT_H // 椅面高（腳長）＝坐姿髖部高度
private val CHAIR_SLAB = SeatArt.CHAIR_SLAB    // 椅面厚
private val CHAIR_BACK_H = SeatArt.CHAIR_BACK_H // 椅背從椅面再往上
private val CHAIR_BACK_IN = SeatArt.CHAIR_BACK_IN // 椅背兩根柱從兩端往內縮的比例
private val CHAIR_PUSH = SeatArt.CHAIR_PUSH    // 往背向桌心推出去的距離（格）
private val CHAIR_OCCUPANT_LIFT = SeatArt.CHAIR_OCCUPANT_LIFT // 近側座位的人的額外深度
private val SEAT_SINK = SeatArt.SEAT_SINK      // 坐墊被壓下的量

/**
 * 一張要畫的椅子（桌椅套組內部的一張）。
 *
 * 椅子不再是獨立的 layout item，所以繪圖層需要的最小資料就是這三個欄位：
 * 它自己的格子 ([cx], [cy]) 與面向哪一邊 ([facing]，＝桌子在那一側）。
 */
private class ChairStage(val cx: Int, val cy: Int, val facing: String)

/** 這件傢俱要畫的椅子（只有桌椅套組會有；其他傢俱回空清單） */
private fun chairStagesOf(item: com.dreamrestaurant.sim.Item): List<ChairStage> {
    val list = item.chairs ?: return emptyList()
    if (list.isEmpty()) return emptyList()
    return list.map { ChairStage(it.x, it.y, it.facing) }
}

/** 座標 → 座位 key（與 [occupiedSeatPositions] 對齊） */
private fun seatKey(x: Int, y: Int): Long = x.toLong() shl 32 or (y.toLong() and 0xFFFFFFFFL)

/** 正在「坐著」的顧客狀態 → 應該畫成坐姿並坐在椅子上 */
private fun isSeatedState(state: String): Boolean =
    state == "ordering" || state == "waitingFood" || state == "eating" || state == "paying"

/**
 * 坐姿小人的髖部高度 ＝ 椅面高 − 坐墊下沉（見 [SeatArt.seatHipUp]）。
 *
 * 由椅面高**推導**出來，所以椅子怎麼改，人就跟著坐在座板上；
 * 不需要（也不准）另外寫一個魔術數字。
 */
private fun seatHipUp(): Float = SeatArt.seatHipUp()

/** 這一幀有哪些椅子上坐了人（顧客座標 ≈ 椅子座標） */
private fun occupiedSeatPositions(state: GameState): HashSet<Long> {
    val out = HashSet<Long>()
    for (c in state.sim.customers) {
        if (!isSeatedState(c.state)) continue
        out.add(seatKey(Math.round(c.x).toInt(), Math.round(c.y).toInt()))
    }
    return out
}

private fun rotToFacing(rot: Int): String = when (rot and 3) {
    0 -> "S"; 1 -> "E"; 2 -> "N"; else -> "W"
}

/**
 * 顧客目前坐的那張椅子（桌椅套組自己帶的椅子，依座標找），找不到回 null。
 *
 * 舊版椅子是獨立品項，這裡得掃整個 layout.items；現在只要掃桌椅套組的 chairs。
 */
private fun seatOfCustomer(
    state: GameState, c: com.dreamrestaurant.core.Customer
): ChairStage? {
    val x = Math.round(c.x).toInt()
    val y = Math.round(c.y).toInt()
    for (item in state.layout.items) {
        val st = chairStagesOf(item).firstOrNull { it.cx == x && it.cy == y }
        if (st != null) return st
    }
    return null
}

/**
 * 這張椅子背向桌子（＝離桌心最遠）的方向，單位向量。
 *
 * `facing` 是「椅子面向哪一邊（桌子在那一側）」，所以椅背在反方向：
 * 面向 S（桌子在南）→ 椅背在北 (0,-1)；面向 E（桌子在東）→ 椅背在西 (-1,0)。
 */
private fun chairBackDir(facing: String): Offset {
    val (bx, by) = SeatArt.chairBackDir(facing)
    return Offset(bx, by)
}

/** 坐著的人要跟椅子一起往外推的量（與 [drawChair] 的 CHAIR_PUSH 同一個方向） */
private fun chairPushOf(seat: ChairStage?): Offset {
    if (seat == null) return Offset.Zero
    val back = chairBackDir(seat.facing)
    return Offset(back.x * CHAIR_PUSH, back.y * CHAIR_PUSH)
}

/** 坐著的人這一幀要用的 z 深度：椅子深度，近側再往後加 [CHAIR_OCCUPANT_LIFT]。 */
private fun seatedAnchorDepth(seat: ChairStage?, c: com.dreamrestaurant.core.Customer): Float {
    if (seat == null) return (c.x + c.y).toFloat()
    val base = seat.cx + seat.cy.toFloat()
    return if (SeatArt.occupantDrawsAfterTable(seat.facing)) base + CHAIR_OCCUPANT_LIFT else base + 0.1f
}

/**
 * 畫一張等角椅子：四支腳 → 椅面厚板（木框＋坐墊）→ 背側的椅柱與橫桿。
 *
 * [st].facing 決定椅背立在哪一側（桌子在的那一側），
 * 所以同一張桌子四周的椅子會自動圍成一圈，人坐上去也剛好背對桌心。
 */
private fun DrawScope.drawChair(st: ChairStage, occupied: Boolean, pal: Triple<Color, Color, Color>) {
    val facing = st.facing
    val seatCol = pal.first
    val frameHi = multiply(pal.first, 1.16f)
    val frameLo = pal.second
    val frameSh = pal.third
    val ns = facing == "S" || facing == "N"   // 椅背沿東西向（南北向的椅子）
    val d = chairBackDir(facing)              // 從椅心指向椅背（離開桌子）
    // 往背向桌心的方向推 CHAIR_PUSH 格（見常數說明）；坐著的人要一起推同樣的量
    // 否則人會坐在椅子外面（見 [chairPushOf]）。東／西向的椅子也靠這裡修正：
    // 舊寫法把 E/W 的推移方向寫反了，椅子反而被推去撞桌子。
    val push = Offset(d.x * CHAIR_PUSH, d.y * CHAIR_PUSH)
    val ox = st.cx + push.x
    val oy = st.cy + push.y

    // 以格子中心為準的四個角（超出格子到 CHAIR_R）→ 回傳格座標 (x, y)
    val k = if (occupied) CHAIR_R * 0.88f else CHAIR_R
    fun corner(a: Float, b: Float) = ox + a * k to oy + b * k
    val cW = Iso.at(corner(-1f, -1f).first, corner(-1f, -1f).second)   // 西角（畫面左）
    val cS = Iso.at(corner(1f, -1f).first, corner(1f, -1f).second)     // 南角（畫面下）
    val cE = Iso.at(corner(1f, 1f).first, corner(1f, 1f).second)       // 東角（畫面右）
    val cN = Iso.at(corner(-1f, 1f).first, corner(-1f, 1f).second)     // 北角（畫面上）
    val f0 = if (ns) cW else cN
    val f1 = if (ns) cS else cW

    // 椅腳：四個角各一支，離鏡頭近（螢幕 y 大）的先畫
    for (b in arrayOf(cW, cS, cE, cN).sortedBy { it.y }) {
        drawLine(frameSh, b, Offset(b.x, b.y - CHAIR_SEAT_H), strokeWidth = CHAIR_LEG, cap = StrokeCap.Round)
    }
    // 前側橫撐：讓四支腳看起來是一張椅子而不是四根棍子
    val stretchY = -CHAIR_SEAT_H * 0.42f
    drawLine(
        frameLo, Offset(f0.x, f0.y + stretchY), Offset(f1.x, f1.y + stretchY),
        strokeWidth = CHAIR_LEG * 0.60f, cap = StrokeCap.Round
    )

    // 椅面：iso 菱形厚板（側面 → 木框 → 內縮的坐墊）
    val slabTop = -CHAIR_SEAT_H
    val quad = arrayOf(cW, cS, cE, cN).map { Offset(it.x, it.y + slabTop) }
    for (i in intArrayOf(if (ns) 1 else 2, if (ns) 2 else 3)) {
        val p0 = quad[i]
        val p1 = quad[(i + 1) % 4]
        drawPath(
            poly(p0, p1, Offset(p1.x, p1.y - CHAIR_SLAB), Offset(p0.x, p0.y - CHAIR_SLAB)),
            frameSh
        )
    }
    drawPath(poly(quad[0], quad[1], quad[2], quad[3]), multiply(seatCol, 0.74f))
    val ccx = (cW.x + cE.x) / 2f
    val ccy = (cW.y + cE.y) / 2f
    val inner = quad.map { Offset(ccx + (it.x - ccx) * 0.84f, ccy + (it.y - ccy) * 0.84f) }
    drawPath(poly(inner[0], inner[1], inner[2], inner[3]), seatCol)
    // 坐墊高光（靠畫面上緣的兩邊）與暗面（下方兩邊）
    drawLine(multiply(seatCol, 1.22f), inner[0], inner[1], strokeWidth = 1.6f)
    drawLine(multiply(seatCol, 1.10f), inner[0], inner[3], strokeWidth = 1.4f)
    drawLine(multiply(seatCol, 0.72f), inner[1], inner[2], strokeWidth = 1.4f)
    drawLine(multiply(seatCol, 0.72f), inner[2], inner[3], strokeWidth = 1.4f)
    drawPath(poly(inner[0], inner[1], inner[2], inner[3]), multiply(seatCol, 0.58f), style = Stroke(1f))
    drawPath(poly(quad[0], quad[1], quad[2], quad[3]), multiply(frameSh, 0.55f), style = Stroke(1f))
    if (occupied) {
        // 坐凹：兩道短橫線暗示重量壓在坐墊上
        drawLine(
            multiply(seatCol, 0.5f),
            Offset(ccx - 4f, ccy + 1.0f), Offset(ccx + 4f, ccy + 1.0f), strokeWidth = 1.4f
        )
        drawLine(
            multiply(seatCol, 0.66f),
            Offset(ccx - 3f, ccy + 2.2f), Offset(ccx + 3f, ccy + 2.2f), strokeWidth = 1f
        )
    }

    // 椅背：兩根柱 + 三根橫桿，立在背側（桌子在的那一側），整組往畫面外再推 CHAIR_LEG
    val off = Offset(d.x * CHAIR_LEG, d.y * CHAIR_LEG)
    // 椅背貼著背側那條邊（cS→cN 或 cW→cE，看朝向），兩根柱從兩端往內縮
    val eA = if (ns) cS else cW
    val eB = if (ns) cN else cE
    fun edgePoint(t: Float) = Offset(eA.x + (eB.x - eA.x) * t, eA.y + (eB.y - eA.y) * t)
    val postA = edgePoint(CHAIR_BACK_IN)
    val postB = edgePoint(1f - CHAIR_BACK_IN)
    val pa = Offset(postA.x + off.x, postA.y + off.y + slabTop)
    val pb = Offset(postB.x + off.x, postB.y + off.y + slabTop)
    val paTop = Offset(pa.x, pa.y - CHAIR_BACK_H)
    val pbTop = Offset(pb.x, pb.y - CHAIR_BACK_H)
    // 先畫橫桿再畫柱，柱子才會蓋在橫桿外面（看起來是同一組骨架）
    val rails = floatArrayOf(-CHAIR_BACK_H * 0.86f, -CHAIR_BACK_H * 0.50f, -2.4f)
    for ((ri, dy) in rails.withIndex()) {
        val a = Offset(pa.x, pa.y + dy)
        val b = Offset(pb.x, pb.y + dy)
        drawLine(multiply(frameSh, 0.6f), a, b, strokeWidth = CHAIR_LEG + 2f, cap = StrokeCap.Round)
        drawLine(if (ri == 1) frameHi else frameLo, a, b, strokeWidth = CHAIR_LEG, cap = StrokeCap.Round)
    }
    drawLine(frameSh, pa, paTop, strokeWidth = CHAIR_LEG, cap = StrokeCap.Round)
    drawLine(frameSh, pb, pbTop, strokeWidth = CHAIR_LEG, cap = StrokeCap.Round)
    drawLine(multiply(frameHi, 1.12f), paTop, pbTop, strokeWidth = 1.6f, cap = StrokeCap.Round)
    // 椅背靠著的立柱（從椅背頂端往畫面外倒一點，看起來有厚度）
    drawLine(multiply(frameSh, 0.8f), paTop, Offset(paTop.x + off.x * 0.5f, paTop.y + off.y * 0.5f), strokeWidth = 1.4f)
}

private fun DrawScope.drawBox(
    x: Int, y: Int, w: Int, h: Int, height: Float,
    top: Color, left: Color, right: Color
) {
    if (w <= 0 || h <= 0) return
    val a = Iso.at(x - 0.5f, y - 0.5f)
    val b = Iso.at(x + w - 0.5f, y - 0.5f)
    val c = Iso.at(x + w - 0.5f, y + h - 0.5f)
    val d = Iso.at(x - 0.5f, y + h - 0.5f)
    val up = Offset(0f, -height)
    drawPath(poly(c, d, d + up, c + up), left)
    drawPath(poly(b, c, c + up, b + up), right)
    drawPath(poly(a + up, b + up, c + up, d + up), top)
    // 立體輪廓：上緣描一道，三條直邊（左外、前、右外）加深
    drawPath(poly(a + up, b + up, c + up, d + up), multiply(top, 0.82f), style = Stroke(1f))
    drawLine(multiply(left, 0.72f), d, d + up, strokeWidth = 1f)
    drawLine(multiply(right, 0.72f), b, b + up, strokeWidth = 1f)
    drawLine(multiply(right, 0.55f), c, c + up, strokeWidth = 1.2f)
}

private fun DrawScope.drawCustomer(
    state: GameState, c: com.dreamrestaurant.core.Customer, idx: Int, frame: Long, tm: TextMeasurer
) {
    // 坐著的人畫在椅子位置上：椅子先畫，人疊上去看起來就是坐在椅子上
    val seated = isSeatedState(c.state)
    // 坐著的人坐在桌椅套組自己的椅子上（椅子已由 drawRoom 先畫）
    val seat = if (seated) seatOfCustomer(state, c) else null
    val base = Iso.at(c.x, c.y)
    // 坐姿要跟椅子一起被推到桌外（見 CHAIR_PUSH），否則人會黏在桌面上
    val push = chairPushOf(seat)
    val p = Offset(base.x + push.x * Iso.HALF_W, base.y + push.y * Iso.HALF_H)
    val walking = c.state == "arriving" || c.state == "leaving" ||
        c.state == "angry" || c.state == "toSeat"
    // 客人和桌椅同一個尺度（0.95），才不會像小人國；同行人數用頭頂徽章表示。
    // 坐著的人稍微放大一點（SEATED_SCALE）：坐姿剪影本來就比站姿矮很多，
    // 用同一個尺度會縮成一小條；髖部高度仍然由椅面高推導，所以不會離開座板。
    val scale = if (seated) SEATED_SCALE else 0.95f
    drawFigure(
        px = p.x, py = p.y, scale = scale, frame = frame, seed = idx, walking = walking,
        torso = moodColor(c.mood),
        skin = Color(SKINS[idx % SKINS.size]),
        hair = Color(HAIRS[(idx * 7) % HAIRS.size]),
        seated = seated
    )
    // 坐姿頭頂的螢幕 y：髖部 + 肩線 + 頭心 + 頭半徑，全部由椅面高推導（見 drawFigure）。
    // 標籤與對話泡泡都掛在這個高度上，才不會蓋住（或被桌板蓋住）頭。
    val headTopY = p.y - if (seated) {
        (seatHipUp() + SEAT_TORSO_UP + SEAT_NECK_UP + HEAD_R) * scale
    } else {
        (25.5f + HEAD_R) * scale
    }
    if (c.bubble != null) {
        drawCircle(
            Color(0xFFFFC107),
            radius = 9.5f * scale,
            center = Offset(p.x, headTopY - 8f),
            style = Stroke(1.6f)
        )
    }

    // 頭頂資訊：由下往上堆疊（訂單 → 同伴人數）
    var top = headTopY - 3f
    if (c.state in ORDER_LABEL_STATES && c.order.isNotEmpty()) {
        val label = orderLabel(c)
        if (label.isNotEmpty()) {
            val res = tm.measure(label, orderLabelStyle())
            val w = res.size.width + 9f
            val h = res.size.height + 5f
            val tl = Offset(p.x - w / 2f, top - h)
            drawRoundRect(Color(0xF2141B2E), topLeft = tl, size = Size(w, h), cornerRadius = CornerRadius(4f, 4f))
            drawRoundRect(
                Color(0xFF64B5F6), topLeft = tl, size = Size(w, h),
                cornerRadius = CornerRadius(4f, 4f), style = Stroke(1f)
            )
            drawText(res, topLeft = Offset(tl.x + 4.5f, tl.y + 2.5f))
            top = tl.y - 3f
        }
    }
    if (c.partySize > 1) {
        // 同行客人數：頭頂徽章（2 人以上才顯示，1 人不需要）
        val res = tm.measure("${c.partySize}", partyBadgeStyle())
        val w = res.size.width + 7f
        val h = res.size.height + 4f
        val tl = Offset(p.x - w / 2f, top - h)
        drawRoundRect(Color(0xFF64B5F6), topLeft = tl, size = Size(w, h), cornerRadius = CornerRadius(3.5f, 3.5f))
        drawRoundRect(
            Color(0xFF0e1426).copy(alpha = 0.55f), topLeft = tl, size = Size(w, h),
            cornerRadius = CornerRadius(3.5f, 3.5f), style = Stroke(1f)
        )
        drawText(res, topLeft = Offset(tl.x + 3.5f, tl.y + 2f))
    }
}

/** 顯示訂單的狀態（點完餐 → 用餐 → 付帳） */
private val ORDER_LABEL_STATES = setOf("waitingFood", "eating", "paying")

/**
 * 訂單標籤內容：同名料理合併成「名字×數量」，最多 3 種（超過的用 +N 表示），
 * 每個名字最多 6 個字，避免標籤蓋住整個畫面。
 */
private fun orderLabel(c: com.dreamrestaurant.core.Customer): String {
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

// 字級用 px（toSp 把畫布像素換算成 sp），才不會被裝置密度放大成巨字
private fun DrawScope.orderLabelStyle() =
    TextStyle(color = Color(0xFFEDEFF7), fontSize = 9f.toSp(), fontWeight = FontWeight.Medium)

private fun DrawScope.partyBadgeStyle() =
    TextStyle(color = Color(0xFF0e1426), fontSize = 9f.toSp(), fontWeight = FontWeight.Bold)

private fun DrawScope.drawStaff(s: com.dreamrestaurant.core.HiredStaff, idx: Int, frame: Long) {
    val p = Iso.at(s.x, s.y)
    val chef = s.role == "chef"
    val body = if (chef) Color(0xFFFF9800) else Color(0xFF26C6DA)
    val walking = s.state == "toTask"
    drawFigure(
        px = p.x, py = p.y, scale = 1.15f, frame = frame, seed = idx + 31, walking = walking,
        torso = body,
        skin = Color(SKINS[(idx + 2) % SKINS.size]),
        hair = Color(HAIRS[(idx * 5) % HAIRS.size]),
        hat = if (chef) Color(0xFFf4f6fb) else null, dim = s.state == "off"
    )
    // 端著食物：在手中畫一個托盤（deliver）或髒盤子（bus）
    if (s.state == "toTask" && s.task != null) {
        val carryingDish = s.task == "deliver"
        val carryingBus = s.task == "bus"
        if (carryingDish || carryingBus) {
            val trayColor = if (carryingDish) Color(0xFFE0E0E0) else Color(0xFFBDBDBD)
            val dishColor = if (carryingDish) Color(0xFFFFCC80) else Color(0xFF9E9E9E)
            val handY = p.y - 18f
            val handX = p.x + 8f
            // 托盤
            drawRoundRect(trayColor, topLeft = Offset(handX - 6f, handY - 2f), size = Size(12f, 4f), cornerRadius = CornerRadius(2f, 2f))
            // 盤子
            drawCircle(dishColor, radius = 4f, center = Offset(handX, handY - 3f))
            drawCircle(Color(0xFF0e1426).copy(alpha = 0.3f), radius = 4f, center = Offset(handX, handY - 3f), style = Stroke(1f))
        }
    }
    if (s.state == "off") {
        drawLine(Color(0xFF90A4AE), p - Offset(6f, 26f), p - Offset(-6f, 6f), strokeWidth = 2f)
    }
}

private fun DrawScope.drawWalker(w: com.dreamrestaurant.core.Walker) {
    val p = Iso.at(w.x, w.y)
    drawFigure(
        px = p.x, py = p.y, scale = 0.95f, frame = 0L, seed = 7, walking = true,
        torso = Color(0xFF9E9E9E), skin = Color(SKINS[0]), hair = Color(0xFF3b3f4d)
    )
}

/* --------------------------------------------------------- 坐姿小人比例 */

/**
 * 坐姿小人的身體比例（邏輯像素，未乘 [drawFigure] 的 scale）。
 *
 * 髖部高度**不是**這裡的常數，而是由椅面高推導（[seatHipUp]），
 * 所以人一定坐在座板上；這裡只描述「坐在座板上之後，身體往上的比例」。
 */
private val SEATED_SCALE = SeatArt.SEATED_SCALE     // 坐姿尺度
private val SEAT_TORSO_UP = SeatArt.SEAT_TORSO_UP   // 髖部 → 肩線
private val SEAT_NECK_UP = SeatArt.SEAT_NECK_UP     // 肩線 → 頭心
private val SEAT_KNEE_UP = SeatArt.SEAT_KNEE_UP     // 膝蓋離地高
private val SEAT_KNEE_DX = SeatArt.SEAT_KNEE_DX     // 膝蓋離中線多遠
private val SEAT_FOOT_DX = SeatArt.SEAT_FOOT_DX     // 腳掌相對膝蓋再往外
private val HEAD_R = SeatArt.HEAD_R                 // 頭半徑
private val STAND_HIP_UP = SeatArt.STAND_HIP_UP     // 站姿髖部高
private val STAND_SHOULDER_UP = SeatArt.STAND_SHOULDER_UP // 站姿肩線高
private val STAND_HEAD_UP = SeatArt.STAND_HEAD_UP   // 站姿頭心高
private val STAND_TOP_UP = SeatArt.STAND_TOP_UP     // 站姿身高（腳底 → 頭頂）
private const val FIG_BODY_K = SeatArt.FIG_BODY_K   // 身體寬度 ÷ 身高
private const val FIG_LIMB_K = SeatArt.FIG_LIMB_K   // 四肢粗細 ÷ 身高

/**
 * 通用小人：腿（走路擺動）＋身軀＋手臂＋頭＋頭髮（＋可選帽子）。
 *
 * 所有高度都來自 [SeatArt] 的**同一個世界尺度**（每公尺幾個邏輯像素），
 * 所以小人、椅子、桌子的比例是同一把尺量出來的：
 *
 *  站姿：髖部 [SeatArt.STAND_HIP_UP]、肩線 [SeatArt.STAND_SHOULDER_UP]、
 *        頭心 [SeatArt.STAND_HEAD_UP]、身高 [SeatArt.STAND_TOP_UP]（1.44 m）
 *  坐姿：髖部 = 椅面高 − 坐墊下沉（[seatHipUp]）、肩線與頭再由髖部往上推；
 *        膝蓋 [SEAT_KNEE_UP]、腳掌踩在地板上 —— 所以人一定「坐在椅子上」，
 *        不會浮在半空中，也不會陷進桌子。
 *
 * 寬度（身軀、四肢、頭）一律 = 身高 × 比例，所以改尺度時整隻小人會等比例縮放。
 */
private fun DrawScope.drawFigure(
    px: Float, py: Float, scale: Float, frame: Long, seed: Int, walking: Boolean,
    torso: Color, skin: Color, hair: Color,
    hat: Color? = null, dim: Boolean = false, seated: Boolean = false
) {
    val ph = frame * 0.42 + seed * 1.7
    val swing = if (walking && !seated) kotlin.math.sin(ph).toFloat() * 4.5f * scale else 0f
    val bob = if (walking && !seated) kotlin.math.abs(kotlin.math.sin(ph * 2)).toFloat() * 1.3f * scale else 0f

    // 坐姿：髖部貼在椅面上（坐墊被壓下 SEAT_SINK），肩線、頭與腿全部由此推導
    val hipY = if (seated) py - seatHipUp() * scale else py - STAND_HIP_UP * scale - bob
    val shoY = if (seated) hipY - SEAT_TORSO_UP * scale else py - STAND_SHOULDER_UP * scale - bob
    val headY = if (seated) shoY - SEAT_NECK_UP * scale else py - STAND_HEAD_UP * scale - bob
    val headR = HEAD_R * scale
    val outline = Color(0xFF0e1426)
    val legC = multiply(torso, 0.66f)
    val footY = py - kotlin.math.abs(swing) * 0.3f
    // 身高（邏輯像素）→ 身體各部位的粗細，這樣改尺度時整隻小人等比例縮放
    val figH = STAND_TOP_UP
    val bodyW = figH * FIG_BODY_K * scale
    val thighW = figH * FIG_LIMB_K * scale
    val shinW = figH * FIG_LIMB_K * 0.82f * scale
    val armW = figH * FIG_LIMB_K * 0.68f * scale

    if (seated) {
        // 膝蓋與腳掌（兩條腿左右分開，剪影才有「坐著」的下半身）
        val kneeY = py - SEAT_KNEE_UP * scale
        val lkx = px - SEAT_KNEE_DX * scale
        val rkx = px + SEAT_KNEE_DX * scale
        val footXs = SEAT_FOOT_DX * scale
        val footTop = py - 0.8f * scale
        val hipHalf = bodyW * 0.1f
        // 大腿：髖部 → 膝蓋（往前下方斜，iso 裡「往前」＝畫面往下）
        drawLine(legC, Offset(px - hipHalf, hipY), Offset(lkx, kneeY), strokeWidth = thighW, cap = StrokeCap.Round)
        drawLine(legC, Offset(px + hipHalf, hipY), Offset(rkx, kneeY), strokeWidth = thighW, cap = StrokeCap.Round)
        // 小腿：膝蓋 → 腳掌（垂直落地）
        drawLine(legC, Offset(lkx, kneeY), Offset(lkx - footXs, footTop), strokeWidth = shinW, cap = StrokeCap.Round)
        drawLine(legC, Offset(rkx, kneeY), Offset(rkx + footXs, footTop), strokeWidth = shinW, cap = StrokeCap.Round)
        // 腳掌：一小段橫線，暗示鞋子踩在地板上
        drawLine(
            multiply(torso, 0.48f),
            Offset(lkx - footXs - thighW * 0.4f, footTop), Offset(lkx - footXs + thighW * 0.6f, footTop),
            strokeWidth = shinW * 0.72f, cap = StrokeCap.Round
        )
        drawLine(
            multiply(torso, 0.48f),
            Offset(rkx + footXs - thighW * 0.6f, footTop), Offset(rkx + footXs + thighW * 0.4f, footTop),
            strokeWidth = shinW * 0.72f, cap = StrokeCap.Round
        )
    } else {
        // 腳
        val legDx = bodyW * 0.30f
        drawLine(legC, Offset(px, hipY), Offset(px - legDx + swing, footY), strokeWidth = thighW, cap = StrokeCap.Round)
        drawLine(legC, Offset(px, hipY), Offset(px + legDx - swing, footY), strokeWidth = thighW, cap = StrokeCap.Round)
    }

    // 手臂（在身軀底下）：坐姿的手往前伸一點，看起來是靠在膝上／桌邊
    val armC = multiply(torso, 0.82f)
    if (seated) {
        val handY = py - SEAT_KNEE_UP * scale
        val armOut = bodyW * 0.5f
        drawLine(armC, Offset(px - armOut, shoY + bodyW * 0.32f), Offset(px - armOut * 1.1f, handY), strokeWidth = armW, cap = StrokeCap.Round)
        drawLine(armC, Offset(px + armOut, shoY + bodyW * 0.32f), Offset(px + armOut * 1.1f, handY), strokeWidth = armW, cap = StrokeCap.Round)
    } else {
        val armOut = bodyW * 0.5f
        drawLine(armC, Offset(px - armOut, shoY + bodyW * 0.36f), Offset(px - armOut * 1.2f - swing * 0.5f, hipY + 1f), strokeWidth = armW, cap = StrokeCap.Round)
        drawLine(armC, Offset(px + armOut, shoY + bodyW * 0.36f), Offset(px + armOut * 1.2f + swing * 0.5f, hipY + 1f), strokeWidth = armW, cap = StrokeCap.Round)
    }

    // 身軀：坐姿時往下多畫一點（蓋住髖部與大腿根部，剪影才連成一塊）
    val bw = bodyW
    val bh = (hipY - shoY) + if (seated) bodyW * 0.28f else bodyW * 0.36f
    val bodyTop = Offset(px - bw / 2f, shoY)
    val bodySize = Size(bw, bh)
    val rad = CornerRadius(bw * 0.45f, bw * 0.45f)
    drawRoundRect(torso, topLeft = bodyTop, size = bodySize, cornerRadius = rad)
    // 背心／圍裙
    drawRoundRect(
        multiply(torso, 1.18f),
        topLeft = Offset(px - bw * 0.28f, shoY + bw * 0.18f),
        size = Size(bw * 0.56f, bh * 0.72f),
        cornerRadius = CornerRadius(bw * 0.18f, bw * 0.18f)
    )
    drawRoundRect(outline.copy(alpha = 0.35f), topLeft = bodyTop, size = bodySize, cornerRadius = rad, style = Stroke(1f))

    // 頭
    drawCircle(skin, headR, Offset(px, headY))
    drawArc(
        hair, 180f, 180f, useCenter = true,
        topLeft = Offset(px - headR, headY - headR),
        size = Size(headR * 2f, headR * 2f)
    )
    drawCircle(outline.copy(alpha = 0.85f), headR, Offset(px, headY), style = Stroke(1.2f))

    // 帽子
    if (hat != null) {
        drawRoundRect(
            hat,
            topLeft = Offset(px - headR * 0.95f, headY - headR * 1.75f),
            size = Size(headR * 1.9f, headR * 1.0f),
            cornerRadius = CornerRadius(headR * 0.35f, headR * 0.35f)
        )
        drawRoundRect(
            outline.copy(alpha = 0.45f),
            topLeft = Offset(px - headR * 0.95f, headY - headR * 1.75f),
            size = Size(headR * 1.9f, headR * 1.0f),
            cornerRadius = CornerRadius(headR * 0.35f, headR * 0.35f),
            style = Stroke(1f)
        )
    }

    if (dim) drawRect(
        Color(0xFF0e1426).copy(alpha = 0.35f),
        topLeft = Offset(px - bodyW, headY - headR * 2.2f), size = Size(bodyW * 2f, figH * scale)
    )
}

/** 用於標示同行人數的小圓牌（避免引入文字測量，直接畫數字線條太複雜 → 用點陣） */
private fun DrawScope.drawWallPiece(
    layout: Layout, x: Int, y: Int, base: Color, gw: Int, gh: Int
) {
    val top = multiply(base, 1.14f)
    val left = multiply(base, 0.84f)
    val right = multiply(base, 0.66f)
    drawBox(x, y, 1, 1, Iso.WALL_H, top, left, right)

    val a = Iso.at(x - 0.5f, y - 0.5f)
    val b = Iso.at(x + 0.5f, y - 0.5f)
    val c = Iso.at(x + 0.5f, y + 0.5f)
    val d = Iso.at(x - 0.5f, y + 0.5f)
    val up = Offset(0f, -Iso.WALL_H)

    // 踢腳板
    val trim = Offset(0f, -7f)
    drawPath(poly(c, d, d + trim, c + trim), multiply(left, 0.60f))
    drawPath(poly(b, c, c + trim, b + trim), multiply(right, 0.60f))

    // 牆頂亮邊
    drawPath(poly(a + up, b + up, c + up, d + up), multiply(top, 1.12f), style = Stroke(1.5f))

    // 外牆才開窗，且隔一格開一扇（不然整面玻璃牆太密）
    if (tileAt(layout, x + 1, y) == "void" && (x + y) % 2 == 0) drawWallWindow(b, c)
    if (tileAt(layout, x, y + 1) == "void" && (x + y) % 2 == 0) drawWallWindow(d, c)
}

/** 在 [p0]→[p1] 的牆面底邊上畫一扇窗（含窗框、玻璃、斜向高光） */
private fun DrawScope.drawWallWindow(p0: Offset, p1: Offset) {
    fun lp(t: Float, up: Float) = Offset(
        p0.x + (p1.x - p0.x) * t,
        p0.y + (p1.y - p0.y) * t - up
    )
    val frame = Color(0xFF4a3b28)
    val v0 = Iso.WALL_H * 0.40f
    val v1 = Iso.WALL_H * 0.86f
    drawPath(poly(lp(0.20f, v0), lp(0.80f, v0), lp(0.80f, v1), lp(0.20f, v1)), frame)

    val g0 = lp(0.25f, v0 + 5f)
    val g1 = lp(0.75f, v0 + 5f)
    val g2 = lp(0.75f, v1 - 5f)
    val g3 = lp(0.25f, v1 - 5f)
    drawPath(poly(g0, g1, g2, g3), Color(0xFF8fb6dd))
    // 天光／夜色漸層：上半亮、下半暗
    val mid0 = lp(0.25f, (v0 + 5f + v1 - 5f) / 2f)
    val mid1 = lp(0.75f, (v0 + 5f + v1 - 5f) / 2f)
    drawPath(poly(mid0, mid1, g2, g3), Color(0xFF6f9bc6))
    // 玻璃高光
    drawLine(
        Color.White.copy(alpha = 0.55f),
        lp(0.34f, v0 + 10f),
        lp(0.52f, v1 - 9f),
        strokeWidth = 2f
    )
    drawLine(
        Color.White.copy(alpha = 0.30f),
        lp(0.56f, v0 + 10f),
        lp(0.68f, v1 - 9f),
        strokeWidth = 1.4f
    )
}

/* ------------------------------------------------------------------ 小工具 */

private fun diamond(center: Offset, shrink: Float = 1f): Path = Path().apply {
    moveTo(center.x, center.y - Iso.HALF_H * shrink)
    lineTo(center.x + Iso.HALF_W * shrink, center.y)
    lineTo(center.x, center.y + Iso.HALF_H * shrink)
    lineTo(center.x - Iso.HALF_W * shrink, center.y)
    close()
}

private fun poly(p0: Offset, p1: Offset, p2: Offset, p3: Offset): Path = Path().apply {
    moveTo(p0.x, p0.y)
    lineTo(p1.x, p1.y)
    lineTo(p2.x, p2.y)
    lineTo(p3.x, p3.y)
    close()
}

/* --------------------------------------------------- 離屏烘焙用的原生畫筆 */

private fun nativeFill(argb: Int): android.graphics.Paint =
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
        color = argb
    }

private fun nativeStroke(argb: Int, width: Float): android.graphics.Paint =
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = width
        strokeCap = android.graphics.Paint.Cap.ROUND
        color = argb
    }

private fun nativePoly(p0: Offset, p1: Offset, p2: Offset, p3: Offset): android.graphics.Path =
    android.graphics.Path().apply {
        moveTo(p0.x, p0.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        lineTo(p3.x, p3.y)
        close()
    }

/* ------------------------------------------------------------ 固定雜訊 */

private fun texHash(n: Int): Int {
    var h = n
    h = h xor (h ushr 16)
    h *= 0x7feb352d
    h = h xor (h ushr 15)
    h *= 0x846ca68b.toInt()
    h = h xor (h ushr 16)
    return h
}

private fun texHashF(i: Int, salt: Int): Float {
    val h = texHash(i * 374761393 + salt * 668265263)
    return ((h ushr 8) and 0xffffff).toFloat() / 16777216f
}

/* ------------------------------------------------------------ 接地陰影 */

private fun DrawScope.contactShadow(p: Offset, rx: Float, ry: Float, alpha: Float) {
    drawOval(
        Color(0xFF000000).copy(alpha = alpha),
        topLeft = Offset(p.x - rx, p.y - ry),
        size = Size(rx * 2f, ry * 2f)
    )
}

private val SKINS = intArrayOf(
    0xFFf6d7b0.toInt(), 0xFFe8bd94.toInt(), 0xFFd2a077.toInt(), 0xFFb9835a.toInt()
)

private val HAIRS = intArrayOf(
    0xFF2a2731.toInt(), 0xFF3d2b1f.toInt(), 0xFF6b4423.toInt(), 0xFF171820.toInt(), 0xFFa9793f.toInt()
)

private fun parseHex(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Throwable) {
    fallback
}

private fun multiply(c: Color, f: Float): Color =
    Color(
        (c.red * f).coerceIn(0f, 1f),
        (c.green * f).coerceIn(0f, 1f),
        (c.blue * f).coerceIn(0f, 1f),
        c.alpha
    )

private fun moodColor(mood: Double): Color = when {
    mood >= 40 -> Color(0xFF66BB6A)
    mood >= 10 -> Color(0xFFDCE775)
    mood >= -10 -> Color(0xFFFFB74D)
    else -> Color(0xFFEF5350)
}

private val CHAIR_PAL: Triple<Color, Color, Color> =
    Triple(Color(0xFF8a5a33), Color(0xFF6f4727), Color(0xFF55351d))

/** 傢俱的配色（桌椅套組的椅子固定用 [CHAIR_PAL]，桌椅合併後不再有 "chair" 分類） */
private fun paletteFor(category: String?): Triple<Color, Color, Color> = when (category) {
    "table" -> Triple(Color(0xFFa9743f), Color(0xFF8a5c31), Color(0xFF6b4626))
    "kitchen", "equipment" -> Triple(Color(0xFF8b95a5), Color(0xFF6e7787), Color(0xFF555d6b))
    "restroom" -> Triple(Color(0xFFcfd6e0), Color(0xFFaeb6c4), Color(0xFF8f97a5))
    "decor" -> Triple(Color(0xFFc98a4b), Color(0xFFa56e39), Color(0xFF82552c))
    "lighting" -> Triple(Color(0xFFd9c47e), Color(0xFFb6a366), Color(0xFF8f8050))
    else -> Triple(Color(0xFF7d8797), Color(0xFF646d7c), Color(0xFF4d5563))
}

/**
 * 傢俱的立體高度（邏輯像素）。
 *
 * 桌子與椅子都取自 [SeatArt] 的同一把世界尺度（桌子 0.75 m、椅面 0.45 m）；
 * 其他傢俱維持原本的視覺高度。椅子不再是獨立品項，所以這裡沒有 "chair" 這一項。
 */
private fun heightFor(category: String?): Float = when (category) {
    "table" -> SeatArt.TABLE_H
    "kitchen", "equipment" -> 34f
    "restroom" -> 24f
    "decor" -> 20f
    "lighting" -> 26f
    else -> 14f
}
