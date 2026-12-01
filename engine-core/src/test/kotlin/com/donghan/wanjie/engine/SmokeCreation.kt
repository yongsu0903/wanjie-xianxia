package com.donghan.wanjie.engine

/**
 * 创角流程与布局自检。
 *
 * 分域独立文件（Smoke.kt 只加一行调用）——多人并行时改同一个文件必然互相覆盖。
 *
 * 这里验的都是**纯逻辑**：无设备也能真跑。
 * 绘制手感（按钮质感、动画节奏）不在本文件的覆盖范围内，那只能真机看。
 */
fun runCreationAndLayoutChecks(line: (String) -> Unit, count: (Int) -> Unit) {

    // ── 一 · 创角步骤门禁 ────────────────────────────────────────────
    line("\n[12] 创角五步门禁")
    run {
        val f = CreationFlow("g-flow")
        require(f.step == CreationFlow.Step.ORIGIN) { "初始应在第一步（出身）" }
        count(1)

        // 未选出身不能前进
        require(!f.canAdvance()) { "未选出身时不应能前进" }
        count(1)
        f.pickOrigin(CharacterGen.Origin.PEASANT)
        require(f.canAdvance()) { "选了出身应能前进" }
        count(1)
        require(f.advance()) { "advance 应成功" }
        require(f.step == CreationFlow.Step.ROOT) { "应进入第二步（灵根）" }
        count(2)

        // ── 灵根：三条路线的按钮门禁（原型踩过的 bug）──
        require(!f.canStartRitual()) { "未选路线时引气按钮应禁用" }
        count(1)

        f.pickRootMode(CharacterGen.RootMode.FATE)
        require(f.canStartRitual()) { "顺天应命选好后应能引气（原型的「没反应」bug 就在这条）" }
        count(1)
        require(f.ritualButtonLabel() == "引 气 入 体") { "顺天的按钮文案，实际「${f.ritualButtonLabel()}」" }
        count(1)

        f.pickRootMode(CharacterGen.RootMode.DEFY)
        require(f.canStartRitual()) { "逆天强引选好后应能引气" }
        count(1)
        require(f.ritualButtonLabel() == "逆 天 强 引") { "逆天的按钮文案，实际「${f.ritualButtonLabel()}」" }
        count(1)

        f.pickRootMode(CharacterGen.RootMode.ATTUNE)
        require(!f.canStartRitual()) { "专精一属未选属性时应禁用" }
        count(1)
        f.pickElement("火")
        require(f.canStartRitual()) { "专精一属选了属性后应能引气" }
        count(1)
        require(f.ritualButtonLabel() == "专 精 引 气") { "专精的按钮文案，实际「${f.ritualButtonLabel()}」" }
        count(1)
        line("    三条路线的按钮门禁与文案全部正确（原型「逆天强引没反应」的回归测试）")

        // 切换路线必须清掉已选属性
        f.pickRootMode(CharacterGen.RootMode.FATE)
        require(f.forcedElement == null) { "切换路线后应清掉已选属性，实际仍为 ${f.forcedElement}" }
        count(1)

        // 引气
        val r = f.startRitual()
        require(r != null) { "引气应返回灵根" }
        require(f.canAdvance()) { "测出灵根后应能前进" }
        count(2)
        line("    切换路线清空旧属性 · 引气产出灵根")

        // 再引一次只能用一次
        require(f.canRetryRoot()) { "刚测完应能再引一次" }
        count(1)
        require(f.retryRoot() != null) { "第一次再引应成功" }
        require(!f.canRetryRoot()) { "再引一次用掉后应不可用" }
        require(f.retryRoot() == null) { "第二次再引必须返回 null（只能用一次）" }
        count(4)
        line("    再引一次：用掉即失效")
    }

    // ── 二 · 逆天强引的寿元代价 ──────────────────────────────────────
    line("\n[13] 逆天强引寿元代价（每次引气都付，含再引）")
    run {
        val f = CreationFlow("g-cost")
        f.pickOrigin(CharacterGen.Origin.ORPHAN)
        f.advance()
        f.pickRootMode(CharacterGen.RootMode.DEFY)

        require(f.lifespanCostYears == 0) { "还没引气不应扣寿元" }
        f.startRitual()
        require(f.lifespanCostYears == 15) { "引一次应扣 15 年，实际 ${f.lifespanCostYears}" }
        count(2)
        f.retryRoot()
        require(f.lifespanCostYears == 30) { "再引一次应再扣 15 年（共 30），实际 ${f.lifespanCostYears}" }
        count(1)
        line("    引一次 −15 年 · 再引一次 −15 年（共 −30 年）")

        // 顺天应命不该扣
        val g = CreationFlow("g-cost2")
        g.pickOrigin(CharacterGen.Origin.ORPHAN)
        g.advance()
        g.pickRootMode(CharacterGen.RootMode.FATE)
        g.startRitual()
        g.retryRoot()
        require(g.lifespanCostYears == 0) { "顺天应命不应扣寿元，实际 ${g.lifespanCostYears}" }
        count(1)
        line("    顺天应命不扣寿元")
    }

    // ── 三 · 悟性五问与重答 ──────────────────────────────────────────
    line("\n[14] 悟性五问与重答（仅一次）")
    run {
        val f = CreationFlow("g-wisdom")
        f.pickOrigin(CharacterGen.Origin.NOBLE)
        f.advance()
        f.pickRootMode(CharacterGen.RootMode.FATE)
        f.startRitual()
        f.advance()
        require(f.step == CreationFlow.Step.WISDOM) { "应进入第三步（悟性），实际 ${f.step}" }
        count(1)

        // 未作答不能下一问
        require(!f.canGoNextQuestion()) { "未作答不应能进入下一问" }
        count(1)

        // 全选最优 → 天纵
        repeat(5) { i ->
            f.answer(3)
            if (i < 4) {
                require(f.canGoNextQuestion()) { "第 $i 问答完应能下一问" }
                f.nextQuestion()
            }
        }
        require(f.allAnswered()) { "五问应全部作答" }
        count(1)
        val tier = f.settleWisdom()
        require(tier == 0) { "全选最优应为天纵（0 档），实际 $tier" }
        count(1)
        require(f.canAdvance()) { "结算悟性后应能前进" }
        count(1)
        line("    五问作答流程 · 全选最优 → 天纵")

        // 重答只能用一次
        require(f.canRetryQuestion()) { "刚结算应能重答" }
        f.retryQuestion(2)
        require(f.answers[2] == null) { "重答的第 2 问应被清空" }
        require(f.wisdomTier == null) { "重答后悟性结算应作废" }
        require(f.currentQuestion == 2) { "应跳回第 2 问，实际 ${f.currentQuestion}" }
        require(!f.canRetryQuestion()) { "重答用掉后应不可用" }
        count(5)

        // 重答成最差 → 愚钝
        f.answer(0)
        while (f.canGoNextQuestion()) f.nextQuestion()
        val tier2 = f.settleWisdom()
        require(tier2 == CharacterGen.wisdomTier(CharacterGen.wisdomScore(listOf(3, 3, 0, 3, 3)))) {
            "重答后悟性档位应随之重算，实际 $tier2"
        }
        count(1)
        line("    重答清空该问 · 结算作废 · 只能用一次")
    }

    // ── 四 · 五步走完产出 RunState ───────────────────────────────────
    line("\n[15] 五步走完产出 RunState")
    run {
        val f = CreationFlow("g-full")
        f.pickOrigin(CharacterGen.Origin.MERCHANT)
        f.advance()
        f.pickRootMode(CharacterGen.RootMode.ATTUNE)
        f.pickElement("水")
        f.startRitual()
        f.advance()
        repeat(5) { i ->
            f.answer(2)
            if (i < 4) f.nextQuestion()
        }
        f.settleWisdom()
        f.acceptWisdom()
        f.advance()
        require(f.step == CreationFlow.Step.PATH) { "应进入道途，实际 ${f.step}" }
        f.pickPath(CharacterGen.Path.PILL)
        f.advance()
        require(f.step == CreationFlow.Step.NAME) { "应进入定名，实际 ${f.step}" }
        count(3)

        // 名字不足两字不能完成
        f.setName("甲")
        require(!f.canAdvance()) { "单字名不应能前进" }
        require(f.finish() == null) { "单字名不应能收束出 RunState" }
        count(2)

        f.setName("沈砚")
        f.setTitle("无咎")
        require(f.canAdvance()) { "两字名应能前进" }
        val st = f.finish()
        require(st != null) { "五步就绪后 finish 应成功" }
        require(st!!.name == "沈砚") { "姓名，实际 ${st.name}" }
        require(st.title == "无咎") { "道号，实际 ${st.title}" }
        require(st.originToken == "merchant") { "出身，实际 ${st.originToken}" }
        require(st.pathToken == "pill") { "道途，实际 ${st.pathToken}" }
        require(st.rootAttribute == "水灵根") { "专精水应得水灵根，实际 ${st.rootAttribute}" }
        count(6)
        line("    姓名/道号/出身/道途/灵根全部带入 RunState")

        // 逆天强引的寿元代价要落进 RunState
        val g = CreationFlow("g-full-defy")
        g.pickOrigin(CharacterGen.Origin.PEASANT)
        g.advance()
        g.pickRootMode(CharacterGen.RootMode.DEFY)
        g.startRitual()
        g.advance()
        repeat(5) { i ->
            g.answer(1)
            if (i < 4) g.nextQuestion()
        }
        g.settleWisdom(); g.acceptWisdom(); g.advance()
        g.pickPath(CharacterGen.Path.SWORD)
        g.advance()
        g.setName("叶凌霄")
        val s2 = g.finish()
        require(s2 != null) { "逆天路线也应能收束" }
        require(s2!!.elapsedDays == 0 && s2.bonusLifespanDays == -15 * Lifespan.DAYS_PER_YEAR) {
            "逆天强引应扣 15 年寿元上限且不虚增年龄，实际 elapsed=${s2.elapsedDays} bonus=${s2.bonusLifespanDays}"
        }
        count(1)
        line("    逆天强引的 −15 年确实扣减寿元上限（不虚增开局年龄）")
    }

    // ── 五 · 主界面布局几何 ─────────────────────────────────────────
    line("\n[16] 主界面布局几何（窄屏不溢出、区块不重叠）")
    run {
        val screens = listOf(
            Triple("320dp 小屏", 320f, 2.0f),
            Triple("360dp 常见", 360f, 3.0f),
            Triple("393dp Pixel", 393f, 2.75f),
            Triple("412dp 大屏", 412f, 2.625f),
        )
        for ((name, wdp, dens) in screens) {
            val W = wdp * dens
            val H = W * 16f / 9f // 竖屏近似
            val L = PortraitLayout.compute(W, H, dens)

            // 各区块必须在屏内
            for ((label, b) in listOf(
                "顶栏" to L.topBar, "导轨" to L.rail,
                "内容区" to L.content, "行动条" to L.actionBar,
            )) {
                require(b.left >= -0.5f && b.right <= W + 0.5f) {
                    "$name 的$label 横向越界：[${b.left}, ${b.right}] 超出 [0, $W]"
                }
                require(b.top >= -0.5f && b.bottom <= H + 0.5f) {
                    "$name 的$label 纵向越界：[${b.top}, ${b.bottom}] 超出 [0, $H]"
                }
                require(b.width > 0f && b.height > 0f) {
                    "$name 的$label 尺寸非正：${b.width}×${b.height}"
                }
                count(3)
            }

            // 内容区高度必须为正 —— 顶栏+行动条把屏吃光时这里会先炸
            require(L.content.height > dens * 200f) {
                "$name 的内容区只有 ${L.content.height / dens} dp 高，太窄（会被顶栏+行动条挤没）"
            }
            count(1)

            // 区块两两不重叠
            val boxes = listOf(L.topBar, L.rail, L.content, L.actionBar)
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    require(!boxes[i].overlaps(boxes[j])) {
                        "$name 的区块 $i 与 $j 重叠"
                    }
                    count(1)
                }
            }

            // 八格等分且都在导轨内
            require(L.railCells.size == PortraitLayout.PANELS.size) { "导轨格数应等于 PANELS" }
            count(1)
            L.railCells.forEachIndexed { i, c ->
                require(c.top >= L.rail.top - 0.5f && c.bottom <= L.rail.bottom + 0.5f) {
                    "$name 第 $i 格超出导轨"
                }
                require(c.width == L.rail.width) { "$name 第 $i 格宽度应等于导轨宽" }
                count(2)
            }
            // 相邻格不重叠
            for (i in 0 until L.railCells.size - 1) {
                require(!L.railCells[i].overlaps(L.railCells[i + 1])) { "$name 第 $i/$i+1 格重叠" }
                count(1)
            }

            // 寿元条必须在顶栏内，且不与修为条重叠
            require(L.topBar.let { t -> L.lifespanBar.top >= t.top && L.lifespanBar.bottom <= t.bottom }) {
                "$name 的寿元条跑到顶栏外了"
            }
            require(!L.qiBar.overlaps(L.lifespanBar)) { "$name 的修为条与寿元条重叠" }
            count(2)

            line("    %-12s %4.0f×%4.0f · 内容区 %5.0f×%5.0f · 导轨 %3.0f 宽"
                .format(name, W, H, L.content.width, L.content.height, L.rail.width))
        }

        // 安全区（刘海 + 手势条）不能让布局塌掉
        val W = 360f * 3f
        val H = W * 16f / 9f
        val safe = PortraitLayout.compute(W, H, 3f, safeTop = 90f, safeBottom = 60f)
        require(safe.topBar.top >= 90f) { "顶栏应避开刘海（top=${safe.topBar.top}）" }
        require(safe.actionBar.bottom <= H - 60f + 0.5f) { "行动条应避让手势条" }
        require(safe.content.height > 0f) { "考虑安全区后内容区不应塌陷" }
        count(3)
        line("    刘海 90px + 手势条 60px 时仍不塌陷")
    }

    // ── 六 · 叙事折行 ────────────────────────────────────────────────
    line("\n[17] 叙事折行")
    run {
        // 等宽假测量：每字 10px
        val measure = { s: String -> s.length * 10f }

        val lines = PortraitLayout.wrapLines("一二三四五六七八九十", 50f, measure)
        require(lines.isNotEmpty()) { "折行结果不应为空" }
        // 每行都不能超宽（这是折行的全部意义）
        lines.forEach { l ->
            require(measure(l) <= 50f) { "折行后仍超宽：'$l' 宽 ${measure(l)} > 50" }
            count(1)
        }
        require(lines.size >= 2) { "50px 宽放 100px 长的文字，应折成至少 2 行，实际 ${lines.size} 行" }
        count(1)
        // 折行不能丢字
        require(lines.joinToString("") == "一二三四五六七八九十") {
            "折行丢字或错序：$lines"
        }
        count(1)

        // 显式换行
        val multi = PortraitLayout.wrapLines("甲\n乙", 1000f, measure)
        require(multi.size == 2 && multi[0] == "甲" && multi[1] == "乙") {
            "显式换行未按行拆开：$multi"
        }
        count(1)
        line("    每行不超宽 · 不丢字 · 显式换行生效")
    }

    // ── 十八 · 创角界面的点按规则（answerAndAdvance）────────────────
    //
    // 这条规则原本只活在 CreationView 的 onCardTapped 里 —— 只有真机能验证。
    // 抽到 CreationFlow 之后可以在这里断言。测的是「界面点一下会发生什么」，
    // 所以每次调用都对应界面上的**一次点击**。
    line("\n[18] 创角界面点按规则（一次点击 = 一次 answerAndAdvance）")
    run {
        val f = CreationFlow("g-tap")
        f.pickOrigin(CharacterGen.Origin.ORPHAN)
        f.advance()
        f.pickRootMode(CharacterGen.RootMode.FATE)
        f.startRitual()
        f.advance()
        require(f.step == CreationFlow.Step.WISDOM) { "应进入悟性步，实际 ${f.step}" }

        // 第一问：点一下就作答，并自动跳到下一问
        val t0 = f.answerAndAdvance(2)
        require(t0 == null) { "五问没答完，不应结算，实际 $t0" }
        require(f.answers[0] == 2) { "第 0 问应记为选项 2，实际 ${f.answers[0]}" }
        require(f.currentQuestion == 1) { "应自动跳到第 1 问，实际 ${f.currentQuestion}" }
        count(3)

        // 无效选项下标：原地不动，不记答案
        val tBad = f.answerAndAdvance(99)
        require(tBad == null) { "无效选项不应结算" }
        require(f.answers[1] == null) { "无效选项不应写入答案，实际 ${f.answers[1]}" }
        require(f.currentQuestion == 1) { "无效选项不应换题，实际 ${f.currentQuestion}" }
        count(3)

        // 答完第 1、2 问
        f.answerAndAdvance(3)
        f.answerAndAdvance(3)
        require(f.currentQuestion == 3) { "应依次走到第 3 问，实际 ${f.currentQuestion}" }
        count(1)

        // 第 3 问答完应跳到第 4 问（最后一个未答）
        f.answerAndAdvance(1)
        require(f.currentQuestion == 4) { "应走到最后一问，实际 ${f.currentQuestion}" }
        count(1)

        // 最后一问答完 → 直接结算，返回档位
        val t = f.answerAndAdvance(3)
        require(t != null) { "五问答完应结算并返回档位" }
        require(f.wisdomTier == t) { "结算结果应写回 wisdomTier" }
        require(t == CharacterGen.wisdomTier(CharacterGen.wisdomScore(listOf(2, 3, 3, 1, 3)))) {
            "档位应与分值一致：选项 (2,3,3,1,3)，实际 $t"
        }
        count(3)
        line("    作答即跳下一问 · 无效下标原地不动 · 答满五问自动结算")

        // ── 重答后应能继续答完并重新结算 ──
        //
        // 注意：重答只造成**一个**空缺，答上就全满了 —— 所以这里走的是
        // 「直接结算」那条返回路径，**不经过** indexOfFirst 那一行。
        // 我曾以为界面旧逻辑在此有 bug 并「修」了它，实测是假的：
        // 两条写法在可达状态里完全等价（详见 answerAndAdvance 的注释）。
        require(f.canRetryQuestion()) { "刚结算应能重答" }
        f.retryQuestion(2)
        require(f.currentQuestion == 2) { "重答应跳回第 2 问，实际 ${f.currentQuestion}" }
        count(1)
        require(f.answers[2] == null) { "重答的第 2 问应被清空" }
        require(f.answers[3] == 1) { "重答不应影响其它各问，第 3 问实际 ${f.answers[3]}" }
        count(2)

        val t2 = f.answerAndAdvance(0)
        require(t2 != null) { "补上唯一空缺后应立刻重新结算" }
        require(f.allAnswered()) { "补答后五问应重新答满" }
        require(t2 == CharacterGen.wisdomTier(CharacterGen.wisdomScore(listOf(2, 3, 0, 1, 3)))) {
            "重答后的档位应按新答案重算，实际 $t2"
        }
        count(3)
        line("    重答改动生效 · 补答即重新结算")
    }

    // ── 十九 · answerAndAdvance 的跳题分支 ──────────────────────────
    //
    // ⚠ 这一节坦白记一笔：我原本想断言「跳到第一个未答」与「往后走一格」
    // 的差别，并为此写了一条用例。**那条用例抓不住任何东西** ——
    // 我把 product code 改成 `currentQuestion + 1` 再跑，18、19 两节全绿。
    //
    // 原因：界面可达的状态里，答案总是从左往右填满的，而 retryQuestion
    // 至多只造成**一个**空缺（答上就全满了，直接走结算分支）。
    // 所以那两个表达式在可达状态里完全等价 —— 这个分支根本没有第二种走法。
    //
    // 既然如此，这一节就只做它做得到的事：把**正常的逐问推进**钉住。
    // 记在这里而不是删掉，是因为「我写了一条抓不住 bug 的测试」这件事本身
    // 值得留在报告里 —— 项目里反复出现的就是这类「看起来在测、其实没测」。
    line("\n[19] answerAndAdvance 逐问推进（含无效选项）")
    run {
        val f = CreationFlow("g-jump")
        f.pickOrigin(CharacterGen.Origin.MERCHANT)
        f.advance()
        f.pickRootMode(CharacterGen.RootMode.FATE)
        f.startRitual()
        f.advance()
        require(f.step == CreationFlow.Step.WISDOM) { "应进入悟性步" }

        f.answerAndAdvance(1) // 答 0 → 跳到 1
        f.answerAndAdvance(2) // 答 1 → 跳到 2
        require(f.currentQuestion == 2) { "答完两问应停在第 2 问，实际 ${f.currentQuestion}" }
        require(f.answers[0] == 1 && f.answers[1] == 2) { "前两问应已作答：${f.answers}" }
        require(f.answers[2] == null) { "第 2 问应仍为空" }
        count(3)

        val t = f.answerAndAdvance(3)
        require(t == null) { "还有两问未答，不应结算" }
        require(f.currentQuestion == 3) { "应推进到第 3 问，实际 ${f.currentQuestion}" }
        count(2)

        // 负下标同样是无效选项，必须原地不动、不记答案
        val tBad = f.answerAndAdvance(-1)
        require(tBad == null) { "负下标不应结算" }
        require(f.currentQuestion == 3) { "负下标不应换题，实际 ${f.currentQuestion}" }
        require(f.answers[3] == null) { "负下标不应写入答案，实际 ${f.answers[3]}" }
        count(3)

        f.answerAndAdvance(0)
        require(f.currentQuestion == 4) { "应推进到第 4 问，实际 ${f.currentQuestion}" }
        require(f.answers[4] == null) { "第 4 问应仍为空" }
        count(2)

        val t3 = f.answerAndAdvance(2)
        require(t3 != null) { "答满应结算" }
        require(f.wisdomTier == t3) { "结算结果应写回" }
        require(t3 == CharacterGen.wisdomTier(CharacterGen.wisdomScore(listOf(1, 2, 3, 0, 2)))) {
            "档位应与 (1,2,3,0,2) 一致，实际 $t3"
        }
        count(3)
        line("    逐问推进 · 无效下标原地不动 · 答满即结算")
    }

    // ── 二十 · 行动条排布（横向不溢出）─────────────────────────────
    //
    // 四个行动格 + 一个按钮是**横着**排的，这一条在真机上最难发现：
    // 差 8px 溢出屏幕，肉眼看不出来，但按钮会被推出可点区域。
    // 所以拿最常见的几档屏幕宽度逐个断言。
    line("\n[20] 行动条排布：输入框 + 执行按钮 + 四个快捷格，各档屏幕都不溢出")
    run {
        // 宽度列表选的是真实机型：320（老窄屏）/ 360（最常见）/ 390 / 411 / 414
        val widths = listOf(320f, 360f, 390f, 411f, 414f)
        val densities = mapOf(320f to 2.0f, 360f to 3.0f, 390f to 2.75f, 411f to 2.625f, 414f to 3.0f)
        val barDp = 96f

        for (w in widths) {
            val d = densities.getValue(w)
            val screenW = w * d
            val bar = PortraitLayout.Box(0f, 1600f, screenW, 1600f + barDp * d)

            val L = PortraitLayout.actionBarLayout(bar, d, 4)

            require(L.cells.size == 4) { "${w}dp：应有 4 个快捷格，实际 ${L.cells.size}" }
            count(1)

            // 三样东西都必须在屏内
            val all = listOf("输入框" to L.input, "执行按钮" to L.execute) +
                L.cells.mapIndexed { i, c -> "第 $i 格" to c }
            for ((label, b) in all) {
                require(b.left >= -0.01f) { "${w}dp：$label 左边越界 ${b.left}" }
                require(b.right <= screenW + 0.01f) {
                    "${w}dp：$label 右边越界 ${b.right} > $screenW"
                }
                require(b.width > 0f && b.height > 0f) {
                    "${w}dp：$label 尺寸非正 ${b.width}×${b.height}"
                }
                count(3)
            }

            // 两两不重叠（输入框 / 执行按钮 / 四个格子）
            for (i in all.indices) {
                for (m in i + 1 until all.size) {
                    require(!all[i].second.overlaps(all[m].second)) {
                        "${w}dp：${all[i].first} 与 ${all[m].first} 重叠"
                    }
                    count(1)
                }
            }

            // 输入框必须比执行按钮宽 —— 否则玩家没地方打字
            require(L.input.width > L.execute.width) {
                "${w}dp：输入框（${L.input.width}）应比执行按钮（${L.execute.width}）宽"
            }
            count(1)

            // 上排在下排之上，且都在行动条内
            require(L.input.bottom <= L.cells.first().top) {
                "${w}dp：输入框应在快捷格之上"
            }
            require(L.input.top >= bar.top - 0.01f && L.cells.first().bottom <= bar.bottom + 0.01f) {
                "${w}dp：上下两排都必须落在行动条内"
            }
            count(2)
        }
        line("    320/360/390/411/414dp：输入框/按钮/四格全在屏内 · 互不重叠 · 输入框更宽")

        // ── 压缩：行动变多时先压格子，绝不把输入框或按钮挤出去 ──
        //
        // 实测：四个行动时格子在任何真机上都不会触发压缩（320dp 屏可用 292dp，
        // 4×42+3×4 = 180dp）。**六个也不够** —— 6×42+5×4 = 272dp 仍小于 292dp，
        // 第一次写这条断言时写的是 6，测试当场把我拦下了。
        // 真正触发压缩要到 8 个行动：8×42+7×4 = 364dp > 292dp。
        val crowded = PortraitLayout.actionBarLayout(
            PortraitLayout.Box(0f, 1600f, 320f * 2f, 1600f + barDp * 2f), 2f, actionCount = 8,
        )
        require(crowded.cells.size == 8) { "应有 8 个快捷格，实际 ${crowded.cells.size}" }
        require(crowded.cellWidthPx < 42f * 2f) {
            "8 个行动时格子应被压缩到 42dp 以下，实际 ${crowded.cellWidthPx / 2f}dp"
        }
        crowded.cells.forEachIndexed { i, c ->
            require(c.left >= -0.01f) { "8 格时第 $i 格左边越界" }
            require(c.right <= 320f * 2f + 0.01f) { "8 格时第 $i 格右边越界 ${c.right}" }
        }
        for (i in 0 until crowded.cells.lastIndex) {
            require(!crowded.cells[i].overlaps(crowded.cells[i + 1])) { "8 格时第 $i 格重叠" }
        }
        // 关键：压格子**不能**影响上排的输入框与执行按钮
        require(crowded.execute.right <= 320f * 2f + 0.01f) {
            "8 格时执行按钮右边越界 ${crowded.execute.right}"
        }
        require(crowded.input.right <= crowded.execute.left + 0.01f) {
            "8 格时输入框压到了执行按钮"
        }
        count(1 + 8 + 7 + 2)
        line("    行动变多时只压格子 · 输入框与执行按钮不受影响")

        // 正常四行动：同一密度下宽屏格子不该比窄屏窄
        val narrow320 = PortraitLayout.actionBarLayout(
            PortraitLayout.Box(0f, 0f, 320f * 2f, barDp * 2f), 2f, 4,
        )
        val wide414 = PortraitLayout.actionBarLayout(
            PortraitLayout.Box(0f, 0f, 414f * 2f, barDp * 2f), 2f, 4,
        )
        require(wide414.cellWidthPx >= narrow320.cellWidthPx) {
            "同一密度下，宽屏格子不应比窄屏窄（窄 ${narrow320.cellWidthPx} / 宽 ${wide414.cellWidthPx}）"
        }
        count(1)
        line("    宽屏格子不比窄屏窄")
    }

    // ── 二十一 · 存档删档的二次确认 ────────────────────────────────
    //
    // 误触删档不可逆 —— 这是整个工程里唯一「点错就没了」的操作。
    // 两个典型失效：第一次点就删了（丢档）、点了确认却不删（玩家以为删了）。
    // 两者都不会让编译失败，只有真机误触才发现，那时档已经没了。
    line("\n[21] 存档：删档必须点两次 · 自动存档不可删 · 确认态会转移")
    run {
        // 自动存档槽不提供删除
        require(!SaveDeleteGuard.canDelete(SaveStore.AUTO_SLOT, exists = true)) {
            "自动存档槽不应允许删除（它是兜底）"
        }
        val (a0, r0) = SaveDeleteGuard.tap(SaveStore.AUTO_SLOT, true, null)
        require(r0 == SaveDeleteGuard.Result.NOT_ALLOWED) { "自动存档槽删除应被拒，实际 $r0" }
        require(a0 == null) { "被拒时不应进入待确认态，实际 $a0" }
        count(3)

        // 空槽不提供删除
        require(!SaveDeleteGuard.canDelete(0, exists = false)) { "空槽不应允许删除" }
        val (a1, r1) = SaveDeleteGuard.tap(0, false, null)
        require(r1 == SaveDeleteGuard.Result.NOT_ALLOWED) { "空槽删除应被拒，实际 $r1" }
        require(a1 == null) { "空槽被拒时不应进入待确认，实际 $a1" }
        count(3)

        // 有档的普通槽：第一次点只是「待确认」，**绝不能删**
        val (a2, r2) = SaveDeleteGuard.tap(0, exists = true, armedSlot = null)
        require(r2 == SaveDeleteGuard.Result.ARMED) { "第一次点应为待确认，实际 $r2" }
        require(a2 == 0) { "待确认槽应为 0，实际 $a2" }
        count(2)

        // 同一个槽第二次点：才是真删
        val (a3, r3) = SaveDeleteGuard.tap(0, exists = true, armedSlot = a2)
        require(r3 == SaveDeleteGuard.Result.CONFIRMED) { "第二次点应确认为删除，实际 $r3" }
        require(a3 == null) { "删除确认后待确认态应清空，实际 $a3" }
        count(2)

        // 确认态会**转移**：点第 0 档进入待确认，再去点第 1 档，
        // 应当变成「第 1 档待确认」，而**不是**把第 0 档删掉
        val (a4, r4) = SaveDeleteGuard.tap(0, exists = true, armedSlot = null)
        require(a4 == 0 && r4 == SaveDeleteGuard.Result.ARMED) { "应先武装第 0 档" }
        val (a5, r5) = SaveDeleteGuard.tap(1, exists = true, armedSlot = a4)
        require(r5 == SaveDeleteGuard.Result.ARMED) {
            "点另一个槽应只是转移待确认态，不应删除，实际 $r5"
        }
        require(a5 == 1) { "待确认态应转移到第 1 档，实际 $a5" }
        count(3)

        // 转移之后回来点第 0 档：它已经不在待确认态，应重新武装而不是删除
        val (a6, r6) = SaveDeleteGuard.tap(0, exists = true, armedSlot = a5)
        require(r6 == SaveDeleteGuard.Result.ARMED) {
            "不在待确认态的槽，点击应重新武装而非删除，实际 $r6"
        }
        require(a6 == 0) { "待确认态应回到第 0 档，实际 $a6" }
        count(2)
        line("    自动/空槽拒绝 · 第一次点只武装 · 第二次才删 · 换槽是转移不是误删")

        // ── 存档往返（真落盘，用临时目录）──
        //
        // 这一条走真实文件系统：存 → 读 → 字段逐个比对。
        // 用临时目录，跑完删掉，不污染仓库。
        val tmpDir = java.nio.file.Files.createTempDirectory("wanjie-save-smoke").toFile()
        try {
            val store = SaveStore(tmpDir)

            // 空目录：三个槽都应是「不存在」
            val before = store.listSlots(3)
            require(before.size == 3) { "应列出 3 个槽，实际 ${before.size}" }
            require(before.none { it.exists }) { "空目录不该有存在的档" }
            count(4)

            val st = Timeline.startNewGame(
                gameId = "smoke-save",
                name = "沈砚",
                title = "无咎",
                origin = CharacterGen.Origin.NOBLE,
                path = CharacterGen.Path.SWORD,
                root = CharacterGen.SpiritRoot(
                    grade = 2, attribute = "火", description = "测试用",
                    bars = intArrayOf(0, 0, 0, 4, 0),
                ),
                wisdomScore = 11,
            )

            // ── 自动存档槽的可见性（真机踩过的坑）──
            //
            // 存档界面曾经只查 listSlots(3)，而那个函数只枚举 0..2 ——
            // 于是自动存档那一栏永远显示「空档位」，哪怕应用刚刚就是从它读档进来的。
            // 两条一起钉住：自动槽**不在** listSlots 里，但**必须**能通过 slotInfo 查到。
            require(store.autosave(st).isSuccess) { "自动存档应写成功" }
            require(store.slotInfo(SaveStore.AUTO_SLOT).exists) {
                "自动存档槽应能通过 slotInfo 查到（界面靠它显示）"
            }
            require(store.slotInfo(SaveStore.AUTO_SLOT).name == "沈砚") {
                "自动存档的元信息应能读出姓名，实际「${store.slotInfo(SaveStore.AUTO_SLOT).name}」"
            }
            require(store.listSlots(3).none { it.slot == SaveStore.AUTO_SLOT }) {
                "listSlots(3) 本来就不包含自动槽 —— 界面必须另外查，不能只依赖它"
            }
            count(4)

            require(store.save(0, st).isSuccess) { "写档应成功" }
            val info = store.listSlots(3).first { it.slot == 0 }
            require(info.exists) { "写档后槽 0 应存在" }
            require(info.name == "沈砚") { "槽位元信息里的姓名，实际「${info.name}」" }
            require(info.title == "无咎") { "槽位元信息里的道号，实际「${info.title}」" }
            count(4)

            val back = store.load(0)
            require(back.isSuccess) { "读档应成功：${back.exceptionOrNull()?.message}" }
            val got = back.getOrThrow()
            require(got.name == st.name) { "姓名往返：${got.name} ≠ ${st.name}" }
            require(got.title == st.title) { "道号往返：${got.title} ≠ ${st.title}" }
            require(got.wisdomScore == st.wisdomScore) { "悟性往返：${got.wisdomScore} ≠ ${st.wisdomScore}" }
            require(got.rootGrade == st.rootGrade) { "灵根品阶往返：${got.rootGrade} ≠ ${st.rootGrade}" }
            require(got.rootAttribute == st.rootAttribute) {
                "属性往返：${got.rootAttribute} ≠ ${st.rootAttribute}"
            }
            require(got.rngState == st.rngState) { "随机种子往返：${got.rngState} ≠ ${st.rngState}" }
            require(got.elapsedDays == st.elapsedDays) {
                "已流逝天数往返：${got.elapsedDays} ≠ ${st.elapsedDays}"
            }
            count(7)

            // 删档后应真的没了
            require(store.delete(0)) { "删档应返回 true" }
            require(!store.listSlots(3).first { it.slot == 0 }.exists) { "删档后槽 0 不应存在" }
            require(store.load(0).isFailure) { "删档后读应失败，而不是读到旧内容" }
            count(3)
            line("    写档/读档字段逐个吻合 · 删档后读必失败")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // ── 二十二 · 道体面板内容 ──────────────────────────────────────
    //
    // 面板最容易出的错是**读错字段**：灵根品阶是「越小越好」，
    // 寿元剩余要等于上限减流逝。这些都不会让编译失败，
    // 界面上也只是一片正常的中文。
    line("\n[22] 道体面板：读对字段 · 废灵根要明说 · 寿元算对")
    run {
        val st = Timeline.startNewGame(
            gameId = "smoke-panel",
            name = "叶凌霄",
            title = "衡岳",
            origin = CharacterGen.Origin.ORPHAN,
            path = CharacterGen.Path.DEMON,
            root = CharacterGen.SpiritRoot(
                grade = 0, attribute = "火", description = "",
                bars = intArrayOf(0, 0, 0, 4, 0),
            ),
            wisdomScore = 14,
        )

        val rows = PanelContent.bodyRows(st)

        fun valueOf(label: String): String? =
            rows.firstOrNull { it.label == label && it.kind != PanelContent.Kind.SECTION }?.value

        // 身份
        require(valueOf("姓名") == "叶凌霄 · 衡岳") { "姓名行应带道号，实际 ${valueOf("姓名")}" }
        require(valueOf("出身") == CharacterGen.Origin.ORPHAN.label) {
            "出身应显示枚举自己的标签，实际 ${valueOf("出身")}"
        }
        require(valueOf("道途") == CharacterGen.Path.DEMON.label) {
            "道途应显示枚举自己的标签，实际 ${valueOf("道途")}"
        }
        count(2)

        // 灵根：神品（0 档）必须显示「神品」，不能因为数值是 0 就显示空/废
        require(valueOf("品阶") == "神品") { "品阶应显示神品，实际 ${valueOf("品阶")}" }
        require(valueOf("属性") == "火") { "属性，实际 ${valueOf("属性")}" }
        count(2)

        // 五行应逐项带键名，而不是四个裸数字
        val five = valueOf("五行")
        require(five != null) { "应有五行行" }
        require(five!!.contains("火4")) { "五行行应含「火4」，实际 $five" }
        require(CharacterGen.ELEMENT_KEYS.all { five.contains(it) }) {
            "五行行应含全部五属，实际 $five"
        }
        count(3)

        // 悟性：得分 14 应对应 1 档「通慧」
        require(valueOf("等第") == CharacterGen.wisdomGrade(st.wisdomTier)) {
            "等第应与 wisdomTier 一致，实际 ${valueOf("等第")}"
        }
        require(valueOf("五问得分") == "14 / 15") { "得分行，实际 ${valueOf("五问得分")}" }
        count(2)

        // 寿元：剩余必须是「上限 − 已流逝」，且折成年
        val capYears = st.lifespanCapDays / Lifespan.DAYS_PER_YEAR
        val leftYears = (st.lifespanLeftDays / Lifespan.DAYS_PER_YEAR).coerceAtLeast(0)
        require(valueOf("上限") == "$capYears 年") { "上限行，实际 ${valueOf("上限")}" }
        require(valueOf("余下") == "$leftYears 年") { "余下行，实际 ${valueOf("余下")}" }
        require(leftYears == capYears) {
            "刚开局（elapsedDays=0）余下应等于上限，$leftYears ≠ $capYears"
        }
        count(3)
        line("    身份/灵根/五行/悟性/寿元 逐项与状态吻合")

        // ── 废灵根必须明说 ──
        val waste = st.copy(
            rootGrade = 6, rootAttribute = "五行杂糅", rootWaste = true,
        )
        val wasteRows = PanelContent.bodyRows(waste)
        val wasteWarn = wasteRows.firstOrNull { it.kind == PanelContent.Kind.WARN && it.label == "废灵根" }
        require(wasteWarn != null) { "废灵根应在道体面板里有一条警示行" }
        require(wasteRows.first { it.label == "品阶" }.value == "废灵根") {
            "品阶应显示废灵根，实际 ${wasteRows.first { it.label == "品阶" }.value}"
        }
        count(2)

        // ── 寿元将尽要变成警示行（数值照实，只是样式变）──
        val nearlyDead = st.copy(elapsedDays = st.lifespanCapDays - 10)
        val ndRows = PanelContent.bodyRows(nearlyDead)
        val leftRow = ndRows.firstOrNull { it.label == "余下" }
        require(leftRow != null) { "应有余下行" }
        require(leftRow!!.kind == PanelContent.Kind.WARN) {
            "余寿不足一成时应是警示行，实际 ${leftRow.kind}"
        }
        // 但数值必须照实，不能因为要警示就改成 0
        require(leftRow.value == "0 年") {
            "剩 10 天折成年是 0 年，实际「${leftRow.value}」"
        }
        count(3)
        line("    废灵根单独警示 · 寿元将尽转警示但数值不虚报")

        // ── 八个面板都必须有真实内容 ──
        //
        // 这一条以前断言的是「其余六项明说尚未实现」。那在当时是真的，
        // 现在六个系统都做出来了，断言跟着改成「每一项都必须有内容」——
        // 留一条描述旧状态的断言，等于给自己发一张假的通过证书。
        for (p in PortraitLayout.PANELS.indices) {
            val panel = PanelContent.of(p, st)
            require(panel.title.isNotBlank()) { "面板 $p 应有序号对应的标题" }
            require(panel.rows.isNotEmpty()) {
                "面板 $p（${panel.title}）不应是空的"
            }
            count(2)
        }
        line("    十个面板（道体/功法/法宝/储物/丹房/洞府/人际/宗门/天下/纪事）都有内容")
    }

    // ── 二十三 · 寿元耗尽：真的玩到坐化 ────────────────────────────
    //
    // 已有测试是 `copy(dead = true)` 直接构造出来的 —— 那只测了「dead 状态下的行为」，
    // 没测「玩着玩着就死了」这条路径。差别在于：真实路径里 dead 是由
    // Lifespan.isDead 判定的，而且寿元条会一路掉到 0（负宽度会不会画出来？）。
    line("\n[23] 寿元耗尽：从活人一路打到坐化")
    run {
        var st = Timeline.startNewGame(
            gameId = "g-real-death",
            name = "沈砚",
            title = "",
            origin = CharacterGen.Origin.PEASANT,
            path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(
                // 下品灵根 + 悟性愚钝 + 不突破 —— 死得最快的那条路
                grade = 5, attribute = "水", description = "",
                bars = intArrayOf(0, 0, 4, 0, 0),
            ),
            wisdomScore = 2,
        )
        require(!st.dead) { "刚开局不该是死的" }
        require(st.lifespanLeftDays > 0) { "刚开局余寿应为正，实际 ${st.lifespanLeftDays}" }

        // 一路闭关直到坐化。加上限防止真的死循环（逻辑若坏了要能看出来，而不是挂住）
        var guard = 0
        val firstTier = st.tier
        while (!st.dead && guard < 500) {
            val (next, _) = Timeline.advance(st, ActionResolver.Kind.RETREAT)
            st = next
            guard++
        }

        require(st.dead) { "闭关 $guard 次仍未坐化 —— 寿元判定没有生效" }
        require(guard < 500) { "500 次闭关还没死，寿元可能根本不扣" }
        count(3)

        // ⚠ 我原本在这条测试的注释里写「下品灵根 + 愚钝 = 死得最快的那条路」。
        // **那是错的**，实测结果直接把它推翻了：这个角色闭关 420 次、
        // 活了 5020 年才坐化，而且境界一路上升 —— 因为每次突破都延寿，
        // 寿元上限涨得比闭关耗时快。资质差只是让**每次**闭关慢一点，
        // 并不能让他「死得快」。
        //
        // 这不是 bug，是「闭关突破延寿」这条设计在起作用。但它说明
        // 「靠资质差来速死」这个测试思路不成立 —— 所以下面显式断言
        // 境界确实上升了，把真实行为钉住，而不是继续活在错误假设里。
        require(st.tier > firstTier) {
            "这个角色应当突破过境界（否则 120 年就该死），实际 tier ${st.tier} = ${firstTier}"
        }
        val livedYears = st.elapsedDays / Lifespan.DAYS_PER_YEAR
        require(livedYears > 120) {
            "若从未突破，练气期上限 120 年，不该活到 $livedYears 年"
        }
        count(2)
        line("    闭关 $guard 次后坐化（实耗 ${st.elapsedDays} 日 ≈ $livedYears 年，" +
            "境界 $firstTier → ${st.tier}）")
        line("    ↑ 资质差 ≠ 死得快：突破延寿涨得比闭关耗时快（这是设计，不是 bug）")

        // 坐化时余寿不应为负（比例被 clamp，但天数也可能算出负）
        require(st.lifespanRatio in 0f..1f) {
            "坐化时寿元比例必须落在 0..1，实际 ${st.lifespanRatio}（负值会画出负宽度）"
        }
        count(1)

        // 终局状态：再行动不再推进时间
        val (after, lines) = Timeline.advance(st, ActionResolver.Kind.MEDITATE)
        require(after.elapsedDays == st.elapsedDays) {
            "坐化后天数不应再变：${after.elapsedDays} ≠ ${st.elapsedDays}"
        }
        require(after.turn == st.turn) { "坐化后回合不应再涨" }
        require(lines.any { it.kind == ChronicleEntry.KIND_DEATH }) {
            "坐化后行动应给出死亡叙事"
        }
        count(3)

        // 纪事里必须真的记下坐化那一条（玩家要能回看自己怎么死的）
        require(st.history.any { it.kind == ChronicleEntry.KIND_DEATH }) {
            "纪事里应有坐化记录"
        }
        val death = st.history.first { it.kind == ChronicleEntry.KIND_DEATH }
        require(death.text.contains("坐化")) { "坐化纪事文案，实际「${death.text}」" }
        count(2)
        line("    坐化后拒行动 · 纪事留下死因 · 寿元比例不为负")

        // 存活期间寿元只减不增（突破除外）—— 这条是玩家对时间的核心感受
        var s2 = Timeline.startNewGame(
            gameId = "g-monotonic", name = "叶凌霄", title = "",
            origin = CharacterGen.Origin.NOBLE, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(
                grade = 3, attribute = "金", description = "", bars = intArrayOf(4, 0, 0, 0, 0),
            ),
            wisdomScore = 9,
        )
        var prevLeft = s2.lifespanLeftDays
        repeat(8) {
            val (n, _) = Timeline.advance(s2, ActionResolver.Kind.TRAVEL)
            s2 = n
            if (!s2.dead && s2.tier == firstTier) {
                require(s2.lifespanLeftDays <= prevLeft) {
                    "未突破时余寿只应减少，${prevLeft} → ${s2.lifespanLeftDays}"
                }
                count(1)
            }
            prevLeft = s2.lifespanLeftDays
        }
        line("    未突破的八次游历：余寿单调不增")

        // ── 对照：只打坐的人会不会死？──
        //
        // 上面那个角色闭关 420 次活了 5020 年，因为突破延寿涨得比闭关耗时快。
        // 那么「不闭关、只打坐」的玩家呢？这决定了坐化到底是不是一个
        // 玩家真会碰到的结局，还是永远碰不到的死代码。
        var s3 = Timeline.startNewGame(
            gameId = "g-meditate-only", name = "衡岳", title = "",
            origin = CharacterGen.Origin.ORPHAN, path = CharacterGen.Path.PILL,
            root = CharacterGen.SpiritRoot(
                grade = 5, attribute = "木", description = "", bars = intArrayOf(0, 4, 0, 0, 0),
            ),
            wisdomScore = 2,
        )
        var steps = 0
        while (!s3.dead && steps < 120 * 400) { // 练气上限 120 年，打坐 1 天一次
            val (n, _) = Timeline.advance(s3, ActionResolver.Kind.MEDITATE)
            s3 = n
            steps++
        }
        require(s3.dead) { "只打坐 $steps 次仍未坐化 —— 那坐化就是玩家碰不到的死代码" }
        val medYears = s3.elapsedDays / Lifespan.DAYS_PER_YEAR
        // 打坐 1 天 / 次，练气上限 120 年 → 应在 120 年左右坐化
        require(medYears in 110..200) {
            "只打坐应在 120 年上下坐化（练气上限），实际 $medYears 年"
        }
        count(2)
        line("    只打坐：$steps 次后坐化，享年 $medYears 年（练气上限 120 年，符合预期）")
        line("    → 结论：坐化在「不突破」玩法下必然发生，不是死代码")
    }

    // ── 二十四 · 六个面板背后的系统（都要真的有效果）──────────────
    //
    // 面板最容易做成「好看但没用」：列一堆条目，数值全是摆设。
    // 这一节逐个证明它们真的影响游戏：
    //   功法 → 修得效率 · 洞府 → 修得效率 · 天下 → 修得/坊市
    //   人际 → 修得效率 · 丹药 → 真的改修为/寿元 · 储物 → 真的增减
    line("\n[24] 六个面板的系统：功法/洞府/天下/人际/丹药/储物")
    run {
        fun fresh() = Timeline.startNewGame(
            gameId = "g-systems",
            name = "沈砚", title = "",
            origin = CharacterGen.Origin.MERCHANT,
            path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(
                grade = 2, attribute = "火", description = "",
                bars = intArrayOf(0, 0, 0, 4, 0),
            ),
            wisdomScore = 10,
        )

        // ── 功法：开局带一部，加成真的乘进效率 ──
        val st = fresh()
        require(st.techniques.size == 1) {
            "开局应带本道途的第一部功法，实际 ${st.techniques}"
        }
        val starter = ContentCatalog.techniqueOf(st.techniques.first())
        require(starter != null) { "开局功法必须能在目录里查到：${st.techniques}" }
        require(starter!!.pathToken == st.pathToken) {
            "开局功法应属于本道途，实际 ${starter.pathToken} vs ${st.pathToken}"
        }
        count(3)

        // 功法倍率：没有功法时是 1.0，有一部 +10% 时是 1.10
        val bare = st.copy(techniques = emptyList())
        require(ActionResolver.techniqueMultiplier(bare) == 1.0) {
            "无功法时倍率应为 1.0，实际 ${ActionResolver.techniqueMultiplier(bare)}"
        }
        require(ActionResolver.techniqueMultiplier(st) == 1.0 + starter.bonus) {
            "一部功法的倍率应为 1+bonus，实际 ${ActionResolver.techniqueMultiplier(st)}"
        }
        count(2)

        // 效率真的被功法影响（不是只显示）
        val effNoTech = ActionResolver.cultivationEfficiency(bare)
        val effTech = ActionResolver.cultivationEfficiency(st)
        require(effTech > effNoTech) {
            "有功法时修得效率必须更高：$effTech 应 > $effNoTech"
        }
        count(1)

        // ── 洞府：扩建扣钱、等级+1、倍率上升 ──
        require(st.caveLevel == 0) { "开局应为借住山野，实际 ${st.caveLevel}" }
        val poor = st.copy(spiritStones = 10)
        when (val r = PanelActions.upgradeCave(poor)) {
            is PanelActions.Result.Rejected -> count(1)
            is PanelActions.Result.Ok -> throw IllegalArgumentException("灵石不足时不应允许扩建，却成功了")
        }

        val rich = st.copy(spiritStones = 1000)
        val cost1 = ContentCatalog.caveUpgradeCost(0)!!
        when (val r = PanelActions.upgradeCave(rich)) {
            is PanelActions.Result.Ok -> {
                require(r.state.caveLevel == 1) { "扩建后洞府等级应为 1，实际 ${r.state.caveLevel}" }
                require(r.state.spiritStones == 1000 - cost1) {
                    "扩建应扣 $cost1 灵石，实际剩 ${r.state.spiritStones}"
                }
                require(
                    ActionResolver.caveMultiplier(r.state) == ContentCatalog.caveOf(1).bonus,
                ) { "扩建后洞府加成应变成 ${ContentCatalog.caveOf(1).bonus}" }
                count(3)
                line("    洞府：灵石不足被拒 · 扩建扣 $cost1 · 等级与加成同步上升")
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException(
                "灵石充足却被拒：${r.reason}",
            )
        }

        // 境界门禁：练气期不能一步建到福地
        val jumpy = st.copy(spiritStones = 99999, caveLevel = 2, tier = 0)
        val jump = PanelActions.upgradeCave(jumpy)
        require(jump is PanelActions.Result.Rejected) {
            "境界不足时不应允许扩建（洞府 2→3 需金丹），却成功了"
        }
        count(1)

        // 到顶之后不能再扩建
        val top = st.copy(caveLevel = ContentCatalog.CAVES.lastIndex, spiritStones = 99999, tier = 9)
        require(PanelActions.upgradeCave(top) is PanelActions.Result.Rejected) {
            "福地之后不应还能扩建"
        }
        count(1)

        // ── 天下：迁移扣盘缠、所在地真的变、同地拒绝 ──
        require(st.locationId == ContentCatalog.START_REGION) {
            "开局应在出生地，实际 ${st.locationId}"
        }
        val broke = st.copy(spiritStones = 10)
        require(PanelActions.moveTo(broke, "yunlu") is PanelActions.Result.Rejected) {
            "盘缠不足时不应允许迁移"
        }
        require(PanelActions.moveTo(st.copy(spiritStones = 500), st.locationId) is PanelActions.Result.Rejected) {
            "迁往当前所在地应被拒"
        }
        when (val r = PanelActions.moveTo(st.copy(spiritStones = 500), "xuanbing")) {
            is PanelActions.Result.Ok -> {
                require(r.state.locationId == "xuanbing") {
                    "迁移后所在地应为 xuanbing，实际 ${r.state.locationId}"
                }
                require(r.state.spiritStones == 500 - PanelActions.MOVE_COST_STONES) {
                    "应扣盘缠 ${PanelActions.MOVE_COST_STONES}，实际剩 ${r.state.spiritStones}"
                }
                // 玄冰原灵机 1.20 > 青牛村 0.90 —— 效率必须真的更高
                require(
                    ActionResolver.regionMultiplier(r.state) ==
                        ContentCatalog.regionOf("xuanbing").spirit,
                ) { "迁移后州域倍率应换成玄冰原的" }
                require(
                    ActionResolver.cultivationEfficiency(r.state) >
                        ActionResolver.cultivationEfficiency(st.copy(spiritStones = 500)),
                ) { "搬到灵机更盛的州域，修得效率必须更高" }
                count(4)
                line("    天下：盘缠不足/原地被拒 · 迁移扣 ${PanelActions.MOVE_COST_STONES} · 效率真的变高")
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException(
                "盘缠充足却被拒：${r.reason}",
            )
        }

        // ── 人际：好感上下限、有交情才加成、上限封顶 ──
        var rel = st
        require(ActionResolver.affinityMultiplier(rel) == 1.0) {
            "一个人都不认识时人际倍率应为 1.0，实际 ${ActionResolver.affinityMultiplier(rel)}"
        }
        rel = rel.withAffinityDelta("liulao", 30)
        require(rel.affinityOf("liulao") == 30) { "好感应为 30，实际 ${rel.affinityOf("liulao")}" }
        require(ActionResolver.affinityMultiplier(rel) == 1.0) {
            "好感 30（未达 ${ContentCatalog.AFFINITY_BONDED}）不应有加成"
        }
        count(3)

        rel = rel.withAffinityDelta("liulao", 40) // → 70，过线
        require(rel.affinityOf("liulao") == 70) { "好感应为 70，实际 ${rel.affinityOf("liulao")}" }
        require(
            ActionResolver.affinityMultiplier(rel) ==
                1.0 + ContentCatalog.AFFINITY_BONUS_EACH,
        ) { "一位有交情应 +${ContentCatalog.AFFINITY_BONUS_EACH}，实际 ${ActionResolver.affinityMultiplier(rel)}" }
        count(2)

        // 好感不会超过 100
        val maxed = rel.withAffinityDelta("liulao", 500)
        require(maxed.affinityOf("liulao") == 100) {
            "好感上限应为 100，实际 ${maxed.affinityOf("liulao")}"
        }
        count(1)

        // 加成封顶：认识 10 个有交情的人也只 +8%
        var many = st
        for (npc in ContentCatalog.NPCS) many = many.withAffinityDelta(npc.id, 80)
        require(many.relations.size == ContentCatalog.NPCS.size) {
            "应记录 ${ContentCatalog.NPCS.size} 段关系，实际 ${many.relations.size}"
        }
        require(
            ActionResolver.affinityMultiplier(many) ==
                1.0 + ContentCatalog.AFFINITY_BONUS_CAP,
        ) { "人际加成应封顶 ${ContentCatalog.AFFINITY_BONUS_CAP}，实际 ${ActionResolver.affinityMultiplier(many)}" }
        count(2)
        line("    人际：未达线无加成 · 过线 +2% · 好感封顶 100 · 总加成封顶 +8%")

        // ── 丹药：真的扣物品、真的加修为 / 延寿 ──
        val withPill = st.withItemDelta("juqi_dan", 2)
        require(withPill.countOf("juqi_dan") == 2) { "应有 2 枚聚气丹" }
        val beforeQi = withPill.qi
        val expectedQi = (withPill.breakthroughCost * 0.15).toInt().coerceAtLeast(1)
        when (val r = PanelActions.consumePill(withPill, "juqi_dan")) {
            is PanelActions.Result.Ok -> {
                require(r.state.qi == beforeQi + expectedQi) {
                    "服丹应加 $expectedQi 修为，实得 ${r.state.qi - beforeQi}"
                }
                require(r.state.countOf("juqi_dan") == 1) {
                    "服丹后应剩 1 枚，实际 ${r.state.countOf("juqi_dan")}"
                }
                count(2)
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException("有丹药却服不了：${r.reason}")
        }

        // 没有的东西服不了；材料也服不了
        require(PanelActions.consumePill(st, "juqi_dan") is PanelActions.Result.Rejected) {
            "身上没丹药时不应能服用"
        }
        val withHerb = st.withItemDelta("lingcao", 3)
        require(PanelActions.consumePill(withHerb, "lingcao") is PanelActions.Result.Rejected) {
            "灵草不是丹药，不应能服用"
        }
        require(PanelActions.consumePill(withHerb, "不存在的丹") is PanelActions.Result.Rejected) {
            "不存在的物品不应能服用"
        }
        count(3)

        // 续命丹：独立增加 3 年寿元上限，不倒扣 elapsedDays
        val aged = st.copy(elapsedDays = 10 * Lifespan.DAYS_PER_YEAR)
            .withItemDelta("xuming_dan", 1)
        when (val r = PanelActions.consumePill(aged, "xuming_dan")) {
            is PanelActions.Result.Ok -> {
                require(
                    r.state.elapsedDays == aged.elapsedDays &&
                        r.state.bonusLifespanDays == 3 * Lifespan.DAYS_PER_YEAR,
                ) {
                    "续命丹应加 3 年 bonusLifespanDays 且不改 elapsedDays，实际 elapsed=${r.state.elapsedDays} bonus=${r.state.bonusLifespanDays}"
                }
                count(1)
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException("有续命丹却服不了：${r.reason}")
        }

        // 刚出生就吃续命丹：elapsedDays 保持 0 且上限净增 3 年
        val newborn = st.withItemDelta("xuming_dan", 1)
        when (val r = PanelActions.consumePill(newborn, "xuming_dan")) {
            is PanelActions.Result.Ok -> {
                require(r.state.elapsedDays == 0 && r.state.bonusLifespanDays == 3 * Lifespan.DAYS_PER_YEAR) {
                    "刚开局服续命丹应保持 elapsedDays=0 且延寿 3 年，实际 ${r.state.elapsedDays}/${r.state.bonusLifespanDays}"
                }
                count(1)
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException("服不了：${r.reason}")
        }
        line("    丹药：扣物品 · 加修为 · 续命 3 年 · 不会减成负数 · 非丹药拒绝")

        // ── 储物：数量归零要整条删掉，不留幽灵记录 ──
        var inv = st.withItemDelta("lingcao", 3)
        require(inv.countOf("lingcao") == 3) { "应有 3 株灵草" }
        inv = inv.withItemDelta("lingcao", -3)
        require(inv.countOf("lingcao") == 0) { "用完后数量应为 0" }
        require(inv.items.none { it.id == "lingcao" }) {
            "数量归零后不应留下一条 count=0 的记录，实际 ${inv.items}"
        }
        count(2)
        line("    储物：增减正确 · 归零整条删除（不显示「× 0」）")
    }

    // ── 二十五 · 新字段的存档往返 ──────────────────────────────────
    //
    // 六个面板的数据都是新加到 RunState 上的。**存档里丢了它们，
    // 读档后洞府就白扩建了**，而这类错不会让编译失败。
    line("\n[25] 存档往返：洞府/州域/功法/物品/关系")
    run {
        val tmpDir = java.nio.file.Files.createTempDirectory("wanjie-save2").toFile()
        try {
            val store = SaveStore(tmpDir)
            var st = Timeline.startNewGame(
                gameId = "g-roundtrip2",
                name = "衡岳", title = "无咎",
                origin = CharacterGen.Origin.NOBLE,
                path = CharacterGen.Path.SWORD,
                root = CharacterGen.SpiritRoot(
                    grade = 1, attribute = "金", description = "",
                    bars = intArrayOf(4, 0, 0, 0, 0),
                ),
                wisdomScore = 12,
            )
            st = st.copy(caveLevel = 2, spiritStones = 777, locationId = "luoxia")
            st = st.withItemDelta("lingcao", 5)
            st = st.withItemDelta("xuming_dan", 1)
            st = st.withAffinityDelta("suhongyi", 66)
            st = st.withTechnique("sword_1")
            require(st.spiritStones == 777) { "前置：灵石应为 777" }

            require(store.save(0, st).isSuccess) { "写档应成功" }
            val got = store.load(0).getOrThrow()

            require(got.caveLevel == 2) { "洞府等级往返：${got.caveLevel}" }
            require(got.locationId == "luoxia") { "州域往返：${got.locationId}" }
            require(got.spiritStones == 777) { "灵石往返：${got.spiritStones}" }
            require(got.countOf("lingcao") == 5) { "灵草数量往返：${got.countOf("lingcao")}" }
            require(got.countOf("xuming_dan") == 1) { "丹药数量往返：${got.countOf("xuming_dan")}" }
            require(got.affinityOf("suhongyi") == 66) { "好感往返：${got.affinityOf("suhongyi")}" }
            require("sword_1" in got.techniques) { "功法往返：${got.techniques}" }
            count(7)

            // 关键：往返后**效率也必须一样** —— 否则读档后玩家会觉得变弱了
            require(
                ActionResolver.cultivationEfficiency(got) ==
                    ActionResolver.cultivationEfficiency(st),
            ) {
                "读档后修得效率应与存档前一致：" +
                    "${ActionResolver.cultivationEfficiency(got)} vs " +
                    "${ActionResolver.cultivationEfficiency(st)}"
            }
            count(1)
            line("    七个新字段逐个吻合 · 读档后修得效率不变")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // ── 二十六 · 面板按钮必须真的能执行 ────────────────────────────
    //
    // 面板上出现一个按钮，玩家就会去点。如果那个按钮背后的 id 解析不了、
    // 或者指向一个不存在的东西，玩家得到的就是「点了没反应」——
    // 而这类错完全不会让编译失败。这一节把「面板开出来的按钮」逐个执行一遍。
    line("\n[26] 八个面板开出的每个按钮都真的能执行")
    run {
        var st = Timeline.startNewGame(
            gameId = "g-buttons",
            name = "叶凌霄", title = "",
            origin = CharacterGen.Origin.NOBLE,
            path = CharacterGen.Path.PILL,
            root = CharacterGen.SpiritRoot(
                grade = 0, attribute = "木", description = "",
                bars = intArrayOf(0, 4, 0, 0, 0),
            ),
            wisdomScore = 13,
        )
        st = st.copy(spiritStones = 3000)
        st = st.withItemDelta("juqi_dan", 2).withItemDelta("xuming_dan", 1)

        var checkedActions = 0
        for (p in PortraitLayout.PANELS.indices) {
            val panel = PanelContent.of(p, st)

            // 同一个面板里 id 不能重复（重复了按 id 回传就分不清是哪个按钮）
            val ids = panel.actions.map { it.id }
            require(ids.size == ids.toSet().size) {
                "面板「${panel.title}」的按钮 id 有重复：$ids"
            }
            count(1)

            for (action in panel.actions) {
                require(action.label.isNotBlank()) {
                    "面板「${panel.title}」有一个按钮没有文案（id=${action.id}）"
                }
                count(1)
                checkedActions++
            }
        }

        // 逐个执行：每一个「可用」按钮都必须真的产生新状态
        for (p in PortraitLayout.PANELS.indices) {
            for (action in PanelContent.of(p, st).actions) {
                if (!action.enabled) continue
                val result = PanelActions.dispatch(st, action.id)
                require(result is PanelActions.Result.Ok) {
                    "可用按钮「${action.label}」（${action.id}）执行失败：" +
                        (result as PanelActions.Result.Rejected).reason
                }
                count(1)
            }
        }
        line("    $checkedActions 个按钮：文案齐全 · id 唯一 · 可用的都能执行成功")

        // 丹药按钮必须真的指向身上有的丹药（另含筑炉按钮）
        val alchemyActs = PanelContent.of(PanelContent.PANEL_ALCHEMY, st).actions
        val pillActions = alchemyActs.filter { it.id.startsWith("pill:") }
        require(pillActions.size == 2) {
            "身上有 2 种丹药，丹房应开出 2 个服丹按钮，实际 ${pillActions.size}"
        }
        require(alchemyActs.any { it.id == "alchemy:furnace" }) {
            "未筑炉时丹房应提供筑炉按钮"
        }
        for (a in pillActions) {
            val id = a.id.removePrefix("pill:")
            require(st.countOf(id) > 0) {
                "丹房开出了「${a.label}」，但身上没有 $id"
            }
            count(1)
        }

        // 天下按钮必须只指向「别处」——
        // 开出「前往当前所在地」这种按钮，点下去只会被拒绝
        val moveActions = PanelContent.of(PanelContent.PANEL_WORLD, st).actions
            .filter { it.id.startsWith("move:") }
        require(moveActions.size == ContentCatalog.REGIONS.size - 1) {
            "天下应有 ${ContentCatalog.REGIONS.size - 1} 个「前往」按钮，实际 ${moveActions.size}"
        }
        for (a in moveActions) {
            val id = a.id.removePrefix("move:")
            require(id != st.locationId) { "不应开出「前往当前所在地」的按钮：$id" }
            require(ContentCatalog.REGIONS.any { it.id == id }) { "按钮指向不存在的州域：$id" }
            count(1)
        }
        line("    丹药按钮都指向身上有的丹 · 天下按钮只指向别处且州域真实存在")

        // 坐化后：除「兵解转世」外，所有活人按钮都必须是禁用的（不能给死人开药方）
        val dying = st.copy(dead = true)
        for (p in 0..8) {
            for (a in PanelContent.of(p, dying).actions) {
                if (a.id == "system:reincarnate") continue
                require(!a.enabled) {
                    "坐化后「${a.label}」（${a.id}）仍显示为可用"
                }
                count(1)
            }
        }
        line("    坐化后所有面板按钮一律禁用")
    }

    // ── 二十七 · 自由文本输入 ──────────────────────────────────────
    //
    // 这是「玩家写了句话却没反应」最容易出问题的地方，而真机上极难定位。
    // 解析器是纯逻辑，所以边界情况全部在这里钉死：
    // 空输入、全角空格、一句话里两个动作、说了个不存在的东西、买不了的玩法。
    line("\n[27] 自由文本：关键词解析与优先级")
    run {
        var st = Timeline.startNewGame(
            gameId = "g-intent",
            name = "沈砚", title = "",
            origin = CharacterGen.Origin.PEASANT,
            path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(
                grade = 3, attribute = "水", description = "",
                bars = intArrayOf(0, 0, 4, 0, 0),
            ),
            wisdomScore = 8,
        )

        fun act(k: String, expect: ActionResolver.Kind, matched: String) {
            val i = IntentParser.parse(k, st)
            require(i is IntentParser.Intent.Act) { "「$k」应解析为行动，实际 $i" }
            require(i.kind == expect) { "「$k」应解析为 $expect，实际 ${i.kind}" }
            require(i.matched == matched) { "「$k」的匹配词应为「$matched」，实际「${i.matched}」" }
            count(3)
        }

        // 四种基本行动
        act("打坐", ActionResolver.Kind.MEDITATE, "打坐")
        act("我想闭关", ActionResolver.Kind.RETREAT, "闭关")
        act("下山游历", ActionResolver.Kind.TRAVEL, "游历")
        act("去坊市", ActionResolver.Kind.MARKET, "坊市")
        line("    四种基本行动 + 常见同义词都能认出来")

        // 一句话里两个动作：取**最后**出现的（中文状语在前、主动作在后）
        act("在坊市打坐", ActionResolver.Kind.MEDITATE, "打坐")
        act("打坐完毕去坊市", ActionResolver.Kind.MARKET, "坊市")
        line("    「在坊市打坐」→ 打坐（取最后出现的动作词）")

        // 迁居：动词 + 州域名
        val move = IntentParser.parse("前往洛水坊市", st)
        require(move is IntentParser.Intent.PanelAction) { "「前往洛水坊市」应是面板动作，实际 $move" }
        require(move.actionId == "move:luoshui") { "迁往洛水，实际 ${move.actionId}" }
        count(2)

        // 「去坊市」里没有州域名，不能误判成迁居
        val notMove = IntentParser.parse("去坊市", st)
        require(notMove is IntentParser.Intent.Act) { "「去坊市」应是逛集市，实际 $notMove" }
        count(1)

        // 州域名优先于其中的「坊市」二字
        val deep = IntentParser.parse("我想去洛水坊市", st)
        require(deep is IntentParser.Intent.PanelAction && deep.actionId == "move:luoshui") {
            "「去洛水坊市」应优先判为迁居，实际 $deep"
        }
        count(1)
        line("    迁居需要「动词 + 州域名」· 单说「坊市」不会被误判为迁居")

        // 服丹
        st = st.withItemDelta("juqi_dan", 2)
        val eat = IntentParser.parse("服下聚气丹", st)
        require(eat is IntentParser.Intent.PanelAction) { "「服下聚气丹」应是面板动作，实际 $eat" }
        require(eat.actionId == "pill:juqi_dan") { "服丹，实际 ${eat.actionId}" }
        count(2)

        // 只写丹药名也认（玩家图省事）
        val bare = IntentParser.parse("聚气丹", st)
        require(bare is IntentParser.Intent.PanelAction && bare.actionId == "pill:juqi_dan") {
            "光写丹药名也应能服用，实际 $bare"
        }
        count(1)

        // 提一句丹药名但没说要吃 → 不当作服用（否则会莫名其妙少一枚）
        val mention = IntentParser.parse("聚气丹是什么", st)
        require(mention !is IntentParser.Intent.PanelAction) {
            "只是提到丹药名，不该被当成服用，实际 $mention"
        }
        count(1)

        // 身上没有的丹药 → 明说没有
        val noPill = IntentParser.parse("服下续命丹", st)
        require(noPill is IntentParser.Intent.Unknown) { "没有续命丹时应说没有，实际 $noPill" }
        require(noPill.reason.contains("续命丹")) { "提示里应点名是哪一枚，实际「${noPill.reason}」" }
        count(2)

        // 只说「服丹」：只有一种 → 就服它
        val oneKind = IntentParser.parse("服丹", st)
        require(oneKind is IntentParser.Intent.PanelAction && oneKind.actionId == "pill:juqi_dan") {
            "只有一种丹药时「服丹」应直接服它，实际 $oneKind"
        }
        count(1)

        // 有两种 → 要求说清楚
        val twoKinds = st.withItemDelta("xuming_dan", 1)
        val ambiguous = IntentParser.parse("服丹", twoKinds)
        require(ambiguous is IntentParser.Intent.Unknown) { "两种丹药时应要求指明，实际 $ambiguous" }
        require(ambiguous.reason.contains("聚气丹") && ambiguous.reason.contains("续命丹")) {
            "提示应把两种都列出来，实际「${ambiguous.reason}」"
        }
        count(2)

        // 一枚都没有
        val none = IntentParser.parse("服丹", st.copy(items = emptyList()))
        require(none is IntentParser.Intent.Unknown) { "没有丹药时应说没有，实际 $none" }
        count(1)
        line("    服丹：点名/光写药名/只说「服丹」都能认 · 提到不算吃 · 多种要求指明")

        // 扩建洞府
        val cave = IntentParser.parse("我要扩建洞府", st)
        require(cave is IntentParser.Intent.PanelAction && cave.actionId == "cave:upgrade") {
            "「扩建洞府」应是面板动作，实际 $cave"
        }
        count(1)

        // 买丹药：玩法还没做，要明说，不能假装懂
        val buy = IntentParser.parse("买一枚聚气丹", st)
        require(buy is IntentParser.Intent.Unknown) { "「买聚气丹」应明确说买不了，实际 $buy" }
        require(buy.reason.contains("买不了")) { "应明说买不了，实际「${buy.reason}」" }
        count(2)
        line("    扩建洞府能认 · 「买丹药」明说还没做，不假装懂")

        // ── 解析器到执行层只有一道接缝，这里把它焊死 ──
        //
        // 解析出来的 id 如果执行层不认识，玩家写了半天字只会得到「点了没反应」。
        // 所以把常见说法逐个走完「解析 → 执行」全链。
        val rich = st.copy(spiritStones = 2000).withItemDelta("juqi_dan", 1)
        val phrases = listOf(
            "打坐", "闭关", "游历", "去坊市",
            "服下聚气丹", "扩建洞府", "前往洛水坊市",
        )
        for (phrase in phrases) {
            when (val i = IntentParser.parse(phrase, rich)) {
                is IntentParser.Intent.Act -> {
                    require(i.kind in ActionResolver.Kind.entries) { "「$phrase」解析出了未知行动" }
                }
                is IntentParser.Intent.PanelAction -> {
                    val res = when {
                        i.actionId == "cave:upgrade" -> PanelActions.upgradeCave(rich)
                        i.actionId.startsWith("pill:") ->
                            PanelActions.consumePill(rich, i.actionId.removePrefix("pill:"))
                        i.actionId.startsWith("move:") ->
                            PanelActions.moveTo(rich, i.actionId.removePrefix("move:"))
                        else -> throw IllegalArgumentException(
                            "「$phrase」解析出执行层不认识的 id：${i.actionId}",
                        )
                    }
                    require(res is PanelActions.Result.Ok) {
                        "「$phrase」解析成 ${i.actionId}，但执行被拒：" +
                            (res as PanelActions.Result.Rejected).reason
                    }
                }
                is IntentParser.Intent.Unknown ->
                    throw IllegalArgumentException("「$phrase」应当听得懂，却没听懂：${i.reason}")
            }
            count(1)
        }
        line("    七种常见说法的「解析 → 执行」全链都走通")

        // 空输入与全角空格
        listOf("", "   ", "　", "　 　", "\n", "\r\n").forEach { blank ->
            val i = IntentParser.parse(blank, st)
            require(i is IntentParser.Intent.Unknown) { "空白输入应返回 Unknown，实际 $i" }
            count(1)
        }
        require(IntentParser.normalize("　闭关　") == "闭关") {
            "全角空格应被清掉，实际「${IntentParser.normalize("　闭关　")}」"
        }
        count(1)

        // 完全听不懂的话
        val gibberish = IntentParser.parse("今天天气不错", st)
        require(gibberish is IntentParser.Intent.Unknown) { "无关的话应返回 Unknown，实际 $gibberish" }
        require(gibberish.reason.contains("打坐")) {
            "没听懂时提示里要给出可用说法，实际「${gibberish.reason}」"
        }
        count(2)
        line("    空输入/全角空格/无关的话 → 明确说没听懂，并列出可用说法")
    }

    // ── 二十八 · 地点：AI 编的地名要能存住、能复用 ──────────────────
    line("\n[28] 地点：清洗 · 状态落地 · 已知地点进提示词")
    run {
        // 清洗
        require(Places.sanitize("黑风坳") == "黑风坳") { "正常地名应通过" }
        require(Places.sanitize("  黑 风 坳  ") == "黑风坳") { "空白应被去掉，实际「${Places.sanitize("  黑 风 坳  ")}」" }
        require(Places.sanitize("黑风坳，") == "黑风坳") { "标点应被去掉" }
        require(Places.sanitize("") == null) { "空串应被拒" }
        require(Places.sanitize("   ") == null) { "纯空白应被拒" }
        require(Places.sanitize("12345") == null) { "纯数字不算地名，实际「${Places.sanitize("12345")}」" }
        require(Places.sanitize("你走进了一片漆黑的密林深处") == null) { "句子不算地名（超 8 字）" }
        count(7)

        var st = Timeline.startNewGame(
            gameId = "g-place", name = "沈砚", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(3, "水", "", intArrayOf(0, 0, 4, 0, 0)),
            wisdomScore = 8,
        )
        require(st.currentPlace.isBlank()) { "开局没有具体地点" }
        require(st.places.isEmpty()) { "开局没有地点表" }

        // 模型说到了黑风坳
        val next = AiTurn.apply(st, AiTurn.Changes(days = 3, place = "黑风坳"))
        require(next.currentPlace == "黑风坳") { "应落成黑风坳，实际「${next.currentPlace}」" }
        require(next.places.size == 1) { "应记住 1 个地点，实际 ${next.places.size}" }
        require(next.places[0].name == "黑风坳") { "地点名，实际 ${next.places[0].name}" }
        require(next.places[0].regionId == st.locationId) { "应记在当前州域下" }
        require(next.locationId == st.locationId) { "**州域不能跟着变**：模型只在其内命名" }
        count(5)

        // 模型又写同一个地名 = 「你还在这儿」，**不算**一次新到访
        val again = AiTurn.apply(next, AiTurn.Changes(days = 1, place = "黑风坳"))
        require(again.places.size == 1) { "同一个地方不该重复记，实际 ${again.places.size}" }
        require(again.places[0].visits == 1) {
            "原地不动不该加到访次数，实际 ${again.places[0].visits}"
        }
        count(2)

        // 离开再回来才算第二次到访
        val away = AiTurn.apply(again, AiTurn.Changes(days = 2, place = "落雁坳"))
        require(away.places.size == 2) { "应记住两个地点，实际 ${away.places.size}" }
        val back = AiTurn.apply(away, AiTurn.Changes(days = 2, place = "黑风坳"))
        require(back.places.size == 2) { "回来不该新增地点，实际 ${back.places.size}" }
        val heifeng = back.places.first { it.name == "黑风坳" }
        require(heifeng.visits == 2) { "离开再回来应记为第 2 次，实际 ${heifeng.visits}" }
        require(back.currentPlace == "黑风坳") { "当前地点应回到黑风坳" }
        count(4)

        // 不合规的地名丢弃，状态不变
        val bad = AiTurn.apply(back, AiTurn.Changes(days = 1, place = "你抬头看见天上有一轮血月"))
        require(bad.currentPlace == "黑风坳") { "超长地名应被丢弃，实际「${bad.currentPlace}」" }
        require(bad.places.size == 2) { "丢弃时不应新增地点，实际 ${bad.places.size}" }
        count(2)

        // 提示词里要带上已知地点，且写明「沿用同一个写法」
        val sec = Places.promptSection(bad.places, bad.currentPlace, bad.locationId, bad.region.name)
        require(sec.contains("黑风坳")) { "提示词应写出当前地点，实际「$sec」" }
        val sec2 = Places.promptSection(
            bad.places + Place("落雁坳", bad.locationId, "", 0, 1),
            "", bad.locationId, bad.region.name,
        )
        require(sec2.contains("落雁坳")) { "应列出这一带去过的地方，实际「$sec2」" }
        require(sec2.contains("不要另起新称")) { "应写明沿用同一写法" }
        count(3)
        line("    清洗/落地/复用提示 全部通过；州域不随模型改动")
    }

    // ── 二十九 · 战斗结算：AI 说输赢，引擎算代价 ──────────────────
    line("\n[29] 战斗：境界差决定收益与代价，胜负不白给")
    run {
        fun fresh(tier: Int = 0, qi: Int = 0, stones: Int = 100) = Timeline.startNewGame(
            gameId = "g-combat", name = "沈砚", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(3, "金", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 9,
        ).copy(tier = tier, qi = qi, spiritStones = stones)

        // 没打 = 无代价
        val idle = Combat.resolve(fresh(), Combat.Report(outcome = "none"), Rng(1L))
        require(idle.qiDelta == 0 && idle.stonesDelta == 0 && !idle.death) {
            "未开战时不应有任何代价"
        }
        require(idle.summary.isEmpty()) { "未开战不该有结算文字" }
        count(2)

        // 打赢比自己弱的：必得灵石，修为正增长
        val weak = fresh(tier = 3, qi = 10)
        val winWeak = Combat.resolve(weak, Combat.Report("野狗", 0, "win"), Rng(7L))
        require(winWeak.stonesDelta > 0) { "打赢应有灵石，实际 ${winWeak.stonesDelta}" }
        require(winWeak.qiDelta > 0) { "打赢应有修为，实际 ${winWeak.qiDelta}" }
        require(winWeak.summary.startsWith("胜野狗")) { "结算文字，实际「${winWeak.summary}」" }
        count(3)

        // 越阶赢：修为收益应明显高于打弱的
        val winStrong = Combat.resolve(weak, Combat.Report("背刀汉子", 5, "win"), Rng(7L))
        require(winStrong.qiDelta > winWeak.qiDelta) {
            "越阶赢的修为收益应更高：${winStrong.qiDelta} 应 > ${winWeak.qiDelta}"
        }
        require(winStrong.stonesDelta > 0) { "越阶赢也应有灵石" }
        count(2)

        // 打输：修为与灵石按三成扣
        val losing = fresh(tier = 1, qi = 100, stones = 200)
        val lose = Combat.resolve(losing, Combat.Report("老怪", 4, "lose"), Rng(11L))
        require(lose.qiDelta == -30) { "输应扣三成修为（100→−30），实际 ${lose.qiDelta}" }
        require(lose.stonesDelta == -60) { "输应扣三成灵石（200→−60），实际 ${lose.stonesDelta}" }
        require(lose.hurt) { "打输必然带伤" }
        require(lose.summary.startsWith("负于老怪")) { "结算文字，实际「${lose.summary}」" }
        count(4)

        // 敌人境界被夹住：模型写「渡劫老怪」也不至于让练气一层必死
        val clamped = Combat.resolve(
            fresh(tier = 0), Combat.Report("仙人", 9, "lose"), Rng(3L),
        )
        require(clamped.qiDelta <= 0) { "打输不应有正向修为" }
        count(1)

        // 落到状态上：修为夹在 0..突破价，灵石不为负
        val applied = Combat.apply(fresh(qi = 5, stones = 10), Combat.Consequence(qiDelta = -999, stonesDelta = -999))
        require(applied.qi == 0) { "修为不应为负，实际 ${applied.qi}" }
        require(applied.spiritStones == 0) { "灵石不应为负，实际 ${applied.spiritStones}" }
        count(2)

        // 完整链路：AiTurn 解析 → 结算 → 状态
        val json = """
        {"narrative":"你拔剑了。","state_changes":{"days":1,"combat":{"enemy":"背刀汉子","enemy_realm":2,"outcome":"win"}},"audit":{"verdict":"ok"}}
        """.trimIndent()
        val parsed = AiTurn.parse(json)
        require(parsed != null) { "应能解析带 combat 的 JSON" }
        require(parsed!!.changes.combat.enemy == "背刀汉子") { "对手名，实际 ${parsed.changes.combat.enemy}" }
        require(parsed.changes.combat.enemyRealm == 2) { "敌方境界，实际 ${parsed.changes.combat.enemyRealm}" }
        require(parsed.changes.combat.outcome == "win") { "结果，实际 ${parsed.changes.combat.outcome}" }
        val (after, note) = AiTurn.applyWithNotes(fresh(qi = 10), parsed.changes)
        require(note.startsWith("胜背刀汉子")) { "应返回结算说明，实际「$note」" }
        require(after.turn == 1) { "AI 回合应推进回合数，实际 ${after.turn}" }
        count(6)
        line("    未战无代价 · 越阶赢收益更高 · 输扣三成 · 夹逼生效 · 解析链路通")
    }

    // ── 三十 · 宗门：门槛、入门、贡献、月例 ────────────────────────
    line("\n[30] 宗门：门槛判定 · 入宗 · 捐献换贡献 · 月例真的发")
    run {
        fun fresh(rootGrade: Int = 4, tier: Int = 0, stones: Int = 100) =
            Timeline.startNewGame(
                gameId = "g-sect", name = "沈砚", title = "",
                origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SPIRIT,
                root = CharacterGen.SpiritRoot(rootGrade, "水", "", intArrayOf(0, 0, 4, 0, 0)),
                wisdomScore = 8,
            ).copy(tier = tier, spiritStones = stones)

        require(ContentCatalog.SECTS.size == 7) {
            "应是七大宗门，实际 ${ContentCatalog.SECTS.size}"
        }
        require(fresh().sect == null) { "开局应为散修" }
        count(2)

        // 门槛：太虚只收上品以上（grade<=3）
        val midRoot = fresh(rootGrade = 5) // 下品
        require(!PanelContent.canJoin(midRoot, ContentCatalog.sectOf("taixu")!!)) {
            "下品灵根不该够太虚的门槛"
        }
        require(PanelContent.canJoin(fresh(rootGrade = 3), ContentCatalog.sectOf("taixu")!!)) {
            "上品灵根应够太虚的门槛"
        }
        // 青冥要筑基
        require(!PanelContent.canJoin(fresh(tier = 0), ContentCatalog.sectOf("qingming")!!)) {
            "练气不该够青冥的门槛（需筑基）"
        }
        require(PanelContent.canJoin(fresh(tier = 1), ContentCatalog.sectOf("qingming")!!)) {
            "筑基应够青冥的门槛"
        }
        count(4)

        // 入宗被拒时说清楚原因
        when (val r = PanelActions.joinSect(midRoot, "taixu")) {
            is PanelActions.Result.Rejected -> require(r.reason.contains("灵根")) {
                "拒绝理由应提到灵根，实际「${r.reason}」"
            }
            is PanelActions.Result.Ok -> throw IllegalArgumentException("下品灵根不该能进太虚")
        }
        count(1)

        // 入宗成功
        when (val r = PanelActions.joinSect(fresh(rootGrade = 3), "taixu")) {
            is PanelActions.Result.Ok -> {
                require(r.state.sectId == "taixu") { "应记下宗门 id" }
                require(r.state.sectContribution == 0) { "入宗贡献从 0 起" }
                require(r.state.sect?.name == "太虚宗") { "应能取回宗门" }
                count(3)
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException("够门槛却被拒：${r.reason}")
        }

        // 已入宗不能再投别家
        val joined = fresh(rootGrade = 3).copy(sectId = "taixu")
        require(PanelActions.joinSect(joined, "wanxiang") is PanelActions.Result.Rejected) {
            "已入宗不该允许再投别家"
        }
        count(1)

        // 捐献：10 灵石换 1 点贡献
        when (val r = PanelActions.contributeToSect(joined.copy(spiritStones = 25))) {
            is PanelActions.Result.Ok -> {
                require(r.state.spiritStones == 15) { "应扣 10 灵石，实际 ${r.state.spiritStones}" }
                require(r.state.sectContribution == 1) { "应得 1 点贡献，实际 ${r.state.sectContribution}" }
                count(2)
            }
            is PanelActions.Result.Rejected -> throw IllegalArgumentException("有灵石却被拒：${r.reason}")
        }
        require(
            PanelActions.contributeToSect(joined.copy(spiritStones = 5)) is PanelActions.Result.Rejected,
        ) { "灵石不足应被拒" }
        require(PanelActions.contributeToSect(fresh()) is PanelActions.Result.Rejected) {
            "散修不该能捐贡献"
        }
        count(2)

        // 贡献决定身份
        require(PanelContent.rankOf(0) == "外门弟子") { "0 贡献应是外门弟子" }
        require(PanelContent.rankOf(30) == "内门弟子") { "30 贡献应升内门，实际 ${PanelContent.rankOf(30)}" }
        require(PanelContent.rankOf(999) == "长老") { "高贡献应是长老" }
        count(3)

        // 月例：一个月发一次，不满一个月不发
        val member = joined.copy(sectId = "taixu") // 月例 6
        require(PanelActions.stipend(member, 0) == 0) { "0 天不该有月例" }
        require(PanelActions.stipend(member, 29) == 0) { "不满一个月不该发，实际 ${PanelActions.stipend(member, 29)}" }
        require(PanelActions.stipend(member, 30) == 6) { "满一个月应发 6，实际 ${PanelActions.stipend(member, 30)}" }
        require(PanelActions.stipend(member, 95) == 18) { "95 天应按 3 个月发 18，实际 ${PanelActions.stipend(member, 95)}" }
        require(PanelActions.stipend(fresh(), 365) == 0) { "散修没有月例" }
        count(5)

        // 宗门面板要能出内容，且入宗后包含捐献与库房兑换按钮
        val p = PanelContent.of(PanelContent.PANEL_SECT, member)
        require(p.rows.isNotEmpty()) { "宗门面板不该是空的" }
        require(p.actions.isNotEmpty() && p.actions[0].id == "sect:contribute") {
            "入宗后首个按钮应是捐献，实际 ${p.actions.map { it.id }}"
        }
        require(p.actions.any { it.id.startsWith("sect:claim:") }) {
            "入宗后应出现库房兑换按钮，实际 ${p.actions.map { it.id }}"
        }
        val free = PanelContent.of(PanelContent.PANEL_SECT, fresh(rootGrade = 3))
        require(free.actions.size == ContentCatalog.SECTS.size) {
            "散修应看到七家可投，实际 ${free.actions.size}"
        }
        count(4)
        line("    七家门槛 · 拒绝理由 · 入宗 · 捐献 · 身份阶梯 · 月例按月发")
    }

    // ── 三十一 · RunState 新字段向后兼容 ──────────────────────────
    line("\n[31] RunState 扩展字段与旧档反序列化兼容")
    run {
        val legacyJson = """
            {
              "gameId": "g-legacy",
              "name": "旧档修士",
              "originToken": "peasant",
              "pathToken": "sword",
              "rootGrade": 3,
              "rootAttribute": "金灵根",
              "rootDesc": "",
              "rootBars": [4, 0, 0, 0, 0],
              "wisdomTier": 2,
              "wisdomScore": 8,
              "techniques": ["sword_0"]
            }
        """.trimIndent()
        val loaded = JsonText.pretty.decodeFromString(RunState.serializer(), legacyJson)
        require(loaded.techLevel("sword_0") == 1) {
            "旧存档已学功法默认重数应为 1，实际 ${loaded.techLevel("sword_0")}"
        }
        require(loaded.effectiveMainTechnique() == "sword_0") {
            "未指定主修时应默认取第一部已学功法"
        }
        require(loaded.equippedArtifact() == null) { "旧存档默认无佩带法宝" }
        require(loaded.furnaceLevel == 0 && loaded.pillToxicity == 0 && !loaded.injured) {
            "旧存档丹炉/丹毒/伤势应落回安全默认值"
        }
        count(4)
        line("    旧档 JSON 反序列化无缝衔接 · 默认重数/主修/丹炉/丹毒全部正确")
    }

    // ── 三十二 · 目录表完整性（道途功法/丹方/法宝/宗门兑换）──────────
    line("\n[32] 目录表完整性与引用合法性")
    run {
        for (p in CharacterGen.Path.entries) {
            val pathTechs = ContentCatalog.techniquesFor(p.token)
            require(pathTechs.size == 3) { "道途 ${p.token} 应保留 3 部道途功法，实际 ${pathTechs.size}" }
        }
        for (r in ContentCatalog.RECIPES) {
            val item = ContentCatalog.itemOf(r.pillId)
            require(item != null && item.kind == ContentCatalog.ItemKind.PILL) {
                "丹方 ${r.id} 指向无效丹药 ${r.pillId}"
            }
        }
        for (a in ContentCatalog.ARTIFACTS) {
            require(a.stoneCost > 0 && (a.ironCost + a.boneCost + a.herbCost) > 0) {
                "法宝 ${a.id} 不应零成本打造"
            }
        }
        for (o in ContentCatalog.SECT_OFFERS) {
            require(ContentCatalog.sectOf(o.sectId) != null) { "兑换 ${o.id} 宗门不存在" }
            if (o.itemId.isNotEmpty()) require(ContentCatalog.itemOf(o.itemId) != null) { "兑换 ${o.id} 物品不存在" }
            if (o.techId.isNotEmpty()) require(ContentCatalog.techniqueOf(o.techId) != null) { "兑换 ${o.id} 功法不存在" }
            if (o.recipeId.isNotEmpty()) require(ContentCatalog.recipeOf(o.recipeId) != null) { "兑换 ${o.id} 丹方不存在" }
        }
        count(4)
        line("    道途功法/丹方/法宝/宗门兑换引用全部合法")
    }

    // ── 三十三 · 功法深度：残卷参悟、精进重数、主修、灵根契合 ────────
    line("\n[33] 功法深度：残卷参悟 · 重数精进 · 主修加成 · 灵根契合")
    run {
        fun mk(woodBar: Int = 4) = Timeline.startNewGame(
            gameId = "g-tech", name = "林青", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(3, if (woodBar >= 3) "木灵根" else "火灵根", "",
                if (woodBar >= 3) intArrayOf(0, woodBar, 0, 0, 0) else intArrayOf(0, 0, 0, 4, 0)),
            wisdomScore = 10,
        )

        val poor = mk().copy(spiritStones = 100)
        require(PanelActions.studyScrollTechnique(poor, "scroll_changchun") is PanelActions.Result.Rejected) {
            "没有残卷不应能参悟"
        }

        val ready = poor.withItemDelta("canjuan", 4)
        val studied = (PanelActions.studyScrollTechnique(ready, "scroll_changchun") as PanelActions.Result.Ok).state
        require("scroll_changchun" in studied.techniques) { "参悟后应学会长春吐纳术" }
        require(studied.countOf("canjuan") == 3) { "参悟应消耗 1 份残卷，剩 ${studied.countOf("canjuan")}" }
        require(studied.spiritStones == 80) { "参悟应扣 20 灵石，剩 ${studied.spiritStones}" }
        count(4)

        // 灵根契合：木灵根学木属《长春吐纳术》加成 > 火灵根学木属
        val fireSame = mk(woodBar = 0).withTechnique("scroll_changchun")
        require(
            ActionResolver.techniqueEffectiveBonus(studied, "scroll_changchun") >
                ActionResolver.techniqueEffectiveBonus(fireSame, "scroll_changchun"),
        ) { "木灵根修木属功法应高于无木灵根者" }

        // 精进重数 & 主修加成
        val upgraded = (PanelActions.upgradeTechnique(studied, "scroll_changchun") as PanelActions.Result.Ok).state
        require(upgraded.techLevel("scroll_changchun") == 2) { "精进后应为 2 重" }
        require(ActionResolver.techniqueMultiplier(upgraded) > ActionResolver.techniqueMultiplier(studied)) {
            "精进重数后功法总加成必须提高"
        }
        val mained = (PanelActions.setMainTechnique(upgraded, "scroll_changchun") as PanelActions.Result.Ok).state
        require(mained.mainTechnique == "scroll_changchun") { "应设为主修功法" }
        require(ActionResolver.techniqueMultiplier(mained) > ActionResolver.techniqueMultiplier(upgraded)) {
            "设为主修后功法总加成应再提高"
        }
        require(AiTurn.turnPrompt(mained, "外出走走").contains("长春吐纳术")) {
            "AI 回合上下文应包含当前主修功法"
        }
        count(6)
        line("    残卷参悟 · 灵根契合 · 精进重数 · 主修加成 · AI 提示词全通")
    }

    // ── 三十四 · 法宝系统：铸宝、佩带、刻纹、本命、战斗联动 ──────────
    line("\n[34] 法宝系统：铸宝 · 佩带 · 刻纹 · 祭本命 · 战斗护体与落伤")
    run {
        val base = Timeline.startNewGame(
            gameId = "g-art", name = "韩立", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(3, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 10,
        ).copy(tier = 1, spiritStones = 1000)
            .withItemDelta("xuantie", 20)
            .withItemDelta("shougu", 5)
            .withItemDelta("lingcao", 10)

        // 铸玄铁短剑与聚灵玉佩
        val afterSword = (PanelActions.craftArtifact(base, "sword_xuantie") as PanelActions.Result.Ok).state
        require(afterSword.artifacts.size == 1) { "应打造出 1 件法宝" }
        require(afterSword.equippedArtifactId == afterSword.artifacts[0].uid) { "首件法宝应自动佩带" }
        val afterJade = (PanelActions.craftArtifact(afterSword, "jade_peizhu") as PanelActions.Result.Ok).state
        val jadeUid = afterJade.artifacts.last().uid

        // 佩带聚灵玉佩：修炼效率提高
        val effNoArt = ActionResolver.cultivationEfficiency(base)
        val withJade = (PanelActions.toggleEquipArtifact(afterJade, jadeUid) as PanelActions.Result.Ok).state
        require(withJade.equippedArtifactId == jadeUid) { "应切换佩带为聚灵玉佩" }
        require(ActionResolver.cultivationEfficiency(withJade) > effNoArt) {
            "佩带聚灵玉佩应提升修炼效率"
        }
        count(4)

        // 1→6 纹必成
        var cur = withJade
        repeat(5) {
            cur = (PanelActions.engraveArtifact(cur, jadeUid) as PanelActions.Result.Ok).state
        }
        require(cur.equippedArtifact()?.runes == 6) {
            "连刻 5 次应稳定到达 6 纹，实际 ${cur.equippedArtifact()?.runes}"
        }

        // 祭炼本命（一人一命）
        val bound = (PanelActions.bindNatalArtifact(cur, jadeUid) as PanelActions.Result.Ok).state
        require(bound.natalArtifact()?.uid == jadeUid) { "应绑定本命法宝" }
        require(ActionResolver.cultivationEfficiency(bound) > ActionResolver.cultivationEfficiency(cur)) {
            "祭炼本命后法宝修炼加成应显著提高"
        }
        val swordUid = bound.artifacts.first().uid
        require(PanelActions.bindNatalArtifact(bound, swordUid) is PanelActions.Result.Rejected) {
            "已有本命法宝后不应允许再祭第二件"
        }
        count(4)

        // 佩带护心铜镜对比无宝：战斗受伤率降低；战败或受伤落到 RunState.injured
        val mirrorBase = (PanelActions.craftArtifact(base, "mirror_huxin") as PanelActions.Result.Ok).state
        val mirrorUid = mirrorBase.equippedArtifactId
        var mCur = mirrorBase
        repeat(5) { mCur = (PanelActions.engraveArtifact(mCur, mirrorUid) as PanelActions.Result.Ok).state }
        var hurtBare = 0
        var hurtMirror = 0
        for (seed in 1L..200L) {
            if (Combat.resolve(base, Combat.Report("强敌", 3, "win"), Rng(seed)).hurt) hurtBare++
            if (Combat.resolve(mCur, Combat.Report("强敌", 3, "win"), Rng(seed)).hurt) hurtMirror++
        }
        require(hurtMirror < hurtBare) {
            "6纹护心铜镜应显著降低越阶受伤次数：带镜 $hurtMirror vs 空手 $hurtBare"
        }
        val loseState = Combat.apply(base, Combat.resolve(base, Combat.Report("老怪", 4, "lose"), Rng(5L)))
        require(loseState.injured) { "战败后应落入负伤状态" }
        require(ActionResolver.cultivationEfficiency(loseState) < ActionResolver.cultivationEfficiency(base)) {
            "负伤后修得效率应被压制"
        }
        require(AiTurn.turnPrompt(mCur, "巡山").contains("护心铜镜")) {
            "AI 上下文应带入佩带法宝"
        }
        count(4)
        line("    铸宝 · 佩带增效 · 六纹稳 · 一人一本命 · 护心镜降伤 · 战败落伤")
    }

    // ── 三十五 · 丹房、丹毒与宗门兑换 ──────────────────────────────
    line("\n[35] 丹房筑炉炼丹 · 丹毒与清毒 · 破障冲关 · 宗门兑换")
    run {
        val base = Timeline.startNewGame(
            gameId = "g-alc", name = "药尘", title = "",
            origin = CharacterGen.Origin.MERCHANT, path = CharacterGen.Path.PILL,
            root = CharacterGen.SpiritRoot(2, "火灵根", "", intArrayOf(0, 0, 0, 4, 0)),
            wisdomScore = 12,
        ).copy(tier = 1, spiritStones = 800)
            .withItemDelta("lingcao", 30)
            .withItemDelta("shougu", 10)
            .withItemDelta("xuantie", 5)

        // 未筑炉不能炼丹
        require(PanelActions.brewPill(base, "recipe_juqi") is PanelActions.Result.Rejected) {
            "未筑炉不应允许开炉炼丹"
        }
        val f1 = (PanelActions.upgradeFurnace(base) as PanelActions.Result.Ok).state
        require(f1.furnaceLevel == 1) { "筑炉后应为 1 档丹炉" }

        // 多次开炉炼聚气丹：必有 rngState 推进且总能出丹
        var b = f1
        repeat(6) {
            b = (PanelActions.brewPill(b, "recipe_juqi") as PanelActions.Result.Ok).state
        }
        require(b.alchemyXp > 0 && b.rngState != f1.rngState) { "炼丹应增加心得并推进随机状态" }
        require(b.countOf("juqi_dan") > 0) { "丹修连炼 6 炉聚气丹不应全废" }
        count(4)

        // 丹毒压制与回春丹清毒治伤
        val toxic = base.copy(pillToxicity = 85, injured = true).withItemDelta("huichun_dan", 1)
        require(ActionResolver.cultivationEfficiency(toxic) < ActionResolver.cultivationEfficiency(base)) {
            "丹毒攻心应降低修得效率"
        }
        val healed = (PanelActions.consumePill(toxic, "huichun_dan") as PanelActions.Result.Ok).state
        require(!healed.injured && healed.pillToxicity == 60) {
            "回春丹应治伤并清 25 点丹毒，实际 injured=${healed.injured}, tox=${healed.pillToxicity}"
        }
        // 闭关能愈伤与化毒
        val afterRetreat = Timeline.advance(toxic, ActionResolver.Kind.RETREAT).first
        require(!afterRetreat.injured && afterRetreat.pillToxicity == 67) {
            "闭关应痊愈内伤并化去 18 点丹毒，实际 injured=${afterRetreat.injured}, tox=${afterRetreat.pillToxicity}"
        }
        count(3)

        // 破障丹加下次突破率，冲关后清零
        val withPz = base.withItemDelta("pozhang_dan", 1)
        val boosted = (PanelActions.consumePill(withPz, "pozhang_dan") as PanelActions.Result.Ok).state
        require(boosted.breakthroughBoost > 0.0) { "服破障丹后应有突破加成" }
        require(PanelActions.consumePill(boosted.withItemDelta("pozhang_dan", 1), "pozhang_dan") is PanelActions.Result.Rejected) {
            "破障药力尚存时不应允许重复服用"
        }
        val afterBt = Timeline.advance(boosted.copy(qi = boosted.breakthroughCost), ActionResolver.Kind.RETREAT).first
        require(afterBt.breakthroughBoost == 0.0) { "冲关之后破障药力应清零" }
        count(3)

        // 宗门兑换：贡献 30 可换内门秘传功法，且不扣累计贡献
        val sectMember = base.copy(sectId = "chixiao", sectContribution = 35)
        val claimed = (PanelActions.claimSectOffer(sectMember, "offer_chixiao_tech") as PanelActions.Result.Ok).state
        require("sect_chixiao_fire" in claimed.techniques) { "兑换后应习得赤霄宗秘传《焚炉真火诀》" }
        require(claimed.sectContribution == 35) { "宗门兑换不应扣减累计贡献" }
        require(PanelActions.claimSectOffer(claimed, "offer_chixiao_tech") is PanelActions.Result.Rejected) {
            "一次性宗门秘传不可重复兑换"
        }
        count(3)
        line("    筑炉开炉 · 丹毒/回春/闭关化毒 · 破障冲关 · 宗门兑换不掉阶 全通")
    }

    // ── 三十六 · 战斗引擎定胜负 + 筑基以上天劫渡劫 ──────────────────
    line("\n[36] 战斗引擎裁定胜负 · 筑基以上雷劫渡劫")
    run {
        val low = Timeline.startNewGame(
            gameId = "g-arb", name = "陈平安", title = "",
            origin = CharacterGen.Origin.PEASANT, path = CharacterGen.Path.BODY,
            root = CharacterGen.SpiritRoot(3, "土灵根", "", intArrayOf(0, 0, 0, 0, 4)),
            wisdomScore = 9,
        ).copy(tier = 0)
        val high = low.copy(tier = 3)

        var lowWins = 0
        var highWins = 0
        for (seed in 1L..200L) {
            if (Combat.arbitrateOutcome(low, Combat.Report("金丹修士", 2, "fought"), Rng(seed)).outcome == "win") lowWins++
            if (Combat.arbitrateOutcome(high, Combat.Report("练气散修", 0, "fought"), Rng(seed)).outcome == "win") highWins++
        }
        require(highWins > lowWins + 60) {
            "高境打低境胜率应显著高于低境打高境：highWins=$highWins vs lowWins=$lowWins"
        }

        // AiTurn 支持 "fought" 并裁定出胜负与结算文字
        val json = """{"narrative":"拔刀相向。","state_changes":{"days":2,"combat":{"enemy":"妖狼","enemy_realm":0,"outcome":"fought"}},"audit":{"verdict":"ok"}}"""
        val parsed = AiTurn.parse(json)!!
        require(parsed.changes.combat.fought) { "outcome=fought 应被判为已交战" }
        val (_, note) = AiTurn.applyWithNotes(high, parsed.changes)
        require(note.startsWith("胜妖狼") || note.startsWith("负于妖狼")) {
            "fought 应经引擎定胜负，实际 note=「$note」"
        }

        // 筑基以上渡劫：练气无雷劫，筑基有 2 道雷劫
        val qiRes = ActionResolver.attemptBreakthrough(low.copy(qi = low.breakthroughCost), Rng(2L))
        require(qiRes.tribulationStrikes == 0) { "练气→筑基不应有雷劫" }
        val zhuji = low.copy(tier = 1, qi = RealmCatalog.breakthroughCost(1))
        var sawPass = false
        var sawFailHurt = false
        for (seed in 1L..60L) {
            val res = ActionResolver.attemptBreakthrough(zhuji, Rng(seed))
            require(res.tribulationStrikes == 2) { "筑基→金丹应有 2 道天雷，实际 ${res.tribulationStrikes}" }
            if (res.success) sawPass = true
            if (!res.success && res.hurt) sawFailHurt = true
        }
        require(sawPass && sawFailHurt) { "筑基天劫 60 次样本中应兼有渡劫成功与失败落伤" }
        count(6)
        line("    引擎定胜负（低胜 $lowWins vs 高胜 $highWins/200）· 筑基雷劫全通")
    }

    // ── 三十七 · 人际互动 + 天下周期大事件 ──────────────────────────
    line("\n[37] 人际赠礼/切磋/80好感厚礼 · 天下周期大事件")
    run {
        val s0 = Timeline.startNewGame(
            gameId = "g-soc", name = "韩立", title = "",
            origin = CharacterGen.Origin.ORPHAN, path = CharacterGen.Path.SPIRIT,
            root = CharacterGen.SpiritRoot(3, "木灵根", "", intArrayOf(0, 4, 0, 0, 0)),
            wisdomScore = 10,
        ).copy(spiritStones = 300).withAffinityDelta("liulao", 70)

        // 赠礼 +8 → 78（仍不够 80 厚礼）
        val s1 = (PanelActions.giftNpc(s0, "liulao") as PanelActions.Result.Ok).state
        require(s1.affinityOf("liulao") == 78) { "赠礼应加 8 好感至 78" }
        require(PanelActions.claimNpcFavor(s1, "liulao") is PanelActions.Result.Rejected) {
            "好感 78 不应能领 80 门槛厚礼"
        }
        // 切磋 +4 → 82，再求厚礼成功且不可重复
        val s2 = (PanelActions.sparNpc(s1, "liulao") as PanelActions.Result.Ok).state
        require(s2.affinityOf("liulao") == 82 && s2.qi > s1.qi) { "切磋应涨好感与修为" }
        val s3 = (PanelActions.claimNpcFavor(s2, "liulao") as PanelActions.Result.Ok).state
        require(s3.countOf("shougu") == 2) { "柳老厚礼应赠兽骨×2" }
        require(PanelActions.claimNpcFavor(s3, "liulao") is PanelActions.Result.Rejected) {
            "厚礼不可重复领取"
        }

        // 推进超过 365 天触发九州周期大事件，并验证可参与
        var w = s3
        while (w.activeWorldEvent.isEmpty() && w.turn < 40) {
            w = Timeline.advance(w, ActionResolver.Kind.RETREAT).first
        }
        require(w.activeWorldEvent.isNotEmpty()) { "满 1 年后应自动触发九州周期大事件（elapsed=${w.elapsedDays}）" }
        val evPanel = PanelContent.of(PanelContent.PANEL_WORLD, w)
        require(evPanel.actions.any { it.id.startsWith("world:event:") }) {
            "天下面板应展示盛会参与按钮"
        }
        val actId = evPanel.actions.first { it.id.startsWith("world:event:") && it.enabled }.id
        val joinedEv = (PanelActions.dispatch(w, actId) as PanelActions.Result.Ok).state
        require(joinedEv.worldEventDone) { "参与大事件后应标为已参与" }
        require(PanelActions.dispatch(joinedEv, actId) is PanelActions.Result.Rejected) {
            "同一期大事件不应重复参与"
        }
        count(8)
        line("    人际赠礼/切磋/80厚礼 · 九州周期盛会触发与参与全通")
    }

    // ── 三十八 · 流式 SSE 解析 + 多篇幅 + 26回合多轮记忆压缩 ────────
    line("\n[38] SSE 解析 · 篇幅提示词 · 26 回合二三轮记忆压缩")
    run {
        val sseLine = """data: {"choices":[{"delta":{"content":"剑光一闪"}}]}"""
        require(XianAi.parseStreamDelta(sseLine) == "剑光一闪") { "SSE delta 解析失败" }
        require(XianAi.parseStreamDelta("data: [DONE]") == null) { "[DONE] 应返回 null" }
        require(XianAi.systemPrompt(XianAi.LENGTH_LONG).contains("1200")) { "高档提示词应包含长文字数引导" }
        require(XianAi.systemPrompt(XianAi.LENGTH_SHORT).contains("400")) { "低档提示词应包含短文字数引导" }

        // 模拟 26 回合：每攒够 10 条触发一次压缩，跨 4 轮压缩后验证上下文边界
        var mem = NarrativeMemory.State()
        var compressRounds = 0
        for (t in 1..26) {
            mem = mem.append(t, "第${t}回合：你在洛水坊市与韩立会面，得灵石十枚。")
            if (mem.shouldCompress()) {
                val batch = mem.batchToCompress()
                require(batch.size == NarrativeMemory.COMPRESS_BATCH) { "每批压缩应取 5 条" }
                mem = mem.afterCompress(t, "第${t}回合前在洛水坊市周旋。", listOf("与韩立交好(回合$t)"))
                compressRounds++
            }
        }
        require(compressRounds >= 3) { "26 回合应至少触发 3 轮压缩，实际 $compressRounds" }
        require(mem.compressed.size in 3..NarrativeMemory.MAX_COMPRESSED) {
            "压缩条目数异常：${mem.compressed.size}"
        }
        val prompt = NarrativeMemory.promptSection(mem)
        require(prompt.contains("【往事】") && prompt.contains("【近况】") && prompt.contains("与韩立交好")) {
            "多轮压缩后仍应完整保留硬事实与近况"
        }
        count(7)
        line("    SSE 解析 · 三档篇幅 · 26 回合 $compressRounds 轮记忆压缩与硬事实留存全通")
    }

    // ── 三十九 · 坐化轮回转世 ───────────────────────────────────────
    line("\n[39] 坐化兵解转世：带走一件遗泽重开一世")
    run {
        val old = Timeline.startNewGame(
            gameId = "g-old", name = "陆压", title = "",
            origin = CharacterGen.Origin.NOBLE, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(2, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 11,
        ).copy(tier = 2, alchemyXp = 14, dead = true)
            .withItemDelta("xuantie", 5)
            .copy(spiritStones = 300)
        val crafted = (PanelActions.craftArtifact(old.copy(dead = false), "sword_xuantie") as PanelActions.Result.Ok)
            .state.copy(dead = true)
        val bodyPanel = PanelContent.of(PanelContent.PANEL_BODY, crafted)
        require(bodyPanel.actions.any { it.id == "system:reincarnate" && it.enabled }) {
            "坐化后道体面板应出现可用「兵解转世」按钮"
        }
        val legacy = Timeline.buildReincarnationLegacy(crafted)
        require(legacy.pastLives == 1 && legacy.inheritedArtifact != null) { "应提取前世遗泽法宝" }

        val flow = CreationFlow("g-reborn", legacy = legacy)
        flow.pickOrigin(CharacterGen.Origin.PEASANT); flow.advance()
        flow.pickRootMode(CharacterGen.RootMode.FATE); flow.startRitual(); flow.advance()
        repeat(5) { i -> flow.answer(2); if (i < 4) flow.nextQuestion() }
        flow.settleWisdom(); flow.acceptWisdom(); flow.advance()
        flow.pickPath(CharacterGen.Path.PILL); flow.advance()
        flow.setName("陆压二世")
        val reborn = flow.finish()!!
        require(reborn.pastLives == 1 && !reborn.dead && reborn.artifacts.size == 1) {
            "转世后应为第2世、存活且自带前世法宝"
        }
        require(reborn.alchemyXp == 7 && reborn.countOf("canjuan") >= 1) {
            "转世应继承半数炼丹心得与残卷"
        }
        count(5)
        line("    坐化面板入口 · 遗泽提取 · 第二世带宝带残卷重修 全通")
    }

    // ── 四十 · 三国式叙事对齐：8种文风 · 3层确定性记忆 · hint/choices/deed/战报 ──
    line("\n[40] 三国式叙事对齐：文风 · 35回合阶段纪要 · 锚点 · 结构化战报/事迹")
    run {
        require(WritingStyles.LIST.size == 8) { "修仙线应有 8 种文风，实际 ${WritingStyles.LIST.size}" }
        require(WritingStyles.lengthById("short").id == "low" && WritingStyles.lengthById("long").id == "high") {
            "旧档篇幅 id 应平滑映射到 low/high"
        }
        val sysPrompt = AiTurn.systemPrompt("high", "jianxia")
        require(sysPrompt.contains("快意剑侠") && sysPrompt.contains("1200")) {
            "systemPrompt 应注入选定文风与三档字数口径"
        }

        // 35 回合确定性 3 层记忆：前 30 回合走出 2 回合窗口后合成阶段纪要，近 10 回合留全文
        var memState = Timeline.startNewGame(
            gameId = "g-mem3", name = "韩立", title = "",
            origin = CharacterGen.Origin.ORPHAN, path = CharacterGen.Path.SWORD,
            root = CharacterGen.SpiritRoot(2, "金灵根", "", intArrayOf(4, 0, 0, 0, 0)),
            wisdomScore = 10,
        )
        for (t in 1..35) {
            memState = memState.copy(
                turn = t,
                memory = memState.memory.appendTurn(
                    turn = t, year = 1, month = (t % 12) + 1, place = "洛水坊市",
                    input = "探访第${t}回", narration = "第${t}回合正文：你在坊市与柳老讨价还价，剑气微露。",
                    memoryLine = "回合${t}在洛水见柳老",
                    battleSummary = if (t == 12) "胜妖狼" else "",
                ),
            )
        }
        require(memState.memory.chapters.size == 1) { "35 回合后应生成 1 条 30 回合阶段纪要，实际 ${memState.memory.chapters.size}" }
        require(memState.memory.turns.count { it.narration.isNotEmpty() } == NarrativeMemory.RECENT_TURNS) {
            "仅最近 ${NarrativeMemory.RECENT_TURNS} 回合保留全文"
        }
        val memText = NarrativeMemory.promptSection(memState.memory)
        require(memText.contains("【阶段纪要") && memText.contains("【旧事摘要") && memText.contains("【最近 2 回合全文")) {
            "3 层记忆结构输出不完整"
        }
        val anchor = NarrativeMemory.continuityAnchor(memState)
        require(anchor.contains("【续写锚点") && anchor.contains("第35回合正文")) {
            "续写锚点应包含上一回合尾句"
        }

        // 解析 hint / choices / encounter / deeds / battle phases 并落账
        val rawJson = """
        {
          "narrative": "剑光掠过青石，那散修踉跄退开。",
          "hint": "灵力已损耗三成，坊市尚有丹药可补，柳老方才在巷口观战 —— 先走哪一步，全在你。",
          "choices": ["追击夺其储物袋", "收剑赴柳老茶肆", "回洞府打坐调息"],
          "memory": "洛水巷口退散修，柳老暗中观战",
          "scene": { "location": "洛水青石巷", "weather": "微雨", "time": "黄昏" },
          "encounter": [ { "id": "liulao", "level": "深交", "note": "巷口观战相助" } ],
          "deeds": { "liulao": "于洛水巷口出手解围" },
          "state_changes": {
            "days": 1,
            "combat": {
              "enemy": "灰袍散修",
              "enemy_realm": 0,
              "outcome": "fought",
              "tactics": "以逸待劳",
              "phases": [ { "name": "试探", "text": "飞剑先出，逼退半步。" }, { "name": "决胜", "text": "剑脊拍落，收势而立。" } ]
            }
          },
          "audit": { "verdict": "ok", "reason": "" }
        }
        """.trimIndent()
        val res = AiTurn.parse(rawJson)!!
        require(res.hint.contains("全在你") && res.choices.size == 3 && res.battlePhases.size == 2) {
            "AiTurn 应完整解析 hint / choices / battle.phases"
        }
        val applied = AiTurn.applyTurn(memState, res, "拔剑逼退散修")
        require(applied.state.npcRelationLevels["liulao"] == "深交") { "encounter 应写入相识分级" }
        require(applied.state.npcDeeds["liulao"]?.contains("于洛水巷口出手解围") == true) { "deeds 应写入人物事迹" }
        require(applied.battleDetail != null && applied.battleDetail!!.phases.size == 2) { "应生成修仙版战报详情" }
        val socialRows = PanelContent.of(PanelContent.PANEL_SOCIAL, applied.state).rows
        require(socialRows.any { it.value.contains("深交") } && socialRows.any { it.label == "事迹" }) {
            "人际面板应展示相识分级与人物事迹"
        }

        // 纪事三层回看 + 仅剧情/大事记过滤 + 重温按钮
        val storyOnly = PanelContent.chronicleRowsFiltered(applied.state, PanelContent.CHRONICLE_STORY)
        require(storyOnly.any { it.label.contains("近十回") } && storyOnly.any { it.value.contains("剑光掠过青石") }) {
            "仅剧情模式应包含近十回 AI 剧情原文"
        }
        val chronPanel = PanelContent.of(PanelContent.PANEL_CHRONICLE, applied.state)
        require(chronPanel.actions.any { it.id.startsWith("chronicle:turn:") && it.enabled }) {
            "纪事面板应提供可重温回合按钮"
        }
        count(13)
        line("    8种文风 · 3层确定性记忆 · 续写锚点 · hint/choices/deed/战报 · 纪事回看 全通")
    }
}
