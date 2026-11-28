plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.1")
}

/**
 * 引擎自检。
 *
 * 「绿」不等于「对」—— 本任务的断言一律 require(条件){ "中文说明" }，
 * 不用 assert（不开 -ea 是 no-op）、不用计数器（失败被吞）、不设容差（算错也过）。
 */
tasks.register<JavaExec>("smoke") {
    group = "verification"
    description = "引擎自检：随机源 / 灵根分布 / 寿元 / 回合推进 / 突破延寿 / 存档往返 / JsonNull 防护"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.donghan.wanjie.engine.SmokeKt")
    // 报告由程序自己写成 UTF-8 文件，控制台只留一行结论 ——
    // Gradle 的 JavaExec 会按平台编码重编码子进程 stdout，中文在 GBK 控制台全是乱码
    enableAssertions = true
}

/**
 * 色板真值校验。
 *
 * 视觉是这套工程里最容易「看起来对、实际偏了」的部分：oklch→sRGB 换算错一点，
 * 整块界面的明度关系就全乱，而它不会让任何代码编译失败。
 *
 * 所以这里拿「已知参考值」当基准，而不是拿「我自己算的另一遍」当基准：
 *   - 纯白 / 纯黑 必须精确
 *   - CSS Color 4 规范给的参考红 oklch(62.8% 0.2577 29.23) → 纯红 #FF0000
 *   - Kotlin 版必须与 tools/oklch-to-hex.mjs（已通过真值校验的 JS 版）逐色一致
 */
tasks.register<JavaExec>("palette") {
    group = "verification"
    description = "色板自检：oklch→ARGB 的真值校验 + 与 JS 版一致性"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.donghan.wanjie.engine.PaletteCheckKt")
    // 让中文输出在 Windows 控制台可读（否则 GBK 终端会把中文显示成乱码）
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
    // 打开 JVM 断言兜底。但**新写用例请用 require(条件){ "中文说明" }**——
    // 它带信息量、且不依赖 JVM 开关（`assert` 在没 -ea 时是 no-op，会造出「从不执行的假测试」）。
    enableAssertions = true
}

/** 色板漂移检查：XianPalette 的 oklch 字面量必须与期望 ARGB 逐色吻合。 */
tasks.register<JavaExec>("paletteDrift") {
    group = "verification"
    description = "色板漂移检查：oklch 字面量 vs 期望 ARGB"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.donghan.wanjie.engine.PaletteDriftKt")
    enableAssertions = true
}
