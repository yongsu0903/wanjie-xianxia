package com.donghan.wanjie.engine

/**
 * 创角状态机 —— 纯逻辑，不碰 Canvas。
 *
 * ## 为什么单独抽出来
 *
 * 创角要跨五屏、有「重答一次」「再引一次」这类**只能用一次**的机会，
 * 还有「专精一属必须先选属性才能引气」这种门禁。
 * 这些规则写进 View 里，就只能靠手点验证 —— 而手点验证恰好是最容易漏的。
 *
 * 抽成纯逻辑后，无设备也能断言：按下第三次「再引一次」必定无效、
 * 逆天强引扣 15 年寿元、专精未选属性时按钮必须禁用。
 *
 * ## 与原型的关系
 *
 * 规则逐条对照 `docs/xiuxian.html`：
 *   - 五步顺序：出身 → 灵根 → 悟性 → 道途 → 定名
 *   - 悟性答完可**重答一问，仅一次**
 *   - 灵根引完可**再引一次，仅一次**（逆天强引的寿元代价每次都要付）
 */
class CreationFlow(
    /** 局号，用于派生随机种子。 */
    val gameId: String,
    private val rng: Rng = Rng(Rng.derive(gameId, "creation")),
    /** 轮回前世遗泽（首世为 null）。 */
    val legacy: ReincarnationLegacy? = null,
) {

    /** 五个步骤。 */
    enum class Step(val index: Int, val numeral: String, val label: String) {
        ORIGIN(0, "壹", "出身"),
        ROOT(1, "贰", "灵根"),
        WISDOM(2, "叁", "悟性"),
        PATH(3, "肆", "道途"),
        NAME(4, "伍", "定名"),
    }

    var step: Step = Step.ORIGIN
        private set

    // ── 第一步：出身 ───────────────────────────────────────────────────
    var origin: CharacterGen.Origin? = null
        private set

    // ── 第二步：灵根 ───────────────────────────────────────────────────
    var rootMode: CharacterGen.RootMode? = null
        private set
    var forcedElement: String? = null
        private set
    var root: CharacterGen.SpiritRoot? = null
        private set

    /** 「再引一次」是否已用掉。 */
    var rootRetried: Boolean = false
        private set

    /** 已支付的寿元代价（年）。逆天强引每引一次都付。 */
    var lifespanCostYears: Int = 0
        private set

    // ── 第三步：悟性 ───────────────────────────────────────────────────
    val answers: MutableList<Int?> = MutableList(CharacterGen.QUESTIONS.size) { null }
    var currentQuestion: Int = 0
        private set
    var wisdomRetried: Boolean = false
        private set
    var wisdomTier: Int? = null
        private set

    // ── 第四步：道途 ───────────────────────────────────────────────────
    var path: CharacterGen.Path? = null
        private set

    // ── 第五步：定名 ───────────────────────────────────────────────────
    var name: String = ""
        private set
    var title: String = ""
        private set

    // ── 门禁 ────────────────────────────────────────────────────────────

    /** 当前步骤能否前进。 */
    fun canAdvance(): Boolean = when (step) {
        Step.ORIGIN -> origin != null
        Step.ROOT -> root != null
        Step.WISDOM -> wisdomTier != null
        Step.PATH -> path != null
        Step.NAME -> name.trim().length >= 2
    }

    /** 「引气入体 / 引气入体 / 专精引气」按钮是否可用。 */
    /*
     * 这一条踩过坑：原型最初写成 `b.disabled = mode!=='attune'`，
     * 只有「专精一属」能解锁按钮，另外两条路线点了毫无反应
     * （用户报的「逆天强引没反应」就是它）。正确规则是：
     *   - 未选路线 → 禁用
     *   - 专精一属但未选属性 → 禁用
     *   - 其余 → 可用
     */
    fun canStartRitual(): Boolean {
        val m = rootMode ?: return false
        return if (m == CharacterGen.RootMode.ATTUNE) forcedElement != null else true
    }

    /** 引气按钮的文案（随所选路线变化）。 */
    fun ritualButtonLabel(): String {
        val m = rootMode ?: return "引 气 入 体"
        val shown = when (m) {
            CharacterGen.RootMode.DEFY -> "逆 天 强 引"
            CharacterGen.RootMode.ATTUNE -> "专 精 引 气"
            CharacterGen.RootMode.FATE -> "引 气 入 体"
        }
        return shown
    }

    // ── 操作 ────────────────────────────────────────────────────────────

    fun pickOrigin(o: CharacterGen.Origin) {
        if (step != Step.ORIGIN) return
        origin = o
    }

    /**
     * 选引气路线。切换路线会清掉已选的属性与已测的灵根 ——
     * 否则「先专精选火、再改顺天应命」会带着一个不起作用的属性往下走。
     */
    fun pickRootMode(m: CharacterGen.RootMode) {
        if (step != Step.ROOT) return
        if (rootMode != m) {
            rootMode = m
            forcedElement = null
            root = null
        }
    }

    fun pickElement(el: String) {
        if (step != Step.ROOT) return
        if (rootMode != CharacterGen.RootMode.ATTUNE) return
        if (el !in CharacterGen.ELEMENT_KEYS) return
        forcedElement = el
        root = null
    }

    /** 引气。返回测得的灵根。 */
    fun startRitual(): CharacterGen.SpiritRoot? {
        val m = rootMode ?: return null
        if (!canStartRitual()) return null

        // 逆天强引每次都要付寿元，包括「再引一次」
        if (m == CharacterGen.RootMode.DEFY) {
            lifespanCostYears += CharacterGen.DEFY_LIFESPAN_COST_YEARS
        }
        val r = CharacterGen.rollRoot(rng, m, if (m == CharacterGen.RootMode.ATTUNE) forcedElement else null)
        root = r
        return r
    }

    /** 「再引一次」是否可用（只能用一次）。 */
    fun canRetryRoot(): Boolean = root != null && !rootRetried

    /** 再引一次。不可用或不在灵根步骤时返回 null。 */
    fun retryRoot(): CharacterGen.SpiritRoot? {
        if (step != Step.ROOT) return null
        if (!canRetryRoot()) return null
        rootRetried = true
        return startRitual()
    }

    // ── 悟性 ────────────────────────────────────────────────────────────

    fun answer(optionIndex: Int) {
        if (step != Step.WISDOM) return
        if (wisdomTier != null) return // 已经结算，不能再改
        val q = CharacterGen.QUESTIONS.getOrNull(currentQuestion) ?: return
        if (optionIndex !in q.options.indices) return
        answers[currentQuestion] = optionIndex
    }

    /** 能否进入下一问。 */
    fun canGoNextQuestion(): Boolean =
        answers.getOrNull(currentQuestion) != null && currentQuestion < CharacterGen.QUESTIONS.lastIndex

    fun nextQuestion() {
        if (!canGoNextQuestion()) return
        currentQuestion++
    }

    /**
     * 作答并自动走到下一个**还没答**的问题；全部答完则结算。
     *
     * 这条规则原本写在 `CreationView.onCardTapped` 里 —— 只有真机能验证。
     * 抽到这里之后可以断言「点一下会发生什么」，这是它唯一的目的。
     *
     * ⚠ 记一笔我在这里犯过的错：我一度以为原界面逻辑有 bug（重答后要重点后面两问），
     * 并「修」了它。**那是假的** —— 实测可达状态里，`retryQuestion` 至多造成
     * 一个空缺，答上就全满了，`indexOfFirst` 与 `currentQuestion + 1` 完全等价。
     * 我那条声称能抓住它的断言也抓不住（返回路径根本走不到）。
     * 留 `indexOfFirst` 只是因为它把意图写清楚了，不是因为它修了什么。
     *
     * @return 结算出的悟性档位；尚未答完时返回 null
     */
    fun answerAndAdvance(optionIndex: Int): Int? {
        answer(optionIndex)
        if (answers.getOrNull(currentQuestion) == null) return null // 选项无效，原地不动

        if (allAnswered()) return settleWisdom()

        // 指向第一个未答的题 —— 与界面「下一题」的观感一致
        val nextIdx = answers.indexOfFirst { it == null }
        if (nextIdx >= 0) currentQuestion = nextIdx
        return null
    }

    fun prevQuestion() {
        if (currentQuestion > 0 && wisdomTier == null) currentQuestion--
    }

    /** 五问是否答完。 */
    fun allAnswered(): Boolean = answers.all { it != null }

    /** 结算悟性。未答完返回 null。 */
    fun settleWisdom(): Int? {
        if (!allAnswered()) return null
        val score = CharacterGen.wisdomScore(answers.map { it ?: 0 })
        val tier = CharacterGen.wisdomTier(score)
        wisdomTier = tier
        return tier
    }

    /** 「重答一问」是否可用（只能用一次）。 */
    fun canRetryQuestion(): Boolean = wisdomTier != null && !wisdomRetried

    /**
     * 重答第 [index] 问。
     *
     * 只允许一次。重答后悟性结算作废，需要重新答完全部五问。
     */
    fun retryQuestion(index: Int) {
        if (!canRetryQuestion()) return
        if (index !in CharacterGen.QUESTIONS.indices) return
        wisdomRetried = true
        answers[index] = null
        wisdomTier = null
        currentQuestion = index
    }

    /** 放弃重答，直接采用当前结果（原型里「接受」按钮）。 */
    fun acceptWisdom() {
        // 已经结算过就直接过；没结算则先结算
        if (wisdomTier == null) settleWisdom()
    }

    // ── 道途 / 定名 ────────────────────────────────────────────────────

    fun pickPath(p: CharacterGen.Path) {
        if (step != Step.PATH) return
        path = p
    }

    /** 姓名每次键入都调用。少于 2 字时不可前进（原型同规则）。 */
    fun setName(v: String) {
        if (step != Step.NAME) return
        name = v
    }

    fun setTitle(v: String) {
        if (step != Step.NAME) return
        title = v
    }

    // ── 步骤推进 ────────────────────────────────────────────────────────

    /** 前进一步。门禁不满足时返回 false。 */
    fun advance(): Boolean {
        if (!canAdvance()) return false
        val next = Step.entries.getOrNull(step.index + 1) ?: return false
        step = next
        return true
    }

    fun back(): Boolean {
        val prev = Step.entries.getOrNull(step.index - 1) ?: return false
        step = prev
        return true
    }

    /**
     * 收束成一份 [RunState]。
     *
     * 只有五步全部就绪才成功。逆天强引的寿元代价在这里落账 ——
     * 通过「预支已流逝天数」体现，而不是另开一个字段。
     */
    fun finish(): RunState? {
        val o = origin ?: return null
        val r = root ?: return null
        val w = wisdomTier ?: return null
        val p = path ?: return null
        if (name.trim().length < 2) return null

        val base = Timeline.startNewGame(
            gameId = gameId,
            name = name.trim(),
            title = title.trim(),
            origin = o,
            path = p,
            root = r,
            wisdomScore = CharacterGen.wisdomScore(answers.map { it ?: 0 }),
            legacy = legacy,
            applyOriginPerks = true,
        )
        // 逆天强引的寿元代价：从 bonusLifespanDays 扣减上限，不再虚增 elapsedDays 导致开局变 31 岁
        return if (lifespanCostYears > 0) {
            base.copy(bonusLifespanDays = base.bonusLifespanDays - lifespanCostYears * Lifespan.DAYS_PER_YEAR)
        } else {
            base
        }
    }
}
