package com.dreamrestaurant.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * 美術調色盤：直接沿用網頁版 `src/render/palette.js` 的色票（暖色日式／台灣等角像素風），
 * 讓 Android 版和 JS 版看起來是同一套美術，而不是另一種風格。
 *
 * 所有顏色都是 ARGB Int，方便在原生 Canvas（離屏烘焙 sprite）裡直接使用；
 * Compose 端再用 [Color] 包起來。
 */
object Pal {
    // 最深／描邊
    const val OUTLINE = 0xFF1B1208.toInt()
    const val OUTLINE_WARM = 0xFF3A2418.toInt()
    const val OUTLINE_COOL = 0xFF16202E.toInt()
    const val SHADOW = 0xFF150E07.toInt()

    // 灰階
    const val WHITE = 0xFFFBFBF4.toInt()
    const val GRAY_90 = 0xFFE6E6DC.toInt()
    const val GRAY_70 = 0xFFB8B8B0.toInt()
    const val GRAY_50 = 0xFF8A8A86.toInt()
    const val GRAY_30 = 0xFF5A5A58.toInt()
    const val GRAY_15 = 0xFF33333A.toInt()

    // 米黃牆面
    const val WALL_HI = 0xFFF2E3C0.toInt()
    const val WALL = 0xFFDCC79A.toInt()
    const val WALL_MD = 0xFFC2A97A.toInt()
    const val WALL_LO = 0xFFA08A5E.toInt()
    const val WALL_SH = 0xFF7B6844.toInt()

    // 木頭
    const val WOOD_HI = 0xFFC69D66.toInt()
    const val WOOD = 0xFFA87E4E.toInt()
    const val WOOD_MD = 0xFF8A6338.toInt()
    const val WOOD_LO = 0xFF6B4926.toInt()
    const val WOOD_SH = 0xFF4B3218.toInt()
    const val WOOD_DARK = 0xFF33210F.toInt()
    const val WOOD_DEEP = 0xFF24160A.toInt()

    // 鎢絲燈暖光
    const val LAMP_HI = 0xFFFFF3C4.toInt()
    const val LAMP = 0xFFFFD98A.toInt()
    const val LAMP_MD = 0xFFF2B44E.toInt()
    const val LAMP_LO = 0xFFC9822A.toInt()
    const val LAMP_SH = 0xFF8A5218.toInt()
    const val GLOW_WARM = 0xFFFFC45C.toInt()
    const val LIGHT_POOL = 0xFFFFD9A0.toInt()

    // 青綠
    const val TEAL_HI = 0xFF7FE0D4.toInt()
    const val TEAL = 0xFF2FA79C.toInt()
    const val TEAL_MD = 0xFF1D7A74.toInt()
    const val TEAL_LO = 0xFF114F4D.toInt()

    // 紅
    const val RED_HI = 0xFFFF8A6A.toInt()
    const val RED = 0xFFD63A2C.toInt()
    const val RED_MD = 0xFFA8241C.toInt()
    const val RED_LO = 0xFF6E1410.toInt()

    // 霓虹
    const val NEON_PINK = 0xFFFF5AA8.toInt()
    const val NEON_MAG = 0xFFC62A86.toInt()
    const val NEON_CYAN = 0xFF5CE8FF.toInt()
    const val NEON_GRN = 0xFF5CE05A.toInt()
    const val NEON_ORG = 0xFFFF9A2E.toInt()
    const val NEON_YEL = 0xFFFFE23C.toInt()
    const val NEON_BLU = 0xFF5A7CFF.toInt()

    // 天空／玻璃
    const val SKY_HI = 0xFFA8D8EE.toInt()
    const val SKY = 0xFF6BA6CF.toInt()
    const val SKY_MD = 0xFF3F6F9E.toInt()
    const val SKY_LO = 0xFF2A4A72.toInt()

    // 人物膚色
    const val SKIN_HI = 0xFFF7D6AE.toInt()
    const val SKIN = 0xFFE8B98C.toInt()
    const val SKIN_MD = 0xFFC78F60.toInt()
    const val SKIN_LO = 0xFF96603A.toInt()
    const val SKIN_SH = 0xFF63391F.toInt()

    // 髮色
    const val HAIR_BLK = 0xFF1A1116.toInt()
    const val HAIR_BRN = 0xFF4A2C18.toInt()
    const val HAIR_MID = 0xFF7A4A20.toInt()
    const val HAIR_ORG = 0xFFA85A1E.toInt()
    const val HAIR_GRY = 0xFFCFCFC6.toInt()

    // 衣著
    const val SHIRT_WHT = 0xFFEFEFE6.toInt()
    const val SHIRT_BLU = 0xFF3A6EA5.toInt()
    const val SHIRT_NVY = 0xFF1F3A5C.toInt()
    const val SHIRT_TEAL = 0xFF2F8F86.toInt()
    const val SHIRT_RED = 0xFFC0392B.toInt()
    const val SHIRT_YEL = 0xFFE8C447.toInt()
    const val SHIRT_GRN = 0xFF3F8F4A.toInt()
    const val SHIRT_PRP = 0xFF7A4F9E.toInt()
    const val SHIRT_PNK = 0xFFE07FA8.toInt()
    const val SHIRT_ORG = 0xFFD8763A.toInt()
    const val SHIRT_GRY = 0xFF8A8F96.toInt()
    const val SHIRT_BRN = 0xFF6B4A2E.toInt()
    const val PANTS_DRK = 0xFF242A3A.toInt()
    const val PANTS_BRN = 0xFF4A3524.toInt()
    const val PANTS_BLU = 0xFF2C3F60.toInt()
    const val PANTS_GRY = 0xFF4E525C.toInt()

    // 金屬／設備
    const val METAL_HI = 0xFFD6DDE1.toInt()
    const val METAL = 0xFF9AA4AC.toInt()
    const val METAL_MD = 0xFF727C86.toInt()
    const val METAL_LO = 0xFF4C545C.toInt()
    const val METAL_SH = 0xFF2E343A.toInt()

    // 廁所／廚房磁磚
    const val TILE_HI = 0xFFEEF7F8.toInt()
    const val TILE = 0xFFCFE2E6.toInt()
    const val TILE_MD = 0xFFA8C2C8.toInt()
    const val TILE_LO = 0xFF7D979E.toInt()
    const val TILE_K_HI = 0xFFCFD8D8.toInt()
    const val TILE_K = 0xFFA4B0B2.toInt()
    const val TILE_K_LO = 0xFF78858A.toInt()

    // 燈籠／夜市
    const val LANTERN = 0xFFFF8A3C.toInt()
    const val LANTERN_HI = 0xFFFFC06A.toInt()
    const val LANTERN_LO = 0xFFC2471C.toInt()
    const val LANTERN_DEEP = 0xFF8A2A12.toInt()

    // 自然
    const val LEAF_HI = 0xFF8FD05E.toInt()
    const val LEAF = 0xFF4E9138.toInt()
    const val LEAF_LO = 0xFF2F6428.toInt()
    const val LEAF_DK = 0xFF1E4420.toInt()
    const val POT_ORG = 0xFFB06A3A.toInt()
    const val POT_HI = 0xFFD08A56.toInt()
    const val POT_LO = 0xFF7A4420.toInt()
    const val SOIL = 0xFF4A3220.toInt()
    const val WATER = 0xFF3F8FB8.toInt()
    const val WATER_HI = 0xFF7FC8DC.toInt()
    const val FIRE = 0xFFFF7A2E.toInt()
    const val FIRE_HI = 0xFFFFE08A.toInt()

    // 傢俱
    const val TOP_DARK = 0xFF1B1006.toInt()
    const val CLOTH_CREAM = 0xFFF8F0DC.toInt()
    const val CLOTH_WHITE = 0xFFFAF7EE.toInt()
    const val CLOTH_HEM = 0xFFB9A67C.toInt()
    const val CUSHION_RED = 0xFFA8241C.toInt()
    const val CUSHION_TEAL = 0xFF1D7A74.toInt()
    const val CUSHION_GRY = 0xFF5A5A58.toInt()
    const val CUSHION_CREAM = 0xFFE8D9B8.toInt()
    const val CUSHION_GOLD = 0xFFC9973A.toInt()

    // 戶外
    const val PAVE = 0xFF473D2E.toInt()
    const val PAVE_LO = 0xFF332C22.toInt()
    const val PAVE_SHADE = 0xFF1F1A13.toInt()
    const val PAVE_HI = 0xFF665849.toInt()
    const val PAVE_CURB = 0xFF2A2419.toInt()
    const val PAVE_JOINT = 0xFF231D14.toInt()
    const val ASPHALT = 0xFF2A2B33.toInt()
    const val ASPHALT_HI = 0xFF3A3C46.toInt()

    /* ------------------------------------------------------------ 色彩運算 */

    /** 每個通道乘上 f（保留 alpha）；f > 1 會變亮。 */
    fun shade(c: Int, f: Float): Int {
        val a = (c ushr 24) and 0xFF
        val r = (((c ushr 16) and 0xFF) * f).toInt().coerceIn(0, 255)
        val g = (((c ushr 8) and 0xFF) * f).toInt().coerceIn(0, 255)
        val b = ((c and 0xFF) * f).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 兩色線性混合（t=0 → a，t=1 → b），保留 a 的 alpha。 */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val al = (a ushr 24) and 0xFF
        val r = (((a ushr 16) and 0xFF) * (1f - k) + ((b ushr 16) and 0xFF) * k).toInt().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) * (1f - k) + ((b ushr 8) and 0xFF) * k).toInt().coerceIn(0, 255)
        val bl = ((a and 0xFF) * (1f - k) + (b and 0xFF) * k).toInt().coerceIn(0, 255)
        return (al shl 24) or (r shl 16) or (g shl 8) or bl
    }

    /** 換掉 alpha。 */
    fun alpha(c: Int, a: Float): Int =
        ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24) or (c and 0xFFFFFF)

    /** 提亮（往白色混）。 */
    fun hi(c: Int, t: Float): Int = mix(c, WHITE, t)

    /** 壓暗（往黑色混）。 */
    fun lo(c: Int, t: Float): Int = mix(c, 0xFF000000.toInt(), t)

    /** 解析 #rrggbb 或 #aarrggbb，失敗回 fallback。 */
    fun parse(hex: String?, fallback: Int): Int {
        if (hex == null) return fallback
        return try {
            val s = hex.trim().removePrefix("#")
            when (s.length) {
                6 -> (0xFF000000.toInt()) or s.toLong(16).toInt()
                8 -> s.toLong(16).toInt()
                3 -> {
                    val r = s[0].digitToInt(16).toInt(); val g = s[1].digitToInt(16); val b = s[2].digitToInt(16)
                    (0xFF000000.toInt()) or (r * 17 shl 16) or (g * 17 shl 8) or (b * 17)
                }
                else -> android.graphics.Color.parseColor(hex)
            }
        } catch (_: Throwable) {
            fallback
        }
    }

    fun color(c: Int): Color = Color(c)

    fun of(c: Color): Int = c.toArgb()
}
