package com.dreamrestaurant.ui

/**
 * 桌椅套組與坐姿小人的**單一尺度**（純資料，沒有繪圖依賴，方便寫單元測試）。
 *
 * ## 一個尺度管全部
 *
 * 舊版每一件東西的高度都是各自拍出來的：桌子 15、椅面 9、椅背 8、站姿小人 41.5。
 * 換算成「一張桌子多高」時，等於桌子只有 0.48m、椅子 0.44m、而小人 1.35m ——
 * 三個數字來自三把不同的尺，所以桌椅和人的比例怎麼看都不對。
 *
 * 現在只有一把尺：[LOGICAL_PER_METER]（每公尺幾個邏輯像素，由 1600×1000 的
 * 邏輯畫布與 26×17、每格 64×32 的網格決定）。所有高度都寫成「公尺 × 這把尺」：
 *
 * | 東西 | 實際尺寸 | 邏輯像素 |
 * |---|---|---|
 * | 桌面（桌腳＋桌板） | 0.75 m | 24.0 |
 * | 椅面（椅腳高） | 0.45 m | 14.4 |
 * | 椅背頂 | 0.88 m | 28.2 |
 * | 坐姿髖部 | 椅面 − 坐墊下沉 0.03 m | 13.4 |
 * | 坐姿頭頂 | 0.98 m（見 [SEAT_HEAD_M]） | 45.1 |
 * | 站姿身高 | 1.22 m（短身卡通比例，由 [STAND_H_M] 推導） | 56.1 |
 *
 * 真人比例是 桌子 0.72–0.76、椅面 0.42–0.46、椅背 0.85–0.90、坐姿頭頂 1.30，
 * 所以現在整組的高度關係和真實世界一致（差別只在絕對大小 —— 這是等角 2D 的取捨，
 * 想要更大的話要動網格或取景，不是動這裡的常數）。
 *
 * 相關檢定見 `SeatArtTest`（髖部一定坐在座板上、椅背不得高過坐姿頭頂、
 * 桌面必須高於椅面…）。
 */
object SeatArt {

    /* ------------------------------------------------------------ 世界尺度 */

    /**
     * 每公尺幾個邏輯像素。
     *
     * 格寬 64 邏輯像素、一張四人桌含桌邊約 1.35 m → 1 m ≈ 64 / 1.35 ≈ 47。
     * 取 46 讓站姿身高（由小人比例推導的 [STAND_H_M] = 1.22 m）落在 56.1 邏輯像素；
     * 桌子 0.75 m = 34.5、椅面 0.45 m = 20.7、椅背 0.88 m = 40.5。
     */
    const val LOGICAL_PER_METER = 46f

    /**
     * 公尺 → 邏輯像素。
     *
     * **不要拿 `const val` 當參數呼叫它**（例如 `m(TABLE_H_M)`）：Kotlin 對
     * `const * const` 會做常數折疊，實測同一行在不同呼叫點會算出不同的值
     * （`m(TABLE_H_M)` 一邊是 34.5、一邊是 0.75），單元測試因此得到
     * 「桌面／身高 = 0.013」這種荒謬比例。所以下面每一項都寫成
     * `val XXX: Float get() = 公尺 * LOGICAL_PER_METER`，`TABLE_H_M` 等
     * 「公尺」常數只當文件與驗算用的來源，不進乘法。
     */
    fun m(v: Float): Float = v * LOGICAL_PER_METER

    /* ------------------------------------------------------------ 世界尺寸（公尺） */

    /** 桌面高（桌腳＋桌板）；實際像素值見 [TABLE_H] */
    const val TABLE_H_M = 0.75f

    /** 椅面高（椅腳長）＝坐姿髖部高度；實際像素值見 [CHAIR_SEAT_H] */
    const val SEAT_H_M = 0.45f

    /** 椅背頂高（從地面算）；實際像素值見 [CHAIR_BACK_TOP] */
    const val CHAIR_BACK_M = 0.88f

    /** 椅面厚；實際像素值見 [CHAIR_SLAB] */
    const val CHAIR_SLAB_M = 0.055f

    /**
     * 站姿身高（公尺），**由小人的比例推導**，不是另外拍的數字：
     * 站姿髖高 0.66 + 髖→肩 0.32 + 肩→頭心 0.14 + 頭半徑 0.10 = 1.22 m（實際像素值見 [STAND_TOP_UP]）。
     * 真人站姿／坐姿身高比 ≈ 0.84，這裡 0.98 / 1.22 = 0.80，同一級。
     *
     * 注意：這是【刻意的短身卡通比例】——小人比真人矮（1.22 vs 1.55 m），
     * 桌椅則是照真實尺寸做的，所以「桌面／身高」會是 0.61 而不是真人的 0.48。
     * 想要真人比例就得把小人拉高（見 SeatArtTest 的說明的取捨）。
     */
    val STAND_H_M: Float get() = STAND_HIP_M + SEAT_TORSO_M + SEAT_NECK_M + HEAD_R_M

    /** 坐姿頭頂高（從地面算）＝椅面 0.45 − 下沉 0.03 + 0.56 = 0.98 m */
    const val SEAT_HEAD_M = 0.98f

    /** 坐姿：髖部 → 肩線（真人約 0.30–0.35） */
    const val SEAT_TORSO_M = 0.32f

    /** 坐姿：肩線 → 頭心（頸長） */
    const val SEAT_NECK_M = 0.14f

    /** 膝蓋離地高（大腿往下、小腿落地） */
    const val SEAT_KNEE_M = 0.22f

    /** 膝蓋離身體中線多遠（兩條腿分開） */
    const val SEAT_KNEE_DX_M = 0.11f

    /** 腳掌相對膝蓋再往外一點 */
    const val SEAT_FOOT_DX_M = 0.015f

    /** 坐墊被體重壓下的量（約 3cm） */
    const val SEAT_SINK_M = 0.03f

    /** 站姿髖高（真人約身高 0.46） */
    const val STAND_HIP_M = 0.66f

    /** 頭半徑 */
    const val HEAD_R_M = 0.10f

    /* ------------------------------------------------------------ 椅子幾何 */

    /** 椅子半寬（格）：座面寬 ≈ 2 × 0.30 × 2 × 16 = 19.2 邏輯像素 ≈ 0.42 m */
    const val CHAIR_R = 0.30f

    /** 椅腳粗（邏輯像素） */
    const val CHAIR_LEG = 1.9f

    /** 椅背兩根柱從兩端往內縮的比例 */
    const val CHAIR_BACK_IN = 0.24f

    /**
     * 椅子往桌子反方向推出去的距離（格）。
     *
     * 座位格緊貼桌子，等角畫面裡桌子的頂面會往畫面下方延伸（24 高的桌板在螢幕上
     * 佔 51 邏輯像素），座位會被桌板整塊蓋掉。推到 0.90 格時坐在上面的人
     * 頭、身、腿都在桌板之外。邏輯（座位、走道、尋路）完全不動，只有畫的位置改變。
     */
    const val CHAIR_PUSH = 0.90f

    /**
     * 「近側座位」的人額外往後推的 z 深度（格）。
     *
     * 桌子朝向鏡頭的那一側（facing S / E）顧客 z 序本來排在桌子前面，
     * 桌板會先畫、把人整個蓋掉；改成排到桌子之後再畫（見 [occupantDrawsAfterTable]），
     * 桌板就只會遮住本來就該被遮住的下半身。
     */
    const val CHAIR_OCCUPANT_LIFT = 1.20f

    /* ------------------------------------------------------------ 椅子（邏輯像素） */

    /** 桌面高（邏輯像素）＝0.75 m × 46 */
    val TABLE_H: Float get() = 0.75f * LOGICAL_PER_METER

    /** 椅面高（椅腳長，邏輯像素）＝**坐姿髖部高度** */
    val CHAIR_SEAT_H: Float get() = SEAT_H_M * LOGICAL_PER_METER

    /** 椅面厚（邏輯像素） */
    val CHAIR_SLAB: Float get() = CHAIR_SLAB_M * LOGICAL_PER_METER

    /** 椅背頂高（邏輯像素，從地面算） */
    val CHAIR_BACK_TOP: Float get() = CHAIR_BACK_M * LOGICAL_PER_METER

    /** 椅背從椅面再往上（邏輯像素）＝椅背頂 − 椅面 */
    val CHAIR_BACK_H: Float get() = CHAIR_BACK_TOP - CHAIR_SEAT_H

    /* -------------------------------------------------------- 坐姿小人比例 */

    /** 坐墊被體重壓下的量（邏輯像素） */
    val SEAT_SINK: Float get() = SEAT_SINK_M * LOGICAL_PER_METER

    /** 坐姿小人的繪製尺度：小人已經依世界尺度變高了，這裡維持 1.0 */
    const val SEATED_SCALE = 1.0f

    /** 髖部 → 肩線（邏輯像素） */
    val SEAT_TORSO_UP: Float get() = SEAT_TORSO_M * LOGICAL_PER_METER

    /** 肩線 → 頭心（邏輯像素） */
    val SEAT_NECK_UP: Float get() = SEAT_NECK_M * LOGICAL_PER_METER

    /** 膝蓋離地高（邏輯像素） */
    val SEAT_KNEE_UP: Float get() = SEAT_KNEE_M * LOGICAL_PER_METER

    /** 膝蓋離身體中線多遠（兩條腿分開；人變高，腿也要跟著分開才不會糊成一團） */
    val SEAT_KNEE_DX: Float get() = SEAT_KNEE_DX_M * LOGICAL_PER_METER

    /** 腳掌相對膝蓋再往外一點 */
    val SEAT_FOOT_DX: Float get() = SEAT_FOOT_DX_M * LOGICAL_PER_METER

    /** 頭半徑（未乘 scale） */
    val HEAD_R: Float get() = HEAD_R_M * LOGICAL_PER_METER

    /** 站姿的髖部高度（未乘 scale）：站姿腳底 → 髖部 */
    val STAND_HIP_UP: Float get() = STAND_HIP_M * LOGICAL_PER_METER

    /** 站姿肩線（未乘 scale，相對腳底；＝髖部 + 軀幹） */
    val STAND_SHOULDER_UP: Float get() = STAND_HIP_UP + SEAT_TORSO_UP

    /** 站姿頭心（未乘 scale，相對腳底；＝肩線 + 頸） */
    val STAND_HEAD_UP: Float get() = STAND_SHOULDER_UP + SEAT_NECK_UP

    /** 站姿身高（未乘 scale，相對腳底，頭頂）＝ 頭心 + 頭半徑 */
    val STAND_TOP_UP: Float get() = STAND_HEAD_UP + HEAD_R

    /** 小人身體的粗細係數：所有寬度（身軀、四肢、頭）＝ [STAND_TOP_UP] × 這個比例 */
    const val FIG_BODY_K = 0.26f
    const val FIG_LIMB_K = 0.095f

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
     * 而椅子的邏輯格離桌子中心至少 1 格，所以「桌子的 depth 比椅子大」等價於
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
