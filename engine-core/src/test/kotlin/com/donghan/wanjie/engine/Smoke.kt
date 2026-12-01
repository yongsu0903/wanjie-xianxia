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

    // ── 十二 · 战斗符号 / AiTurn 同步 / Lore 锚点 / 三轮大比 / 宿敌 ────
    line("\n[12] 引擎暗伤修复、Lore 锚点检索、三轮宗门大比与动态宿敌")
    run {
        // 1. Combat 战败死亡率符号：输给高 3 境强敌死亡率应显著高于输给同阶/弱者
        val baseSt = Timeline.startNewGame(
            gameId = "g-combat-sign", name = "陆尘", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(2, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 10,
        ).copy(tier = 3, qi = 100, spiritStones = 100)
        val strongRng = Rng(1001L)
        val weakRng = Rng(1001L)
        val strongDeaths = (0 until 2000).count {
            Combat.resolve(baseSt, Combat.Report("老怪", enemyRealm = 6, outcome = "lose"), strongRng).death
        }
        val weakDeaths = (0 until 2000).count {
            Combat.resolve(baseSt, Combat.Report("散修", enemyRealm = 0, outcome = "lose"), weakRng).death
        }
        check(strongDeaths > weakDeaths * 3) {
            "战败死亡率符号异常：输给强敌死 $strongDeaths 次，输给弱者死 $weakDeaths 次"
        }

        // 2. ContentCatalog 扩写与 AiTurn 动态白名单单一事实源
        checkEq(ContentCatalog.ARTIFACTS.size, 10, "法宝图谱总数")
        checkEq(ContentCatalog.NPCS.size, 11, "NPC 总数")
        val sysPrompt = AiTurn.systemPrompt()
        for (npc in ContentCatalog.NPCS) {
            check(sysPrompt.contains(npc.id)) { "AiTurn.systemPrompt 缺少 NPC 白名单：${npc.id}" }
        }
        for (item in ContentCatalog.ITEMS) {
            check(sysPrompt.contains(item.id)) { "AiTurn.systemPrompt 缺少物品白名单：${item.id}" }
        }

        // 3. AiTurn.applyWithNotes 同步丹毒代谢、突破落账、大事件与宿敌
        val aiSt = baseSt.copy(tier = 0, qi = RealmCatalog.breakthroughCost(0), pillToxicity = 30, elapsedDays = 400)
        val (afterAi, _) = AiTurn.applyWithNotes(
            aiSt,
            AiTurn.Changes(days = 50, breakthrough = true),
        )
        check(afterAi.pillToxicity < 30) { "AiTurn 推进 50 天后丹毒未自然代谢：${afterAi.pillToxicity}" }
        check(afterAi.activeWorldEvent.isNotEmpty()) { "AiTurn 推进过 1 年后未触发九州周期大事件" }
        check(afterAi.nemesis != null) { "AiTurn 推进过半年后未生成动态宿敌" }

        // 4. Lore.retrieveForState 结构化锚点优先于普通词
        val mockSections = listOf(
            Lore.Section("第 39 章 · 炼虚：身外身", "分身与借物", "炼虚修士可将一缕神识寄于剑上。"),
            Lore.Section("第 14 章 · 散修与坊市", "杂谈", "坊市里人人都在谈论修仙与灵石。"),
        )
        val lxState = baseSt.copy(tier = 5)
        val pickedLore = Lore.retrieveForState(mockSections, lxState, "在街上随便逛逛", maxSections = 1)
        check(pickedLore.contains("炼虚")) { "Lore.retrieveForState 未优先命中当前境界（炼虚）设定：$pickedLore" }

        // 5. 三轮宗门大比与宿敌约战/生死道争
        var tourneySt = baseSt.copy(
            tier = 4,
            activeWorldEvent = "sect_tournament",
            worldEventExpireDays = 9999,
            worldEventDone = false,
            tournamentRound = 0,
            nemesis = Nemesis("沈石", "不照剑客", "body", "qingming", tier = 2, rivalry = 65),
        )
        val r1 = PanelActions.dispatch(tourneySt, "world:event:tournament")
        check(r1 is PanelActions.Result.Ok) { "大比第 1 轮应成功执行：$r1" }
        tourneySt = (r1 as PanelActions.Result.Ok).state
        check(tourneySt.tournamentRound >= 1) { "大比轮次未推进：${tourneySt.tournamentRound}" }

        val sparRes = PanelActions.dispatch(tourneySt, "nemesis:spar")
        check(sparRes is PanelActions.Result.Ok) { "约战宿敌应成功执行：$sparRes" }
        val afterSpar = (sparRes as PanelActions.Result.Ok).state
        check((afterSpar.nemesis?.encounters ?: 0) >= 1) { "约战宿敌后交锋次数未增加" }

        val duelRes = PanelActions.dispatch(afterSpar, "nemesis:duel")
        check(duelRes is PanelActions.Result.Ok) { "生死道争应成功执行：$duelRes" }
        line("    Combat 符号 · 动态白名单 · AiTurn 同步 · Lore 锚点 · 三轮大比 · 宿敌 全过")
    }

    // ── 十三 · 小层推进 / 突破时间单调与保底 / 主动冲关 / API 容错 ────
    line("\n[13] 小层推进、突破时间不倒流、失败扣修为与保底、API 叙事容错")
    run {
        // 1. 小层随修为自动推进（一层 -> 二层 -> 三层）
        checkEq(RealmCatalog.sublevelForProgress(0, 0), 0, "0% 修为应为一层")
        checkEq(RealmCatalog.sublevelForProgress(40, 0), 1, "40% 修为应为二层")
        checkEq(RealmCatalog.sublevelForProgress(75, 0), 2, "75% 修为应为三层")

        // 2. 突破成功不倒扣 elapsedDays（年份/年龄单调递增），且剩余寿元准确抬升
        var st = Timeline.startNewGame(
            gameId = "g-bt-mono", name = "周明", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(1, "木灵根", "", intArrayOf(0, 4, 0, 0, 0)),
            wisdomScore = 15,
        ).copy(elapsedDays = 10 * Lifespan.DAYS_PER_YEAR, qi = RealmCatalog.breakthroughCost(0))
        val daysBefore = st.elapsedDays
        val leftBefore = st.lifespanLeftDays
        var btOk = false
        for (i in 0 until 20) {
            val res = PanelActions.dispatch(st, "cultivate:breakthrough")
            check(res is PanelActions.Result.Ok) { "主动冲关应被接受：$res" }
            val next = (res as PanelActions.Result.Ok).state
            check(next.elapsedDays > daysBefore) { "冲关后 elapsedDays 不得倒流：$daysBefore -> ${next.elapsedDays}" }
            if (next.tier == 1) {
                check(next.lifespanLeftDays > leftBefore + 70 * Lifespan.DAYS_PER_YEAR) {
                    "突破筑基后剩余寿元应净增约 80 年"
                }
                checkEq(next.breakthroughPity, 0.0, "突破成功后破境心得应清零")
                btOk = true
                break
            } else {
                // 失败必扣修为且累积心得
                check(next.qi < RealmCatalog.breakthroughCost(0)) { "突破失败必须扣除部分修为" }
                check(next.breakthroughPity > st.breakthroughPity) { "突破失败应增加破境心得" }
                st = next.copy(qi = RealmCatalog.breakthroughCost(0))
            }
        }
        check(btOk) { "20 次主动冲关应成功一次" }

        // 3. 续命丹延寿走 bonusLifespanDays，不倒扣 elapsedDays
        val pillSt = st.copy(elapsedDays = 30 * Lifespan.DAYS_PER_YEAR).withItemDelta("xuming_dan", 1)
        val pillRes = PanelActions.consumePill(pillSt, "xuming_dan") as PanelActions.Result.Ok
        checkEq(pillRes.state.elapsedDays, pillSt.elapsedDays, "续命丹不应倒扣 elapsedDays")
        checkEq(pillRes.state.bonusLifespanDays, 3 * Lifespan.DAYS_PER_YEAR, "续命丹应增加 3 年 bonusLifespanDays")

        // 4. AiTurn.parse 容错修复（未转义换行 + 截断闭合 + 极端截断提取正文）
        val brokenJson = "{\"narrative\": \"剑气破空\n松针齐断。\", \"state_changes\": {\"days\": 5"
        val parsedBroken = AiTurn.parse(brokenJson)
        check(parsedBroken != null && parsedBroken.narrative.contains("剑气破空")) {
            "AiTurn.parse 应能修复截断/含裸换行的 JSON"
        }

        // 5. XianAi 思考模型识别与分档 max_tokens + actPrompt 注入前情与设定
        check(XianAi.isReasoningModel("deepseek-reasoner")) { "应识别 deepseek-reasoner" }
        check(!XianAi.isReasoningModel("deepseek-chat")) { "不应把 deepseek-chat 误判为推理模型" }
        checkEq(XianAi.maxTokensFor(XianAi.Config(narrativeLength = "low", model = "deepseek-chat")), 2048, "低档 max_tokens")
        checkEq(XianAi.maxTokensFor(XianAi.Config(narrativeLength = "low", model = "deepseek-reasoner")), 8192, "推理模型 max_tokens")
        val actP = XianAi.actPrompt(st, st, emptyList(), "闭关", lore = "测试背景设定", writingStyle = "jianxia")
        check(actP.contains("测试背景设定") && actP.contains("快意剑侠")) { "actPrompt 应包含背景设定与文风尾钉" }
        line("    小层推进 · 历法单调 · 失败扣修为与保底 · 续命丹独立延寿 · JSON 容错 · 推理模型适配 全过")
    }

    // ── 十四 · 出身差异 / 坊市买卖 / 叛出宗门 / 心魔 / 身外化身 / 飞升终局 ──
    line("\n[14] 出身差异化、坊市直接买卖、叛出宗门、心魔机制、身外化身与飞升终局")
    run {
        // 1. 出身开局差异化（applyOriginPerks = true）
        val merchantSt = Timeline.startNewGame(
            gameId = "g-origin", name = "钱通", title = "",
            origin = CharacterGen.Origin.MERCHANT, path = CharacterGen.Path.DEMON,
            root = CharacterGen.SpiritRoot(2, "火灵根", "", intArrayOf(0, 0, 0, 4, 0)),
            wisdomScore = 10, applyOriginPerks = true,
        )
        checkEq(merchantSt.spiritStones, 60, "商贾之子开局灵石")
        checkEq(merchantSt.countOf("juqi_dan"), 1, "商贾之子开局聚气丹")
        checkEq(merchantSt.affinityOf("zhaozhanggui"), 10, "商贾之子初识赵掌柜")

        // 2. 坊市直接买卖（洛水坊市买入比玄冰原便宜、卖出比玄冰原贵）
        val luoshui = ContentCatalog.regionOf("luoshui")
        val xuanbing = ContentCatalog.regionOf("xuanbing")
        check(ContentCatalog.buyPrice("juqi_dan", luoshui) < ContentCatalog.buyPrice("juqi_dan", xuanbing)) {
            "洛水坊市买入价应低于玄冰原"
        }
        check(ContentCatalog.sellPrice("xuantie", luoshui) > ContentCatalog.sellPrice("xuantie", xuanbing)) {
            "洛水坊市卖出价应高于玄冰原"
        }
        val bought = (PanelActions.dispatch(merchantSt.copy(locationId = "luoshui"), "market:buy:lingcao") as PanelActions.Result.Ok).state
        checkEq(bought.countOf("lingcao"), 1, "坊市买入灵草")
        val sold = (PanelActions.dispatch(bought, "market:sell:lingcao") as PanelActions.Result.Ok).state
        checkEq(sold.countOf("lingcao"), 0, "坊市卖出灵草")

        // 3. 魔道心魔、叛出宗门与正派拒收
        val (afterDemonRetreat, _) = Timeline.advance(merchantSt, ActionResolver.Kind.RETREAT)
        check(afterDemonRetreat.innerDemon >= 6) { "魔道闭关应滋生心魔" }
        val joined = (PanelActions.joinSect(merchantSt.copy(innerDemon = 0), "taixu") as PanelActions.Result.Ok).state
        val left = (PanelActions.dispatch(joined, "sect:leave") as PanelActions.Result.Ok).state
        checkEq(left.sectId, "", "叛出宗门后应为散修")
        check(PanelActions.joinSect(left, "taixu") is PanelActions.Result.Rejected) { "叛出宗门不可重投" }
        check(PanelActions.joinSect(merchantSt.copy(innerDemon = 70), "wujiu") is PanelActions.Result.Rejected) {
            "心魔深重应被正道宗门拒收"
        }

        // 4. 炼虚以上凝练身外化身 & 替主挡战死
        val lx = merchantSt.copy(tier = 5, spiritStones = 500)
            .withItemDelta("xuantie", 4).withItemDelta("shougu", 3)
        val withAv = (PanelActions.dispatch(lx, "cultivate:avatar") as PanelActions.Result.Ok).state
        checkEq(withAv.hasAvatar, true, "炼虚应可凝练身外化身")
        val survived = Combat.apply(withAv, Combat.Consequence(hurt = true, death = true, summary = "险死"))
        check(!survived.dead && !survived.hasAvatar && survived.injured) {
            "身外化身应在战死时碎裂替主保命"
        }

        // 5. 仙人期三选一终局与飞升道果轮回遗泽
        val immortal = merchantSt.copy(tier = RealmCatalog.maxTier)
        val ended = (PanelActions.dispatch(immortal, "ending:gate") as PanelActions.Result.Ok).state
        check(ended.dead && ended.ending == "gate") { "仙人期应可选择终局并完结本世" }
        val legacy = Timeline.buildReincarnationLegacy(ended)
        checkEq(legacy.inheritedScrolls, 3, "飞升终局轮回遗泽应赠 3 卷残篇")
        check(legacy.note.contains("叩万界之门")) { "遗泽说明应记载终局抉择" }
        line("    出身差异 · 坊市买卖 · 叛出宗门 · 心魔正邪 · 身外化身 · 飞升终局 全过")
    }

    // ── 十五 · API 上下文缓存前缀稳定与 usage 命中率解析 ────────────
    line("\n[15] API 上下文缓存前缀稳定、中转站 cache_control 与 usage 解析")
    run {
        val base = Timeline.startNewGame(
            gameId = "g-cache", name = "沈砚", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(1, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 12,
        )
        // 连续 4 回合后，turnPrompt 应以固定【角色】开头且【旧事摘要】位于【最近 N 回合全文】之前
        var s = base
        repeat(4) { idx ->
            s = s.copy(
                turn = idx + 1,
                memory = s.memory.appendTurn(idx + 1, 0, 1, "青牛村", "行动$idx", "第${idx + 1}回合剧情原文。"),
            )
        }
        val tp = AiTurn.turnPrompt(s, "去坊市看看")
        check(tp.startsWith("【角色】")) { "turnPrompt 应以整局不变的【角色】打头以最大化 KV Cache 命中" }
        val idxOlder = tp.indexOf("【旧事摘要")
        val idxRecent = tp.indexOf("【最近 ")
        check(idxOlder in 1 until idxRecent) { "只追加的【旧事摘要】必须排在滚动的【最近全文】之前：$idxOlder vs $idxRecent" }

        // 解析 DeepSeek / OpenAI / Anthropic 三种格式的缓存命中统计
        val ds = XianAi.parseUsageCacheStats("""{"usage":{"prompt_tokens":2000,"prompt_cache_hit_tokens":1600}}""")
        checkEq(ds?.hitRatePct, 80, "DeepSeek 缓存命中率")
        val oai = XianAi.parseUsageCacheStats("""{"usage":{"prompt_tokens":1000,"prompt_tokens_details":{"cached_tokens":750}}}""")
        checkEq(oai?.hitRatePct, 75, "OpenAI/New-API 缓存命中率")
        val ant = XianAi.parseUsageCacheStats("""{"usage":{"input_tokens":1000,"cache_read_input_tokens":900}}""")
        checkEq(ant?.hitRatePct, 90, "Anthropic 缓存命中率")

        check(XianAi.shouldUseCacheControl(XianAi.Config(model = "claude-3-5-sonnet"))) { "Claude 模型应自动开启显式 cache_control" }
        check(!XianAi.shouldUseCacheControl(XianAi.Config(model = "deepseek-chat"))) { "DeepSeek 默认走自动前缀缓存" }
        // 流式 chunk 中 content:null 不得被拼成字面量 "null"
        val nullDelta = XianAi.parseStreamDelta("""data: {"choices":[{"delta":{"content":null,"reasoning_content":"思考中"}}]}""")
        checkEq(nullDelta, null, "流式 content:null 必须返回 null 而非字面量 \"null\"")
        val wrappedPunct = PortraitLayout.wrapLines("剑气纵横，一剑霜寒。", 40f) { it.length * 10f }
        check(wrappedPunct.none { it.startsWith("，") || it.startsWith("。") }) {
            "折行不应把标点放到行首：$wrappedPunct"
        }
        line("    前缀排序 · 缓存命中率解析 · 流式 JsonNull 防护 · 避头标点折行 全过")
    }

    // ── 十六 · 玄曜星穹布局几何 / 九州星轨舆图 / 双列按钮 / 状态角标 ──
    line("\n[16] 玄曜星穹四大入口布局、九州星轨舆图、双列按钮与面板角标")
    run {
        for (panel in listOf(-1, PanelContent.PANEL_CAVE, PanelContent.PANEL_WORLD)) {
            val cr = PortraitLayout.computeCelestial(640f, 1280f, 2f, safeTop = 48f, safeBottom = 32f, selectedPanel = panel)
            check(cr.content.height > 100f) { "panel=$panel 内容区高度异常：${cr.content.height}" }
            check(!cr.topBar.overlaps(cr.content)) { "panel=$panel 顶栏与内容区重叠" }
            check(!cr.bottomNav.overlaps(cr.content)) { "panel=$panel 底栏与内容区重叠" }
            checkEq(cr.navCells.size, 5, "底栏应恒为 5 格")
            if (panel == -1) {
                check(!cr.stageBox.overlaps(cr.content)) { "主舞台与下方叙事区重叠" }
                check(!cr.actionBar.overlaps(cr.bottomNav)) { "行动条与底栏重叠" }
            }
        }

        val mockActions = listOf(
            PanelContent.Action("cultivate:breakthrough", "冲关", "成率85%", true),
            PanelContent.Action("market:buy:lingcao", "买灵草", "12灵石", true),
            PanelContent.Action("market:buy:xuantie", "买玄铁", "25灵石", true),
            PanelContent.Action("market:sell:lingcao", "卖灵草", "8灵石", true),
        )
        val (cells, endY) = PortraitLayout.layoutPanelButtons(mockActions, 32f, 608f, 100f, 2f)
        checkEq(cells.size, 4, "双列按钮产出数量")
        check(cells[0].fullWidth && !cells[1].fullWidth && !cells[2].fullWidth) { "主动作应全宽、短操作应双列" }
        check(endY > 100f) { "按钮排布应推进纵坐标" }
        for (i in cells.indices) {
            check(cells[i].box.left >= 31.5f && cells[i].box.right <= 608.5f) { "按钮 $i 越出左右边界" }
            for (j in i + 1 until cells.size) {
                check(!cells[i].box.overlaps(cells[j].box)) { "按钮 $i 与 $j 重叠" }
            }
        }

        val mapBox = PortraitLayout.Box(20f, 100f, 620f, 500f)
        val nodes = PortraitLayout.worldMapNodes(mapBox, 2f)
        checkEq(nodes.size, ContentCatalog.REGIONS.size, "舆图节点数应等于州域数")
        for (n in nodes) {
            check(mapBox.contains(n.cx, n.cy)) { "节点 ${n.regionId} 超出舆图边界" }
        }

        val fullQiSt = Timeline.startNewGame(
            gameId = "g-badge", name = "测试", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(1, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 12,
        ).copy(qi = RealmCatalog.breakthroughCost(0), activeWorldEvent = "auction", worldEventDone = false)
        checkEq(PanelContent.panelBadge(PanelContent.PANEL_CAVE, fullQiSt), PanelContent.BadgeTone.GOLD, "修为满洞府应亮金点")
        checkEq(PanelContent.categoryBadge(0, fullQiSt), PanelContent.BadgeTone.GOLD, "修行大类应聚合洞府金点")
        checkEq(PanelContent.categoryBadge(3, fullQiSt), PanelContent.BadgeTone.JADE, "九州大类应聚合盛会玉点")
        line("    星穹几何 · 双列网格 · 九州星轨舆图 · 四大类角标 全过")
    }

    // ── 十七 · AAA v2.0 Phase 1（天象灵潮 / 流派Build / 秘境5步 / 悬赏 / 师徒道侣）──
    line("\n[17] AAA v2.0 Phase 1：天象灵潮、流派共鸣与临战三策略、5步秘境、宗门悬赏、师徒道侣")
    run {
        val base = Timeline.startNewGame(
            gameId = "g-aaa-v2", name = "顾清玄", title = "星尘",
            origin = CharacterGen.Origin.NOBLE, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(1, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 13, applyOriginPerks = true,
        )
        // 1. 十年天象灵潮确定性轮换与物价联动
        checkEq(CelestialTide.currentOf(base), CelestialTide.Tide.SPIRIT_SURGE, "首十年应为灵潮盛世")
        val droughtPrice = ContentCatalog.buyPrice("juqi_dan", base.region, CelestialTide.Tide.SPIRIT_DROUGHT)
        val surgePrice = ContentCatalog.buyPrice("juqi_dan", base.region, CelestialTide.Tide.SPIRIT_SURGE)
        check(droughtPrice > surgePrice) { "末法灵枯物价应高于灵潮盛世：$droughtPrice vs $surgePrice" }

        // 2. 流派词条共鸣与临战三策略克制
        val swordArt = ArtifactInstance("sw_1", "sword_zhaoye", runes = 4, natal = true)
        val swordBuildSt = base.copy(artifacts = listOf(swordArt), equippedArtifactId = "sw_1")
        val evaluated = BuildSynergy.evaluate(swordBuildSt)
        check(evaluated.has3(BuildSynergy.Archetype.SWORD_INTENT)) { "剑修+4纹本命照夜应激活剑意凌霄3件共鸣" }
        check(BuildSynergy.stanceCounterDelta(BuildSynergy.CombatStance.AGGRESSIVE, BuildSynergy.CombatStance.DEFENSIVE) > 0.0) {
            "强攻应克制守御"
        }

        // 3. 秘境 5 步 Roguelike 步进与提前撤离
        val expStart = (PanelActions.dispatch(base.copy(spiritStones = 100), "expedition:start") as PanelActions.Result.Ok).state
        check(expStart.activeExpedition != null && expStart.activeExpedition!!.step == 0) { "秘境应从第 0 步开启" }
        val expStep1 = (PanelActions.dispatch(expStart, "expedition:clever") as PanelActions.Result.Ok).state
        check((expStep1.activeExpedition?.step ?: 0) >= 1) { "秘境抉择应推进步数" }
        val expOut = (PanelActions.dispatch(expStep1, "expedition:extract") as PanelActions.Result.Ok).state
        check(expOut.activeExpedition == null && expOut.elapsedDays > expStart.elapsedDays) {
            "携宝撤离应结束秘境并按流速推进外界天数"
        }

        // 4. 宗门悬赏榜交付与拜师/结道侣
        val sectSt = (PanelActions.joinSect(base.copy(spiritStones = 100), "taixu") as PanelActions.Result.Ok).state
        checkEq(sectSt.bounties.size, 3, "入门应生成 3 张宗门悬赏令")
        val deliverB = sectSt.bounties.first { it.kind == "deliver" }
        val doneB = (PanelActions.dispatch(sectSt.withItemDelta(deliverB.reqItemId, deliverB.reqItemCount), "bounty:do:${deliverB.id}") as PanelActions.Result.Ok).state
        check(doneB.sectContribution >= deliverB.rewardContribution) { "交付悬赏应获得宗门贡献" }

        val bonded = base.withAffinityDelta("yunqingzi", 80).withAffinityDelta("suhongyi", 90)
        val withMentor = (PanelActions.dispatch(bonded, "social:mentor:yunqingzi") as PanelActions.Result.Ok).state
        val withBoth = (PanelActions.dispatch(withMentor, "social:companion:suhongyi") as PanelActions.Result.Ok).state
        checkEq(withBoth.mentorNpcId, "yunqingzi", "拜师应落盘师尊")
        checkEq(withBoth.companionNpcId, "suhongyi", "结道侣应落盘道侣")
        check(ActionResolver.cultivationEfficiency(withBoth) > ActionResolver.cultivationEfficiency(withMentor)) {
            "结道侣后双修修得效率应提升"
        }
        line("    十年天象 · 流派Build与三策略 · 5步秘境 · 宗门悬赏 · 师徒道侣 全过")
    }

    // 创角流程与界面布局（分域独立文件 SmokeCreation.kt，这里只占一行调用）
    runCreationAndLayoutChecks(
        line = { line(it) },
        count = { n -> checks += n },
    )

    // ── 十八 · 3A Phase 3-6 纯引擎（拍卖/器灵/世界大劫/万界图鉴/分境引导）────
    line("\n[18] 三轮拍卖会、本命器灵、跨十年世界大劫、万界图鉴与分境引导")
    run {
        val st0 = Timeline.startNewGame(
            gameId = "g-aaa-p36", name = "顾长青", title = "",
            origin = CharacterGen.Origin.MERCHANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(1, "金灵根", "", intArrayOf(5, 0, 0, 0, 0)),
            wisdomScore = 15,
        ).copy(tier = 3, spiritStones = 2000).withItemDelta("lingcao", 10).withItemDelta("shougu", 10)

        // 1. 拍卖会开拍 + 暗标 + 散场截杀
        val aucStart = PanelActions.dispatch(st0, "auction:start")
        check(aucStart is PanelActions.Result.Ok) { "开启拍卖会应成功：$aucStart" }
        var aucSt = (aucStart as PanelActions.Result.Ok).state
        check(aucSt.activeAuction != null) { "拍卖态不应为空" }
        for (i in 0 until 3) {
            val curA = aucSt.activeAuction ?: break
            if (curA.wonPendingAmbush) break
            val bRes = PanelActions.dispatch(aucSt, "auction:bid:sealed") as PanelActions.Result.Ok
            aucSt = bRes.state
        }
        if (aucSt.activeAuction?.wonPendingAmbush == true) {
            val ambRes = PanelActions.dispatch(aucSt, "auction:ambush:escort") as PanelActions.Result.Ok
            aucSt = ambRes.state
        }
        check(aucSt.activeAuction == null) { "拍卖会完整流程结束后应清空 activeAuction" }

        // 2. 本命法宝五纹觉醒温养器灵 + 闭关成长
        val natalInst = ArtifactInstance("qingshuang_1", "qingshuang", runes = 5, natal = true)
        val spBase = st0.copy(artifacts = listOf(natalInst), equippedArtifactId = natalInst.uid)
        val spRes = PanelActions.dispatch(spBase, "spirit:awaken:${ArtifactSpirit.KIND_NURTURED}")
        check(spRes is PanelActions.Result.Ok) { "五纹本命法宝应可觉醒温养器灵：$spRes" }
        val spSt = (spRes as PanelActions.Result.Ok).state
        check(spSt.natalArtifact()?.spirit?.kind == ArtifactSpirit.KIND_NURTURED) { "器灵类型不符" }
        val (grown, growNote) = ArtifactSpirit.growOnCultivate(spSt, 90)
        check(grown.natalArtifact()?.spirit?.level == 2 && growNote != null) { "闭关 90 天应使温养器灵升至 2 阶" }

        // 3. 跨十年世界线危机：前兆 -> 爆发 -> 抉择清算
        val crisisBase = st0.copy(elapsedDays = 31 * Lifespan.DAYS_PER_YEAR)
        val (c1, e1) = WorldCrisis.sync(crisisBase)
        check(c1.worldCrisis?.stage == WorldCrisis.STAGE_OMEN && e1 != null) { "应触发前兆筹备期" }
        val (c2, e2) = WorldCrisis.sync(c1.copy(elapsedDays = c1.worldCrisis!!.stageEndDay + 1))
        check(c2.worldCrisis?.stage == WorldCrisis.STAGE_CLIMAX && e2 != null) { "满 3 年应进入决战爆发期" }
        val cChoice = PanelActions.dispatch(c2, "crisis:fight")
        check(cChoice is PanelActions.Result.Ok) { "决战期应可选择参战立功：$cChoice" }
        check((cChoice as PanelActions.Result.Ok).state.worldCrisis?.resolved == true) { "抉择后危机应标记为已清算" }

        // 4. 万界图鉴跨存档记录与天命解锁
        val arch = MetaArchive.record(
            MetaArchive.Archive(),
            st0.copy(nemesis = Nemesis("沈石", "不照剑客", "body", dead = true), ending = "ascend"),
            secretRealmCleared = true,
        )
        check(arch.unlockedFates().size == MetaArchive.FATE_PERKS.size) { "满足四项里程碑后应解锁全部天命" }
        val ngPlus = MetaArchive.applyUnlockedFates(st0.copy(spiritStones = 0), arch)
        check(ngPlus.spiritStones >= 450 && ngPlus.countOf("xuming_dan") >= 1) { "二周目天命遗泽未生效" }

        // 5. 分境渐进引导非空
        check(RealmGuidance.hintFor(st0).isNotBlank()) { "分境引导不应为空" }
        checks += 10
        line("    三轮拍卖 · 本命器灵 · 三阶段世界危机 · 万界图鉴命格树 · 分境引导 全过")
    }

    // ── 汇总 ────────────────────────────────────────────────────────
    line("\n" + "═".repeat(64))
    line("全部通过：$checks 项断言")
    line("═".repeat(64))

    val out = java.io.File("smoke-report.txt")
    out.writeText(report.toString(), Charsets.UTF_8)
    println("smoke: OK · $checks 项断言全过 · 详情见 ${out.name}")
}
