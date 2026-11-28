package com.donghan.wanjie.engine

/**
 * 色板漂移检查。
 *
 * ## 这个检查验的是产品代码，不是副本
 *
 * [XianTokens] 是**产品代码**（`:app` 的界面从它取色）。
 * 本检查直接遍历它、逐色换算并比对期望值 —— 所以「改了字面量」或「改了换算系数」
 * 都会立刻失败。
 *
 * 第一版写法是把字面量在测试里**又抄了一遍**再验，那验的是副本：
 * 产品代码里改错一个数，测试照样绿。正是 CLAUDE.md 里
 * 「给死代码写测试」的同类问题。
 *
 * ## 还守住三条结构性质
 *
 * 1. 五行色顺序是 [金,木,水,火,土] —— 顺序错会让灵根条整排颜色错位，且不报错
 * 2. 强调金必须比主金亮 —— 否则「强调」在视觉上不成立
 * 3. 正文与底色的亮度比 —— 可读性下限
 */
fun main() {
    val report = StringBuilder()
    fun line(s: String) = report.append(s).append('\n')

    line("═".repeat(64))
    line("色板漂移检查（XianTokens 产品代码 vs 期望 ARGB）")
    line("═".repeat(64))

    var n = 0

    // 1) 每个色值都要有期望值 —— 新增色值忘了登记，这里立刻报出来
    val named = XianTokens.ALL.map { it.name }
    val missingExpected = named.filter { it !in XianTokens.EXPECTED }
    require(missingExpected.isEmpty()) {
        "以下色值没有登记期望 ARGB，校验会漏过它们：$missingExpected"
    }
    val orphanExpected = XianTokens.EXPECTED.keys.filter { it !in named }
    require(orphanExpected.isEmpty()) {
        "期望表里有已不存在的色值（改名或删除后忘了清理）：$orphanExpected"
    }
    n += 2
    line("  登记完整：${named.size} 个色值全部有期望值，无残留项")

    // 2) 逐色换算比对（容差 0 —— 换算必须是确定的）
    for (s in XianTokens.ALL) {
        val actual = s.argb()
        val expected = XianTokens.EXPECTED.getValue(s.name)
        require(actual == expected) {
            "%s：oklch(%.3f %.3f %.3f / %.2f) 实算 #%08X，期望 #%08X".format(
                s.name, s.l, s.c, s.h, s.a, actual, expected,
            )
        }
        n++
        line("  %-14s oklch(%-5.1f %.3f %-5.1f / %.2f) → #%08X".format(
            s.name, s.l, s.c, s.h, s.a, actual))
    }

    // 3) 五行顺序
    val order = XianTokens.FIVE_PHASES.map { it.name }
    require(order == listOf("eGold", "eWood", "eWater", "eFire", "eEarth")) {
        "五行色顺序应为 [金,木,水,火,土]，实际 $order —— 会让灵根条颜色整排错位"
    }
    n++

    // 4) 明度阶梯
    val hiLum = luminance(XianTokens.accentHi.argb())
    val baseLum = luminance(XianTokens.accent.argb())
    require(hiLum > baseLum) { "accentHi 亮度 $hiLum 未高于 accent $baseLum" }
    n++

    val dimLum = luminance(XianTokens.accentDim.argb())
    require(dimLum < baseLum) { "accentDim 亮度 $dimLum 未低于 accent $baseLum" }
    n++
    line("")
    line("  五行顺序 [金木水火土] 正确")
    line("  金阶明度：暗 %.1f < 主 %.1f < 亮 %.1f".format(dimLum, baseLum, hiLum))

    // 5) 可读性下限：正文必须明显亮于底色
    val textLum = luminance(XianTokens.text1.argb())
    val bgLum = luminance(XianTokens.bgBase.argb())
    require(textLum > bgLum * 20) {
        "正文/底色亮度比只有 %.1f，太低了（text1=%.1f bgBase=%.1f）".format(textLum / bgLum, textLum, bgLum)
    }
    n++
    line("  正文/底色亮度比 %.0f:1".format(textLum / bgLum))

    // 6) 文字三档必须递减（text1 最亮 → text3 最暗），否则层级看不清
    val l1 = luminance(XianTokens.text1.argb())
    val l2 = luminance(XianTokens.text2.argb())
    val l3 = luminance(XianTokens.text3.argb())
    require(l1 > l2 && l2 > l3) { "文字三档亮度未递减：$l1 / $l2 / $l3" }
    n++
    line("  文字三档递减 %.1f > %.1f > %.1f".format(l1, l2, l3))

    line("")
    line("═".repeat(64))
    line("全部通过：$n 项")
    line("═".repeat(64))

    java.io.File("palette-report.txt").writeText(report.toString(), Charsets.UTF_8)
    println("palette-drift: OK · $n 项全过")
}

/** Rec.709 相对亮度（0–255 归一到 0–1 后加权）。 */
private fun luminance(argb: Int): Double {
    val r = ((argb shr 16) and 0xFF) / 255.0
    val g = ((argb shr 8) and 0xFF) / 255.0
    val b = (argb and 0xFF) / 255.0
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
