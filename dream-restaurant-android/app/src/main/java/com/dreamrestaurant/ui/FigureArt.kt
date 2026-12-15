package com.dreamrestaurant.ui

import android.graphics.Canvas
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 小人（顧客／員工／路人）的程式化美術。
 *
 * 比例完全沿用 [SeatArt] 的單一米尺：站姿 1.22 m（1.44 m 的舊註解已改成 1.22 m 的短身卡通比例，
 * 實際數值由 [SeatArt.STAND_TOP_UP] 決定）、坐姿髖部 = 椅面高 − 坐墊下沉。
 * 每個人依「外觀 + 姿勢 + 走路相位」烘焙成一張 sprite，每幀只畫一次。
 */
object FigureArt {

    class Spec(
        val skin: Int,
        val hair: Int,
        val shirt: Int,
        val pants: Int,
        val shoes: Int,
        /** 0 短髮、1 長髮、2 丸子頭、3 光頭 */
        val hairStyle: Int,
        /** 0 無、1 鴨舌帽、2 廚師帽 */
        val hat: Int,
        val hatCol: Int,
        /** 顧客類型：0 一般、1 學生、2 上班族、3 家庭、4 觀光客、5 美食評論、6 VIP */
        val kind: Int,
        /** 制服：0 便服、1 外場（圍裙）、2 內場（廚師服） */
        val uniform: Int,
        /** 心情：0 開心、1 不錯、2 普通、3 生氣 */
        val mood: Int,
        /** 姿勢：0 站立、1 走路、2 坐著、3 坐著用餐 */
        val pose: Int,
        /** 手上：0 無、1 端菜托盤、2 收盤托盤 */
        val carry: Int,
        val scale: Float,
        val dim: Boolean,
        val seed: Int,
        /** 走路相位 0..11 */
        val phase: Int,
    ) {
        fun key(): String = buildString(48) {
            append(skin).append(',').append(hair).append(',').append(shirt).append(',').append(pants).append(',')
            append(shoes).append(',').append(hairStyle).append(',').append(hat).append(',').append(hatCol).append(',')
            append(kind).append(',').append(uniform).append(',').append(mood).append(',').append(pose).append(',')
            append(carry).append(',').append((scale * 100).toInt()).append(',').append(if (dim) 1 else 0)
            append(',').append(seed and 7).append(',').append(phase)
        }
    }

    private val cache = SpriteCache(600)
    fun clearCache() { cache.clear() }

    fun sprite(spec: Spec): ArtSprite = cache.get(spec.key()) {
        val top = -(SeatArt.STAND_TOP_UP * spec.scale + 26f)
        bakeSprite(-34f, top, 36f, 10f, 0f, 0f) { cv -> paint(cv, spec) }
    }

    /* ------------------------------------------------------------ 畫 */

    private fun paint(cv: Canvas, s: Spec) {
        val pen = Pen(cv)
        if (s.dim) pen.darken = 0.55f
        val k = s.scale
        val figH = SeatArt.STAND_TOP_UP
        val bodyW = figH * SeatArt.FIG_BODY_K * k
        val limbW = figH * SeatArt.FIG_LIMB_K * k
        val legW = limbW * 0.92f
        val headR = SeatArt.HEAD_R * k
        val walking = s.pose == 1
        val seated = s.pose == 2 || s.pose == 3
        val eating = s.pose == 3
        val ang = (s.phase % 12) / 12f * (2f * Math.PI.toFloat())
        val swing = if (walking) sin(ang) * 4.2f * k else 0f
        val bob = if (walking) abs(sin(ang * 2f)) * 1.2f * k else 0f

        val hipY = if (seated) -SeatArt.seatHipUp() * k else -SeatArt.STAND_HIP_UP * k - bob
        val shoY = if (seated) hipY - SeatArt.SEAT_TORSO_UP * k else -SeatArt.STAND_SHOULDER_UP * k - bob
        val headY = if (seated) shoY - SeatArt.SEAT_NECK_UP * k else -SeatArt.STAND_HEAD_UP * k - bob

        // 顏色
        val chef = s.uniform == 2
        val waiter = s.uniform == 1
        val shirt = when {
            chef -> 0xFFF5F3EA.toInt()
            waiter -> 0xFFF0EDE0.toInt()
            else -> s.shirt
        }
        val skin = s.skin
        val skinHi = Pal.mix(skin, Pal.WHITE, 0.35f)
        val skinLo = Pal.shade(skin, 0.80f)
        val skinDk = Pal.shade(skin, 0.66f)
        val shirtHi = Pal.mix(shirt, Pal.WHITE, 0.32f)
        val shirtLo = Pal.shade(shirt, 0.70f)
        val shirtDk = Pal.shade(shirt, 0.56f)
        val pants = when {
            chef -> 0xFF2C303A.toInt()
            waiter -> 0xFF2A3140.toInt()
            else -> s.pants
        }
        val pantsHi = Pal.mix(pants, Pal.WHITE, 0.16f)
        val pantsLo = Pal.shade(pants, 0.66f)
        val shoes = s.shoes
        val shoesHi = Pal.mix(shoes, Pal.WHITE, 0.30f)
        val hair = s.hair
        val hairHi = Pal.mix(hair, Pal.WHITE, 0.30f)
        val hairLo = Pal.shade(hair, 0.66f)
        val ol = Pal.OUTLINE
        val apron = 0xFF2F8F86.toInt()
        val apronLo = Pal.TEAL_LO
        val apronHi = Pal.TEAL_HI

        val torsoTop = shoY - 0.4f * k
        val torsoBot = hipY + bodyW * (if (seated) 0.30f else 0.36f)
        val torsoH = torsoBot - torsoTop

        /* ---- 1. 接觸陰影（站姿） ---- */
        if (!seated) {
            pen.fillOval(0f, 1.0f, bodyW * 1.15f, bodyW * 0.40f, Pal.alpha(0xFF000000.toInt(), 0.34f))
            pen.fillOval(0.5f, 0.8f, bodyW * 0.72f, bodyW * 0.28f, Pal.alpha(0xFF000000.toInt(), 0.30f))
        } else {
            pen.fillOval(0f, hipY + 2.0f * k, bodyW * 0.86f, bodyW * 0.28f, Pal.alpha(0xFF000000.toInt(), 0.30f))
        }

        /* ---- 2. 頭髮後層（長髮、丸子頭） ---- */
        if (s.hat != 2) {
            when (s.hairStyle) {
                1 -> {
                    // 長髮垂到肩後
                    pen.fillRRect(-headR * 1.16f, headY - headR * 0.55f, -headR * 0.62f, torsoTop + torsoH * 0.18f, headR * 0.3f, hair)
                    pen.fillRRect(headR * 0.62f, headY - headR * 0.55f, headR * 1.16f, torsoTop + torsoH * 0.18f, headR * 0.3f, hair)
                    pen.fillRRect(-headR * 1.16f, torsoTop + torsoH * 0.02f, -headR * 0.62f, torsoTop + torsoH * 0.18f, headR * 0.2f, hairLo)
                    pen.fillRRect(headR * 0.62f, torsoTop + torsoH * 0.02f, headR * 1.16f, torsoTop + torsoH * 0.18f, headR * 0.2f, hairLo)
                    pen.fillRRect(-headR * 1.10f, headY - headR * 0.4f, -headR * 0.92f, torsoTop + torsoH * 0.12f, headR * 0.1f, Pal.alpha(hairHi, 0.5f))
                }
                2 -> {
                    pen.fillCircle(0f, headY - headR * 1.18f, headR * 0.52f, hair)
                    pen.fillCircle(-headR * 0.16f, headY - headR * 1.34f, headR * 0.20f, hairHi)
                    pen.fillCircle(0f, headY - headR * 0.90f, headR * 0.20f, hairLo)
                }
            }
        }

        /* ---- 3. 腿與鞋 ---- */
        if (seated) {
            val legC = pants
            val kneeY = -SeatArt.SEAT_KNEE_UP * k
            val kneeDx = SeatArt.SEAT_KNEE_DX * k
            val footDx = SeatArt.SEAT_FOOT_DX * k
            val footTop = -0.8f * k
            val thighW = limbW * 1.0f
            val shinW = limbW * 0.86f
            for (side in intArrayOf(-1, 1)) {
                val kx = side * kneeDx
                // 大腿
                pen.line(side * bodyW * 0.14f, hipY + 0.4f, kx, kneeY, Pal.alpha(ol, 0.85f), thighW + 1.4f)
                pen.line(side * bodyW * 0.14f, hipY + 0.4f, kx, kneeY, legC, thighW)
                pen.line(side * bodyW * 0.14f, hipY - 0.6f * k, kx, kneeY - 0.8f * k, pantsHi, thighW * 0.30f)
                pen.line(side * bodyW * 0.14f, hipY + 1.4f * k, kx, kneeY + 1.2f * k, pantsLo, thighW * 0.26f)
                // 小腿
                pen.line(kx, kneeY, kx + side * footDx, footTop, Pal.alpha(ol, 0.85f), shinW + 1.4f)
                pen.line(kx, kneeY, kx + side * footDx, footTop, legC, shinW)
                pen.line(kx - side * shinW * 0.22f, kneeY + 0.5f, kx + side * (footDx - shinW * 0.22f), footTop - 0.5f, pantsLo, shinW * 0.26f)
                // 鞋
                val sx = kx + side * footDx
                pen.fillRRect(sx - legW * 0.72f + side * legW * 0.12f, footTop - 2.6f * k, sx + legW * 0.72f + side * legW * 0.12f, footTop + 0.9f * k, 1.3f * k, Pal.alpha(ol, 0.9f))
                pen.fillRRect(sx - legW * 0.58f + side * legW * 0.12f, footTop - 2.2f * k, sx + legW * 0.58f + side * legW * 0.12f, footTop + 0.5f * k, 1.0f * k, shoes)
                pen.fillRect(sx - legW * 0.4f + side * legW * 0.12f, footTop - 2.0f * k, sx + legW * 0.2f, footTop - 1.4f * k, shoesHi)
            }
        } else {
            val legDx = bodyW * 0.27f
            val hipL = -legDx - legW * 0.5f
            val hipR = legDx - legW * 0.5f
            val liftL = if (walking) max(0f, sin(ang)) * 1.6f * k else 0f
            val liftR = if (walking) max(0f, -sin(ang)) * 1.6f * k else 0f
            val strideL = if (walking) swing * 0.5f else 0f
            val strideR = if (walking) -swing * 0.5f else 0f
            val legTop = hipY - 0.6f * k
            // 左腿
            pen.fillRRect(hipL - 0.7f - legW * 0.06f + strideL * 0.4f, legTop, hipL + legW + 0.7f + strideL * 0.4f, -liftL + 2.0f * k, legW * 0.45f, Pal.alpha(ol, 0.9f))
            pen.fillRRect(hipL + strideL * 0.4f, legTop, hipL + legW + strideL * 0.4f, -liftL + 1.4f * k, legW * 0.38f, pants)
            pen.fillRect(hipL + 0.3f + strideL * 0.4f, legTop + 1f, hipL + legW * 0.36f + strideL * 0.4f, -liftL, pantsHi)
            pen.fillRect(hipL + legW * 0.74f + strideL * 0.4f, legTop + 1f, hipL + legW + strideL * 0.4f, -liftL, pantsLo)
            // 右腿
            pen.fillRRect(hipR - 0.7f + strideR * 0.4f, legTop, hipR + legW + 0.7f + strideR * 0.4f, -liftR + 2.0f * k, legW * 0.45f, Pal.alpha(ol, 0.9f))
            pen.fillRRect(hipR + strideR * 0.4f, legTop, hipR + legW + strideR * 0.4f, -liftR + 1.4f * k, legW * 0.38f, pants)
            pen.fillRect(hipR + 0.3f + strideR * 0.4f, legTop + 1f, hipR + legW * 0.36f + strideR * 0.4f, -liftR, pantsHi)
            pen.fillRect(hipR + legW * 0.74f + strideR * 0.4f, legTop + 1f, hipR + legW + strideR * 0.4f, -liftR, pantsLo)
            // 鞋（左、右）
            for (side in intArrayOf(0, 1)) {
                val sx0 = (if (side == 0) hipL + strideL * 0.4f else hipR + strideR * 0.4f) - legW * 0.20f
                val lift = if (side == 0) liftL else liftR
                val footTop = -lift
                pen.fillRRect(sx0 - 0.7f, footTop - 2.8f * k + 1.2f * k, sx0 + legW * 1.34f + 0.7f, footTop + 1.8f * k, 1.2f * k, Pal.alpha(ol, 0.9f))
                pen.fillRRect(sx0, footTop - 2.2f * k + 1.2f * k, sx0 + legW * 1.34f, footTop + 1.1f * k, 1.0f * k, shoes)
                pen.fillRect(sx0 + 0.6f, footTop - 1.8f * k + 1.2f * k, sx0 + legW * 0.8f, footTop, shoesHi)
                pen.fillRect(sx0 + 0.2f, footTop + 0.4f * k, sx0 + legW * 1.2f, footTop + 1.0f * k, Pal.shade(shoes, 0.6f))
            }
        }

        /* ---- 4. 身軀 ---- */
        val halfT = bodyW * 0.5f
        // 外描邊
        pen.fillRRect(-halfT - 0.9f, torsoTop - 0.9f, halfT + 0.9f, torsoBot + 0.9f, bodyW * 0.36f, Pal.alpha(ol, 0.92f))
        // 衣身（左亮、右暗）
        pen.fillRRectGrad(-halfT, torsoTop, halfT, torsoBot, bodyW * 0.32f, -halfT, 0f, halfT, 0f, shirtHi, Pal.mix(shirt, shirtLo, 0.55f))
        // 右側暗面
        pen.fillRRect(halfT - bodyW * 0.26f, torsoTop + bodyW * 0.12f, halfT - 0.2f, torsoBot - bodyW * 0.10f, bodyW * 0.12f, Pal.alpha(shirtLo, 0.55f))
        // 左肩受光
        pen.fillRRect(-halfT + 0.7f, torsoTop + 1.0f * k, -halfT + bodyW * 0.26f, torsoBot - bodyW * 0.34f, bodyW * 0.1f, Pal.alpha(Pal.WHITE, 0.20f))
        // 肩線高光
        pen.line(-halfT + bodyW * 0.16f, torsoTop + 0.9f, halfT - bodyW * 0.22f, torsoTop + 0.9f, Pal.alpha(Pal.WHITE, 0.55f), 1.2f * k)
        // 衣褶（腰側）
        pen.line(-halfT + bodyW * 0.10f, torsoBot - torsoH * 0.34f, -halfT + bodyW * 0.24f, torsoBot - torsoH * 0.20f, Pal.alpha(shirtDk, 0.55f), 0.9f * k)
        pen.line(halfT - bodyW * 0.12f, torsoBot - torsoH * 0.36f, halfT - bodyW * 0.26f, torsoBot - torsoH * 0.22f, Pal.alpha(shirtDk, 0.55f), 0.9f * k)
        pen.line(-halfT + bodyW * 0.18f, torsoBot - torsoH * 0.12f, halfT - bodyW * 0.20f, torsoBot - torsoH * 0.12f, Pal.alpha(shirtDk, 0.35f), 0.8f * k)

        // 門襟與鈕扣（便服／白襯衫）
        if (!waiter) {
            pen.line(0f, torsoTop + bodyW * 0.30f, 0f, torsoBot - bodyW * 0.12f, Pal.alpha(shirtDk, 0.55f), 0.8f * k)
            for (i in 0 until 2) {
                pen.fillCircle(0.4f, torsoTop + bodyW * (0.52f + i * 0.42f), 0.7f * k, Pal.alpha(shirtDk, 0.8f))
            }
        }

        // 依身份加衣著細節
        if (waiter) {
            // 白襯衫領口 + 青綠圍裙（含肩帶、口袋、腰結）
            val apTop = torsoTop + torsoH * 0.30f
            pen.fillRRect(-halfT + 1.1f, apTop, halfT - 1.1f, torsoBot + 0.6f, bodyW * 0.16f, Pal.alpha(ol, 0.75f))
            pen.fillRRectGrad(-halfT + 1.6f, apTop + 0.4f, halfT - 1.6f, torsoBot + 0.2f, bodyW * 0.12f, -halfT, 0f, halfT, 0f, Pal.mix(apron, apronHi, 0.25f), apronLo)
            pen.fillRect(-halfT + 2.2f, apTop + torsoH * 0.18f, -halfT + bodyW * 0.30f, torsoBot - 1.4f, Pal.alpha(Pal.WHITE, 0.16f))
            // 肩帶
            pen.line(-halfT + bodyW * 0.22f, torsoTop + 1.2f, -halfT + bodyW * 0.20f, apTop + 1.0f, apron, 1.7f * k)
            pen.line(halfT - bodyW * 0.22f, torsoTop + 1.2f, halfT - bodyW * 0.20f, apTop + 1.0f, apronLo, 1.7f * k)
            // 圍裙口袋
            pen.strokeRRect(-bodyW * 0.20f, torsoBot - torsoH * 0.38f, bodyW * 0.20f, torsoBot - torsoH * 0.14f, 1.2f * k, Pal.alpha(apronLo, 0.9f), 0.8f * k)
            pen.line(-bodyW * 0.20f, torsoBot - torsoH * 0.30f, bodyW * 0.20f, torsoBot - torsoH * 0.30f, Pal.alpha(apronHi, 0.6f), 0.7f * k)
            // 腰結
            pen.line(-halfT + 1.6f, apTop + torsoH * 0.46f, halfT - 1.6f, apTop + torsoH * 0.46f, Pal.shade(apron, 0.7f), 1.4f * k)
            pen.fillCircle(halfT - 2.4f, apTop + torsoH * 0.46f, 1.3f * k, Pal.mix(apron, apronHi, 0.3f))
            // 領口
            pen.line(-bodyW * 0.18f, torsoTop + 1.0f, 0f, torsoTop + bodyW * 0.34f, shirtLo, 1.1f * k)
            pen.line(bodyW * 0.18f, torsoTop + 1.0f, 0f, torsoTop + bodyW * 0.34f, shirtLo, 1.1f * k)
            pen.fillPoly(floatArrayOf(-bodyW * 0.14f, torsoTop + 0.8f, bodyW * 0.14f, torsoTop + 0.8f, 0f, torsoTop + bodyW * 0.26f), Pal.alpha(skinLo, 0.9f))
        } else if (chef) {
            // 廚師服：雙排扣、領巾、袖口
            for (i in 0 until 3) {
                val y = torsoTop + torsoH * (0.26f + i * 0.22f)
                pen.fillCircle(-bodyW * 0.17f, y, 1.05f * k, Pal.GRAY_30)
                pen.fillCircle(bodyW * 0.17f, y, 1.05f * k, Pal.GRAY_30)
                pen.fillCircle(-bodyW * 0.17f - 0.3f, y - 0.3f, 0.4f * k, Pal.alpha(Pal.WHITE, 0.6f))
            }
            // 門襟
            pen.line(0f, torsoTop + bodyW * 0.34f, 0f, torsoBot - bodyW * 0.16f, Pal.alpha(shirtLo, 0.8f), 0.9f * k)
            // 領巾
            pen.fillPoly(floatArrayOf(-bodyW * 0.24f, torsoTop + 0.6f, bodyW * 0.24f, torsoTop + 0.6f, 0f, torsoTop + bodyW * 0.40f), 0xFFC62F2A.toInt())
            pen.fillPoly(floatArrayOf(-bodyW * 0.12f, torsoTop + 0.8f, 0f, torsoTop + 0.8f, 0f, torsoTop + bodyW * 0.30f), 0xFFE25A48.toInt())
            pen.fillCircle(0f, torsoTop + bodyW * 0.36f, 1.2f * k, 0xFF8E1C14.toInt())
            // 口袋
            pen.strokeRRect(bodyW * 0.12f, torsoBot - torsoH * 0.34f, halfT - 2.0f, torsoBot - torsoH * 0.20f, 0.8f * k, Pal.alpha(shirtLo, 0.9f), 0.8f * k)
        } else if (s.kind == 2 || s.kind == 5 || s.kind == 6) {
            // 西裝：翻領 + 白襯衫 V + 領帶
            pen.fillPoly(floatArrayOf(-halfT, torsoTop + 1.0f, -bodyW * 0.06f, torsoTop + 1.0f, -bodyW * 0.30f, torsoTop + torsoH * 0.52f, -halfT, torsoTop + torsoH * 0.74f), shirtLo)
            pen.fillPoly(floatArrayOf(halfT, torsoTop + 1.0f, bodyW * 0.06f, torsoTop + 1.0f, bodyW * 0.30f, torsoTop + torsoH * 0.52f, halfT, torsoTop + torsoH * 0.74f), shirtDk)
            pen.fillPoly(floatArrayOf(-bodyW * 0.20f, torsoTop + 0.6f, bodyW * 0.20f, torsoTop + 0.6f, 0f, torsoTop + torsoH * 0.60f), Pal.WHITE)
            val tie = when (s.kind) { 6 -> 0xFFC62828.toInt(); 5 -> 0xFF6A3A8A.toInt(); else -> 0xFF1F3A5C.toInt() }
            pen.fillPoly(floatArrayOf(-bodyW * 0.07f, torsoTop + bodyW * 0.30f, bodyW * 0.07f, torsoTop + bodyW * 0.30f, bodyW * 0.10f, torsoTop + torsoH * 0.56f, 0f, torsoTop + torsoH * 0.64f, -bodyW * 0.10f, torsoTop + torsoH * 0.56f), tie)
            pen.fillPoly(floatArrayOf(-bodyW * 0.10f, torsoTop + bodyW * 0.24f, bodyW * 0.10f, torsoTop + bodyW * 0.24f, bodyW * 0.06f, torsoTop + bodyW * 0.40f, -bodyW * 0.06f, torsoTop + bodyW * 0.40f), Pal.shade(tie, 0.8f))
            // 翻領亮邊
            pen.line(-bodyW * 0.34f, torsoTop + torsoH * 0.20f, -bodyW * 0.08f, torsoTop + torsoH * 0.52f, Pal.alpha(Pal.WHITE, 0.30f), 0.9f * k)
            pen.line(bodyW * 0.34f, torsoTop + torsoH * 0.20f, bodyW * 0.08f, torsoTop + torsoH * 0.52f, Pal.alpha(Pal.WHITE, 0.20f), 0.9f * k)
            pen.fillCircle(0f, torsoTop + torsoH * 0.74f, 0.8f * k, Pal.alpha(shirtDk, 0.9f))
            if (s.kind == 6) {
                // 口袋巾
                pen.fillPoly(floatArrayOf(halfT - bodyW * 0.30f, torsoTop + torsoH * 0.30f, halfT - bodyW * 0.10f, torsoTop + torsoH * 0.30f, halfT - bodyW * 0.20f, torsoTop + torsoH * 0.24f), Pal.LAMP_HI)
                pen.line(-halfT + bodyW * 0.20f, torsoTop + torsoH * 0.30f, -bodyW * 0.10f, torsoTop + torsoH * 0.62f, Pal.LAMP_MD, 1.0f * k)
            }
        } else if (s.kind == 3) {
            // 家庭：條紋上衣
            for (i in 0 until 3) {
                val y = torsoTop + torsoH * (0.42f + i * 0.16f)
                pen.line(-halfT + 1.6f, y, halfT - 1.6f, y, Pal.alpha(shirtLo, 0.65f), 1.5f * k)
                pen.line(-halfT + 1.6f, y + 1.4f * k, halfT - 1.6f, y + 1.4f * k, Pal.alpha(Pal.WHITE, 0.25f), 0.7f * k)
            }
        } else if (s.kind == 4) {
            // 觀光客：掛在胸前的相機
            pen.line(-halfT + bodyW * 0.26f, torsoTop + 1.4f, -bodyW * 0.28f, torsoTop + torsoH * 0.46f, 0xFF3A2A20.toInt(), 1.3f * k)
            pen.line(halfT - bodyW * 0.26f, torsoTop + 1.4f, bodyW * 0.28f, torsoTop + torsoH * 0.46f, 0xFF3A2A20.toInt(), 1.3f * k)
            val cy = torsoTop + torsoH * 0.52f
            pen.fillRRect(-bodyW * 0.32f - 0.6f, cy - 3.4f * k - 0.6f, bodyW * 0.32f + 0.6f, cy + 3.4f * k + 0.6f, 1.4f * k, Pal.alpha(ol, 0.9f))
            pen.fillRRect(-bodyW * 0.32f, cy - 3.4f * k, bodyW * 0.32f, cy + 3.4f * k, 1.2f * k, 0xFF3A404A.toInt())
            pen.fillRect(-bodyW * 0.26f, cy - 2.8f * k, bodyW * 0.10f, cy - 1.8f * k, Pal.alpha(Pal.WHITE, 0.5f))
            pen.fillCircle(0f, cy + 0.4f * k, 2.2f * k, 0xFF1A1E26.toInt())
            pen.fillCircle(0f, cy + 0.4f * k, 1.5f * k, 0xFF3F7EA8.toInt())
            pen.fillCircle(-0.5f * k, cy - 0.2f * k, 0.6f * k, Pal.alpha(Pal.WHITE, 0.9f))
            pen.fillCircle(bodyW * 0.24f, cy - 2.2f * k, 0.6f * k, Pal.RED_HI)
        } else if (s.kind == 1) {
            // 學生：書包肩帶
            pen.fillRect(-halfT + bodyW * 0.16f, torsoTop + 1.2f, -halfT + bodyW * 0.30f, torsoBot - 1.2f, 0xFF2A2F3A.toInt())
            pen.fillRect(halfT - bodyW * 0.30f, torsoTop + 1.2f, halfT - bodyW * 0.16f, torsoBot - 1.2f, 0xFF2A2F3A.toInt())
            pen.fillRect(-halfT + bodyW * 0.18f, torsoTop + 1.4f, -halfT + bodyW * 0.22f, torsoBot - 1.6f, Pal.alpha(Pal.WHITE, 0.25f))
            pen.fillRect(halfT - bodyW * 0.28f, torsoTop + 1.4f, halfT - bodyW * 0.24f, torsoBot - 1.6f, Pal.alpha(Pal.WHITE, 0.18f))
            // 領口
            pen.fillPoly(floatArrayOf(-bodyW * 0.18f, torsoTop + 0.6f, bodyW * 0.18f, torsoTop + 0.6f, 0f, torsoTop + bodyW * 0.28f), 0xFF2A2F3A.toInt())
        }

        // 領口（便服）
        if (!waiter && !chef && s.kind != 2 && s.kind != 5 && s.kind != 6 && s.kind != 1) {
            pen.fillPoly(floatArrayOf(-bodyW * 0.16f, torsoTop + 0.5f, bodyW * 0.16f, torsoTop + 0.5f, 0f, torsoTop + bodyW * 0.24f), Pal.alpha(skinLo, 0.85f))
        }

        /* ---- 5. 手臂 ---- */
        val shoulderY = torsoTop + torsoH * 0.14f
        val shoulderX = halfT + limbW * 0.20f
        val sleeveW = limbW * 0.82f
        val handR = limbW * 0.40f

        fun drawArm(side: Int, handX: Float, handY: Float, elbowX: Float, elbowY: Float) {
            // 袖（肩→肘→腕）
            pen.line(side * shoulderX, shoulderY, elbowX, elbowY, Pal.alpha(ol, 0.85f), sleeveW + 1.3f)
            pen.line(elbowX, elbowY, handX, handY, Pal.alpha(ol, 0.85f), sleeveW * 0.9f + 1.3f)
            pen.line(side * shoulderX, shoulderY, elbowX, elbowY, if (side < 0) shirt else Pal.mix(shirt, shirtLo, 0.5f), sleeveW)
            pen.line(elbowX, elbowY, handX, handY, if (side < 0) shirtHi else shirt, sleeveW * 0.9f)
            // 袖口
            pen.fillCircle(handX, handY, handR + 0.9f, Pal.alpha(ol, 0.85f))
            pen.fillCircle(handX, handY, handR, skin)
            pen.fillCircle(handX - 0.5f * k, handY - 0.6f * k, handR * 0.45f, skinHi)
        }

        val carryTray = s.carry != 0
        if (seated) {
            if (eating) {
                // 用餐：一手放在桌上、一手拿筷子靠近嘴
                drawArm(-1, -shoulderX - bodyW * 0.16f, hipY + bodyW * 0.10f, -shoulderX - bodyW * 0.10f, (shoulderY + hipY) * 0.5f + 1f)
                val hx = bodyW * 0.34f + 1.6f
                val hy = headY + headR * 0.55f
                drawArm(1, hx - 2.6f * k, hy + 0.4f * k, bodyW * 0.72f, hipY - torsoH * 0.30f)
                // 筷子
                pen.line(hx - 3.2f * k, hy + 0.8f * k, hx + 3.6f * k, hy - 2.3f * k, 0xFF3A2418.toInt(), 1.0f * k)
                pen.line(hx - 2.6f * k, hy + 1.6f * k, hx + 4.2f * k, hy - 1.5f * k, 0xFF5A3A22.toInt(), 1.0f * k)
                pen.fillCircle(hx, hy - 0.4f * k, 1.6f * k, 0xFFE8C447.toInt())
            } else {
                drawArm(-1, -shoulderX - bodyW * 0.16f, hipY + bodyW * 0.14f, -shoulderX - bodyW * 0.12f, (shoulderY + hipY) * 0.5f + 1f)
                drawArm(1, shoulderX + bodyW * 0.16f, hipY + bodyW * 0.14f, shoulderX + bodyW * 0.12f, (shoulderY + hipY) * 0.5f + 1f)
            }
        } else if (carryTray) {
            val ty = shoY + torsoH * 0.62f
            val tx = bodyW * 0.50f
            drawArm(-1, -tx + 2.0f, ty + 1.0f, -shoulderX - bodyW * 0.05f, ty - 3.0f * k)
            drawArm(1, tx + 14f, ty + 1.0f, shoulderX + bodyW * 0.20f, ty - 3.0f * k)
            drawTray(pen, tx + 5f, ty, bodyW, k, s.carry == 1, s.seed)
        } else {
            val sh = if (walking) swing * 0.9f else 0f
            drawArm(-1, -shoulderX - bodyW * 0.14f - sh, hipY + bodyW * 0.18f, -shoulderX - bodyW * 0.06f - sh * 0.4f, (shoulderY + hipY) * 0.5f + 1.5f)
            drawArm(1, shoulderX + bodyW * 0.14f + sh, hipY + bodyW * 0.18f, shoulderX + bodyW * 0.06f + sh * 0.4f, (shoulderY + hipY) * 0.5f + 1.5f)
        }

        /* ---- 6. 脖子 ---- */
        pen.fillRect(-bodyW * 0.16f, headY + headR * 0.62f, bodyW * 0.16f, shoY + 2.2f * k, skinDk)
        pen.fillRect(-bodyW * 0.06f, headY + headR * 0.62f, bodyW * 0.08f, shoY + 1.6f * k, skin)

        /* ---- 7. 頭（描邊 → 膚色 → 陰影 → 五官） ---- */
        // 耳朵
        pen.fillCircle(-headR * 1.0f, headY + headR * 0.18f, headR * 0.24f, skinLo)
        pen.fillCircle(headR * 1.0f, headY + headR * 0.18f, headR * 0.24f, skinLo)
        // 頭型（略寬的圓）
        pen.fillOval(0.4f, headY + 0.5f * k, headR + 1.15f, headR * 1.06f + 1.1f, Pal.alpha(ol, 0.92f))
        pen.fillOval(0f, headY, headR, headR * 1.04f, skin)
        // 側面陰影（右）、額頭高光（左）
        pen.fillOval(headR * 0.42f, headY + headR * 0.20f, headR * 0.48f, headR * 0.78f, Pal.alpha(skinLo, 0.45f))
        pen.fillOval(-headR * 0.30f, headY - headR * 0.42f, headR * 0.52f, headR * 0.32f, Pal.alpha(skinHi, 0.70f))

        // 五官
        val eyeY = headY + headR * 0.08f
        val eyeDx = headR * 0.38f
        val angry = s.mood == 3
        val happy = s.mood == 0 || s.mood == 1
        val eyeCol = 0xFF22161A.toInt()
        if (eating) {
            // 滿足地閉眼（弧線）
            pen.arc(-eyeDx, eyeY + 0.3f * k, headR * 0.22f, headR * 0.20f, 200f, 140f, eyeCol, 1.25f * k)
            pen.arc(eyeDx, eyeY + 0.3f * k, headR * 0.22f, headR * 0.20f, 200f, 140f, eyeCol, 1.25f * k)
        } else if (s.mood == 0) {
            // 笑眼（^ ^）
            pen.arc(-eyeDx, eyeY + 0.4f * k, headR * 0.21f, headR * 0.22f, 195f, 150f, eyeCol, 1.3f * k)
            pen.arc(eyeDx, eyeY + 0.4f * k, headR * 0.21f, headR * 0.22f, 195f, 150f, eyeCol, 1.3f * k)
        } else {
            // 眼睛：白底 + 深色瞳孔 + 反光
            val ew = headR * 0.23f
            val eh = headR * (if (angry) 0.24f else 0.34f)
            for (side in intArrayOf(-1, 1)) {
                val ex = side * eyeDx
                pen.fillOval(ex, eyeY, ew, eh, Pal.WHITE)
                pen.fillOval(ex + side * 0.15f * k - 0.2f * k, eyeY + 0.1f * k, ew * 0.62f, eh * 0.85f, eyeCol)
                pen.fillCircle(ex - 0.35f * k, eyeY - eh * 0.35f, ew * 0.26f, Pal.WHITE)
            }
        }
        // 眉毛
        val browY = eyeY - headR * 0.44f
        val browCol = Pal.mix(hair, ol, 0.35f)
        if (angry) {
            pen.line(-eyeDx - headR * 0.24f, browY - 0.4f * k, -eyeDx + headR * 0.24f, browY + 0.5f * k, browCol, 1.15f * k)
            pen.line(eyeDx + headR * 0.24f, browY - 0.4f * k, eyeDx - headR * 0.24f, browY + 0.5f * k, browCol, 1.15f * k)
        } else if (s.mood == 2) {
            pen.line(-eyeDx - headR * 0.22f, browY + 0.3f * k, -eyeDx + headR * 0.22f, browY, browCol, 1.05f * k)
            pen.line(eyeDx + headR * 0.22f, browY + 0.3f * k, eyeDx - headR * 0.22f, browY, browCol, 1.05f * k)
        } else {
            pen.line(-eyeDx - headR * 0.22f, browY + 0.2f * k, -eyeDx + headR * 0.22f, browY - 0.1f * k, browCol, 1.05f * k)
            pen.line(eyeDx + headR * 0.22f, browY + 0.2f * k, eyeDx - headR * 0.22f, browY - 0.1f * k, browCol, 1.05f * k)
        }
        // 腮紅
        val blush = Pal.alpha(0xFFFF7A8C.toInt(), if (angry) 0.42f else 0.30f)
        pen.fillOval(-headR * 0.62f, headY + headR * 0.34f, headR * 0.24f, headR * 0.15f, blush)
        pen.fillOval(headR * 0.62f, headY + headR * 0.34f, headR * 0.24f, headR * 0.15f, blush)
        // 鼻子
        pen.fillCircle(0.3f * k, headY + headR * 0.30f, headR * 0.07f, Pal.alpha(skinDk, 0.6f))
        // 嘴巴
        val mouthY = headY + headR * 0.60f
        when {
            eating -> {
                pen.fillOval(0f, mouthY - 0.2f * k, headR * 0.20f, headR * 0.16f, 0xFF8E3A2E.toInt())
                pen.fillOval(0f, mouthY, headR * 0.12f, headR * 0.07f, 0xFFE07A6A.toInt())
            }
            angry -> pen.arc(0f, mouthY + headR * 0.30f, headR * 0.24f, headR * 0.20f, 200f, 140f, 0xFF7A2A22.toInt(), 1.2f * k)
            happy -> pen.arc(0f, mouthY - headR * 0.10f, headR * 0.26f, headR * 0.22f, 20f, 140f, 0xFF8E3A2E.toInt(), 1.25f * k)
            else -> pen.line(-headR * 0.16f, mouthY, headR * 0.16f, mouthY, 0xFF8E3A2E.toInt(), 1.15f * k)
        }
        // 眼鏡（評論家）
        if (s.kind == 5) {
            val gx = eyeDx
            pen.strokeCircle(-gx, eyeY, headR * 0.36f, 0xFF1A1618.toInt(), 0.9f * k)
            pen.strokeCircle(gx, eyeY, headR * 0.36f, 0xFF1A1618.toInt(), 0.9f * k)
            pen.line(-gx + headR * 0.36f, eyeY, gx - headR * 0.36f, eyeY, 0xFF1A1618.toInt(), 0.9f * k)
            pen.line(-gx - headR * 0.36f, eyeY, -headR * 1.0f, eyeY - headR * 0.1f, 0xFF1A1618.toInt(), 0.8f * k)
            pen.line(gx + headR * 0.36f, eyeY, headR * 1.0f, eyeY - headR * 0.1f, 0xFF1A1618.toInt(), 0.8f * k)
        }

        /* ---- 8. 頭髮前層（瀏海、帽） ---- */
        if (s.hat == 0 || s.hat == 1) {
            when (s.hairStyle) {
                3 -> {
                    // 光頭：兩側小髮叢 + 頭頂亮面
                    pen.fillRRect(-headR * 1.02f, headY - headR * 0.30f, -headR * 0.84f, headY + headR * 0.34f, headR * 0.1f, hair)
                    pen.fillRRect(headR * 0.84f, headY - headR * 0.30f, headR * 1.02f, headY + headR * 0.34f, headR * 0.1f, hair)
                    pen.fillOval(-headR * 0.26f, headY - headR * 0.56f, headR * 0.42f, headR * 0.20f, Pal.alpha(Pal.WHITE, 0.42f))
                }
                else -> {
                    // 頭頂髮蓋
                    pen.fillOval(0f, headY - headR * 0.50f, headR * 1.05f, headR * 0.72f, hair)
                    // 瀏海（依髮型不同：短髮鋸齒、長髮中分、丸子頭旁分）
                    if (s.hairStyle == 1) {
                        pen.fillPoly(floatArrayOf(-headR * 0.95f, headY - headR * 0.35f, -headR * 0.10f, headY - headR * 0.70f, -headR * 0.28f, headY - headR * 0.02f, -headR * 0.62f, headY + headR * 0.12f), hair)
                        pen.fillPoly(floatArrayOf(headR * 0.95f, headY - headR * 0.35f, headR * 0.10f, headY - headR * 0.70f, headR * 0.28f, headY - headR * 0.02f, headR * 0.62f, headY + headR * 0.12f), hair)
                    } else {
                        pen.fillPoly(floatArrayOf(-headR * 0.92f, headY - headR * 0.44f, -headR * 0.30f, headY - headR * 0.60f, -headR * 0.16f, headY - headR * 0.12f, -headR * 0.56f, headY - headR * 0.02f), hair)
                        pen.fillPoly(floatArrayOf(headR * 0.92f, headY - headR * 0.44f, headR * 0.30f, headY - headR * 0.60f, headR * 0.16f, headY - headR * 0.12f, headR * 0.56f, headY - headR * 0.02f), hair)
                        pen.fillPoly(floatArrayOf(-headR * 0.28f, headY - headR * 0.56f, headR * 0.34f, headY - headR * 0.64f, headR * 0.10f, headY - headR * 0.22f), hair)
                    }
                    // 兩側鬢角
                    pen.fillRRect(-headR * 1.04f, headY - headR * 0.46f, -headR * 0.86f, headY + headR * 0.26f, headR * 0.1f, hairLo)
                    pen.fillRRect(headR * 0.86f, headY - headR * 0.46f, headR * 1.04f, headY + headR * 0.26f, headR * 0.1f, hairLo)
                    // 高光
                    pen.fillOval(-headR * 0.34f, headY - headR * 0.86f, headR * 0.38f, headR * 0.15f, Pal.alpha(hairHi, 0.8f))
                    pen.fillOval(headR * 0.30f, headY - headR * 0.82f, headR * 0.20f, headR * 0.09f, Pal.alpha(hairHi, 0.5f))
                    // 髮際暗線
                    pen.line(-headR * 0.80f, headY - headR * 0.30f, -headR * 0.42f, headY - headR * 0.22f, Pal.alpha(hairLo, 0.7f), 0.9f * k)
                    pen.line(headR * 0.80f, headY - headR * 0.30f, headR * 0.42f, headY - headR * 0.22f, Pal.alpha(hairLo, 0.7f), 0.9f * k)
                }
            }
        }
        if (s.hat == 1) {
            // 鴨舌帽（工作帽）
            val hc = s.hatCol
            pen.fillRRectGrad(-headR * 1.10f, headY - headR * 1.32f, headR * 1.10f, headY - headR * 0.30f, headR * 0.5f, -headR, headY - headR * 1.3f, headR, headY - headR * 0.3f, Pal.mix(hc, Pal.WHITE, 0.35f), Pal.shade(hc, 0.70f))
            pen.fillRect(-headR * 0.9f, headY - headR * 1.28f, headR * 0.2f, headY - headR * 1.16f, Pal.alpha(Pal.WHITE, 0.65f))
            // 帽簷
            pen.fillRRect(-headR * 0.92f, headY - headR * 0.40f, headR * 1.26f, headY - headR * 0.14f, headR * 0.14f, Pal.shade(hc, 0.55f))
            pen.fillRRect(-headR * 0.86f, headY - headR * 0.38f, headR * 0.8f, headY - headR * 0.28f, headR * 0.06f, Pal.mix(hc, Pal.WHITE, 0.25f))
            pen.fillCircle(0f, headY - headR * 1.36f, headR * 0.10f, Pal.shade(hc, 0.6f))
            // 帽下露出的頭髮
            pen.fillRect(-headR * 0.95f, headY - headR * 0.32f, -headR * 0.80f, headY + headR * 0.10f, hairLo)
            pen.fillRect(headR * 0.80f, headY - headR * 0.32f, headR * 0.95f, headY + headR * 0.10f, hairLo)
        } else if (s.hat == 2) {
            // 廚師高帽：帽帶 + 三團雲朵狀帽頂
            val hy = headY - headR * 1.20f
            pen.fillCircle(-headR * 0.62f, hy - headR * 0.42f, headR * 0.62f, Pal.alpha(ol, 0.9f))
            pen.fillCircle(headR * 0.62f, hy - headR * 0.42f, headR * 0.62f, Pal.alpha(ol, 0.9f))
            pen.fillCircle(0f, hy - headR * 0.72f, headR * 0.72f, Pal.alpha(ol, 0.9f))
            pen.fillCircle(-headR * 0.62f, hy - headR * 0.42f, headR * 0.54f, 0xFFF8F7F0.toInt())
            pen.fillCircle(headR * 0.62f, hy - headR * 0.42f, headR * 0.54f, 0xFFE6E5DA.toInt())
            pen.fillCircle(0f, hy - headR * 0.72f, headR * 0.64f, Pal.WHITE)
            pen.fillOval(-headR * 0.36f, hy - headR * 1.16f, headR * 0.26f, headR * 0.14f, Pal.alpha(0xFFFFFFFF.toInt(), 0.9f))
            pen.fillOval(headR * 0.30f, hy - headR * 0.48f, headR * 0.28f, headR * 0.30f, Pal.alpha(0xFFB8B6AA.toInt(), 0.5f))
            // 帽帶
            pen.fillRRect(-headR * 1.02f, hy + headR * 0.02f, headR * 1.02f, hy + headR * 0.62f, headR * 0.14f, Pal.alpha(ol, 0.9f))
            pen.fillRRectGrad(-headR * 0.95f, hy + headR * 0.08f, headR * 0.95f, hy + headR * 0.56f, headR * 0.10f, -headR, 0f, headR, 0f, 0xFFF8F7F0.toInt(), 0xFFCFCEC2.toInt())
            pen.line(-headR * 0.7f, hy + headR * 0.20f, headR * 0.5f, hy + headR * 0.20f, Pal.alpha(Pal.WHITE, 0.8f), 0.9f * k)
            pen.fillRect(-headR * 0.9f, hy + headR * 0.46f, headR * 0.8f, hy + headR * 0.52f, Pal.alpha(0xFF9A988C.toInt(), 0.8f))
            // 帽下的頭髮
            pen.fillPoly(floatArrayOf(-headR * 0.95f, headY - headR * 0.40f, -headR * 0.32f, headY - headR * 0.52f, -headR * 0.20f, headY - headR * 0.16f, -headR * 0.62f, headY - headR * 0.04f), hair)
            pen.fillPoly(floatArrayOf(headR * 0.95f, headY - headR * 0.40f, headR * 0.32f, headY - headR * 0.52f, headR * 0.20f, headY - headR * 0.16f, headR * 0.62f, headY - headR * 0.04f), hair)
            pen.fillRect(-headR * 1.02f, headY - headR * 0.42f, -headR * 0.86f, headY + headR * 0.22f, hairLo)
            pen.fillRect(headR * 0.86f, headY - headR * 0.42f, headR * 1.02f, headY + headR * 0.22f, hairLo)
        }

        // 外輪廓柔邊（頭）
        pen.strokeOval(0f, headY, headR + 0.2f, headR * 1.04f + 0.2f, Pal.alpha(ol, 0.28f), 0.8f)
    }

    /** 端在手上的托盤：金屬盤 + 盤子與食物（或收回來的髒盤子與杯子）。 */
    private fun drawTray(pen: Pen, cx: Float, cy: Float, bodyW: Float, k: Float, dish: Boolean, seed: Int) {
        val rx = bodyW * 1.0f
        val ry = bodyW * 0.34f
        // 陰影
        pen.fillOval(cx, cy + 2.0f * k, rx + 1.2f, ry + 1.0f, Pal.alpha(Pal.OUTLINE, 0.9f))
        pen.fillOvalGrad(cx, cy, rx, ry, cx - rx, cy - ry, cx + rx, cy + ry, 0xFFE2E6EA.toInt(), 0xFF8A949E.toInt())
        pen.strokeOval(cx, cy, rx - 1.2f, ry - 0.8f, Pal.alpha(Pal.WHITE, 0.55f), 0.9f)
        if (dish) {
            // 菜盤 + 小碗 + 杯子
            val px = cx - rx * 0.20f
            pen.fillOval(px, cy + 0.8f, rx * 0.42f, ry * 0.62f, Pal.alpha(0xFF000000.toInt(), 0.32f))
            pen.fillOval(px, cy - 0.6f, rx * 0.44f, ry * 0.60f, Pal.alpha(Pal.OUTLINE, 0.9f))
            pen.fillOval(px, cy - 1.2f, rx * 0.38f, ry * 0.50f, 0xFFF2EEE2.toInt())
            val food = when ((seed + 1) % 3) { 0 -> 0xFFD8763A.toInt(); 1 -> 0xFFE8C447.toInt(); else -> 0xFFC86A4A.toInt() }
            pen.fillOval(px - 0.4f, cy - 1.8f, rx * 0.24f, ry * 0.30f, food)
            pen.fillOval(px - rx * 0.10f, cy - 2.4f, rx * 0.10f, ry * 0.10f, Pal.hi(food, 0.5f))
            pen.fillCircle(px + 1.2f, cy - 2.8f, rx * 0.06f, 0xFF6FA24A.toInt())
            // 小碗
            val bx = cx + rx * 0.34f
            pen.fillOval(bx, cy - 2.4f, rx * 0.24f, ry * 0.36f, 0xFF3E6A78.toInt())
            pen.fillOval(bx, cy - 3.2f, rx * 0.20f, ry * 0.26f, 0xFFE8E2D0.toInt())
            pen.fillOval(bx, cy - 3.2f, rx * 0.14f, ry * 0.16f, 0xFFE8C447.toInt())
            // 熱氣
            pen.line(bx - 1.5f, cy - 8f * k, bx - 2.5f, cy - 12f * k, Pal.alpha(0xFFF2F6F8.toInt(), 0.45f), 1.2f)
            pen.line(bx + 1.5f, cy - 8f * k, bx + 2.4f, cy - 12.5f * k, Pal.alpha(0xFFF2F6F8.toInt(), 0.4f), 1.2f)
        } else {
            // 收回來的髒盤子：疊盤子 + 杯子
            for (i in 0 until 3) {
                pen.fillOval(cx - rx * 0.22f, cy - 1.0f - i * 1.6f * k, rx * 0.40f, ry * 0.52f, 0xFFE6E2D6.toInt())
                pen.strokeOval(cx - rx * 0.22f, cy - 1.0f - i * 1.6f * k, rx * 0.40f, ry * 0.52f, Pal.alpha(Pal.GRAY_30, 0.6f), 0.8f)
            }
            pen.fillOval(cx - rx * 0.22f, cy - 5.6f * k, rx * 0.18f, ry * 0.20f, 0xFFB9A67C.toInt())
            pen.fillRRect(cx + rx * 0.30f, cy - 6.4f * k, cx + rx * 0.56f, cy - 0.6f, 1.2f * k, 0xFFD6E2EA.toInt())
            pen.fillRect(cx + rx * 0.36f, cy - 5.8f * k, cx + rx * 0.42f, cy - 1.2f, Pal.alpha(Pal.WHITE, 0.6f))
            pen.line(cx + rx * 0.46f, cy - 8.4f * k, cx + rx * 0.66f, cy - 10.6f * k, 0xFF5A3A22.toInt(), 1.1f * k)
            pen.line(cx + rx * 0.42f, cy - 8.0f * k, cx + rx * 0.60f, cy - 10.0f * k, 0xFF7A5232.toInt(), 1.1f * k)
        }
    }
}
