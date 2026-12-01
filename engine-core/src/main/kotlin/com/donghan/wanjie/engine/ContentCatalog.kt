package com.donghan.wanjie.engine

/**
 * 内容目录 —— 州域 / 洞府 / 功法 / 物品 / 人物。
 *
 * ## 为什么单独一个文件
 *
 * 这些都是**只读数据表**：改平衡只改这里，不动逻辑。
 * 里面对数值的每一条都附了它**怎么影响游戏** —— 目录里出现一个
 * 没有任何效果的条目，那就是装饰品，不是内容。
 *
 * 六个面板（储物 / 丹房 / 功法 / 洞府 / 人际 / 天下）全部由这张表驱动。
 */
object ContentCatalog {

    // ── 州域（天下面板）──────────────────────────────────────────────

    /**
     * 一处州域。
     *
     * @param spirit 灵机浓度：**直接乘进修得效率**（0.90–1.20）
     * @param trade  商路通达度：**直接乘进坊市收入**（0.7–1.5）
     */
    data class Region(
        val id: String,
        val name: String,
        val desc: String,
        val spirit: Double,
        val trade: Double,
    )

    val REGIONS = listOf(
        Region("qingniu", "青牛村", "你出生的地方。灵机稀薄，但人情厚。", 0.90, 0.8),
        Region("yunlu", "云麓山", "山门所在，灵脉平缓，最适合打基础。", 1.00, 1.0),
        Region("luoshui", "洛水坊市", "商贾云集，灵石易得，灵气却杂。", 0.95, 1.5),
        Region("luoxia", "落霞谷", "晚霞终年不散，灵机较厚。", 1.10, 0.9),
        Region("xuanbing", "玄冰原", "苦寒之地，灵机极盛，常人待不住。", 1.20, 0.7),
        Region("wuyai", "无涯海", "风波险恶，机缘与凶险并存。", 1.05, 1.2),
    )

    /** 出生地。 */
    const val START_REGION = "qingniu"

    fun regionOf(id: String?): Region =
        REGIONS.firstOrNull { it.id == id } ?: REGIONS.first()

    /** 游历时会去的别的州域（排除当前所在地）。 */
    fun otherRegions(id: String?): List<Region> = REGIONS.filter { it.id != id }

    // ── 洞府（洞府面板）──────────────────────────────────────────────

    /**
     * 一档洞府。
     *
     * @param bonus 洞府对修得效率的加成倍率
     */
    data class Cave(val level: Int, val name: String, val desc: String, val bonus: Double)

    val CAVES = listOf(
        Cave(0, "借住山野", "无有定所，露宿荒野，聊胜于无。", 1.00),
        Cave(1, "茅庐", "遮风避雨，总算能静下心来。", 1.10),
        Cave(2, "石室", "凿石为室，灵机可聚，闭关不必再担心野兽。", 1.20),
        Cave(3, "灵窟", "寻得一处灵脉支流，打坐时如沐温泉。", 1.32),
        Cave(4, "洞天", "自成一界的洞天福地，外界的喧嚣传不进来。", 1.45),
        Cave(5, "福地", "灵气自生的真正福地，千年难遇。", 1.60),
    )

    fun caveOf(level: Int): Cave = CAVES[level.coerceIn(0, CAVES.lastIndex)]

    /**
     * 扩建到下一档要花的灵石。
     *
     * 递增得很陡（60 → 1500）：洞府是长期投入，不该一开局就建满。
     * 已到顶时返回 null。
     */
    fun caveUpgradeCost(level: Int): Int? = when (level.coerceIn(0, CAVES.lastIndex)) {
        0 -> 60
        1 -> 200
        2 -> 500
        3 -> 900
        4 -> 1500
        else -> null
    }

    /**
     * 扩建所需的最低境界。
     *
     * 洞府等级不能超过「境界 + 1」—— 否则会在练气期就住进福地，
     * 那等于跳过了整个成长曲线。
     */
    fun caveRequiredTier(level: Int): Int = (level - 1).coerceAtLeast(0)

    // ── 功法（功法面板）──────────────────────────────────────────────

    enum class TechSource { PATH, SCROLL, SECT }

    /**
     * 一部功法。
     *
     * @param minTier         修到这一境界时自动习得（或参悟最低门槛）
     * @param bonus           **直接乘进修得效率**的基础加成（1 + Σ有效加成）
     * @param rank            品阶（黄阶 / 玄阶 / 地阶 / 天阶）
     * @param element         属性（空=无属；金/木/水/火/土/雷/风，用于灵根契合）
     * @param source          来源：道途自悟 / 残卷参悟 / 宗门兑换
     * @param sectId          宗门功法归属宗门 id
     * @param reqContribution 兑换所需宗门贡献
     * @param scrollCost      参悟所需残卷数
     * @param stoneCost       参悟/兑换所需灵石
     * @param combatBonus     战斗护体与攻伐加成（供 [Combat] 使用）
     */
    data class Technique(
        val id: String,
        val pathToken: String,
        val name: String,
        val minTier: Int,
        val desc: String,
        val bonus: Double,
        val rank: String = "黄阶",
        val element: String = "",
        val source: TechSource = TechSource.PATH,
        val sectId: String = "",
        val reqContribution: Int = 0,
        val scrollCost: Int = 0,
        val stoneCost: Int = 0,
        val combatBonus: Double = 0.0,
    )

    private fun techs(
        path: String,
        names: Array<String>,
        tiers: IntArray,
        descs: Array<String>,
        bonuses: DoubleArray,
        combatBonuses: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
    ) = names.indices.map { i ->
        val rank = when (i) {
            0 -> "黄阶"
            1 -> "玄阶"
            else -> "地阶"
        }
        Technique(
            id = "${path}_$i",
            pathToken = path,
            name = names[i],
            minTier = tiers[i],
            desc = descs[i],
            bonus = bonuses[i],
            rank = rank,
            combatBonus = combatBonuses.getOrElse(i) { 0.0 },
        )
    }

    val TECHNIQUES: List<Technique> = buildList {
        addAll(
            techs(
                "spirit",
                arrayOf("引气诀", "周天玄功", "太虚化气篇"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "最基础的吐纳法门，人人都会，但根基打得牢。",
                    "真气行满周天，收放之间不再滞涩。",
                    "化天地之气为己用，举手投足皆是修行。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
                doubleArrayOf(0.0, 0.04, 0.08),
            ),
        )
        addAll(
            techs(
                "body",
                arrayOf("淬体诀", "铜皮铁骨功", "不灭金身经"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "以药力熬炼皮肉，日夜不辍。",
                    "筋骨如铁，寻常刀剑难伤。",
                    "肉身即道场，伤得越重，恢复得越快。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
                doubleArrayOf(0.04, 0.09, 0.16),
            ),
        )
        addAll(
            techs(
                "pill",
                arrayOf("丹火初解", "药性通考", "九转丹经"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "识得百草寒热，能把药性熬出来。",
                    "知其然亦知其所以然，配伍不再靠猜。",
                    "九转炉火，可将凡药炼成续命之物。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
            ),
        )
        addAll(
            techs(
                "sword",
                arrayOf("初执剑诀", "御剑术", "万剑归宗"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "剑是手的延伸，先学会握稳。",
                    "人剑合一，剑光可及十里。",
                    "心中无剑，处处是剑。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
                doubleArrayOf(0.04, 0.09, 0.16),
            ),
        )
        addAll(
            techs(
                "demon",
                arrayOf("噬灵诀", "血煞功", "天魔解体大法"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "夺他人之灵以补己身，进境极快，心魔亦生。",
                    "以血为引，杀伐之气助长修为。",
                    "相传练至极致可舍身成魔，无人见过。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
                doubleArrayOf(0.03, 0.08, 0.14),
            ),
        )
        addAll(
            techs(
                "evil",
                arrayOf("阴煞入门", "蚀骨阴经", "万煞归元"),
                intArrayOf(0, 3, 6),
                arrayOf(
                    "聚阴煞之气入体，正道修士闻之色变。",
                    "一道阴气可蚀人根基，也能蚀自己的。",
                    "万煞归元，从此再无退路。",
                ),
                doubleArrayOf(0.10, 0.22, 0.40),
                doubleArrayOf(0.03, 0.07, 0.12),
            ),
        )
    }

    /** 残卷可参悟的散传/古修功法（不再白捡残卷无用）。 */
    val SCROLL_TECHNIQUES: List<Technique> = listOf(
        Technique(
            id = "scroll_changchun",
            pathToken = "all",
            name = "长春吐纳术",
            minTier = 0,
            desc = "采草木生发之意，气息绵长，根基稳而少燥。",
            bonus = 0.08,
            rank = "黄阶",
            element = "木",
            source = TechSource.SCROLL,
            scrollCost = 1,
            stoneCost = 20,
        ),
        Technique(
            id = "scroll_guixi",
            pathToken = "all",
            name = "龟息敛气诀",
            minTier = 1,
            desc = "吐纳沉厚如龟伏土中，护住心脉，少受重创。",
            bonus = 0.10,
            rank = "玄阶",
            element = "土",
            source = TechSource.SCROLL,
            scrollCost = 2,
            stoneCost = 60,
            combatBonus = 0.08,
        ),
        Technique(
            id = "scroll_jifeng",
            pathToken = "all",
            name = "御风行气录",
            minTier = 1,
            desc = "气息轻灵如风行林梢，进退皆快人半步。",
            bonus = 0.12,
            rank = "玄阶",
            element = "风",
            source = TechSource.SCROLL,
            scrollCost = 2,
            stoneCost = 65,
            combatBonus = 0.06,
        ),
        Technique(
            id = "scroll_leiyin",
            pathToken = "all",
            name = "九霄引雷篇",
            minTier = 2,
            desc = "引天雷淬炼经脉，凶险异常，威能亦冠绝同阶。",
            bonus = 0.18,
            rank = "地阶",
            element = "雷",
            source = TechSource.SCROLL,
            scrollCost = 4,
            stoneCost = 180,
            combatBonus = 0.15,
        ),
    )

    /** 七大宗门各自的镇派/内门秘传功法。 */
    val SECT_TECHNIQUES: List<Technique> = listOf(
        Technique(
            id = "sect_taixu_heart", pathToken = "all", name = "太虚清心诀", minTier = 0,
            desc = "太虚宗外门以上真传，气机纯正绵密，不走偏锋。",
            bonus = 0.14, rank = "玄阶", source = TechSource.SECT, sectId = "taixu",
            reqContribution = 30, stoneCost = 80, combatBonus = 0.05,
        ),
        Technique(
            id = "sect_tianzhu_war", pathToken = "all", name = "破军战诀", minTier = 0,
            desc = "天枢宗搏杀心法，气势越猛，招式越利。",
            bonus = 0.10, rank = "玄阶", element = "金", source = TechSource.SECT, sectId = "tianzhu",
            reqContribution = 30, stoneCost = 80, combatBonus = 0.14,
        ),
        Technique(
            id = "sect_qingming_blood", pathToken = "all", name = "幽冥血煞经", minTier = 1,
            desc = "青冥宗狠辣法门，以杀气凝丹元，进境极迅。",
            bonus = 0.15, rank = "玄阶", source = TechSource.SECT, sectId = "qingming",
            reqContribution = 30, stoneCost = 90, combatBonus = 0.12,
        ),
        Technique(
            id = "sect_chixiao_fire", pathToken = "all", name = "焚炉真火诀", minTier = 0,
            desc = "赤霄宗火法要义，既能御敌，亦助炉火纯青。",
            bonus = 0.14, rank = "玄阶", element = "火", source = TechSource.SECT, sectId = "chixiao",
            reqContribution = 30, stoneCost = 80, combatBonus = 0.08,
        ),
        Technique(
            id = "sect_xuanming_ice", pathToken = "all", name = "玄冥寒渊诀", minTier = 1,
            desc = "玄冥宗北渊密传，凝水寒之气，威压极重。",
            bonus = 0.18, rank = "地阶", element = "水", source = TechSource.SECT, sectId = "xuanming",
            reqContribution = 30, stoneCost = 100, combatBonus = 0.10,
        ),
        Technique(
            id = "sect_wanxiang_arts", pathToken = "all", name = "百艺通玄篇", minTier = 0,
            desc = "万象宗兼收并蓄的总纲，不挑灵根，百无禁忌。",
            bonus = 0.12, rank = "玄阶", source = TechSource.SECT, sectId = "wanxiang",
            reqContribution = 30, stoneCost = 70, combatBonus = 0.04,
        ),
        Technique(
            id = "sect_wujiu_law", pathToken = "all", name = "无咎守正诀", minTier = 0,
            desc = "无咎宗正道根基，守御有度，稳中求进。",
            bonus = 0.13, rank = "玄阶", element = "土", source = TechSource.SECT, sectId = "wujiu",
            reqContribution = 30, stoneCost = 80, combatBonus = 0.09,
        ),
    )

    val ALL_TECHNIQUES: List<Technique> = TECHNIQUES + SCROLL_TECHNIQUES + SECT_TECHNIQUES

    fun techniquesFor(pathToken: String): List<Technique> =
        TECHNIQUES.filter { it.pathToken == pathToken }.sortedBy { it.minTier }

    fun scrollTechniques(): List<Technique> = SCROLL_TECHNIQUES

    fun sectTechniquesFor(sectId: String): List<Technique> =
        SECT_TECHNIQUES.filter { it.sectId == sectId }

    fun techniqueOf(id: String): Technique? = ALL_TECHNIQUES.firstOrNull { it.id == id }

    /** 功法重数名称。 */
    fun techLevelName(level: Int): String = when (level.coerceIn(1, 3)) {
        1 -> "初窥"
        2 -> "小成"
        else -> "圆满"
    }

    /** 功法精进到下一重所需（当前 1→2 或 2→3）：(残卷, 灵石, 最低境界)。 */
    fun techUpgradeCost(currentLevel: Int, baseTier: Int): Triple<Int, Int, Int>? = when (currentLevel) {
        1 -> Triple(1, 30, baseTier)
        2 -> Triple(2, 80, (baseTier + 1).coerceAtMost(RealmCatalog.maxTier))
        else -> null
    }

    /** 开局自带的第一部功法（各道途的第一部）。 */
    fun startingTechnique(pathToken: String): Technique? =
        techniquesFor(pathToken).firstOrNull()

    /** 修到 [tier] 时应当习得、但尚未习得的功法。 */
    fun techniquesUnlockedAt(pathToken: String, tier: Int, learned: List<String>): List<Technique> =
        techniquesFor(pathToken).filter { it.minTier <= tier && it.id !in learned }

    // ── 物品（储物 / 丹房面板）──────────────────────────────────────

    enum class ItemKind { MATERIAL, PILL, SCROLL }

    /**
     * 一件物品。
     *
     * @param qiPercent         服用后补的修为 = 当前突破所需 × 这个比例（仅丹药）
     * @param lifeDays          服用后延寿天数（仅丹药）
     * @param toxicity          服丹产生的丹毒变化（负值为清毒，仅丹药）
     * @param healInjury        是否疗愈内伤（仅丹药）
     * @param breakthroughBonus 赋予下一次突破的成功率加成（仅丹药）
     */
    data class Item(
        val id: String,
        val name: String,
        val kind: ItemKind,
        val desc: String,
        val qiPercent: Double = 0.0,
        val lifeDays: Int = 0,
        val toxicity: Int = 0,
        val healInjury: Boolean = false,
        val breakthroughBonus: Double = 0.0,
    )

    val ITEMS = listOf(
        Item("lingcao", "灵草", ItemKind.MATERIAL, "山野常见的药草，性平，可在丹房入药。"),
        Item("xuantie", "玄铁", ItemKind.MATERIAL, "炼器与铸炉的好材料，重而凉。"),
        Item("shougu", "兽骨", ItemKind.MATERIAL, "妖兽遗留的骨头，可炼高阶丹药或法宝。"),
        Item("canjuan", "残卷", ItemKind.SCROLL, "古修遗落的残破典籍，可在功法页参悟精进。"),
        Item(
            "juqi_dan", "聚气丹", ItemKind.PILL,
            "服下一枚，可补一段修为。药力随境界而增。",
            qiPercent = 0.15,
            toxicity = 8,
        ),
        Item(
            "huichun_dan", "回春丹", ItemKind.PILL,
            "疗治战斗或反噬所受内伤，并化去积郁丹毒。",
            toxicity = -25,
            healInjury = true,
        ),
        Item(
            "peiyuan_dan", "培元丹", ItemKind.PILL,
            "温养真元，补益远胜聚气丹，成丹不易。",
            qiPercent = 0.40,
            toxicity = 16,
        ),
        Item(
            "pozhang_dan", "破障丹", ItemKind.PILL,
            "冲关前服下，可稳固气海，助下次突破多添一成把握。",
            toxicity = 20,
            breakthroughBonus = 0.12,
        ),
        Item(
            "xuming_dan", "续命丹", ItemKind.PILL,
            "相传可续命三年。可遇不可求。",
            lifeDays = 3 * Lifespan.DAYS_PER_YEAR,
            toxicity = 12,
        ),
    )

    fun itemOf(id: String): Item? = ITEMS.firstOrNull { it.id == id }

    /** 野外能捡到的东西（丹药不在其中 —— 丹药只能靠丹房自炼、坊市或奇遇得来）。 */
    val WILD_DROPS = listOf("lingcao", "lingcao", "lingcao", "xuantie", "shougu", "canjuan")

    /** 坊市出售的丹药。 */
    val MARKET_PILLS = listOf("juqi_dan", "juqi_dan", "peiyuan_dan")

    /** 坊市常备可直接购买的商品列表。 */
    val MARKET_BUY_ITEMS = listOf("lingcao", "xuantie", "juqi_dan", "huichun_dan", "peiyuan_dan")

    /** 物品基准灵石价（供坊市直接买卖按州域商路折算）。 */
    fun itemBasePrice(id: String): Int = when (id) {
        "lingcao" -> 12
        "xuantie" -> 25
        "shougu" -> 30
        "canjuan" -> 45
        "juqi_dan" -> 40
        "huichun_dan" -> 50
        "peiyuan_dan" -> 95
        "pozhang_dan" -> 160
        "xuming_dan" -> 450
        else -> 15
    }

    /** 坊市买入价：商路越通达（如洛水 1.5）越便宜，闭塞处（如玄冰原 0.7）越贵。 */
    fun buyPrice(id: String, region: Region, tide: CelestialTide.Tide? = null): Int {
        val factor = (1.28 - region.trade * 0.24).coerceIn(0.88, 1.25) * (tide?.tradeMult ?: 1.0)
        return Math.round(itemBasePrice(id) * factor).toInt().coerceAtLeast(5)
    }

    /** 坊市卖出价：商路越通达回收价越高，并随十年天象灵潮浮动。 */
    fun sellPrice(id: String, region: Region, tide: CelestialTide.Tide? = null): Int {
        val factor = (0.48 + region.trade * 0.18).coerceIn(0.55, 0.80) * (tide?.tradeMult ?: 1.0)
        return Math.round(itemBasePrice(id) * factor).toInt().coerceAtLeast(3)
    }

    // ── 丹炉与丹方（丹房面板）──────────────────────────────────────

    data class Furnace(
        val level: Int,
        val name: String,
        val desc: String,
        val rateBonus: Double,
        val stoneCost: Int,
        val ironCost: Int,
        val reqTier: Int,
    )

    val FURNACES = listOf(
        Furnace(0, "未筑炉", "尚未筑起丹炉，眼下只能服用，不能自炼。", 0.0, 0, 0, 0),
        Furnace(1, "药石土炉", "粗陶拌石砌成的小炉，勉强能熬出基础灵丹。", 0.0, 40, 0, 0),
        Furnace(2, "青铜丹鼎", "铸有聚火纹的青铜鼎，火候稳了许多，成丹率提升。", 0.10, 160, 1, 1),
        Furnace(3, "紫金八卦炉", "宗门丹师才用得起的宝炉，成丹大增且偶有一炉双丹。", 0.20, 500, 3, 2),
    )

    fun furnaceOf(level: Int): Furnace = FURNACES[level.coerceIn(0, FURNACES.lastIndex)]

    data class PillRecipe(
        val id: String,
        val pillId: String,
        val name: String,
        val reqFurnace: Int,
        val reqTier: Int,
        val herbs: Int,
        val bones: Int,
        val stones: Int,
        val baseRate: Double,
        val desc: String,
    )

    val RECIPES = listOf(
        PillRecipe(
            "recipe_juqi", "juqi_dan", "聚气丹方",
            reqFurnace = 1, reqTier = 0, herbs = 2, bones = 0, stones = 10, baseRate = 0.75,
            desc = "最寻常的引气丹方，火候宽容。",
        ),
        PillRecipe(
            "recipe_huichun", "huichun_dan", "回春丹方",
            reqFurnace = 1, reqTier = 0, herbs = 1, bones = 1, stones = 15, baseRate = 0.70,
            desc = "以妖兽骨粉压住草药燥气，专治内伤与丹毒。",
        ),
        PillRecipe(
            "recipe_peiyuan", "peiyuan_dan", "培元丹方",
            reqFurnace = 2, reqTier = 1, herbs = 4, bones = 1, stones = 35, baseRate = 0.60,
            desc = "须青铜丹鼎以上方能聚住真元药气。",
        ),
        PillRecipe(
            "recipe_pozhang", "pozhang_dan", "破障丹方",
            reqFurnace = 2, reqTier = 1, herbs = 4, bones = 2, stones = 70, baseRate = 0.55,
            desc = "助筑基以上修士冲关破境的紧要灵丹。",
        ),
        PillRecipe(
            "recipe_xuming", "xuming_dan", "续命丹方",
            reqFurnace = 3, reqTier = 2, herbs = 6, bones = 4, stones = 240, baseRate = 0.40,
            desc = "夺天地生机的一炉丹，稍有差池便成焦灰。",
        ),
    )

    fun recipeOf(id: String): PillRecipe? = RECIPES.firstOrNull { it.id == id }

    // ── 法宝与炼器（法宝面板）──────────────────────────────────────

    /**
     * 一款法宝图谱。
     *
     * @param qiBonusPerRune     每道纹对修得效率的加成
     * @param hurtReducePerRune  每道纹降低的战斗负伤概率（绝对百分点，如 0.03 = -3%）
     * @param deathReducePerRune 每道纹降低的战斗陨落概率（绝对百分点）
     * @param lootBonusPerRune   每道纹提升的胜后缴获比例
     * @param alchemyBonus       佩带时直接增加的炼丹成丹率
     */
    data class ArtifactPattern(
        val id: String,
        val name: String,
        val desc: String,
        val ironCost: Int,
        val boneCost: Int,
        val herbCost: Int,
        val stoneCost: Int,
        val reqTier: Int,
        val qiBonusPerRune: Double = 0.0,
        val hurtReducePerRune: Double = 0.0,
        val deathReducePerRune: Double = 0.0,
        val lootBonusPerRune: Double = 0.0,
        val alchemyBonus: Double = 0.0,
    )

    val ARTIFACTS = listOf(
        ArtifactPattern(
            id = "sword_xuantie",
            name = "玄铁短剑",
            desc = "寒铁锻坯，剑脊刻纹。既利斗法防身，也能压住阵脚。",
            ironCost = 2, boneCost = 0, herbCost = 0, stoneCost = 30, reqTier = 0,
            hurtReducePerRune = 0.03, lootBonusPerRune = 0.05,
        ),
        ArtifactPattern(
            id = "banner_shougu",
            name = "兽骨幡",
            desc = "妖兽骨节串联而成，战时煞气外放，劫掠战利尤甚。",
            ironCost = 1, boneCost = 2, herbCost = 0, stoneCost = 40, reqTier = 0,
            hurtReducePerRune = 0.01, lootBonusPerRune = 0.09,
        ),
        ArtifactPattern(
            id = "jade_peizhu",
            name = "聚灵玉佩",
            desc = "温润小巧，刻聚灵阵纹，佩之打坐吐纳事半功倍。",
            ironCost = 1, boneCost = 0, herbCost = 2, stoneCost = 45, reqTier = 0,
            qiBonusPerRune = 0.03, hurtReducePerRune = 0.01,
        ),
        ArtifactPattern(
            id = "mirror_huxin",
            name = "护心铜镜",
            desc = "贴身藏于衣襟内，关键一击可代主受过、护住生机。",
            ironCost = 3, boneCost = 1, herbCost = 0, stoneCost = 65, reqTier = 1,
            hurtReducePerRune = 0.06, deathReducePerRune = 0.02,
        ),
        ArtifactPattern(
            id = "cauldron_tripod",
            name = "赤铜小鼎",
            desc = "可佩于腰间的袖珍火鼎，温养气海，亦助丹房控火。",
            ironCost = 2, boneCost = 0, herbCost = 2, stoneCost = 60, reqTier = 1,
            qiBonusPerRune = 0.015, alchemyBonus = 0.08,
        ),
        ArtifactPattern(
            id = "needle_feizhen",
            name = "寒芒飞针",
            desc = "坊市散修惯用的袖中快器，造价轻省，专挑破绽劫掠战利。",
            ironCost = 1, boneCost = 1, herbCost = 0, stoneCost = 35, reqTier = 0,
            hurtReducePerRune = 0.02, lootBonusPerRune = 0.08,
        ),
        ArtifactPattern(
            id = "sword_zhaoye",
            name = "照夜青锋",
            desc = "仿古名剑「照夜」形制，剑脊留一线隐裂，气机相合时攻守兼备。",
            ironCost = 3, boneCost = 1, herbCost = 0, stoneCost = 90, reqTier = 1,
            hurtReducePerRune = 0.04, lootBonusPerRune = 0.07,
        ),
        ArtifactPattern(
            id = "blade_liaoyuan",
            name = "赤炭短刀",
            desc = "取赤霄「燎原」之意，刃口暗红如炭，出刀极狠、缴获最丰。",
            ironCost = 4, boneCost = 2, herbCost = 0, stoneCost = 160, reqTier = 2,
            hurtReducePerRune = 0.05, deathReducePerRune = 0.01, lootBonusPerRune = 0.11,
        ),
        ArtifactPattern(
            id = "swordbox_baina",
            name = "百衲断剑匣",
            desc = "效万象宗百衲剑匣，以七截断剑归序镇气，既助吐纳亦能护身。",
            ironCost = 4, boneCost = 2, herbCost = 2, stoneCost = 180, reqTier = 2,
            qiBonusPerRune = 0.025, hurtReducePerRune = 0.06, deathReducePerRune = 0.02,
        ),
        ArtifactPattern(
            id = "jade_tingshuang",
            name = "听霜寒玉剑",
            desc = "采北渊寒铁母雕琢，剑身如冻住的月光，危急关头可替主挡劫。",
            ironCost = 5, boneCost = 3, herbCost = 2, stoneCost = 280, reqTier = 3,
            qiBonusPerRune = 0.035, hurtReducePerRune = 0.07, deathReducePerRune = 0.03, lootBonusPerRune = 0.08,
        ),
    )

    fun artifactOf(id: String): ArtifactPattern? = ARTIFACTS.firstOrNull { it.id == id }

    /** 最高纹数：六纹稳，七纹险。 */
    const val MAX_RUNES = 7

    /** 刻下一道纹的代价：(玄铁, 灵石)；已满则返回 null。 */
    fun engraveCost(currentRunes: Int): Pair<Int, Int>? = when (currentRunes) {
        in 1..5 -> 1 to (20 + currentRunes * 15)
        6 -> 2 to 150
        else -> null
    }

    /** 祭炼本命法宝所需灵石。 */
    const val NATAL_BIND_STONES = 120

    // ── 宗门（宗门面板）─────────────────────────────────────────────

    /**
     * 一家宗门。
     *
     * @param reqTier        入门最低境界（0=练气即可）
     * @param maxRootGrade   灵根门槛：品阶数字**不超过**它才行（越小越好，6=废灵根）
     * @param monthlyStones  每月月例灵石（入门后每回合的进项）
     */
    data class Sect(
        val id: String,
        val name: String,
        val desc: String,
        val reqTier: Int,
        val maxRootGrade: Int,
        val monthlyStones: Int,
        val trait: String,
    )

    val SECTS = listOf(
        Sect(
            "taixu", "太虚宗", "中州第一大宗，门规最严，认资不认情。",
            reqTier = 0, maxRootGrade = 3, monthlyStones = 6,
            trait = "功法最全，但门规刻在石壁上，犯一条逐一条",
        ),
        Sect(
            "tianzhu", "天枢宗", "重实战，弟子出门就得带伤回来。",
            reqTier = 0, maxRootGrade = 4, monthlyStones = 5,
            trait = "战功可换资源，弱肉强食写得明明白白",
        ),
        Sect(
            "qingming", "青冥宗", "最狠的一家，入门要杀一个人。",
            reqTier = 1, maxRootGrade = 5, monthlyStones = 8,
            trait = "手上没沾过血的，心里装不住事",
        ),
        Sect(
            "chixiao", "赤霄宗", "以火法闻名，弟子脾气都硬。",
            reqTier = 0, maxRootGrade = 3, monthlyStones = 6,
            trait = "火法霸道，炼丹炼器两头通",
        ),
        Sect(
            "xuanming", "玄冥宗", "北渊苦寒之地，门人少而精。",
            reqTier = 1, maxRootGrade = 2, monthlyStones = 9,
            trait = "收得少，给的也多；但不养闲人",
        ),
        Sect(
            "wanxiang", "万象宗", "杂学最盛，什么都教，什么都教不深。",
            reqTier = 0, maxRootGrade = 6, monthlyStones = 4,
            trait = "不挑灵根，进得容易，出头难",
        ),
        Sect(
            "wujiu", "无咎宗", "自称正道，做事最讲规矩，也最会算账。",
            reqTier = 0, maxRootGrade = 4, monthlyStones = 5,
            trait = "名门正派的脸面，底下一样有黑账",
        ),
    )

    fun sectOf(id: String?): Sect? = SECTS.firstOrNull { it.id == id }

    /** 贡献兑换：多少灵石换一点宗门贡献。 */
    const val SECT_CONTRIBUTION_PER_10_STONES = 1

    // ── 宗门库房兑换（宗门面板）─────────────────────────────────────

    data class SectOffer(
        val id: String,
        val sectId: String,
        val name: String,
        val desc: String,
        val reqContribution: Int,
        val stoneCost: Int,
        val itemId: String = "",
        val itemCount: Int = 0,
        val techId: String = "",
        val recipeId: String = "",
        val oneTime: Boolean = false,
    )

    val SECT_OFFERS: List<SectOffer> = buildList {
        for (sect in SECTS) {
            add(
                SectOffer(
                    id = "offer_${sect.id}_iron",
                    sectId = sect.id,
                    name = "领玄铁 ×2",
                    desc = "${sect.name}库房平价拨付玄铁，供外门炼器筑炉。",
                    reqContribution = 10,
                    stoneCost = 20,
                    itemId = "xuantie",
                    itemCount = 2,
                ),
            )
            add(
                SectOffer(
                    id = "offer_${sect.id}_pill",
                    sectId = sect.id,
                    name = "换破障丹 ×1",
                    desc = "亲传弟子以上可向库房求一枚破障丹冲关。",
                    reqContribution = 80,
                    stoneCost = 60,
                    itemId = "pozhang_dan",
                    itemCount = 1,
                ),
            )
        }
        for (t in SECT_TECHNIQUES) {
            add(
                SectOffer(
                    id = "offer_${t.sectId}_tech",
                    sectId = t.sectId,
                    name = "传功：${t.name}",
                    desc = t.desc,
                    reqContribution = t.reqContribution,
                    stoneCost = t.stoneCost,
                    techId = t.id,
                    oneTime = true,
                ),
            )
        }
    }

    fun sectOffersFor(sectId: String): List<SectOffer> =
        SECT_OFFERS.filter { it.sectId == sectId }

    fun sectOfferOf(id: String): SectOffer? =
        SECT_OFFERS.firstOrNull { it.id == id }

    // ── 人物（人际面板）─────────────────────────────────────────────

    /**
     * 一位人物。
     *
     * @param regionId 常驻州域 —— 游历到那里才可能遇到
     */
    data class Npc(
        val id: String,
        val name: String,
        val regionId: String,
        val role: String,
        val desc: String,
    )

    val NPCS = listOf(
        Npc("liulao", "柳老", "qingniu", "老猎户", "青牛村的老猎户，见多识广，爱讲旧事。"),
        Npc("yunqingzi", "云清子", "yunlu", "外门执事", "云麓山的外门执事，为人刻板，赏罚分明。"),
        Npc("zhaozhanggui", "赵掌柜", "luoshui", "丹药商人", "洛水坊市的丹药商人，认钱不认人。"),
        Npc("suhongyi", "苏红衣", "luoxia", "散修", "落霞谷的散修，性情爽利，剑法不俗。"),
        Npc("bingpo", "冰魄仙子", "xuanbing", "独行者", "玄冰原的独行者，寡言少语，来历不明。"),
        Npc("haiweng", "海翁", "wuyai", "老船夫", "无涯海的老船夫，知道许多别人不知道的事。"),
        Npc("daoba_laoqi", "刀疤老七", "qingniu", "赤脚散修", "南疆来的野路散修，曾赤脚在大比连挑十一场，惜鞋如命。"),
        Npc("laozhoutou", "老周头", "yunlu", "丹房老匠", "云麓山脚守着破炉的老丹匠，嘴硬心细，大比前总熬通宵炼丹。"),
        Npc("liusan", "刘三", "luoshui", "收尸头领", "洛水坊市东头收尸队的头儿，见过无数修士死法，话少心明。"),
        Npc("sunguafu", "孙寡妇", "luoshui", "当铺掌柜", "洛水坊市南头当铺东家，三分利从不松口，却立规「押命的不当」。"),
        Npc("zhaoai", "赵矮子", "luoxia", "收货旧客", "落霞谷一带专收修士遗物的矮个老油条，一眼看穿法宝气机真伪。"),
    )

    fun npcOf(id: String): Npc? = NPCS.firstOrNull { it.id == id }

    fun npcsIn(regionId: String?): List<Npc> = NPCS.filter { it.regionId == regionId }

    /**
     * 好感度到多少算「有交情」。
     *
     * 达到这个数的人物会给修得效率加成（见 [ActionResolver.cultivationEfficiency]）。
     * 加成不是白给的 —— 否则人际面板就只是个通讯录。
     */
    const val AFFINITY_BONDED = 60

    /** 每位「有交情」的人物给的修得加成。 */
    const val AFFINITY_BONUS_EACH = 0.02

    /** 人际加成上限（再多也不会更专注）。 */
    const val AFFINITY_BONUS_CAP = 0.08

    /** 好感度达到 80 可求取的一次性厚谊赠礼。 */
    const val AFFINITY_FAVOR_THRESHOLD = 80

    data class NpcFavor(val npcId: String, val itemId: String, val count: Int, val note: String)

    val NPC_FAVORS = listOf(
        NpcFavor("liulao", "shougu", 2, "柳老拿出一包多年积攒的妖兽骨。"),
        NpcFavor("yunqingzi", "canjuan", 2, "云清子破例递给你两卷外门残篇。"),
        NpcFavor("zhaozhanggui", "peiyuan_dan", 1, "赵掌柜压低声音塞来一枚压箱底的培元丹。"),
        NpcFavor("suhongyi", "xuantie", 3, "苏红衣把几块精炼玄铁抛了过来。"),
        NpcFavor("bingpo", "pozhang_dan", 1, "冰魄仙子留下一枚冰玉封存的破障丹。"),
        NpcFavor("haiweng", "xuming_dan", 1, "海翁从船舱暗格里摸出一枚续命丹。"),
        NpcFavor("daoba_laoqi", "juqi_dan", 2, "刀疤老七把攒下的两枚聚气丹拍在你掌心：「上台手别抖。」"),
        NpcFavor("laozhoutou", "huichun_dan", 2, "老周头从灰堆边摸出两枚成色最好的回春丹递过来。"),
        NpcFavor("liusan", "shougu", 3, "刘三从板车暗格里取出三块完好的妖兽骨交给你。"),
        NpcFavor("sunguafu", "xuantie", 3, "孙寡妇破例免了息钱，把库里三块死当的精炼玄铁推到柜台前。"),
        NpcFavor("zhaoai", "canjuan", 2, "赵矮子鬼祟塞来两卷没沾晦气的古修残篇。"),
    )

    fun npcFavorOf(npcId: String): NpcFavor? = NPC_FAVORS.firstOrNull { it.npcId == npcId }

    // ── 天下周期大事件（拍卖会 / 宗门大比 / 古修秘境）───────────────

    data class WorldEvent(
        val id: String,
        val name: String,
        val regionId: String,
        val desc: String,
    )

    val WORLD_EVENTS = listOf(
        WorldEvent(
            id = "auction",
            name = "洛水奇珍拍卖会",
            regionId = "luoshui",
            desc = "九州散修与宗门管事云集洛水坊市，奇珍丹药与残卷轮番开拍。",
        ),
        WorldEvent(
            id = "sect_tournament",
            name = "九州宗门大比",
            regionId = "yunlu",
            desc = "七大仙门在云麓山设擂校艺，外门与散修亦可登台以武会友。",
        ),
        WorldEvent(
            id = "secret_realm",
            name = "上古秘境开启",
            regionId = "wuyai",
            desc = "无涯海深处潮退阵解，露出一座残破古修洞府，灵气四溢也暗藏杀机。",
        ),
    )

    fun worldEventOf(id: String?): WorldEvent? = WORLD_EVENTS.firstOrNull { it.id == id }

    /** 拒收心魔深重者（心魔 ≥ 60）的名门正派。 */
    val RIGHTEOUS_SECTS = setOf("taixu", "wujiu")

    /** 仙人期终局称号。 */
    fun endingLabel(id: String): String = when (id) {
        "ascend" -> "飞升上界"
        "anchor" -> "留世镇脉"
        "gate" -> "叩万界之门"
        else -> ""
    }
}
