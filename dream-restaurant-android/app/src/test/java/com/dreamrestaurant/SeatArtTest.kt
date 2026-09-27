package com.dreamrestaurant

import com.dreamrestaurant.core.GameAction
import com.dreamrestaurant.core.createNewGame
import com.dreamrestaurant.core.reduce
import com.dreamrestaurant.data.FURNITURE
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.sim.findAutoPlace
import com.dreamrestaurant.sim.rebuildTables
import com.dreamrestaurant.sim.refreshTableSetChairs
import com.dreamrestaurant.ui.SeatArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 桌椅套組的尺度與幾何檢定（純數學 + 商品資料，不畫圖）。
 *
 * 這裡釘住三件最容易悄悄壞掉的事：
 *
 *  1. **單一尺度**：桌面、椅面、椅背、站姿身高全部由同一把尺
 *     （[SeatArt.LOGICAL_PER_METER]）推導，比例必須落在真人尺寸的區間內。
 *  2. **髖部坐在座板上**：髖部 = 椅面 − 坐墊下沉，而且人不能陷進桌子裡。
 *  3. **桌椅是一件**：桌椅套組的 seats／chairs 一致、椅子不再是獨立商品。
 */
class SeatArtTest {

    private val eps = 1e-3f

    /* ------------------------------------------------------------ 單一尺度 */

    @Test
    fun everyHeightComesFromOneScale() {
        // 每個高度都必須等於「公尺 × LOGICAL_PER_METER」
        assertEquals(0.75f * SeatArt.LOGICAL_PER_METER, SeatArt.TABLE_H, eps)
        assertEquals(0.45f * SeatArt.LOGICAL_PER_METER, SeatArt.CHAIR_SEAT_H, eps)
        assertEquals(0.88f * SeatArt.LOGICAL_PER_METER, SeatArt.CHAIR_BACK_TOP, eps)
        assertEquals(
            SeatArt.CHAIR_BACK_TOP - SeatArt.CHAIR_SEAT_H,
            SeatArt.CHAIR_BACK_H, eps
        )
        // 站姿身高 = 頭心 + 頭半徑 = 公尺制身高 × 尺
        assertEquals(SeatArt.STAND_HEAD_UP + SeatArt.HEAD_R, SeatArt.STAND_TOP_UP, eps)
        assertEquals(SeatArt.STAND_H_M * SeatArt.LOGICAL_PER_METER, SeatArt.STAND_TOP_UP, eps)
        // 坐姿頭頂 = 椅面 − 下沉 + 髖→頭
        assertEquals(
            SeatArt.CHAIR_SEAT_H - SeatArt.SEAT_SINK + SeatArt.SEAT_TORSO_UP + SeatArt.SEAT_NECK_UP + SeatArt.HEAD_R,
            SeatArt.seatHeadTopPx(), eps
        )
        assertEquals(SeatArt.SEAT_HEAD_M * SeatArt.LOGICAL_PER_METER, SeatArt.seatHeadTopPx(), 0.05f)
    }

    /**
     * 桌椅比例必須落在真人尺寸的區間。
     *
     * 真人參考：桌高 0.75 m、椅面 0.45 m、椅背 0.88 m、站姿 1.55 m、坐姿頭頂 1.30 m
     *   * 桌面／椅面      ≈ 1.67   ← 這一項只和傢俱有關，和人物身高無關，最嚴格
     *   * 桌面／身高      ≈ 0.48
     *   * 椅面／身高      ≈ 0.29
     *   * 椅背／身高      ≈ 0.57
     *   * 坐姿／站姿身高  ≈ 0.84
     *
     * 這個小人刻意畫成短身卡通比例（站姿 1.22 m，真人 1.55 m），桌椅則照真實尺寸，
     * 所以「桌面／椅面」會剛好落在真人值上（1.67），而「／身高」那三項會系統性偏高
     * （桌子 0.61、椅面 0.37、椅背 0.66）。下面的區間就是照這個取捨訂的：
     * 仍然抓得到「桌子只有人身高的 0.01 倍」或「椅面比桌子高」這種尺度壞掉，
     * 但不會把刻意的短身比例判成錯誤。
     */
    @Test
    fun furnitureRatiosLookLikeRealFurniture() {
        val table = SeatArt.TABLE_H                 // 桌面高（邏輯像素）
        val seat = SeatArt.CHAIR_SEAT_H             // 椅面高
        val back = SeatArt.CHAIR_BACK_TOP           // 椅背頂
        val stand = SeatArt.STAND_TOP_UP            // 站姿身高（腳底 → 頭頂）
        val seatedHead = SeatArt.seatHeadTopPx()    // 坐姿頭頂

        // 絕對尺寸（公尺）也要合理
        assertTrue("桌面 ${SeatArt.TABLE_H_M} m 太高或太低", SeatArt.TABLE_H_M in 0.68f..0.82f)
        assertTrue("椅面 ${SeatArt.SEAT_H_M} m 太高或太低", SeatArt.SEAT_H_M in 0.40f..0.50f)
        assertTrue("椅背 ${SeatArt.CHAIR_BACK_M} m 太高或太低", SeatArt.CHAIR_BACK_M in 0.80f..0.95f)
        assertTrue("椅背不得低於桌面（坐著的人背後要有一個真實的椅背）",
            SeatArt.CHAIR_BACK_M > SeatArt.TABLE_H_M)

        val tableRatio = table / stand
        val seatRatio = seat / stand
        val backRatio = back / stand
        val sitRatio = seatedHead / stand
        // 桌子與椅子本身是照真人的尺寸做的（見上面的公尺檢定），
        // 小人是刻意的短身卡通比例（1.22 m），所以「椅面／身高」會比真人高一點。
        assertTrue("桌面／身高 $tableRatio 不在 0.50–0.72（真人 ≈0.48）", tableRatio in 0.50f..0.72f)
        assertTrue("椅面／身高 $seatRatio 不在 0.30–0.44（真人 ≈0.29）", seatRatio in 0.30f..0.44f)
        assertTrue("椅背／身高 $backRatio 不在 0.52–0.78（真人 ≈0.57）", backRatio in 0.52f..0.78f)
        assertTrue("坐姿／站姿身高 $sitRatio 不在 0.72–0.92（真人 ≈0.84）", sitRatio in 0.72f..0.92f)
        // 桌面對椅面的比例要像真的桌子（真人 0.75/0.45 = 1.67）
        val tableOverSeat = table / seat
        assertTrue("桌面／椅面 $tableOverSeat 不像一張桌子（真人 ≈1.67）",
            tableOverSeat in 1.4f..1.9f)
        // 坐姿頭頂一定要高過桌面，否則人會被桌板吃掉
        assertTrue("坐姿頭頂 $seatedHead 沒有高過桌面 $table", seatedHead > table)
    }

    /* -------------------------------------------------------- 髖部坐在座板上 */

    /** 髖部高 = 椅面高 − 坐墊下沉（人坐在座板上，不是浮在半空中） */
    @Test
    fun hipSitsOnTheChairSlab() {
        assertEquals(SeatArt.CHAIR_SEAT_H - SeatArt.SEAT_SINK, SeatArt.seatHipUp(), eps)
        assertTrue("髖部必須低於椅面（坐墊要被壓下去）", SeatArt.seatHipUp() < SeatArt.CHAIR_SEAT_H)
        assertTrue("髖部必須高於地面", SeatArt.seatHipUp() > 0f)
        assertTrue("坐墊下沉太多", SeatArt.SEAT_SINK < SeatArt.CHAIR_SEAT_H * 0.2f)
    }

    /** 坐姿剪影：頭頂最高、肩線次之、髖部最低，膝蓋卡在中間 */
    @Test
    fun seatedSilhouetteHasHeadTorsoAndLegs() {
        val hip = SeatArt.seatHipUp()
        val sho = SeatArt.seatShoulderUp()
        val headTop = SeatArt.seatHeadTopPx()
        val knee = SeatArt.SEAT_KNEE_UP

        assertTrue("膝蓋必須低於髖部（大腿往下）", knee < hip)
        assertTrue("膝蓋必須高於腳掌", knee > 0f)
        assertTrue("肩線必須高於髖部", sho > hip)
        assertTrue("頭頂必須高於肩線", headTop > sho)
        assertTrue("軀幹太短", (sho - hip) >= SeatArt.HEAD_R * 2f)
        assertTrue("坐姿總高太矮", headTop > SeatArt.m(SeatArt.TABLE_H_M) + SeatArt.HEAD_R)
    }

    /** 椅背不能高過坐姿的頭：否則椅背會在視覺上蓋掉整個人 */
    @Test
    fun chairBackStaysBelowTheSeatedHead() {
        val backTop = SeatArt.m(SeatArt.CHAIR_BACK_M)
        assertTrue("椅背頂 $backTop 高過坐姿頭頂 ${SeatArt.seatHeadTopPx()}",
            backTop < SeatArt.seatHeadTopPx())
        assertTrue("椅背太矮", backTop > SeatArt.CHAIR_SEAT_H + SeatArt.m(0.25f))
    }

    /**
     * 誰要先畫：桌子 depth ＝ (x + w/2) + (y + h/2)，椅子被推出桌子之後，
     * 只有「桌子方向的 x 或 y 分量為正」的座位其桌子 depth 較大 →
     * 那些座位的坐姿顧客必須排到桌子之後再畫。
     */
    @Test
    fun occupantDrawOrderPerFacing() {
        assertTrue("桌子在南（facing S）→ 人畫在桌子之後", SeatArt.occupantDrawsAfterTable("S"))
        assertTrue("桌子在東（facing E）→ 人畫在桌子之後", SeatArt.occupantDrawsAfterTable("E"))
        assertTrue("桌子在西（facing W）→ 桌子較淺，人維持先畫", !SeatArt.occupantDrawsAfterTable("W"))
        assertTrue("桌子在北（facing N）→ 桌子較淺，人維持先畫", !SeatArt.occupantDrawsAfterTable("N"))
    }

    /** 椅子推移方向：一定是背向桌心（舊版把 E/W 寫反，椅子反而被推去撞桌子） */
    @Test
    fun chairBackDirectionPointsAwayFromTheTable() {
        for (f in listOf("S", "E", "N", "W")) {
            val (bx, by) = SeatArt.chairBackDir(f)
            val tx = -bx
            val ty = -by
            assertEquals("facing $f 的桌心方向不是單位向量", 1f,
                kotlin.math.sqrt(bx * bx + by * by), eps)
            assertTrue("facing $f 的椅背方向必須和桌心方向相反", bx * tx + by * ty < 0f)
        }
    }

    /* ------------------------------------------------------- 桌椅是一件傢俱 */

    /** 商品目錄：桌椅套組要帶 chairs，而且不能再有獨立椅子分類 */
    @Test
    fun catalogHasMergedTableSets() {
        val chairs = FURNITURE.filter { it.category == "chair" }
        assertTrue("不該再有獨立椅子品項：${chairs.map { it.id }}", chairs.isEmpty())
        val sets = FURNITURE.filter { it.category == "table" }
        assertTrue("至少要有一組桌椅套組", sets.isNotEmpty())
        for (s in sets) {
            assertTrue("${s.id} 應該以 table_set_ 開頭", s.id.startsWith("table_set_"))
            assertTrue("${s.id} 的 seats 必須大於 0", s.seats > 0)
            assertEquals("${s.id} 的 chairs 應該等於 seats", s.seats, s.chairs)
            assertTrue("${s.id} 應該有價格", s.price > 0)
        }
    }

    /** 買一張桌椅套組：一次付一個價格，椅子直接附在傢俱上 */
    @Test
    fun buyingATableSetBringsItsOwnChairs() {
        val state = createNewGame(20240101L)
        state.cash = 10_000_000.0
        val def = furnitureById("table_set_2a")!!
        val spot = findAutoPlace(state.layout, def.id)
        assertTrue("找不到空位擺桌椅套組", spot != null)
        val before = state.cash
        val res = reduce(state, GameAction.PlaceFurniture(def.id, spot!!.x.toInt(), spot.y.toInt()))
        assertTrue("買桌椅套組失敗：${res.error}", res.ok)
        assertEquals("應該只扣桌椅套組的價格", before - def.price, state.cash, 0.001)
        val item = state.layout.items.last()
        assertEquals(def.id, item.typeId)
        assertEquals("椅子數應該等於商品的 chairs", def.chairs, item.chairs?.size ?: 0)
        val t = rebuildTables(state).firstOrNull { it.uid == item.uid }
        assertTrue("桌椅套組應該變成可用的一張桌子", t != null && t.usable)
        assertEquals("座位數應該等於 chairs", def.chairs, t!!.seats.size)
        val rm = reduce(state, GameAction.RemoveFurniture(item.uid))
        assertTrue("拆不掉：${rm.error}", rm.ok)
        assertTrue("拆掉之後不該留下任何東西", state.layout.items.none { it.uid == item.uid })
    }

    /** 搬動桌椅套組：椅子跟著桌子重算（不是留在原地） */
    @Test
    fun movingATableSetBringsItsChairs() {
        val state = createNewGame(20240101L)
        state.cash = 10_000_000.0
        val def = furnitureById("table_set_2a")!!
        val spot = findAutoPlace(state.layout, def.id)!!
        reduce(state, GameAction.PlaceFurniture(def.id, spot.x.toInt(), spot.y.toInt()))
        val item = state.layout.items.last()
        val before = item.chairs!!.map { it.x to it.y }.toSet()
        val moved = reduce(state, GameAction.MoveFurniture(item.uid, spot.x.toInt(), spot.y.toInt() + 1))
        if (moved.ok) {
            val after = item.chairs!!.map { it.x to it.y }.toSet()
            assertTrue("椅子應該跟著桌子一起搬家", after != before)
            assertEquals(def.chairs, item.chairs!!.size)
        }
    }

    /** 手動重算椅子：數量不得超過商品的 chairs，也不得站在自己的腳印上 */
    @Test
    fun chairsStayOutsideTheTableFootprint() {
        val state = createNewGame(20240101L)
        for (item in state.layout.items) {
            val def = furnitureById(item.typeId) ?: continue
            if (def.category != "table") continue
            val refreshed = refreshTableSetChairs(state.layout, item)
            assertEquals("${item.typeId}(${item.x},${item.y}) 的椅子數不對", def.chairs, refreshed)
            for (c in item.chairs!!) {
                val inside = c.x >= item.x && c.x < item.x + item.w &&
                    c.y >= item.y && c.y < item.y + item.h
                assertTrue("椅子重疊母桌腳印 ${item.typeId}(${c.x},${c.y})", !inside)
            }
        }
    }
}
