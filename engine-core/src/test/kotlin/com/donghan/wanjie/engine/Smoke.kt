package com.donghan.wanjie.engine

/**
 * 引擎自检。
 *
 * ## 为什么这么写
 *
 * 项目 CLAUDE.md 的记录：2026-10-16 那批 5 个 worker 交付的测试**无一可用**，
 * 失效模式全是「看起来对、实际不生效」，而且都不会让编译失败。具体踩过：
 *   - `assert(...)` —— 不开 `-ea` 时是 no-op
 *   - `passed++ / failed++` 计数器 —— 失败被吞，冒烟照样绿
 *   - `abs(实际 - 期望) > 1` 容差 —— 算错也过
 *
 * 所以这里：
 *   - 一律 `require(条件) { "中文说明" }`，说明里带实际值与期望值
 *   - 不设容差；需要浮点比较的地方明确写成 `abs(x - y) < 1e-9` 并说明为什么这个精度够
 *   - 每条断言都人数得清、能说清期望值是怎么推出来的
 */

private var checks = 0

private fun check(cond: Boolean, msg: () -> String) {
    require(cond, msg)
    checks++
}

private fun checkEq(actual: Any?, expected: Any?, what: String) {
    require(actual == expected) { "$what：期望 <$expected>，实际 <$actual>" }
    checks++
}

/** 断言区间，说明里带实际值 —— 分布类检查专用。 */
private fun checkIn(actual: Double, lo: Double, hi: Double, what: String) {
    require(actual in lo..hi) { "$what：实际 $actual 不在 [$lo, $hi] 内" }
    checks++
}

fun main() {
    val report = StringBuilder()
    fun line(s: String) {
        report.append(s).append('\n')
    }

    line("═".repeat(64))
    line("engine-core 自检")
    line("═".repeat(64))

    // ── 一 · 随机源 ──────────────────────────────────────────────────
    line("\n[1] 随机源")
    run {
        // 同种子必然同序列（可复现的全部来源）
        val a = Rng(12345L)
        val b = Rng(12345L)
        repeat(50) {
            require(a.nextLong() == b.nextLong()) { "同种子第 $it 个输出不同 —— 可复现性被破坏" }
            checks++
        }
        // 不同种子不同序列
        val c = Rng(1L)
        val d = Rng(2L)
        val same = (0 until 20).count { c.nextLong() == d.nextLong() }
        check(same == 0) { "不同种子产生了 $same 个相同输出（应为 0）" }
        line("    同种子序列一致 · 异种子无碰撞")

        // derive 的段分隔：("ab","c") 与 ("a","bc") 不能撞种子
        val s1 = Rng.derive("ab", "c")
        val s2 = Rng.derive("a", "bc")
        check(s1 != s2) { "derive(\"ab\",\"c\") 与 derive(\"a\",\"bc\") 撞了同一种子 $s1" }
        checks++
        // 同输入必然同种子
        checkEq(Rng.derive("g1", 3, "闭关"), Rng.derive("g1", 3, "闭关"), "derive 同输入")
        line("    derive 段分隔正确 · 同输入稳定")

        // nextInt 的分布（拒绝采样应当均匀）
        val r = Rng(777L)
        val bins = IntArray(6)
        val n = 120_000
        repeat(n) { bins[r.nextInt(6)]++ }
        val expect = n / 6.0
        val worst = bins.maxOf { Math.abs(it - expect) / expect }
        checkIn(worst, 0.0, 0.03, "nextInt(6) 最大偏差")
        line("    nextInt(6) 12万次抽样，最大偏差 %.2f%%".format(worst * 100))

        // nextDouble 范围
        val r2 = Rng(99L)
        repeat(20_000) {
            val v = r2.nextDouble()
            require(v >= 0.0 && v < 1.0) { "nextDouble 越界：$v" }
            checks++
        }
    }

    // ── 二 · 灵根权重（照抄原型，抽样核对）──────────────────────────
    line("\n[2] 灵根权重分布（20 万次抽样，对照原型权重表）")
    run {
        val N = 200_000
        for (mode in CharacterGen.RootMode.entries) {
            val weights = CharacterGen.weightsFor(mode)
            val total = weights.sum()
            val rng = Rng(Rng.derive("test", mode.token))
            val counts = IntArray(7)
            repeat(N) { counts[CharacterGen.rollRoot(rng, mode).grade]++ }

            // 期望的**边际**占比。
            //
            // ⚠ 这里踩过一次：逆天强引的反噬是**短路**，在加权抽取**之前**就返回废灵根，
            //   所以 10% 的样本根本走不到加权表；品阶 0–5 各自的边际占比是
            //   `权重/总和 × (1 − 反噬率)`，而不是 `权重/总和`。
            //   一开始按后者写，实测神品 4.54% 对期望 5%，白白报了 9.3% 的偏差。
            val reachWeighted = if (mode == CharacterGen.RootMode.DEFY) {
                1.0 - CharacterGen.DEFY_BACKLASH_CHANCE
            } else {
                1.0
            }
            for (g in weights.indices) {
                if (weights[g] == 0) continue
                val expectP = weights[g].toDouble() / total * reachWeighted
                val actualP = counts[g].toDouble() / N
                val dev = Math.abs(actualP - expectP) / expectP
                checkIn(dev, 0.0, 0.08, "${mode.token} 品阶 $g 占比偏差（期望 %.4f）".format(expectP))
            }

            when (mode) {
                CharacterGen.RootMode.FATE -> {
                    // 顺天应命「绝不出废灵根」
                    check(counts[6] == 0) { "顺天应命不应出废灵根，实际 ${counts[6]} 次" }
                }
                CharacterGen.RootMode.ATTUNE -> {
                    // 专精一属「天品封顶」→ 神品(0) 与废灵根(6) 都应为 0
                    check(counts[0] == 0) { "专精一属不应出神品，实际 ${counts[0]} 次" }
                    check(counts[6] == 0) { "专精一属不应出废灵根，实际 ${counts[6]} 次" }
                }
                CharacterGen.RootMode.DEFY -> {
                    // 逆天强引一成反噬 → 废灵根约占 10%
                    val p = counts[6].toDouble() / N
                    checkIn(p, 0.09, 0.11, "逆天强引反噬率")
                    // 设计意图「天品以上大增」：神品+天品 应远高于顺天应命
                    val topDefy = (counts[0] + counts[1]).toDouble() / N
                    val fateRng = Rng(Rng.derive("test", CharacterGen.RootMode.FATE.token))
                    val fateCounts = IntArray(7)
                    repeat(N) { fateCounts[CharacterGen.rollRoot(fateRng, CharacterGen.RootMode.FATE).grade]++ }
                    val topFate = (fateCounts[0] + fateCounts[1]).toDouble() / N
                    check(topDefy > topFate * 4) {
                        "逆天强引的「天品以上」应远高于顺天应命：%.2f%% vs %.2f%%".format(topDefy * 100, topFate * 100)
                    }
                    line("    天品以上：逆天 %.2f%% vs 顺天 %.2f%%".format(topDefy * 100, topFate * 100))
                }
            }
            line("    %-7s".format(mode.token) + weights.indices.joinToString(" ") {
                "$it:%.1f%%".format(counts[it] * 100.0 / N)
            })
        }
    }

    // ── 三 · 灵根结构性质 ────────────────────────────────────────────
    line("\n[3] 灵根结构")
    run {
        val rng = Rng(4242L)
        var sawSpecial = false
        repeat(4000) {
            val root = CharacterGen.rollRoot(rng, CharacterGen.RootMode.DEFY)
            // 五行向量长度恒为 5，值域 0–4
            checkEq(root.bars.size, 5, "bars 长度")
            require(root.bars.all { it in 0..4 }) { "bars 有越界值：${root.bars.toList()}" }
            checks++
            if (root.grade == 0 && !root.waste) sawSpecial = true
        }
        check(sawSpecial) { "4000 次抽取没有出现过神品/异变灵根" }

        // 专精一属：必得指定属性，且是纯灵根
        val r2 = Rng(888L)
        repeat(300) {
            val root = CharacterGen.rollRoot(r2, CharacterGen.RootMode.ATTUNE, forcedElement = "火")
            checkEq(root.grade in 1..5, true, "专精一属的品阶必须在 1..5（天品封顶）")
            require(root.attribute == "火灵根") { "专精火应得「火灵根」，实际「${root.attribute}」" }
            checks++
            // 只有火一属非零
            val nonZero = root.bars.count { it > 0 }
            checkEq(nonZero, 1, "专精一属应只有一属非零")
        }
        line("    五行向量恒 5 项且值域 0–4 · 专精必得纯灵根")
    }

    // ── 四 · 悟性分档边界 ────────────────────────────────────────────
    line("\n[4] 悟性分档边界（阈值 13/10/7/4，逐字取自原型）")
    run {
        // 边界值必须落在对的一档 —— 这类 off-by-one 最容易被写成 > 而非 >=
        val cases = listOf(
            15 to 0, 13 to 0, 12 to 1, 10 to 1, 9 to 2, 7 to 2, 6 to 3, 4 to 3, 3 to 4, 0 to 4,
        )
        for ((score, tier) in cases) {
            checkEq(CharacterGen.wisdomTier(score), tier, "悟性 $score 分")
        }
        checkEq(CharacterGen.wisdomGrade(0), "天纵", "悟性 0 档名称")
        checkEq(CharacterGen.wisdomGrade(4), "愚钝", "悟性 4 档名称")

        // 五问满分必须是 15（若题目/分数被改，这里立刻报出来）
        val maxScore = CharacterGen.QUESTIONS.sumOf { q -> q.options.maxOf { it.score } }
        checkEq(maxScore, 15, "五问满分")
        checkEq(CharacterGen.QUESTIONS.size, 5, "问题数量")
        require(CharacterGen.QUESTIONS.all { it.options.size == 4 }) { "每问应有 4 个选项" }
        checks++

        // 全选最优 → 天纵；全选最差 → 愚钝
        val best = List(5) { 3 }
        val worst = List(5) { 0 }
        checkEq(CharacterGen.wisdomTier(CharacterGen.wisdomScore(best)), 0, "全选最优应为天纵")
        checkEq(CharacterGen.wisdomTier(CharacterGen.wisdomScore(worst)), 4, "全选最差应为愚钝")
        line("    10 个边界值全对 · 满分 15 · 极值两端正确")
    }

    // ── 五 · 寿元与时间 ──────────────────────────────────────────────
    line("\n[5] 寿元与时间")
    run {
        checkEq(Lifespan.capDaysFor(0), 120 * 365, "练气期寿元上限（天）")
        checkEq(Lifespan.capDaysFor(1), 200 * 365, "筑基期寿元上限（天）")

        // 年龄换算：入道 16 岁，过 1 年 = 17 岁
        checkEq(Lifespan.ageYears(365, 16), 17, "过一年后的年龄")
        checkEq(Lifespan.ageYears(0, 16), 16, "入道时的年龄")
        // 不足一年不跳岁
        checkEq(Lifespan.ageYears(364, 16), 16, "364 天时年龄")

        // 剩余寿元：练气期上限 120 年，已过 10 年 → 剩 110 年
        checkEq(Lifespan.remainingDays(3650, 0), 110 * 365, "练气期过 10 年后的剩余寿元")
        // 恰好耗尽的边界：120 年整
        check(Lifespan.isDead(120 * 365, 0)) { "满 120 年应判坐化" }
        check(!Lifespan.isDead(120 * 365 - 1, 0)) { "差 1 天不应判坐化" }

        // 突破延寿：练气→筑基 = 200-120 = 80 年
        checkEq(Lifespan.breakthroughExtensionDays(0, 1), 80 * 365, "练气→筑基延寿")

        // 月份的显示换算
        checkEq(Lifespan.monthOf(0), 1, "第 0 天是正月")
        checkEq(Lifespan.monthOf(30), 2, "第 30 天是二月")
        checkEq(Lifespan.dayOfMonth(0), 1, "第 0 天是初一")
        checkEq(Lifespan.monthName(3), "三月", "三月名")
        checkEq(Lifespan.monthName(12), "腊月", "腊月名")

        line("    上限换算 · 年龄边界 · 延寿量 · 月名 全对")
    }

    // ── 六 · 闭关耗时的配平性质 ──────────────────────────────────────
    // 这是我在注释里写过一次「想当然」结论的地方，必须有断言守住。
    line("\n[6] 闭关耗时配平（占比必须随境界递减）")
    run {
        var prevRatio = Double.MAX_VALUE
        var prevDays = 0
        var maxDays = 0
        for (tier in 0..9) {
            val days = Lifespan.retreatDaysFor(tier)
            val ratio = days.toDouble() / Lifespan.capDaysFor(tier)
            require(ratio < prevRatio) {
                "境界 $tier 的闭关占比 %.4f%% 未低于上一档 %.4f%% —— 越练越亏".format(ratio * 100, prevRatio * 100)
            }
            require(days > prevDays) { "境界 $tier 的闭关耗时 $days 天未增长（上一档 $prevDays）" }
            line("    境界 %2d · 上限 %5.0f 年 · 闭关 %6.2f 年 · 占比 %5.2f%%".format(
                tier, Lifespan.capDaysFor(tier) / 365.0, days / 365.0, ratio * 100))
            prevRatio = ratio
            prevDays = days
            maxDays = days
            checks += 2
        }
        // 最长的闭关也不能离谱
        check(maxDays < 30 * 365) { "仙人期闭关 $maxDays 天（超过 30 年），耗时失控" }
        line("    单调递减成立 · 最长闭关 %.1f 年".format(maxDays / 365.0))
    }

    // ── 七 · 回合推进的不变量 ────────────────────────────────────────
    line("\n[7] 回合推进不变量")
    run {
        var st = Timeline.startNewGame(
            gameId = "g-test",
            name = "叶凌霄",
            title = "衡岳",
            origin = CharacterGen.Origin.PEASANT,
            path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(
                grade = 2, attribute = "火灵根", description = "",
                bars = intArrayOf(0, 0, 0, 4, 0),
            ),
            wisdomScore = 12,
        )
        checkEq(st.turn, 0, "开局回合")
        checkEq(st.elapsedDays, 0, "开局天数")
        checkEq(st.tier, 0, "开局境界")
        checkEq(st.wisdomTier, 1, "12 分应为通慧")

        var prevDays = st.elapsedDays
        var prevTurn = st.turn
        var prevTier = st.tier
        repeat(40) { i ->
            val (next, lines) = Timeline.advance(st, ActionResolver.Kind.MEDITATE)
            require(next.elapsedDays >= prevDays) {
                "第 $i 次行动后已流逝天数从 $prevDays 降到 ${next.elapsedDays} —— 只应增加"
            }
            require(next.turn == prevTurn + 1) { "第 $i 次行动回合数未 +1（$prevTurn → ${next.turn}）" }
            require(next.tier >= prevTier) { "第 $i 次行动境界从 $prevTier 掉了（→ ${next.tier}）" }
            require(lines.isNotEmpty()) { "第 $i 次行动没有产生任何叙事行" }
            // 时间流逝行必须存在且带 ⏳ 前缀（玩家感知时间的锚点）
            require(lines.any { it.text.startsWith("⏳") }) { "第 $i 次行动缺少时间流逝行" }
            prevDays = next.elapsedDays
            prevTurn = next.turn
            prevTier = next.tier
            st = next
        }
        line("    40 次打坐：天数只增 · 回合 +1 · 境界不掉 · 每回合都有 ⏳ 行")

        // 修为确实在涨
        check(st.qi > 0) { "40 次打坐后修为仍为 0" }
        line("    40 次打坐后修为 = ${st.qi}")

        // 坐化后不再接受行动
        val dying = st.copy(elapsedDays = 130 * 365, dead = true)
        val (afterDeath, dLines) = Timeline.advance(dying, ActionResolver.Kind.MEDITATE)
        checkEq(afterDeath.elapsedDays, dying.elapsedDays, "坐化后天数不应再变")
        require(dLines.any { it.kind == ChronicleEntry.KIND_DEATH }) { "坐化状态下行动应给出死亡叙事" }
        line("    坐化后拒绝行动")
    }

    // ── 八 · 突破：延寿确实生效 ──────────────────────────────────────
    line("\n[8] 突破与延寿")
    run {
        var st = Timeline.startNewGame(
            gameId = "g-break",
            name = "测试",
            title = "",
            origin = CharacterGen.Origin.NOBLE,
            path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(
                grade = 1, attribute = "金灵根", description = "",
                bars = intArrayOf(4, 0, 0, 0, 0),
            ),
            wisdomScore = 15,
        )
        // 直接把修为堆到阈值之上，再闭关触发突破
        st = st.copy(qi = RealmCatalog.breakthroughCost(0))
        val capBefore = st.lifespanCapDays

        var broke = false
        var guard = 0
        while (!broke && guard < 200) {
            val (next, _) = Timeline.advance(st, ActionResolver.Kind.RETREAT)
            if (next.tier > st.tier) broke = true
            st = next
            guard++
            // 境界上去了就够本了，退出去看延寿
            if (broke) break
            // 失败则继续堆修为重试（模拟玩家反复尝试）
            st = st.copy(qi = RealmCatalog.breakthroughCost(st.tier))
        }
        check(broke) { "200 次尝试内没有突破成功过 —— 概率公式可能写反了" }
        checkEq(st.tier, 1, "应突破到筑基")
        checkEq(st.qi, 0, "突破后修为应清零")
        check(st.lifespanCapDays > capBefore) {
            "突破后寿元上限未提高：$capBefore → ${st.lifespanCapDays}"
        }
        checkEq(st.lifespanCapDays, 200 * 365, "筑基期寿元上限")
        line("    突破成功 · 修为清零 · 寿元上限 ${capBefore / 365} → ${st.lifespanCapDays / 365} 年")
    }

    // ── 九 · 存档往返 ────────────────────────────────────────────────
    line("\n[9] 存档往返（真实文件读写，非 mock）")
    run {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "wanjie-smoke-${System.nanoTime()}")
        try {
            val store = SaveStore(dir)
            val rng = Rng(31337L)
            val root = CharacterGen.rollRoot(rng, CharacterGen.RootMode.DEFY)
            var st = Timeline.startNewGame(
                gameId = "g-save", name = "沈砚", title = "无咎",
                origin = CharacterGen.Origin.ORPHAN, path = CharacterGen.Path.PILL,
                root = root, wisdomScore = 11,
            )
            repeat(7) { st = Timeline.advance(st, ActionResolver.Kind.TRAVEL).first }

            store.save(0, st).getOrElse { throw AssertionError("存档失败：${it.message}", it) }
            val back = store.load(0).getOrElse { throw AssertionError("读档失败：${it.message}", it) }

            // 逐字段比对 —— 不是「读回来了就算」，是每个字段都得一样
            checkEq(back.name, st.name, "姓名")
            checkEq(back.title, st.title, "道号")
            checkEq(back.originToken, st.originToken, "出身")
            checkEq(back.pathToken, st.pathToken, "道途")
            checkEq(back.rootGrade, st.rootGrade, "灵根品阶")
            checkEq(back.rootAttribute, st.rootAttribute, "灵根属性")
            checkEq(back.rootBars, st.rootBars, "五行向量")
            checkEq(back.rootWaste, st.rootWaste, "废灵根标记")
            checkEq(back.wisdomTier, st.wisdomTier, "悟性档位")
            checkEq(back.elapsedDays, st.elapsedDays, "已流逝天数")
            checkEq(back.tier, st.tier, "境界")
            checkEq(back.qi, st.qi, "修为")
            checkEq(back.turn, st.turn, "回合")
            checkEq(back.spiritStones, st.spiritStones, "灵石")
            checkEq(back.rngState, st.rngState, "随机源状态")
            checkEq(back.history.size, st.history.size, "纪事条数")

            // 整对象相等（验证 data class 的 equals 在 List<Int> 上也成立）
            checkEq(back, st, "整份 RunState")

            // 随机序列必须接续 —— 否则「读档重刷」可以无限赌突破
            val r1 = Rng(st.rngState)
            val r2 = Rng(back.rngState)
            repeat(10) {
                require(r1.nextLong() == r2.nextLong()) { "读档后随机序列不接续" }
                checks++
            }
            line("    18 个字段逐项一致 · 随机序列接续")

            // 槽位列表
            store.save(1, st.copy(name = "另一人")).getOrThrow()
            val slots = store.listSlots(3)
            checkEq(slots.size, 3, "槽位数量")
            checkEq(slots[0].exists, true, "槽 0 应存在")
            checkEq(slots[0].name, "沈砚", "槽 0 姓名")
            checkEq(slots[1].name, "另一人", "槽 1 姓名")
            checkEq(slots[2].exists, false, "槽 2 应不存在")
            line("    槽位列表：${slots.joinToString { "${it.slot}:${if (it.exists) it.name else "空"}" }}")

            // 删档
            check(store.delete(1)) { "删除槽 1 失败" }
            checkEq(store.listSlots(3)[1].exists, false, "删档后槽 1 应不存在")

            // 自动存档独立于手动槽
            store.autosave(st).getOrThrow()
            checkEq(store.listSlots(11)[SaveStore.AUTO_SLOT].exists, true, "自动存档槽应存在")
            checkEq(store.listSlots(3)[0].name, "沈砚", "自动存档不应覆盖手动槽 0")
            line("    删档生效 · 自动存档不覆盖手动槽")

            // 读不存在的槽位应当是失败而不是抛到顶层
            check(store.load(2).isFailure) { "读空槽位应返回 failure" }
            line("    空槽读取返回 failure（不抛）")
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 十 · JsonNull 防护 ──────────────────────────────────────────
    // 这是项目 CLAUDE.md 点名的坑：JsonNull 也是 JsonPrimitive，.content 返回字符串 "null"
    line("\n[10] JsonNull 防护（显式 null 不得变成字符串 \"null\"）")
    run {
        val raw = """{"title":null,"name":"沈砚","qi":null,"tier":3}"""
        val obj = JsonText.pretty.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject

        // 先证明「不加防护确实会出错」——否则这条断言证明不了任何事
        val naive = obj["title"]!!.let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        checkEq(naive, "null", "不经防护时 .content 的实际值（这正是要防的）")

        // 经防护后必须是空串，而不是 "null"
        checkEq(JsonText.str(obj, "title"), "", "JsonText.str 读显式 null")
        checkEq(JsonText.strOrNull(obj, "title"), null, "JsonText.strOrNull 读显式 null")
        checkEq(JsonText.int(obj, "qi", -1), -1, "JsonText.int 读显式 null")
        checkEq(JsonText.str(obj, "name"), "沈砚", "JsonText.str 读正常值")
        checkEq(JsonText.int(obj, "tier"), 3, "JsonText.int 读正常值")

        // pruneNulls：写出去的 JSON 不该带显式 null
        val pruned = JsonText.pruneNulls(obj) as kotlinx.serialization.json.JsonObject
        check(!pruned.containsKey("title")) { "pruneNulls 后仍残留 title 键" }
        check(!pruned.containsKey("qi")) { "pruneNulls 后仍残留 qi 键" }
        check(pruned.containsKey("name")) { "pruneNulls 误删了正常字段 name" }
        line("    显式 null → 空串/缺省（不是字符串 \"null\"）· pruneNulls 正确")
    }

    // ── 十一 · 境界目录与寿元表必须同序 ──────────────────────────────
    line("\n[11] 境界目录与寿元表同序")
    run {
        checkEq(RealmCatalog.NAMES.size, Lifespan.CAP_BY_TIER.size, "境界数与寿元上限数")
        // 上限必须单调递增（否则高境界反而短命）
        for (i in 1 until Lifespan.CAP_BY_TIER.size) {
            require(Lifespan.CAP_BY_TIER[i] > Lifespan.CAP_BY_TIER[i - 1]) {
                "境界 $i 的寿元上限 ${Lifespan.CAP_BY_TIER[i]} 未高于 $i-1 档 ${Lifespan.CAP_BY_TIER[i - 1]}"
            }
            checks++
        }
        // 突破成本单调递增
        for (t in 1..RealmCatalog.maxTier - 1) {
            require(RealmCatalog.breakthroughCost(t) > RealmCatalog.breakthroughCost(t - 1)) {
                "境界 $t 的突破成本未递增"
            }
            checks++
        }
        // 成功率递减但有下限
        var prev = 1.0
        for (t in 0..RealmCatalog.maxTier - 1) {
            val r = RealmCatalog.baseSuccessRate(t)
            require(r < prev) { "境界 $t 突破成功率 ${r} 未低于上一档 $prev" }
            require(r >= 0.35) { "境界 $t 突破成功率 $r 低于下限 0.35" }
            prev = r
            checks += 2
        }
        checkEq(RealmCatalog.fullNameOf(1, 2), "筑基三层", "境界全称")
        line("    ${Lifespan.CAP_BY_TIER.size} 个境界：上限递增 · 成本递增 · 成功率递减且有下限")
    }

    // 创角流程与界面布局（分域独立文件 SmokeCreation.kt，这里只占一行调用）
    runCreationAndLayoutChecks(
        line = { line(it) },
        count = { n -> checks += n },
    )

    // ── 汇总 ────────────────────────────────────────────────────────
    line("\n" + "═".repeat(64))
    line("全部通过：$checks 项断言")
    line("═".repeat(64))

    val out = java.io.File("smoke-report.txt")
    out.writeText(report.toString(), Charsets.UTF_8)
    println("smoke: OK · $checks 项断言全过 · 详情见 ${out.name}")
}
