package com.donghan.wanjie.engine

/**
 * 玄曜星穹 · 紫金天命色板 —— **全工程唯一的颜色真相**。
 *
 * 所有色值以 oklch 字面量定义，运行时由 [Oklch] 换算为 ARGB，
 * 并通过 [PaletteDrift] 零容差校验与对比度检查。
 */
object XianTokens {

    /** 一个色值：oklch(L C H / A)。 */
    data class Swatch(val name: String, val l: Double, val c: Double, val h: Double, val a: Double = 1.0) {
        fun argb(): Int = Oklch.toArgb(l, c, h, a)
    }

    // ── 玄夜底色 ────────────────────────────────────────────────────────
    val bgBase = Swatch("bgBase", 11.5, 0.032, 285.0)
    val bgSurface = Swatch("bgSurface", 16.5, 0.044, 283.0)
    val bgGlass = Swatch("bgGlass", 21.0, 0.052, 282.0, 0.76)

    // ── 星轨边框 ────────────────────────────────────────────────────────
    val borderSub = Swatch("borderSub", 50.0, 0.085, 286.0, 0.38)
    val borderMid = Swatch("borderMid", 66.0, 0.115, 82.0, 0.56)

    // ── 霜银文字 ────────────────────────────────────────────────────────
    val text1 = Swatch("text1", 94.0, 0.014, 275.0)
    val text2 = Swatch("text2", 74.0, 0.024, 276.0)
    val text3 = Swatch("text3", 52.0, 0.028, 278.0)
    val textDisabled = Swatch("textDisabled", 44.0, 0.026, 282.0)

    // ── 天命流金 ────────────────────────────────────────────────────────
    val accent = Swatch("accent", 76.0, 0.125, 82.0)
    val accentHi = Swatch("accentHi", 90.0, 0.135, 86.0)
    val accentDim = Swatch("accentDim", 52.0, 0.072, 80.0)

    // ── 星宿玄紫（玄曜星穹主题主辉光）───────────────────────────────────
    val astral = Swatch("astral", 68.0, 0.185, 294.0)
    val astralHi = Swatch("astralHi", 82.0, 0.145, 296.0)
    val astralDim = Swatch("astralDim", 36.0, 0.115, 288.0)

    // ── 五行 · 灵能色（顺序 = [金,木,水,火,土]，与 rootBars 下标一致）──
    val eGold = Swatch("eGold", 78.0, 0.14, 82.0)
    val eWood = Swatch("eWood", 68.0, 0.16, 148.0)
    val eWater = Swatch("eWater", 70.0, 0.14, 228.0)
    val eFire = Swatch("eFire", 66.0, 0.20, 28.0)
    val eEarth = Swatch("eEarth", 70.0, 0.12, 68.0)

    val jade = Swatch("jade", 74.0, 0.115, 178.0)
    val danger = Swatch("danger", 66.0, 0.175, 26.0)

    // ── 灵根品阶色 ─────────────────────────────────────────────────────
    val gradeLegend = Swatch("gradeLegend", 84.0, 0.20, 85.0)
    val gradeHeaven = Swatch("gradeHeaven", 82.0, 0.16, 298.0)
    val gradePeak = Swatch("gradePeak", 80.0, 0.15, 200.0)
    val gradeWaste = Swatch("gradeWaste", 58.0, 0.05, 260.0)

    /** 全部色值，供校验遍历。 */
    val ALL: List<Swatch> = listOf(
        bgBase, bgSurface, bgGlass,
        borderSub, borderMid,
        text1, text2, text3, textDisabled,
        accent, accentHi, accentDim,
        astral, astralHi, astralDim,
        eGold, eWood, eWater, eFire, eEarth,
        jade, danger,
        gradeLegend, gradeHeaven, gradePeak, gradeWaste,
    )

    /** 五行色，按 [金,木,水,火,土]。 */
    val FIVE_PHASES: List<Swatch> = listOf(eGold, eWood, eWater, eFire, eEarth)

    /** 期望 ARGB 表（与 Oklch.toArgb 零容差对齐）。 */
    val EXPECTED: Map<String, Int> = mapOf(
        "bgBase" to 0xFF040410.toInt(),
        "bgSurface" to 0xFF0C0B20.toInt(),
        "bgGlass" to 0xC215142F.toInt(),
        "borderSub" to 0x615F5C92.toInt(),
        "borderMid" to 0x8FB58A33.toInt(),
        "text1" to 0xFFE8EBF5.toInt(),
        "text2" to 0xFFA6AABA.toInt(),
        "text3" to 0xFF656879.toInt(),
        "textDisabled" to 0xFF505161.toInt(),
        "accent" to 0xFFD9A949.toInt(),
        "accentHi" to 0xFFFFD76C.toInt(),
        "accentDim" to 0xFF7F6436.toInt(),
        "astral" to 0xFFA17CFD.toInt(),
        "astralHi" to 0xFFCDB0FF.toInt(),
        "astralDim" to 0xFF3C2F75.toInt(),
        "eGold" to 0xFFE4AD3C.toInt(),
        "eWood" to 0xFF43B25C.toInt(),
        "eWater" to 0xFF00AEE2.toInt(),
        "eFire" to 0xFFF45246.toInt(),
        "eEarth" to 0xFFCF8F43.toInt(),
        "jade" to 0xFF45C2AB.toInt(),
        "danger" to 0xFFEA5E57.toInt(),
        "gradeLegend" to 0xFFFFBD00.toInt(),
        "gradeHeaven" to 0xFFD1ACFF.toInt(),
        "gradePeak" to 0xFF00DAE4.toInt(),
        "gradeWaste" to 0xFF697B98.toInt(),
    )
}
