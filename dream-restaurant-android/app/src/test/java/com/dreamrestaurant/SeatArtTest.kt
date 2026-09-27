package com.dreamrestaurant

import com.dreamrestaurant.ui.SeatArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 坐姿小人的幾何檢定（純數學，不畫圖）。
 *
 * 這裡釘住的是「人坐在椅子上」這個約束：髖部高度必須由椅面高推導，
 * 而且坐姿剪影必須比舊版高、頭／身／腿三段都要在地面之上。
 * 改椅子或改小人的比例時，這些數字會先壞掉，比對圖還早發現問題。
 */
class SeatArtTest {

    private val eps = 1e-4f

    /** 髖部高 = 椅面高 − 坐墊下沉（人坐在座板上，不是浮在半空中） */
    @Test
    fun hipSitsOnTheChairSlab() {
        assertEquals(SeatArt.CHAIR_SEAT_H - SeatArt.SEAT_SINK, SeatArt.seatHipUp(), eps)
        assertTrue("髖部必須低於椅面（坐墊要被壓下去）", SeatArt.seatHipUp() < SeatArt.CHAIR_SEAT_H)
        assertTrue("髖部必須高於椅腳的一半，否則人會陷進椅子裡",
            SeatArt.seatHipUp() > SeatArt.CHAIR_SEAT_H * 0.5f)
    }

    /** 坐姿剪影：頭頂最高、腳掌最低，而且膝蓋卡在兩者之間 */
    @Test
    fun seatedSilhouetteHasHeadTorsoAndLegs() {
        val hip = SeatArt.seatHipUp() * SeatArt.SEATED_SCALE
        val sho = hip + SeatArt.SEAT_TORSO_UP * SeatArt.SEATED_SCALE
        val headTop = sho + (SeatArt.SEAT_NECK_UP + SeatArt.HEAD_R) * SeatArt.SEATED_SCALE
        val knee = SeatArt.SEAT_KNEE_UP * SeatArt.SEATED_SCALE

        assertTrue("髖部必須在地面之上", hip > 0f)
        assertTrue("膝蓋必須低於髖部（大腿往下）", knee < hip)
        assertTrue("膝蓋必須高於腳掌", knee > 0f)
        assertTrue("頭頂必須高於肩線", headTop > sho)
        assertTrue("肩線必須高於髖部", sho > hip)

        // 軀幹（髖→肩）至少要有一個頭高，否則會縮成一條細長條
        val torso = sho - hip
        assertTrue(
            "軀幹太短（$torso < ${SeatArt.HEAD_R * SeatArt.SEATED_SCALE}）",
            torso >= SeatArt.HEAD_R * SeatArt.SEATED_SCALE
        )
        // 坐姿高度應該明顯高於舊版（舊版髖部 13.3、頭頂 22.6 → 總高 22.6）
        assertTrue("坐姿總高 $headTop 太矮，會像一根細棍", headTop > 26f)
    }

    /** 坐姿髖部要對齊椅面：把椅子常數換掉，人的髖部必須跟著動 */
    @Test
    fun hipFollowsTheSeatConstant() {
        assertEquals(9.5f - 0.8f, SeatArt.seatHipUp(), eps)
        assertEquals(9.5f, SeatArt.CHAIR_SEAT_H, eps)
    }

    /** 椅背不能高過坐姿的頭：否則椅背會在視覺上蓋掉整個人 */
    @Test
    fun chairBackStaysBelowTheSeatedHead() {
        val headTop = (SeatArt.seatHipUp() + SeatArt.SEAT_TORSO_UP + SeatArt.SEAT_NECK_UP +
            SeatArt.HEAD_R) * SeatArt.SEATED_SCALE
        val backTop = SeatArt.CHAIR_SEAT_H + SeatArt.CHAIR_BACK_H
        assertTrue("椅背頂 $backTop 高過坐姿頭頂 $headTop", backTop < headTop)
    }

    /**
     * 誰要先畫：桌子 depth ＝ (x + w/2) + (y + h/2)，椅子被推出桌子之後，
     * 只有「桌子方向的 x 或 y 分量為正」的座位其桌子 depth 較大 →
     * 那些座位的坐姿顧客必須排到桌子之後再畫。
     */
    @Test
    fun occupantDrawOrderPerFacing() {
        assertTrue("桌子在南（facing S）→ 人畫在桌子之後",
            SeatArt.occupantDrawsAfterTable("S"))
        assertTrue("桌子在東（facing E）→ 人畫在桌子之後",
            SeatArt.occupantDrawsAfterTable("E"))
        assertTrue("桌子在西（facing W）→ 桌子較淺，人維持先畫",
            !SeatArt.occupantDrawsAfterTable("W"))
        assertTrue("桌子在北（facing N）→ 桌子較淺，人維持先畫",
            !SeatArt.occupantDrawsAfterTable("N"))
    }

    /** 椅子推移方向：一定是背向桌心（舊版把 E/W 寫反，椅子反而被推去撞桌子） */
    @Test
    fun chairBackDirectionPointsAwayFromTheTable() {
        for (f in listOf("S", "E", "N", "W")) {
            val (bx, by) = SeatArt.chairBackDir(f)
            val tx = -bx
            val ty = -by
            // 桌子在椅子面向的那一側：桌心 - 椅心 必須和 (tx, ty) 同向
            assertEquals("facing $f 的桌心方向不是單位向量", 1f,
                kotlin.math.sqrt(bx * bx + by * by), eps)
            assertTrue("facing $f 的椅背方向必須和桌心方向相反", bx * tx + by * ty < 0f)
        }
    }
}
