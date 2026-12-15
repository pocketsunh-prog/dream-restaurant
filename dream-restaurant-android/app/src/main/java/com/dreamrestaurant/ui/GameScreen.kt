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

internal const val KIND_WALL = 0
internal const val KIND_ITEM = 1
internal const val KIND_CUSTOMER = 2
internal const val KIND_STAFF = 3
internal const val KIND_WALKER = 4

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
internal class RObj(val depth: Float, val kind: Int, val idx: Int, val layer: Int = 0)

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
internal const val LAY_BACK = 0
internal const val LAY_MID = 1
internal const val LAY_TABLE = 2
internal const val LAY_FRONT = 3

internal fun objCompare(a: RObj, b: RObj): Int {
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
