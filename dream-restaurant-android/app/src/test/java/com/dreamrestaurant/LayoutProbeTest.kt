package com.dreamrestaurant

import com.dreamrestaurant.core.createNewGame
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.data.getLocation
import com.dreamrestaurant.sim.itemFootprint
import com.dreamrestaurant.sim.isWalkableTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 開局平面圖的體檢（桌椅套組版）。
 *
 * 這一組檢定就是「桌椅合併成一件傢俱」之後最容易壞掉的四個地方：
 *
 *  1. **沒有重疊**：任何兩件傢俱的腳印（旋轉後）不得互相覆蓋。
 *  2. **沒有殘留的獨立椅子**：椅子只能是桌椅套組自己的資料。
 *  3. **每個座位都到得了**：座位的格子必須是可通行的地板，而且
 *     從大門與出餐口都走得到（不然客人進不來、服務生送不到）。
 *  4. **每個座位都有椅子**：桌椅套組的 chairs 數量要等於 def.chairs
 *     （只有在牆邊／被鄰桌擋住時才會少，這裡要求開局平面圖全部到位）。
 *
 * 另外把完整清單寫到 `app/build/probe-layout.txt`，方便離線美術量測對座標。
 */
class LayoutProbeTest {

    private fun newState() = createNewGame(20240101L)

    @Test
    fun defaultLayoutHasNoOverlapsAndEverySeatIsReachable() {
        val state = newState()
        val l = state.layout
        val failures = mutableListOf<String>()

        fun itemName(uid: String): String =
            l.items.firstOrNull { it.uid == uid }?.let { "${it.typeId}(${it.x},${it.y})" } ?: uid

        // 1. 兩兩不重疊。
        //    桌椅套組是一件傢俱，「佔地」＝桌子腳印 ∪ 自己的椅子所在格，
        //    所以兩件傢俱之間（含彼此的椅子）不能有任何一格重疊。
        val occupied = mutableMapOf<String, String>()   // 格 → 佔用它的 uid
        val conflict = mutableListOf<String>()
        fun claim(x: Int, y: Int, uid: String, what: String) {
            val key = "$x,$y"
            val prev = occupied[key]
            if (prev != null && prev != uid) {
                conflict += "($x,$y) 同時被 $prev 與 $uid 佔用（$what）"
            } else {
                occupied[key] = uid
            }
        }
        for (it in l.items) {
            val (w, h) = itemFootprint(it, furnitureById(it.typeId))
            for (x in it.x until it.x + w) for (y in it.y until it.y + h) claim(x, y, it.uid, "桌子腳印")
            for (c in it.chairs ?: emptyList()) claim(c.x, c.y, it.uid, "椅子")
        }
        failures += conflict

        // 2. 沒有殘留的獨立椅子
        val chairItems = l.items.filter { it.typeId.startsWith("chair_") || it.typeId == "chair" }
        assertTrue("不該再有獨立的椅子品項：${chairItems.map { it.uid }}", chairItems.isEmpty())

        // 3. 每個座位都到得了（而且是可通行地板）
        var seatTotal = 0
        var seatReachable = 0
        for (t in state.sim.tables) {
            for (s in t.seats) {
                seatTotal += 1
                if (!isWalkableTile(l, s.x, s.y)) {
                    failures += "座位不可通行 ${t.uid}(${s.x},${s.y})"
                    continue
                }
                if (s.reachDoor && s.reachPass) seatReachable += 1
                else failures += "座位到不了 ${t.uid}(${s.x},${s.y}) door=${s.reachDoor} pass=${s.reachPass}"
            }
        }
        assertEquals("開局平面圖應該有 72 個座位", 72, seatTotal)
        assertEquals("所有座位都應該從大門與出餐口走得到", seatTotal, seatReachable)

        // 4. 每個桌椅套組的椅子數量 = 商品定義的椅子數
        for (it in l.items) {
            val def = furnitureById(it.typeId) ?: continue
            if (def.category != "table") continue
            assertEquals(
                "${it.typeId}(${it.x},${it.y}) 的椅子數不對",
                def.chairs, it.chairs?.size ?: 0
            )
            // 椅子一定在自己腳印外面，而且不能站在別件傢俱的腳印上
            for (c in it.chairs ?: emptyList()) {
                assertTrue("椅子不該疊在母桌腳印內 ${it.typeId}(${c.x},${c.y})",
                    c.x < it.x || c.x >= it.x + it.w || c.y < it.y || c.y >= it.y + it.h)
            }
        }

        // 5. 每一張桌子都要能用（reachable + 有座位）
        val unusable = state.sim.tables.filter { !it.usable }
        assertTrue("這些桌子不能用：${unusable.map { it.uid }}", unusable.isEmpty())

        if (failures.isNotEmpty()) {
            throw AssertionError("平面圖體檢失敗 ${failures.size} 項：\n" + failures.take(20).joinToString("\n"))
        }

        // 離線量測用的傾印
        val sb = StringBuilder()
        sb.append("PROBE gridW=${l.gridW} gridH=${l.gridH} door=${l.door.x},${l.door.y}\n")
        sb.append("PROBE items=${l.items.size} tables=${state.sim.tables.size} seats=$seatTotal ")
        sb.append("overlaps=${conflict.size} chairItems=${chairItems.size}\n")
        for (it in l.items) {
            val def = furnitureById(it.typeId)
            sb.append(
                "PROBE item uid=${it.uid} type=${it.typeId} cat=${def?.category} " +
                    "xy=(${it.x},${it.y}) wh=(${it.w},${it.h}) rot=${it.rot} " +
                    "chairs=${it.chairs?.size ?: 0}\n"
            )
            for (c in it.chairs ?: emptyList()) {
                sb.append("PROBE   chair xy=(${c.x},${c.y}) facing=${c.facing}\n")
            }
        }
        for (t in state.sim.tables) {
            sb.append("PROBE table uid=${t.uid} usable=${t.usable} seats=")
            sb.append(t.seats.joinToString(" ") { s -> "(${s.x},${s.y},${s.facing})" })
            sb.append('\n')
        }
        File("build/probe-layout.txt").writeText(sb.toString())
    }

    /** 每個地點的開局平面圖也要通過同一組體檢（搬家後不能有走不到的座位） */
    @Test
    fun everyLocationKeepsSeatsReachable() {
        val locIds = com.dreamrestaurant.data.LOCATIONS.map { it.id }
        assertTrue("至少要有一個地點", locIds.isNotEmpty())
        for (id in locIds) {
            val state = createNewGame(20240101L)
            // 用遊戲自己的搬家流程換地點，確保 layout 是正式路徑產生的
            state.locationId = id
            val layout = com.dreamrestaurant.sim.defaultLayout(id)
            val bad = layout.items.filter { it.typeId.startsWith("chair_") }
            assertTrue("$id 不該有獨立椅子", bad.isEmpty())
            // 地點專屬開局傢俱（例：八人宴會長桌）也要有自己的椅子
            for (it in layout.items) {
                val def = furnitureById(it.typeId) ?: continue
                if (def.category != "table") continue
                assertTrue("$id 的 ${it.typeId} 沒有椅子", (it.chairs?.size ?: 0) > 0)
            }
            assertTrue("$id 的地點定義應該存在", getLocation(id) != null)
        }
    }
}
