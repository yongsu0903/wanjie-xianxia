package com.donghan.wanjie.engine

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * oklch → ARGB 换算。
 *
 * 为什么放在 engine-core 而不是 app/ui：
 *   这是纯数学，没有 Android 依赖，放在这里就能跑无头测试。
 *   视觉是这套工程最容易「看起来对、实际偏了」的东西，必须能机器验证。
 *
 * 原型（docs/xiuxian.html）里用了 240 种 oklch 写法，其中金系是从 L=42 到 L=97
 * 的连续色阶、冷灰系是从 L=2 到 L=96 —— 是渐变阶梯而非离散语义色。
 * 所以这里实现换算函数，而不是硬编码一堆色值：调用处直接写原型里的原始参数，
 * 色值与原型永久一一对应。
 *
 * 换算链（CSS Color 4 规范）：
 *   oklch(L C H) → oklab(L a b) → LMS' → 立方 → LMS → linear sRGB → gamma → 8bit
 *   H 是角度（度），L 取 0..1（本工程对外暴露 0..100 的百分比写法，与 CSS 一致）
 */
object Oklch {

    /** 转换为不透明的 ARGB 整数 */
    fun toArgb(lPercent: Double, chroma: Double, hueDegrees: Double): Int =
        toArgb(lPercent, chroma, hueDegrees, 1.0)

    /**
     * 转换为 ARGB 整数。
     * @param lPercent 明度，0..100（与 CSS 的 `oklch(72% …)` 写法一致）
     * @param chroma   彩度，通常 0..0.4
     * @param hueDegrees 色相角，度数
     * @param alpha    0..1
     */
    fun toArgb(lPercent: Double, chroma: Double, hueDegrees: Double, alpha: Double): Int {
        val rgb = toRgb(lPercent, chroma, hueDegrees)
        val a = (alpha.coerceIn(0.0, 1.0) * 255.0).roundToInt()
        return (a shl 24) or (rgb.red shl 16) or (rgb.green shl 8) or rgb.blue
    }

    /** RGB 三分量，各 0..255 */
    data class Rgb(val red: Int, val green: Int, val blue: Int) {
        override fun toString(): String = "#%02X%02X%02X".format(red, green, blue)
    }

    fun toRgb(lPercent: Double, chroma: Double, hueDegrees: Double): Rgb {
        val l = lPercent / 100.0
        val h = Math.toRadians(hueDegrees)
        val a = chroma * cos(h)
        val b = chroma * sin(h)

        // oklab → 立方根空间的 LMS
        val lPrime = l + 0.3963377774 * a + 0.2158037573 * b
        val mPrime = l - 0.1055613458 * a - 0.0638541728 * b
        val sPrime = l - 0.0894841775 * a - 1.2914855480 * b

        val lc = lPrime * lPrime * lPrime
        val mc = mPrime * mPrime * mPrime
        val sc = sPrime * sPrime * sPrime

        // LMS → linear sRGB（可能超出 0..1，须裁剪）
        val lr = 4.0767416621 * lc - 3.3077115913 * mc + 0.2309699292 * sc
        val lg = -1.2684380046 * lc + 2.6097574011 * mc - 0.3413193965 * sc
        val lb = -0.0041960863 * lc - 0.7034186147 * mc + 1.7076147010 * sc

        return Rgb(gamma(lr), gamma(lg), gamma(lb))
    }

    /** 线性分量 → 8bit sRGB（含传输函数与裁剪） */
    private fun gamma(linear: Double): Int {
        val v = linear.coerceIn(0.0, 1.0)
        val encoded = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055
        return (encoded.coerceIn(0.0, 1.0) * 255.0).roundToInt()
    }

    /** 取 RGB 的十六进制写法，便于日志与测试断言 */
    fun hexOf(lPercent: Double, chroma: Double, hueDegrees: Double, alpha: Double = 1.0): String {
        val argb = toArgb(lPercent, chroma, hueDegrees, alpha)
        return "#%08X".format(argb)
    }
}
