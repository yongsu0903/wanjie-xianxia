package com.donghan.wanjie.engine

/**
 * 色板真值校验。
 *
 * 基准选择很关键：不能拿「我自己算的另一遍」当基准（那只是自我印证）。
 * 这里用三类已知真值：
 *   1. 数学必然值 —— 纯白 / 纯黑 / 中性灰，oklch 的定义决定了结果
 *   2. 规范参考值 —— CSS Color 4 明确给出 oklch(62.8% 0.2577 29.23) 就是纯红
 *   3. 跨实现一致 —— 与 tools/oklch-to-hex.mjs 的 JS 版逐色比对
 *      （JS 版先过了上面两类，再拿它验 Kotlin 版，能抓出移植时的笔误）
 *
 * 断言一律 require(...) { "中文说明" }：不带信息量的 assert 或计数器会让失败被吞掉。
 */
private var checked = 0

private fun expectArgb(actual: Int, expected: Int, tolerance: Int, what: String) {
    val ar = (actual shr 16) and 0xFF
    val ag = (actual shr 8) and 0xFF
    val ab = actual and 0xFF
    val er = (expected shr 16) and 0xFF
    val eg = (expected shr 8) and 0xFF
    val eb = expected and 0xFF
    val dr = kotlin.math.abs(ar - er)
    val dg = kotlin.math.abs(ag - eg)
    val db = kotlin.math.abs(ab - eb)
    val worst = maxOf(dr, dg, db)
    require(worst <= tolerance) {
        "$what：期望 ${hex(expected)}，实际 ${hex(actual)}，最大偏差 $worst 超过容差 $tolerance"
    }
    checked++
}

private fun hex(argb: Int): String = "#%08X".format(argb)

private fun rgbHex(argb: Int): String = "#%02X%02X%02X".format(
    (argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF
)

/**
 * 报告落盘。
 *
 * 为什么不直接 println：Gradle 的 JavaExec 会捕获子进程 stdout 并按**平台编码**重编码，
 * `-Dfile.encoding` 管不到这一层。Windows 控制台是 GBK，中文就全成乱码，验证输出不可读。
 * 所以由程序自己写 UTF-8 文件，控制台只留一行结论——这样结果永远可读、可 diff、可归档。
 */
private val report = StringBuilder()

private fun say(line: String) {
    report.append(line).append('\n')
}

fun main() {
    say("═".repeat(64))
    say("色板自检 · oklch → ARGB")
    say("═".repeat(64))

    // ── 第一类：数学必然值 ────────────────────────────────────────────
    say("\n[1] 数学必然值（oklch 定义决定）")
    expectArgb(Oklch.toArgb(100.0, 0.0, 0.0), 0xFFFFFFFF.toInt(), 0, "纯白 L=100 C=0")
    expectArgb(Oklch.toArgb(0.0, 0.0, 0.0), 0xFF000000.toInt(), 0, "纯黑 L=0 C=0")

    val grey = Oklch.toRgb(50.0, 0.0, 0.0)
    require(grey.red == grey.green && grey.green == grey.blue) {
        "中性灰 L=50 C=0 的 R/G/B 必须相等，实际 ${grey.red}/${grey.green}/${grey.blue}"
    }
    // oklab 的 L 是感知均匀明度，L=50 对应 sRGB 约 0x63（而非 0x80）
    expectArgb(Oklch.toArgb(50.0, 0.0, 0.0), 0xFF636363.toInt(), 2, "中性灰 L=50")
    checked++
    say("    纯白 / 纯黑 零偏差 · 中性灰 L=50 → ${rgbHex(Oklch.toArgb(50.0, 0.0, 0.0))}")

    // ── 第二类：CSS Color 4 规范参考值 ────────────────────────────────
    say("\n[2] 规范参考值（CSS Color 4）")
    // 规范给的示例：oklch(62.8% 0.2577 29.23) 即 sRGB 纯红
    expectArgb(Oklch.toArgb(62.8, 0.2577, 29.23), 0xFFFF0000.toInt(), 3, "规范参考红")
    // 纯绿 / 纯蓝同样用规范给的 oklch 近似值
    expectArgb(Oklch.toArgb(86.64, 0.2948, 142.5), 0xFF00FF00.toInt(), 4, "规范参考绿")
    expectArgb(Oklch.toArgb(45.2, 0.3132, 264.05), 0xFF0000FF.toInt(), 4, "规范参考蓝")
    say("    红 ${rgbHex(Oklch.toArgb(62.8, 0.2577, 29.23))}")
    say("    绿 ${rgbHex(Oklch.toArgb(86.64, 0.2948, 142.5))}")
    say("    蓝 ${rgbHex(Oklch.toArgb(45.2, 0.3132, 264.05))}")

    // ── 第三类：本作色板（与已验证的 JS 版比对）────────────────────────
    say("\n[3] 本作色板 · 与 JS 版逐色一致（容差 0）")
    // 期望值来自 tools/oklch-to-hex.mjs（该脚本已通过上面两类真值校验）
    val palette = listOf(
        Triple(Triple(5.0, 0.018, 250.0), 0xFF000002.toInt(), "bgBase 墨底"),
        Triple(Triple(9.0, 0.025, 248.0), 0xFF000308.toInt(), "bgSurface"),
        Triple(Triple(90.0, 0.012, 220.0), 0xFFD6E0E3.toInt(), "text1"),
        Triple(Triple(68.0, 0.016, 220.0), 0xFF8E9B9F.toInt(), "text2"),
        Triple(Triple(45.0, 0.014, 230.0), 0xFF4E575C.toInt(), "text3"),
        Triple(Triple(72.0, 0.105, 82.0), 0xFFC59E52.toInt(), "accent 主金"),
        Triple(Triple(88.0, 0.125, 86.0), 0xFFFCD271.toInt(), "accentHi 亮金"),
        Triple(Triple(50.0, 0.06, 80.0), 0xFF75603B.toInt(), "accentDim 暗金"),
        Triple(Triple(78.0, 0.14, 82.0), 0xFFE4AD3C.toInt(), "五行·金"),
        Triple(Triple(68.0, 0.16, 148.0), 0xFF43B25C.toInt(), "五行·木"),
        Triple(Triple(70.0, 0.14, 228.0), 0xFF00AEE2.toInt(), "五行·水"),
        Triple(Triple(66.0, 0.20, 28.0), 0xFFF45246.toInt(), "五行·火"),
        Triple(Triple(70.0, 0.12, 68.0), 0xFFCF8F43.toInt(), "五行·土"),
        Triple(Triple(66.0, 0.15, 32.0), 0xFFDF6A55.toInt(), "danger 警示"),
        Triple(Triple(46.0, 0.022, 84.0), 0xFF5E574A.toInt(), "disabledText 禁用字"),
    )
    for ((inp, want, name) in palette) {
        expectArgb(Oklch.toArgb(inp.first, inp.second, inp.third), want, 0, name)
        say("    %-20s %s".format(name, rgbHex(want)))
    }

    // ── 第四类：alpha 通道 ───────────────────────────────────────────
    say("\n[4] alpha 通道")
    val ha = Oklch.toArgb(72.0, 0.105, 82.0, 0.45)
    require((ha ushr 24) and 0xFF == 0x73) {
        "alpha 0.45 应转为 0x73（0.45×255=114.75→115=0x73），实际 0x%02X".format((ha ushr 24) and 0xFF)
    }
    checked++
    val opaque = Oklch.toArgb(72.0, 0.105, 82.0)
    require((opaque ushr 24) and 0xFF == 0xFF) { "缺省 alpha 必须为不透明" }
    checked++
    say("    alpha 0.45 → 0x%02X · 缺省 → 0xFF".format((ha ushr 24) and 0xFF))

    // ── 第五类：金系色阶单调性 ───────────────────────────────────────
    // 原型里金系是从 L=42 到 L=97 的连续阶梯。若换算有系统性偏差，
    // 这个阶梯的明度顺序会乱——用整体单调性守住这个性质。
    say("\n[5] 金系色阶明度单调性（L 递增 → 感知亮度递增）")
    val steps = listOf(42.0, 50.0, 56.0, 62.0, 72.0, 78.0, 88.0, 96.0)
    var prevLum = -1.0
    for (l in steps) {
        val c = Oklch.toRgb(l, if (l < 50) 0.06 else 0.105, 82.0)
        // 相对亮度（Rec.709 系数）
        val lum = 0.2126 * c.red + 0.7152 * c.green + 0.0722 * c.blue
        require(lum > prevLum) {
            "金系 L=$l 的亮度 ${"%.1f".format(lum)} 未高于上一档 ${"%.1f".format(prevLum)}——色阶顺序颠倒"
        }
        say("    L=%5.1f → %s  亮度 %.1f".format(l, c.toString(), lum))
        prevLum = lum
        checked++
    }

    say("\n" + "═".repeat(64))
    say("全部通过：$checked 项断言")
    say("═".repeat(64))

    // 落盘（UTF-8），控制台只留一行结论
    val out = java.io.File("palette-report.txt")
    out.writeText(report.toString(), Charsets.UTF_8)
    println("palette: OK · $checked 项断言全过 · 详情见 ${out.absolutePath}")
}

