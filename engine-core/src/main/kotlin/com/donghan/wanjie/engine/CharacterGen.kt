package com.donghan.wanjie.engine

/**
 * 创角：灵根 / 悟性 / 出身 / 道途。
 *
 * ## 数值来源
 *
 * 全部照抄原型 `docs/xiuxian.html`（用户已抽样 20 万次验证过的平衡，不得改动）：
 *   - 三条引气路线的灵根权重
 *   - 逆天强引的一成反噬
 *   - 悟性五问的分数与分档
 *
 * 实现方式从 JS 换成 Kotlin，**口径不变**。
 *
 * ## 一个必须记住的坑
 *
 * [SpiritRoot.grade] 越小越好：`0 = 神品`（最好），`6 = 废灵根`（最差）。
 * 任何「按品阶推数值」的公式都要先把它反过来用，否则会得出
 * 「神品修炼最慢」这种荒谬结果。
 */
object CharacterGen {

    // ── 灵根品阶 ────────────────────────────────────────────────────────

    val GRADE_NAMES = arrayOf("神品", "天品", "极品", "上品", "中品", "下品", "废灵根")
    val ELEMENT_KEYS = arrayOf("金", "木", "水", "火", "土")
    val SPECIAL_ROOTS = arrayOf("雷", "冰", "风", "混沌", "时空")

    /** 引气之法。 */
    enum class RootMode(val token: String) {
        /** 顺天应命：听凭天定，绝不出废灵根，但难有惊人命格。 */
        FATE("fate"),

        /** 专精一属：必得该属纯灵根，天品封顶（神品不可强求）。 */
        ATTUNE("attune"),

        /** 逆天强引：天品以上大增，代价是寿元 −15 年、一成可能反噬成废灵根。 */
        DEFY("defy"),
    }

    /**
     * 灵根权重表。**逐字取自原型**，不要「顺手调平衡」。
     *
     * 注意每张表只有 6 项（神品→下品），废灵根（gi=6）不在表里 ——
     * 它是逆天强引反噬时的特殊产物，不是正常抽取的结果。
     */
    val WEIGHTS_FATE = intArrayOf(0, 3, 7, 13, 42, 35)
    val WEIGHTS_ATTUNE = intArrayOf(0, 7, 15, 26, 35, 17)
    val WEIGHTS_DEFY = intArrayOf(5, 16, 24, 26, 18, 11)

    /** 逆天强引的反噬概率。原型实测 10.02%。 */
    const val DEFY_BACKLASH_CHANCE = 0.10

    /** 逆天强引的寿元代价（年）。 */
    const val DEFY_LIFESPAN_COST_YEARS = 15

    fun weightsFor(mode: RootMode): IntArray = when (mode) {
        RootMode.FATE -> WEIGHTS_FATE
        RootMode.ATTUNE -> WEIGHTS_ATTUNE
        RootMode.DEFY -> WEIGHTS_DEFY
    }

    /**
     * 灵根。
     *
     * @param grade 0=神品 … 6=废灵根。**越小越好**。
     * @param attribute 如「火灵根」「金水双灵根」「五行伪灵根」
     * @param bars 五行亲和向量 [金,木,水,火,土]，每项 0–4
     * @param waste 是否逆天反噬造成的废灵根
     * @param forced 是否用了专精一属
     */
    data class SpiritRoot(
        val grade: Int,
        val attribute: String,
        val description: String,
        val bars: IntArray,
        val waste: Boolean = false,
        val forced: Boolean = false,
    ) {
        // IntArray 是引用类型，data class 自动生成的 equals/hashCode 退化成引用比较 ——
        // 存档往返比对时会误判「不等」。这里显式实现。
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is SpiritRoot) return false
            return grade == other.grade &&
                attribute == other.attribute &&
                description == other.description &&
                bars.contentEquals(other.bars) &&
                waste == other.waste &&
                forced == other.forced
        }

        override fun hashCode(): Int {
            var r = grade
            r = 31 * r + attribute.hashCode()
            r = 31 * r + description.hashCode()
            r = 31 * r + bars.contentHashCode()
            r = 31 * r + waste.hashCode()
            r = 31 * r + forced.hashCode()
            return r
        }
    }

    private val GRADE_DESCS = arrayOf(
        "传说中的异变灵根，纯粹而不可思议。上古剑仙十之七八出自此根。测灵场轰然，长老手中的玉简碎了一地。",
        "双属相生，根骨清晰。宗门长老见之，皆叹天赐之才。",
        "灵根纯净，百中无一。寻常门派若得此子，可作一代真传。",
        "两脉相容，底子不差。用心修炼，前途可期。",
        "三脉杂糅，须多下苦功。但并非无望——修行路上，勤字当头。",
        "五属皆有，皆不纯粹。进境迟缓，好在广博者未尝不能另辟蹊径。",
    )

    /**
     * 按引气之法生成灵根。
     *
     * @param forcedElement 专精一属时指定的属性（金/木/水/火/土），其余情况传 null
     */
    fun rollRoot(rng: Rng, mode: RootMode, forcedElement: String? = null): SpiritRoot {
        // 逆天强引 · 一成反噬
        if (mode == RootMode.DEFY && rng.nextDouble() < DEFY_BACKLASH_CHANCE) {
            return SpiritRoot(
                grade = 6,
                attribute = "五行杂糅",
                description = "强引之力反噬己身。聚灵石炸出五色杂光，随即黯淡下去。测灵场一片死寂" +
                    "——方才那声闷响，像是天地替你叹了口气。正道难行，但逆天改命之人，往往从此起步。",
                bars = intArrayOf(1, 1, 1, 1, 1),
                waste = true,
            )
        }

        val grade = rng.pickWeighted(weightsFor(mode))

        val bars = IntArray(5)
        val attribute: String

        if (grade == 0) {
            // 神品 · 异变灵根（雷/冰/风/混沌/时空），五行全 2、随机一属 4
            val el = SPECIAL_ROOTS[rng.nextInt(SPECIAL_ROOTS.size)]
            attribute = "${el}灵根"
            bars.fill(2)
            bars[rng.nextInt(5)] = 4
            return SpiritRoot(grade, attribute, GRADE_DESCS[0], bars)
        }

        // 属性数量：专精一属必得纯灵根；否则按品阶查表 [0,2,1,2,3,5]
        val n = if (mode == RootMode.ATTUNE) 1 else COUNT_BY_GRADE[grade]
        val pool = ELEMENT_KEYS.toMutableList()
        val picked = mutableListOf<String>()

        if (forcedElement != null) {
            picked.add(forcedElement)
            pool.remove(forcedElement)
        }
        while (picked.size < n && pool.isNotEmpty()) {
            picked.add(pool.removeAt(rng.nextInt(pool.size)))
        }

        picked.forEachIndexed { i, e ->
            // 首属为主（4），其余：上品及以上给 3，中品以下给 2
            bars[ELEMENT_KEYS.indexOf(e)] = if (i == 0) 4 else if (grade <= 3) 3 else 2
        }

        attribute = when (picked.size) {
            1 -> "${picked[0]}灵根"
            2 -> picked.joinToString("") + "双灵根"
            3 -> picked.joinToString("") + "三灵根"
            else -> "五行伪灵根"
        }

        return SpiritRoot(
            grade = grade,
            attribute = attribute,
            description = GRADE_DESCS.getOrElse(grade) { "" },
            bars = bars,
            forced = forcedElement != null,
        )
    }

    /** 各品阶的灵根属性数量。下标 = grade，取自原型 `[0,2,1,2,3,5][gi]`。 */
    private val COUNT_BY_GRADE = intArrayOf(0, 2, 1, 2, 3, 5, 0)

    // ── 悟性 ────────────────────────────────────────────────────────────

    /** 悟性分档（分数由高到低）。 */
    val WISDOM_GRADES = arrayOf("天纵", "通慧", "颖悟", "凡俗", "愚钝")

    private val WISDOM_DESCS = arrayOf(
        "天人感应，万法入心。顿悟常至，融合路线可期。",
        "聪颖敏锐，举一反三。进境顺畅，机缘把握出众。",
        "心思细腻，悟性过人。比常人多几分感知，够用了。",
        "心思平常，无甚天赋，唯有勤能补拙。",
        "大巧若拙。进境极慢，但根基分外稳固——或许是另一种天赋。",
    )

    /** 悟性提问。每问四个选项，分值 0–3。 */
    data class Question(val text: String, val options: List<Option>)
    data class Option(val text: String, val score: Int)

    val QUESTIONS = listOf(
        Question(
            "师尊当着你的面演示了一遍剑诀，共十二式。你只看了一遍，领会了多少？",
            listOf(
                Option("不过依样画葫芦，记住了招式顺序。", 0),
                Option("看出了每式的发力路径，大概能仿出七八分。", 1),
                Option("察觉到剑势的起承转合有一条内在脉络，记住了那条脉络。", 2),
                Option("看到了招式背后的剑意走势，记住的是意，不是形。", 3),
            ),
        ),
        Question(
            "闭关打坐，心绪忽然杂乱，各种念头涌上来。你如何应对？",
            listOf(
                Option("强行压下，越压越乱，最终放弃打坐。", 0),
                Option("随念头飘了一会儿，慢慢平复。", 1),
                Option("观察念头起灭，不追也不压，等它自散。", 2),
                Option("发现杂念其实有规律，心绪一动便知根由，顺势化解。", 3),
            ),
        ),
        Question(
            "你修的是火系功法。眼前有一堵厚厚的冰墙挡路，法术用不上。你怎么做？",
            listOf(
                Option("绕路走，法术用不上就不用。", 0),
                Option("用真气硬推，慢慢消融。", 1),
                Option("找冰墙裂缝，借力撬开薄弱处。", 2),
                Option("想到水能灭火，火极生水，试着以火意逆运，激出冰的脆性。", 3),
            ),
        ),
        Question(
            "路过一片古战场废墟，你忽然心悸，像是有什么在低鸣。同行的人说什么都没有。你怎么想？",
            listOf(
                Option("大概是错觉，不去理会。", 0),
                Option("有点不安，想快点离开。", 1),
                Option("停下来感受，觉得这种悸动有些异常，可能是机缘，也可能是凶地。", 2),
                Option("心悸里似乎藏着一股被压制的残余法意，你试着感知它的指向。", 3),
            ),
        ),
        Question(
            "修炼有成的小师叔在集市上随手打翻了一个凡人摊贩的货物，扬长而去，没有补偿。你在旁边看见了。",
            listOf(
                Option("修士行事，本就如此，当作没看见。", 0),
                Option("心里有些不舒服，但不敢多嘴。", 1),
                Option("走过去帮那个凡人把货物捡起来。", 2),
                Option("先帮凡人，再找机会私下问小师叔这样做是否妥当。", 3),
            ),
        ),
    )

    /** 五问总分（0–15）。answers 是每问选中的选项下标。 */
    fun wisdomScore(answers: List<Int>): Int {
        var s = 0
        answers.forEachIndexed { qi, ai ->
            val q = QUESTIONS.getOrNull(qi) ?: return@forEachIndexed
            s += q.options.getOrNull(ai)?.score ?: 0
        }
        return s
    }

    /**
     * 分数 → 悟性档位下标（0 = 天纵，最好）。
     *
     * 分档阈值逐字取自原型：`>=13 天纵 / >=10 通慧 / >=7 颖悟 / >=4 凡俗 / 其余 愚钝`。
     * 五问满分 15，所以「天纵」需要几乎每题都答到最优解。
     */
    fun wisdomTier(score: Int): Int = when {
        score >= 13 -> 0
        score >= 10 -> 1
        score >= 7 -> 2
        score >= 4 -> 3
        else -> 4
    }

    fun wisdomGrade(tier: Int): String = WISDOM_GRADES[tier.coerceIn(0, 4)]

    fun wisdomDesc(tier: Int): String = WISDOM_DESCS[tier.coerceIn(0, 4)]

    // ── 出身 / 道途 ─────────────────────────────────────────────────────

    enum class Origin(val token: String, val label: String) {
        PEASANT("peasant", "寒门布衣"),
        MERCHANT("merchant", "商贾之子"),
        NOBLE("noble", "将门遗孤"),
        ORPHAN("orphan", "山野孤儿"),
    }

    enum class Path(val token: String, val label: String) {
        SPIRIT("spirit", "灵修"),
        BODY("body", "体修"),
        PILL("pill", "丹修"),
        SWORD("sword", "剑修"),
        DEMON("demon", "魔修"),
        EVIL("evil", "邪修"),
    }

    fun originOf(token: String?): Origin? = Origin.entries.firstOrNull { it.token == token }
    fun pathOf(token: String?): Path? = Path.entries.firstOrNull { it.token == token }
}
