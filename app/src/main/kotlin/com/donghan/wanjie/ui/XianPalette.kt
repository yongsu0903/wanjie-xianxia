package com.donghan.wanjie.ui

import com.donghan.wanjie.engine.XianTokens

/**
 * 墨金色板（界面侧）。
 *
 * 色值字面量**不在这里** —— 它们在 `engine-core` 的 [XianTokens]。
 *
 * 之所以这样分：界面代码依赖 Android，而色值校验要跑在无头环境里。
 * 如果字面量写在这个文件里，校验就只能抄一份副本去测，那验的是副本不是产品。
 * 现在两边共用 [XianTokens] 一份真相，`PaletteDrift` 直接遍历产品代码校验。
 *
 * 这里只做「取用与命名」：把 token 换算成 ARGB，并给出界面语义（哪个颜色干什么用）。
 */
object XianPalette {

    val bgBase: Int by lazy { XianTokens.bgBase.argb() }
    val bgSurface: Int by lazy { XianTokens.bgSurface.argb() }
    val bgGlass: Int by lazy { XianTokens.bgGlass.argb() }

    val borderSub: Int by lazy { XianTokens.borderSub.argb() }
    val borderMid: Int by lazy { XianTokens.borderMid.argb() }

    val text1: Int by lazy { XianTokens.text1.argb() }
    val text2: Int by lazy { XianTokens.text2.argb() }
    val text3: Int by lazy { XianTokens.text3.argb() }
    val textDisabled: Int by lazy { XianTokens.textDisabled.argb() }

    /** 主金。全屏只留给寿元与突破。 */
    val accent: Int by lazy { XianTokens.accent.argb() }
    val accentHi: Int by lazy { XianTokens.accentHi.argb() }
    val accentDim: Int by lazy { XianTokens.accentDim.argb() }

    /** 星宿玄紫（星盘、阵纹、玄曜主题辉光）。 */
    val astral: Int by lazy { XianTokens.astral.argb() }
    val astralHi: Int by lazy { XianTokens.astralHi.argb() }
    val astralDim: Int by lazy { XianTokens.astralDim.argb() }

    val eGold: Int by lazy { XianTokens.eGold.argb() }
    val eWood: Int by lazy { XianTokens.eWood.argb() }
    val eWater: Int by lazy { XianTokens.eWater.argb() }
    val eFire: Int by lazy { XianTokens.eFire.argb() }
    val eEarth: Int by lazy { XianTokens.eEarth.argb() }

    /** 五行色按 [金,木,水,火,土] —— 与 `rootBars` 索引一致。 */
    val fivePhases: IntArray by lazy { XianTokens.FIVE_PHASES.map { it.argb() }.toIntArray() }

    val jade: Int by lazy { XianTokens.jade.argb() }
    val danger: Int by lazy { XianTokens.danger.argb() }

    /** 灵根品阶色（0=神品 … 6=废灵根）。中间四档用常规文字色。 */
    fun gradeColor(grade: Int): Int = when (grade) {
        0 -> XianTokens.gradeLegend.argb()
        1 -> XianTokens.gradeHeaven.argb()
        2 -> XianTokens.gradePeak.argb()
        6 -> XianTokens.gradeWaste.argb()
        else -> text1
    }
}

/**
 * 尺寸与节奏。
 *
 * 数值取自原型 CSS 的实测值（`--r-*` / 字号 / 扫描线周期），
 * 单位是 **dp**（自绘时乘 density），字号是 **sp**。
 */
object XianDims {
    /** 近直角收边 —— 游戏 UI 不用大圆角。 */
    const val R_SM = 2f
    const val R_MD = 2f
    const val R_LG = 4f

    const val S1 = 4f
    const val S2 = 8f
    const val S3 = 12f
    const val S4 = 16f
    const val S5 = 20f
    const val S6 = 24f
    const val S8 = 32f

    /** 扫描线纹理周期（原型 `repeating-linear-gradient(180deg, transparent 0 3px, … 3px 4px)`）。 */
    const val SCANLINE_PERIOD = 4f
    const val SCANLINE_LINE = 1f

    /** 发丝线宽度。 */
    const val HAIRLINE = 1f

    /** 端柱宽度（原型 `inset 1.5px 0 0` 的金色端柱）。 */
    const val END_POST = 1.5f

    // ── 字号（sp）── 逐项对应原型 ─────────────────────────────────────
    const val FS_TITLE = 30f
    const val FS_H1 = 26f
    const val FS_H2 = 20f
    const val FS_BODY = 17f
    const val FS_BUTTON = 15.5f
    const val FS_LABEL = 13f
    const val FS_EYEBROW = 11.5f
    const val FS_TINY = 11.5f

    // ── 字距（em）── 原型里的 letter-spacing ──────────────────────────
    const val LS_TITLE = 0.30f
    const val LS_BUTTON = 0.32f
    const val LS_EYEBROW = 0.44f
    const val LS_LABEL = 0.28f
    const val LS_BODY = 0.06f

    // ── 主界面结构尺寸 ────────────────────────────────────────────────
    /** 顶栏高度。 */
    const val TOPBAR_H = 54f
    /** 左导轨宽度。八个小格。 */
    const val RAIL_W = 46f
    /** 底部行动条高度。 */
    const val ACTIONBAR_H = 62f
}

