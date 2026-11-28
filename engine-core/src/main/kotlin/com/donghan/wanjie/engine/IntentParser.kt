package com.donghan.wanjie.engine

/**
 * 自由文本行动输入 —— 把玩家写的一句话解析成一个**可执行的动作**。
 *
 * ## 先说清楚它不是什么
 *
 * 这**不是**语言模型，是一个**关键词匹配器**。它不认识语法，不理解意图，
 * 只做三件事：找关键词、按优先级选一个、把匹配到的词原样回给玩家看。
 *
 * 所以界面上必须把「我听懂了什么」显示出来（例如「理解为：闭关」），
 * 而不是假装自己读懂了整句话。玩家看得见匹配结果，就知道该怎么说才有效。
 *
 * ## 为什么放在引擎里
 *
 * 解析规则是纯逻辑，可以无设备断言 —— 而「玩家写了句话却没反应」
 * 这类问题在真机上极难定位。放在这里，边界情况（空输入、全角空格、
 * 一句话里出现两个动作、说了个没有的东西）都能逐条测。
 *
 * ## 优先级（从高到低）
 *
 * 1. **迁居**：必须同时出现「去向动词 + 州域名」，如「前往洛水坊市」
 * 2. **服丹**：出现丹药名，如「服下聚气丹」
 * 3. **扩建洞府**：出现「扩建 / 升级洞府」
 * 4. **四种基本行动**：打坐 / 闭关 / 游历 / 坊市
 * 5. 都不是 → [Intent.Unknown]，并说清楚能说什么
 *
 * 前三条优先，是因为它们更具体：「去洛水坊市」里同时含「坊市」，
 * 但它显然是迁居而不是逛集市。
 */
object IntentParser {

    /** 一次解析的结果。 */
    sealed class Intent {
        /** 执行一种基本行动。 */
        data class Act(val kind: ActionResolver.Kind, val matched: String) : Intent()

        /** 执行一个面板按钮（id 与 [PanelContent.Action.id] 同格式）。 */
        data class PanelAction(val actionId: String, val matched: String) : Intent()

        /** 没听懂。[reason] 直接显示给玩家，要说清楚能怎么讲。 */
        data class Unknown(val reason: String) : Intent()
    }

    /**
     * 只回答一个问题：这句话是不是修炼？
     *
     * 修炼走引擎（确定性数值、不花 API），其余全部交给模型。
     * 这里故意**不做完整意图识别** —— 探索/战斗的裁定是 AI 的事，
     * 关键词只用来分流那两条确定性的指令。
     */
    fun cultivationKindOf(raw: String): ActionResolver.Kind? {
        val t = normalize(raw)
        if (t.isEmpty()) return null
        RETREAT_WORDS.firstOrNull { t.contains(it) }?.let { return ActionResolver.Kind.RETREAT }
        MEDITATE_WORDS.firstOrNull { t.contains(it) }?.let { return ActionResolver.Kind.MEDITATE }
        return null
    }

    private val RETREAT_WORDS = listOf("闭关", "坐关", "闭死关", "苦修")
    private val MEDITATE_WORDS = listOf("打坐", "静坐", "盘坐", "吐纳", "调息", "入定", "修炼", "修行")

    /** 界面上的输入提示语。 */
    const val HINT = "写下你的行动，如「闭关」「服下聚气丹」「前往洛水坊市」"

    /** 给「没听懂」时列出的可用说法。 */
    val HELP = "可以这样说：打坐 / 闭关 / 游历 / 坊市、" +
        "服下某枚丹药、扩建洞府、前往某处州域。"

    // ── 关键词表 ────────────────────────────────────────────────────

    private val ACTION_WORDS: List<Pair<ActionResolver.Kind, List<String>>> = listOf(
        ActionResolver.Kind.MEDITATE to listOf(
            "打坐", "静坐", "盘坐", "吐纳", "调息", "入定", "修炼", "修行",
        ),
        ActionResolver.Kind.RETREAT to listOf(
            "闭关", "坐关", "闭死关", "苦修",
        ),
        ActionResolver.Kind.TRAVEL to listOf(
            "游历", "出游", "出行", "远行", "历练", "游山", "下山", "闯荡", "行走",
        ),
        ActionResolver.Kind.MARKET to listOf(
            "坊市", "集市", "交易", "采买", "变卖", "换些灵石",
        ),
    )

    private val MOVE_VERBS = listOf(
        "前往", "搬到", "迁往", "迁居", "移居", "远赴", "去往", "去",
    )

    private val CAVE_WORDS = listOf("扩建洞府", "扩建", "整修洞府", "升级洞府")

    private val PILL_VERBS = listOf("服下", "服用", "吃下", "吃", "服用丹药", "服丹")

    private val BUY_VERBS = listOf("买", "购", "采买", "买下", "购入")

    // ── 入口 ────────────────────────────────────────────────────────

    /**
     * 解析玩家输入。
     *
     * @param raw 玩家写的原文（可以有空格、标点）
     * @param state 当前局面 —— 用来查「身上有哪些丹药」「哪些州域」
     */
    fun parse(raw: String, state: RunState): Intent {
        val text = normalize(raw)
        if (text.isEmpty()) return Intent.Unknown("先写点什么吧。$HELP")

        // 1) 迁居：动词 + 州域名
        moveTo(text)?.let { return it }

        // 2) 买丹药：目前还没有购买系统，明说，不要假装懂
        buyPill(text)?.let { return it }

        // 3) 服丹
        consumePill(text, state)?.let { return it }

        // 4) 扩建洞府
        val cave = lastMatch(text, CAVE_WORDS)
        if (cave != null) return Intent.PanelAction("cave:upgrade", cave.first)

        // 5) 四种基本行动
        act(text)?.let { return it }

        return Intent.Unknown("没听懂「${raw.trim()}」。$HELP")
    }

    /**
     * 归一化：全角空格转半角、去掉首尾与中间多余的空白。
     *
     * 中文输入法常打出全角空格（U+3000），不处理的话「闭关　」会匹配不上。
     */
    fun normalize(raw: String): String =
        raw.replace('　', ' ')
            .replace("\r", "")
            .replace("\n", "")
            .trim()

    // ── 各条规则 ────────────────────────────────────────────────────

    private fun moveTo(text: String): Intent? {
        val verb = lastMatch(text, MOVE_VERBS) ?: return null
        // 州域名要出现在动词**之后**（「前往洛水坊市」而不是「洛水坊市那边我去过」）
        val after = text.substring(verb.second + verb.first.length)

        // 取最长匹配：洛水坊市 > 坊市（后者根本不是州域名，只是碰巧包含）
        val region = ContentCatalog.REGIONS
            .filter { after.contains(it.name) }
            .maxByOrNull { it.name.length }
            ?: return null

        return Intent.PanelAction("move:${region.id}", "${verb.first}${region.name}")
    }

    private fun buyPill(text: String): Intent? {
        val buy = lastMatch(text, BUY_VERBS) ?: return null
        val pill = ContentCatalog.ITEMS
            .filter { it.kind == ContentCatalog.ItemKind.PILL && text.contains(it.name) }
            .maxByOrNull { it.name.length }
            ?: return null
        return Intent.Unknown(
            "现在还买不了${pill.name}（「${buy.first}」这条玩法还没做）。" +
                "丹药眼下只能在游历途中偶得。",
        )
    }

    private fun consumePill(text: String, state: RunState): Intent? {
        val pill = ContentCatalog.ITEMS
            .filter { it.kind == ContentCatalog.ItemKind.PILL && text.contains(it.name) }
            .maxByOrNull { it.name.length }

        if (pill != null) {
            // 光提到丹药名不算要吃它 —— 得带服用的动词，或者整句就是丹药名。
            // 否则「聚气丹是什么」也会被当成「吃掉」，玩家会莫名其妙少一枚。
            val hasVerb = lastMatch(text, PILL_VERBS) != null
            val bareName = text == pill.name
            if (!hasVerb && !bareName) return null

            return if (state.countOf(pill.id) > 0) {
                Intent.PanelAction("pill:${pill.id}", pill.name)
            } else {
                Intent.Unknown("你身上没有${pill.name}。")
            }
        }

        // 只说了「服丹」没说哪一枚
        val verb = lastMatch(text, PILL_VERBS) ?: return null
        val owned = ContentCatalog.ITEMS.filter {
            it.kind == ContentCatalog.ItemKind.PILL && state.countOf(it.id) > 0
        }
        return when {
            owned.isEmpty() ->
                Intent.Unknown("你身上没有丹药。丹药只能在游历途中偶得。")

            owned.size == 1 ->
                Intent.PanelAction("pill:${owned.first().id}", "${verb.first}${owned.first().name}")

            else -> Intent.Unknown(
                "你有 ${owned.size} 种丹药，说清楚服哪一枚：" +
                    owned.joinToString("、") { it.name } + "。",
            )
        }
    }

    private fun act(text: String): Intent? {
        // 一句话里出现多个动作词时，**取最后出现的那个**。
        // 中文的习惯是「在坊市打坐」——状语在前、主动作在后，
        // 取最后一个才对应玩家真正想做的事。
        var best: Triple<ActionResolver.Kind, String, Int>? = null
        for ((kind, words) in ACTION_WORDS) {
            for (w in words) {
                val idx = text.lastIndexOf(w)
                if (idx < 0) continue
                val cur = best
                if (cur == null || idx > cur.third ||
                    (idx == cur.third && w.length > cur.second.length)
                ) {
                    best = Triple(kind, w, idx)
                }
            }
        }
        val b = best ?: return null
        return Intent.Act(b.first, b.second)
    }

    // ── 工具 ────────────────────────────────────────────────────────

    /** 返回（关键词, 出现位置）中**最靠后**的那个。 */
    private fun lastMatch(text: String, words: List<String>): Pair<String, Int>? {
        var best: Pair<String, Int>? = null
        for (w in words) {
            val idx = text.lastIndexOf(w)
            if (idx < 0) continue
            val cur = best
            if (cur == null || idx > cur.second ||
                (idx == cur.second && w.length > cur.first.length)
            ) {
                best = w to idx
            }
        }
        return best
    }
}
