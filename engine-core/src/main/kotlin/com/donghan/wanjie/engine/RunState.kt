package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 局内状态模型 —— 本工程最核心的数据结构。
 *
 * ## 为什么先定死这个
 *
 * 原型里 `state` 只有 4 个字段（出身/灵根/悟性/道途），
 * **姓名和道号根本不在 state 里** —— 它们只活在两个输入框的 DOM 值上，
 * 那一屏一换，角色名字就没了。存档更无从谈起。
 *
 * 所以这里把「一局游戏的全部真相」集中成一个可序列化的对象：
 * 存档 = 把这个对象写成 JSON；读档 = 反序列化回来。没有别的状态源。
 *
 * ## 与原型的两处刻意差异
 *
 * 1. **时间只存已流逝天数**（[elapsedDays]）。年/月/日都是它的派生物。
 *    存三份互相推导的字段，迟早会不一致 —— 这是 bug 温床。
 * 2. **随机状态单独存**（[rngState]）。读档后随机序列要能接续，
 *    否则「读档重试」就等于可以无限刷突破结果。
 */
@Serializable
data class RunState(

    /** 局号。种子派生用，同局重放才有意义。 */
    val gameId: String,

    // ── 身份 ─────────────────────────────────────────────────────────
    val name: String,
    val title: String = "",
    val originToken: String,
    val pathToken: String,

    val rootGrade: Int,
    val rootAttribute: String,
    val rootDesc: String,
    val rootBars: List<Int>,
    val rootWaste: Boolean = false,
    val rootForced: Boolean = false,

    val wisdomTier: Int,
    val wisdomScore: Int,

    // ── 命数 ─────────────────────────────────────────────────────────
    /** 已流逝天数。年龄 = [Lifespan.DEFAULT_START_AGE] + elapsedDays/365。 */
    val elapsedDays: Int = 0,

    /** 境界层级（对应 [RealmCatalog.NAMES] 下标）。 */
    val tier: Int = 0,

    /** 境界内小层（0–2）。 */
    val sublevel: Int = 0,

    /** 当前修为，够 [RealmCatalog.breakthroughCost] 即可尝试突破。 */
    val qi: Int = 0,

    /** 灵石。 */
    val spiritStones: Int = 0,

    // ── 世界（六个面板的数据源）──────────────────────────────────────
    // 这些字段都带默认值：旧存档读进来时会落到默认值，
    // 不会因为「字段少了一个」而整份读不出。

    /** 洞府等级（[ContentCatalog.CAVES] 下标）。影响修得效率。 */
    val caveLevel: Int = 0,

    /** 当前所在州域 id（[ContentCatalog.REGIONS]）。影响修得效率与坊市收入。 */
    val locationId: String = ContentCatalog.START_REGION,

    /** 已习得的功法 id。加成之和乘进修得效率。 */
    val techniques: List<String> = emptyList(),

    /** 储物袋。材料与丹药都在这。 */
    val items: List<ItemStack> = emptyList(),

    /** 人际。只记录**见过**的人，没见过的不出现在面板上。 */
    val relations: List<Relation> = emptyList(),

    /** 叙事记忆（近况原文 + 压缩往事）。跟着存档走，读档后 AI 仍能承接。 */
    val memory: NarrativeMemory.State = NarrativeMemory.State(),

    /** 当前所在的具体地点（AI 命名的，空 = 就用州域名）。 */
    val currentPlace: String = "",

    /** 走见过的地方。AI 编的地名靠它复用，不靠模型自己记。 */
    val places: List<Place> = emptyList(),

    /** 所属宗门 id（空 = 散修）。 */
    val sectId: String = "",

    /** 宗门贡献（捐灵石换来，到一定数目可换地位）。 */
    val sectContribution: Int = 0,

    // ── 功法 / 法宝 / 丹房深度 ───────────────────────────────────────
    /** 已学功法的重数（1=初窥, 2=小成, 3=圆满；缺省按 1 算）。 */
    val techniqueLevels: Map<String, Int> = emptyMap(),

    /** 当前主修功法 id（空则顺位取第一部已学功法，显式设置才享主修加成）。 */
    val mainTechnique: String = "",

    /** 已持有的法宝实例。 */
    val artifacts: List<ArtifactInstance> = emptyList(),

    /** 当前佩带的法宝 uid。 */
    val equippedArtifactId: String = "",

    /** 丹炉档位（0=未筑炉）。 */
    val furnaceLevel: Int = 0,

    /** 炼丹熟练度。 */
    val alchemyXp: Int = 0,

    /** 已掌握的丹方 id（筑炉与进阶自动解锁，也可扩展额外丹方）。 */
    val recipes: List<String> = emptyList(),

    /** 经脉丹毒（0–100）。 */
    val pillToxicity: Int = 0,

    /** 是否负伤（战斗败北或七纹险刻反噬后落入此态）。 */
    val injured: Boolean = false,

    /** 破障丹等赋予的下一次突破成功率加成（冲关一次后清零）。 */
    val breakthroughBoost: Double = 0.0,

    /** 破境心得保底：每次冲关失败 +0.05（上限 0.25），突破成功清零。 */
    val breakthroughPity: Double = 0.0,

    /** 续命丹等额外延寿天数（独立计入寿元上限，不再倒扣 elapsedDays 导致历法倒流）。 */
    val bonusLifespanDays: Int = 0,

    /** 已在宗门兑换过的一次性秘传/物品 id。 */
    val sectClaimed: List<String> = emptyList(),

    /** 已领取过 80 好感一次性厚礼的人物 id。 */
    val npcGiftsGiven: List<String> = emptyList(),

    /** 当前正在进行的天下周期大事件 id（空=无）。 */
    val activeWorldEvent: String = "",

    /** 本期天下大事件截止天数。 */
    val worldEventExpireDays: Int = 0,

    /** 本期天下大事件是否已参与过。 */
    val worldEventDone: Boolean = false,

    /** 本期九州宗门大比当前轮次（0=未战/外门筛，1=内门抽签，2=上阶魁首战，3=已完赛）。 */
    val tournamentRound: Int = 0,

    /** 本期九州宗门大比累计胜场。 */
    val tournamentWins: Int = 0,

    /** 动态宿敌（道途相冲、随年份共长；旧存档缺省为 null）。 */
    val nemesis: Nemesis? = null,

    /** 经脉魔念/心魔（0–100；魔道/阴煞进境快但心魔易滋，≥60 影响渡劫与正道入门）。 */
    val innerDemon: Int = 0,

    /** 叛出过的宗门 id（不可重投）。 */
    val exiledSects: List<String> = emptyList(),

    /** 炼虚以上凝练的「身外化身」（挂机采药 + 替主挡一次死劫/战死）。 */
    val hasAvatar: Boolean = false,

    /** 仙人期终局抉择（""=未终局，"ascend"=飞升上界，"anchor"=留世镇脉，"gate"=叩万界之门）。 */
    val ending: String = "",

    /** 临战三策略偏好（aggressive / defensive / gambit）。 */
    val combatStance: String = "aggressive",

    /** 进行中的秘境 5 步 Roguelike 探险态（null=未在秘境）。 */
    val activeExpedition: SecretRealm.ExpeditionState? = null,

    /** 当前宗门半年期悬赏榜。 */
    val bounties: List<SectBounty.Bounty> = emptyList(),
    val bountyCycle: Int = -1,

    /** 师尊与道侣 npcId（每世各至多一人）。 */
    val mentorNpcId: String = "",
    val companionNpcId: String = "",

    /** 进行中的万宝拍卖会（三轮竞价 + 散场截杀）。 */
    val activeAuction: AuctionEngine.AuctionState? = null,

    /** 跨十年三阶段世界线大危机（北渊裂缝 / 正魔大战）。 */
    val worldCrisis: WorldCrisis.CrisisState? = null,
    val lastCrisisCycle: Int = -1,

    /** 本世已通关 5 步秘境核心次数（供万界图鉴里程碑统计）。 */
    val secretRealmsCleared: Int = 0,

    /** 轮回转世次数（0=第一世）。 */
    val pastLives: Int = 0,

    /** 前世宿缘摘要（供序章与 AI 承接前世）。 */
    val legacyNote: String = "",

    /** 人物相识分级（npcId → 一面之缘/结交/深交）。 */
    val npcRelationLevels: Map<String, String> = emptyMap(),

    /** 人物事迹年表（npcId → 最近若干条事迹）。 */
    val npcDeeds: Map<String, List<String>> = emptyMap(),

    /** 当前场景天气与时辰（由 AI scene 字段回填，供叙事衔接）。 */
    val sceneWeather: String = "",
    val sceneTime: String = "",

    // ── 进度 ─────────────────────────────────────────────────────────
    val turn: Int = 0,

    /** 随机源状态。读档后从这里接着跑，保证序列不断。 */
    val rngState: Long = 0L,

    /** 纪事（供纪事面板回溯，也为叙事层提供上下文）。 */
    val history: List<ChronicleEntry> = emptyList(),

    /** 反转标记：死于寿元耗尽。 */
    val dead: Boolean = false,
) {
    val origin: CharacterGen.Origin? get() = CharacterGen.originOf(originToken)
    val path: CharacterGen.Path? get() = CharacterGen.pathOf(pathToken)
    val root: CharacterGen.SpiritRoot
        get() = CharacterGen.SpiritRoot(
            grade = rootGrade,
            attribute = rootAttribute,
            description = rootDesc,
            bars = rootBars.toIntArray(),
            waste = rootWaste,
            forced = rootForced,
        )

    val ageYears: Int get() = Lifespan.ageYears(elapsedDays, Lifespan.DEFAULT_START_AGE)

    /** 寿元上限（天）。境界上限 + 续命丹等额外延寿。 */
    val lifespanCapDays: Int get() = Lifespan.capDaysFor(tier) + bonusLifespanDays

    /** 剩余寿元（天），可为负。 */
    val lifespanLeftDays: Int
        get() = Lifespan.remainingDays(elapsedDays, tier, bonusLifespanDays)

    /** 剩余寿元占上限的比例（0–1），供寿元条直接使用。 */
    val lifespanRatio: Float
        get() {
            val cap = lifespanCapDays.toFloat()
            if (cap <= 0f) return 0f
            return (lifespanLeftDays / cap).coerceIn(0f, 1f)
        }

    val realmName: String get() = RealmCatalog.fullNameOf(tier, sublevel)

    /** 当前境界突破所需的修为。 */
    val breakthroughCost: Int get() = RealmCatalog.breakthroughCost(tier)

    /** 修为完成度（0–1），供修为条使用。 */
    val qiRatio: Float
        get() {
            val cost = breakthroughCost
            if (cost <= 0) return 1f
            return (qi.toFloat() / cost).coerceIn(0f, 1f)
        }

    /** 供顶栏显示的「第 12 年 · 三月」。 */
    fun dateLabel(): String {
        val y = elapsedDays / Lifespan.DAYS_PER_YEAR
        val m = Lifespan.monthOf(elapsedDays)
        return "第 ${y + 1} 年 · ${Lifespan.monthName(m)}"
    }

    /** 供顶栏显示的「寿元 268/300」。 */
    fun lifespanLabel(): String {
        val left = (lifespanLeftDays / Lifespan.DAYS_PER_YEAR).coerceAtLeast(0)
        val cap = lifespanCapDays / Lifespan.DAYS_PER_YEAR
        return "寿元 $left/$cap"
    }

    // ── 世界派生量 ──────────────────────────────────────────────────

    val cave: ContentCatalog.Cave get() = ContentCatalog.caveOf(caveLevel)
    val sect: ContentCatalog.Sect? get() = ContentCatalog.sectOf(sectId)
    val region: ContentCatalog.Region get() = ContentCatalog.regionOf(locationId)

    /** 某件物品持有多少。 */
    fun countOf(itemId: String): Int =
        items.firstOrNull { it.id == itemId }?.count ?: 0

    /** 某人的好感度；没见过返回 null。 */
    fun affinityOf(npcId: String): Int? =
        relations.firstOrNull { it.npcId == npcId }?.affinity

    /**
     * 增减物品。**唯一的物品变更入口** —— 界面层不许自己改 items 列表。
     *
     * 数量减到 0 时把这一项整个删掉（而不是留一条 count=0 的幽灵记录，
     * 否则储物面板会显示「灵草 × 0」）。
     */
    fun withItemDelta(itemId: String, delta: Int): RunState {
        if (delta == 0) return this
        val cur = countOf(itemId)
        val next = (cur + delta).coerceAtLeast(0)
        val rest = items.filter { it.id != itemId }
        val newList = if (next == 0) rest else rest + ItemStack(itemId, next)
        return copy(items = newList)
    }

    /** 增减好感度，没见过则新建。上限 100、下限 0。 */
    fun withAffinityDelta(npcId: String, delta: Int): RunState {
        val cur = affinityOf(npcId)
        val base = cur ?: 0
        val next = (base + delta).coerceIn(0, 100)
        val rest = relations.filter { it.npcId != npcId }
        return copy(relations = rest + Relation(npcId, next))
    }

    /** 学会一部功法；已会则原样返回。 */
    fun withTechnique(id: String): RunState =
        if (id in techniques) this else copy(techniques = techniques + id)

    /** 功法重数：未习得返回 0，已习得默认 1 重，上限 3 重。 */
    fun techLevel(id: String): Int =
        if (id !in techniques) 0 else (techniqueLevels[id] ?: 1).coerceIn(1, 3)

    /** 有效主修功法 id：优先取已设定的主修，否则顺位取第一部已学功法。 */
    fun effectiveMainTechnique(): String =
        mainTechnique.takeIf { it in techniques } ?: techniques.firstOrNull().orEmpty()

    /** 当前佩带的法宝实例。 */
    fun equippedArtifact(): ArtifactInstance? =
        artifacts.firstOrNull { it.uid == equippedArtifactId }

    /** 当前本命法宝实例（至多一件）。 */
    fun natalArtifact(): ArtifactInstance? =
        artifacts.firstOrNull { it.natal }

    /** 增减经脉丹毒，夹在 0..100。 */
    fun withToxicityDelta(delta: Int): RunState =
        copy(pillToxicity = (pillToxicity + delta).coerceIn(0, 100))

    /** 增减心魔值，夹在 0..100。 */
    fun withInnerDemonDelta(delta: Int): RunState =
        copy(innerDemon = (innerDemon + delta).coerceIn(0, 100))

    /** 掌握一张丹方；已掌握则原样返回。 */
    fun withRecipe(id: String): RunState =
        if (id in recipes) this else copy(recipes = recipes + id)

    /** 按当前修为进度单调同步小层（一层 → 二层 → 三层），不因扣修为倒退小层。 */
    fun withSyncedSublevel(): RunState {
        val target = maxOf(sublevel, RealmCatalog.sublevelForProgress(qi, tier))
        return if (target == sublevel) this else copy(sublevel = target)
    }

    /** 生成不重复的法宝实例 uid。 */
    fun nextArtifactUid(catalogId: String): String {
        val nextIdx = (artifacts.mapNotNull {
            it.uid.substringAfterLast('_').toIntOrNull()
        }.maxOrNull() ?: 0) + 1
        return "${catalogId}_$nextIdx"
    }
}

/** 持有的一件法宝实例。 */
@Serializable
data class ArtifactInstance(
    val uid: String,
    val catalogId: String,
    val runes: Int = 1,
    val flawed: Boolean = false,
    val natal: Boolean = false,
    val spirit: ArtifactSpirit.SpiritState? = null,
)

/**
 * 动态宿敌（契合 world/28_宿敌.md：道途相冲、同源相斥、随年份共长）。
 */
@Serializable
data class Nemesis(
    val name: String,
    val title: String,
    val pathToken: String,
    val sectId: String = "",
    val tier: Int = 0,
    /** 恩怨值（0..100），达到 60 可发起生死道争。 */
    val rivalry: Int = 30,
    val encounters: Int = 0,
    val playerWins: Int = 0,
    val nemesisWins: Int = 0,
    val dead: Boolean = false,
    val originNote: String = "",
)

/** 坐化后带入下一世的一点宿缘遗泽。 */
@Serializable
data class ReincarnationLegacy(
    val pastLives: Int,
    val pastName: String,
    val pastRealm: String,
    val inheritedArtifact: ArtifactInstance? = null,
    val inheritedScrolls: Int = 1,
    val inheritedAlchemyXp: Int = 0,
    val note: String = "",
)

/** 储物袋里的一格。 */
@Serializable
data class ItemStack(val id: String, val count: Int)

/** 与某人的关系。 */
@Serializable
data class Relation(val npcId: String, val affinity: Int)

/**
 * 一条纪事。
 *
 * @param year 发生时的局内年（从 0 起），显示时 +1
 * @param month 发生时的月（1–12）
 */
@Serializable
data class ChronicleEntry(
    val turn: Int,
    val year: Int,
    val month: Int,
    val text: String,
    val kind: String = KIND_EVENT,
) {
    companion object {
        const val KIND_CULTIVATE = "cultivate"
        const val KIND_BREAKTHROUGH = "breakthrough"
        const val KIND_ENCOUNTER = "encounter"
        const val KIND_EVENT = "event"

        /** 坊市交易。与 EVENT 分开，是为了配不同的插图。 */
        const val KIND_MARKET = "market"

        /** 闭关。与打坐（CULTIVATE）分开：一个是日常，一个是长关。 */
        const val KIND_RETREAT = "retreat"
        const val KIND_DEATH = "death"
    }
}
