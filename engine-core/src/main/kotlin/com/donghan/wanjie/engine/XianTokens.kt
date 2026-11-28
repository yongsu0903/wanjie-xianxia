package com.donghan.wanjie.engine

/**
 * 墨金色板 —— **全工程唯一的颜色真相**。
 *
 * ## 为什么字面量放在 engine-core 而不是 ui 层
 *
 * 颜色以 oklch 字面量存着（与原型 `docs/xiuxian.html` 的 CSS 逐字对应），
 * 运行时换算成 ARGB。但界面代码在 `:app`（依赖 Android），
 * 而校验必须在纯 JVM 的 `:engine-core` 里跑（无头、快、不用设备）。
 *
 * 如果字面量写在 `:app` 里，校验就只能**抄一份**到 `:engine-core` 去测 ——
 * 那验证的是副本，不是产品代码。第一版正是这么写的，等于没验。
 *
 * 所以把字面量放在这里（纯数据，零依赖），两边共用一份：
 *   - `:app` 的 `XianPalette` 从这些字面量算出 ARGB
 *   - `:engine-core` 的 `PaletteDriftCheck` 直接校验这些字面量
 *
 * 改色只需改这里一处。
 */
object XianTokens {

    /** 一个色值：oklch(L C H / A)。 */
    data class Swatch(val name: String, val l: Double, val c: Double, val h: Double, val a: Double = 1.0) {
        fun argb(): Int = Oklch.toArgb(l, c, h, a)
    }

    // ── 底 ─────────────────────────────────────────────────────────────
    val bgBase = Swatch("bgBase", 5.0, 0.018, 250.0)
    val bgSurface = Swatch("bgSurface", 9.0, 0.025, 248.0)
    val bgGlass = Swatch("bgGlass", 13.0, 0.026, 248.0, 0.62)

    // ── 边框 ───────────────────────────────────────────────────────────
    val borderSub = Swatch("borderSub", 44.0, 0.05, 82.0, 0.30)
    val borderMid = Swatch("borderMid", 58.0, 0.075, 80.0, 0.45)

    // ── 文字 ───────────────────────────────────────────────────────────
    val text1 = Swatch("text1", 90.0, 0.012, 220.0)
    val text2 = Swatch("text2", 68.0, 0.016, 220.0)
    val text3 = Swatch("text3", 45.0, 0.014, 230.0)
    val textDisabled = Swatch("textDisabled", 46.0, 0.022, 84.0)

    // ── 金 ─────────────────────────────────────────────────────────────
    val accent = Swatch("accent", 72.0, 0.105, 82.0)
    val accentHi = Swatch("accentHi", 88.0, 0.125, 86.0)
    val accentDim = Swatch("accentDim", 50.0, 0.06, 80.0)

    // ── 五行 · 灵能色（顺序 = [金,木,水,火,土]，与 rootBars 下标一致）──
    val eGold = Swatch("eGold", 78.0, 0.14, 82.0)
    val eWood = Swatch("eWood", 68.0, 0.16, 148.0)
    val eWater = Swatch("eWater", 70.0, 0.14, 228.0)
    val eFire = Swatch("eFire", 66.0, 0.20, 28.0)
    val eEarth = Swatch("eEarth", 70.0, 0.12, 68.0)

    val jade = Swatch("jade", 72.0, 0.10, 175.0)
    val danger = Swatch("danger", 66.0, 0.15, 32.0)

    // ── 灵根品阶色 ─────────────────────────────────────────────────────
    val gradeLegend = Swatch("gradeLegend", 84.0, 0.20, 85.0)
    val gradeHeaven = Swatch("gradeHeaven", 82.0, 0.14, 300.0)
    val gradePeak = Swatch("gradePeak", 80.0, 0.15, 200.0)
    val gradeWaste = Swatch("gradeWaste", 58.0, 0.05, 250.0)

    /** 全部色值，供校验遍历。新增色值必须加进这里，否则校验覆盖不到。 */
    val ALL: List<Swatch> = listOf(
        bgBase, bgSurface, bgGlass,
        borderSub, borderMid,
        text1, text2, text3, textDisabled,
        accent, accentHi, accentDim,
        eGold, eWood, eWater, eFire, eEarth,
        jade, danger,
        gradeLegend, gradeHeaven, gradePeak, gradeWaste,
    )

    /** 五行色，按 [金,木,水,火,土]。 */
    val FIVE_PHASES: List<Swatch> = listOf(eGold, eWood, eWater, eFire, eEarth)

    /** 期望 ARGB 表。校验用；值由已通过 CSS Color 4 规范校验的换算得出。 */
    val EXPECTED: Map<String, Int> = mapOf(
        "bgBase" to 0xFF000002.toInt(),
        "bgSurface" to 0xFF000308.toInt(),
        "bgGlass" to 0x9E020811.toInt(),
        "borderSub" to 0x4D605032.toInt(),
        "borderMid" to 0x73927545.toInt(),
        "text1" to 0xFFD6E0E3.toInt(),
        "text2" to 0xFF8E9B9F.toInt(),
        "text3" to 0xFF4E575C.toInt(),
        "textDisabled" to 0xFF5E574A.toInt(),
        "accent" to 0xFFC59E52.toInt(),
        "accentHi" to 0xFFFCD271.toInt(),
        "accentDim" to 0xFF75603B.toInt(),
        "eGold" to 0xFFE4AD3C.toInt(),
        "eWood" to 0xFF43B25C.toInt(),
        "eWater" to 0xFF00AEE2.toInt(),
        "eFire" to 0xFFF45246.toInt(),
        "eEarth" to 0xFFCF8F43.toInt(),
        "jade" to 0xFF57B9A1.toInt(),
        "danger" to 0xFFDF6A55.toInt(),
        "gradeLegend" to 0xFFFFBD00.toInt(),
        "gradeHeaven" to 0xFFD2AEFF.toInt(),
        "gradePeak" to 0xFF00DAE4.toInt(),
        "gradeWaste" to 0xFF647D97.toInt(),
    )
}
