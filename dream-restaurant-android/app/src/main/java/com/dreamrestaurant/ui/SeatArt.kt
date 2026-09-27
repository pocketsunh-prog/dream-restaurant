package com.dreamrestaurant.ui

/**
 * 坐姿小人的比例與椅子尺寸常數（純資料，沒有繪圖依賴，方便寫單元測試）。
 *
 * ## 為什麼髖部高度要用「推導」而不是常數
 *
 * 舊版把椅面高寫成 `CHAIR_LEG_H = 9`，坐姿小人的髖部卻另外寫成
 * `CHAIR_LEG_H + 5`（＝14），於是：
 *
 *  * 人比椅面高 5 個邏輯像素 → 坐在椅子上卻浮在半空中；
 *  * 大腿只從 14 傾到 4.6，小腿幾乎整段被軀幹蓋掉 →
 *    剪影只剩一顆頭加一條細長條，看起來不像人。
 *
 * 現在髖部 = [CHAIR_SEAT_H] − [SEAT_SINK]，肩線／頭／膝蓋／腳掌全部由髖部往上往下推，
 * 所以椅子怎麼改，人一定還坐在座板上。相關檢定見 `SeatArtTest`。
 */
object SeatArt {

    /* ------------------------------------------------------------ 椅子幾何 */

    /** 椅子半寬（格）：座面寬 ≈ (2 × 0.30) × 2 × 16 = 19.2 邏輯像素 */
    const val CHAIR_R = 0.30f

    /** 椅腳粗（邏輯像素） */
    const val CHAIR_LEG = 1.9f

    /**
     * 椅面高（椅腳長，邏輯像素）＝**坐姿髖部高度**。
     *
     * 站姿身高 41.5（腳底 → 頭頂，scale = 1，見 `drawFigure`），
     * 人體坐姿髖高／站高 ≈ 0.23（約 44cm / 190cm），0.23 × 41.5 = 9.55 → 9.5。
     */
    const val CHAIR_SEAT_H = 9.5f

    /** 椅面厚（邏輯像素） */
    const val CHAIR_SLAB = 2.2f

    /** 椅背從椅面再往上（邏輯像素） */
    const val CHAIR_BACK_H = 8f

    /** 椅背兩根柱從兩端往內縮的比例 */
    const val CHAIR_BACK_IN = 0.24f

    /**
     * 椅子往桌子反方向推出去的距離（格）。
     *
     * 椅子的邏輯格就在桌子旁邊（2×2 的桌子甚至會有半張椅子落在桌子的格子裡），
     * 但等角畫面裡桌子的頂面會往畫面下方延伸（15 高的桌板在螢幕上佔 32 像素），
     * 座位會被桌板整塊蓋掉。推到 0.90 格時坐在上面的人頭、身、腿都在桌板之外。
     * 邏輯（座位、走道、尋路）完全不動，只有畫的位置改變。
     */
    const val CHAIR_PUSH = 0.90f

    /**
     * 「近側座位」的人額外往後推的 z 深度（格）。
     *
     * 桌子朝向鏡頭的那一側（facing S / W）顧客 z 序本來排在桌子前面，
     * 桌板會先畫、把人整個蓋掉；改成排到桌子之後再畫（見 [isNearSideFacing]），
     * 桌板就只會遮住本來就該被遮住的下半身。
     */
    const val CHAIR_OCCUPANT_LIFT = 1.20f

    /* -------------------------------------------------------- 坐姿小人比例 */

    /** 坐墊被體重壓下的量（邏輯像素） */
    const val SEAT_SINK = 0.8f

    /** 坐姿小人的繪製尺度（比站姿的 0.95 大一點，剪影才不會縮成一小條） */
    const val SEATED_SCALE = 1.05f

    /** 髖部 → 肩線（與站姿的髖→肩 10 同級） */
    const val SEAT_TORSO_UP = 10.5f

    /** 肩線 → 頭心（與站姿的 5.5 同級） */
    const val SEAT_NECK_UP = 6.0f

    /** 膝蓋離地高（大腿往下、小腿落地） */
    const val SEAT_KNEE_UP = 4.6f

    /** 膝蓋離身體中線多遠（兩條腿分開） */
    const val SEAT_KNEE_DX = 5.0f

    /** 腳掌相對膝蓋再往外一點 */
    const val SEAT_FOOT_DX = 0.6f

    /** 頭半徑（未乘 scale） */
    const val HEAD_R = 5.2f

    /** 站姿的髖部高度（未乘 scale）：站姿腳底 → 髖部 */
    const val STAND_HIP_UP = 10f

    /* ---------------------------------------------------------------- 推導 */

    /**
     * 坐姿髖部高度（未乘 [SEATED_SCALE]）＝椅面高 − 坐墊下沉。
     *
     * 這是「人坐在座板上」的唯一來源：髖部從椅面高推導，不是另外寫死的數字。
     */
    fun seatHipUp(): Float = CHAIR_SEAT_H - SEAT_SINK

    /** 坐姿肩線高度（未乘 scale，相對腳底） */
    fun seatShoulderUp(): Float = seatHipUp() + SEAT_TORSO_UP

    /** 坐姿頭心高度（未乘 scale，相對腳底） */
    fun seatHeadUp(): Float = seatShoulderUp() + SEAT_NECK_UP

    /** 坐姿頭頂高度（已乘 [SEATED_SCALE]，螢幕像素，相對腳底） */
    fun seatHeadTopPx(): Float = (seatHeadUp() + HEAD_R) * SEATED_SCALE

    /**
     * 椅子背向桌心的方向（單位向量，格）。
     *
     * [facing] 是「椅子面向哪一邊（＝桌子在那一側）」（見 `chairFacingOf`），
     * 所以椅背在反方向。舊版把 E/W 的推移方向寫反了，椅子反而被推去撞桌子。
     */
    fun chairBackDir(facing: String): Pair<Float, Float> = when (facing) {
        "S" -> 0f to -1f   // 桌子在南 → 椅背在北
        "N" -> 0f to 1f    // 桌子在北 → 椅背在南
        "E" -> -1f to 0f   // 桌子在東 → 椅背在西
        else -> 1f to 0f   // "W"：桌子在西 → 椅背在東
    }

    /**
     * 這個朝向的座位是不是「近側」：桌子的 z 序落在椅子之後，
     * 所以坐姿顧客必須排到桌子**之後**再畫（見 [CHAIR_OCCUPANT_LIFT]）。
     *
     * 推導（不靠魔術數字）：3D 排序用的 depth ＝ (x + w/2) + (y + h/2)，
     * 又因為 [CHAIR_PUSH] = 0.9 > [CHAIR_R] = 0.3，椅子一定會被推到桌子外面，
     * 而椅子的邏輯格離桌子中心剛好是 1.5 格（自行放椅）或 1 格（靠牆的桌子），
     * 兩種情況都大於 1，所以「桌子的 depth 比椅子大」等價於
     * **桌子方向的 x 或 y 分量為正**。
     *
     * facing "S"（桌子在南）→ 桌子 depth 較大 → 人畫在桌子之後；
     * facing "N" → 桌子 depth 較小 → 人仍然先畫（桌板自然遮住下半身）。
     */
    fun occupantDrawsAfterTable(facing: String): Boolean {
        val (bx, by) = chairBackDir(facing)
        val tx = -bx    // 桌子方向的單位向量（格）
        val ty = -by
        return tx > 0f || ty > 0f
    }
}
