package com.donghan.wanjie.engine

/**
 * 玩家行动 → 耗时 + 结果。
 *
 * 一切「时间过去了多久」「修为涨了多少」都由这里裁定 ——
 * 是引擎的唯一权威，叙事层不得改写任何数值（见项目口径：叙事与数据冲突时改叙事）。
 *
 * 所有随机都走传入的 [Rng]，因此同样的 (状态, 行动, 回合) 必然得到同样的结果。
 */
object ActionResolver {

    /** 可执行的动作。 */
    enum class Kind(val label: String) {
        /** 打坐：短，稳，少收益。 */
        MEDITATE("打坐"),

        /** 闭关：长，收益大，有突破机会。 */
        RETREAT("闭关"),

        /** 游历：中等，碰到事件。 */
        TRAVEL("游历"),

        /** 坊市：短，赚灵石。 */
        MARKET("坊市"),
    }

    /** 一次行动的结果。 */
    data class Outcome(
        val kind: Kind,
        /** 本次耗时（天）。 */
        val daysSpent: Int,
        /** 修为增量。 */
        val qiGain: Int,
        /** 灵石增量（可为负）。 */
        val stoneGain: Int,
        /** 是否触发突破尝试。 */
        val attemptBreakthrough: Boolean,
        /** 叙事文本（本地模板，后续可换成 API 叙事）。 */
        val narrative: String,
        val chronicleKind: String,
        /** 本次拾得的物品（id → 数量）。 */
        val itemsGained: List<Pair<String, Int>> = emptyList(),
        /** 本次对人物的好感变化（初见即从 0 起算）。 */
        val affinityGains: List<Pair<String, Int>> = emptyList(),
        /** 本次新结识的人物 id（用于叙事与纪事）。 */
        val newNpcId: String? = null,
    )

    /**
     * 悟性对修为效率的影响。
     *
     * 天纵(0) 最高 → 愚钝(4) 最低。原型没有给具体倍率（原型只到创角就结束了），
     * 这里取 [1.35, 1.15, 1.0, 0.85, 0.7] —— 首尾 1.93 倍差，
     * 足够让玩家感到差别，又不至于让「愚钝」变成不可玩。
     */
    private val WISDOM_MULTIPLIER = doubleArrayOf(1.35, 1.15, 1.0, 0.85, 0.70)

    /** 灵根品阶对修炼效率的影响。**grade 越小越好**，所以倍率表也是递减的。 */
    private val ROOT_MULTIPLIER = doubleArrayOf(
        2.20, // 0 神品
        1.70, // 1 天品
        1.40, // 2 极品
        1.15, // 3 上品
        1.00, // 4 中品
        0.80, // 5 下品
        0.55, // 6 废灵根 —— 慢，但不是零：原型文案明确说「正道难行，但逆天改命之人往往从此起步」
    )

    fun wisdomMultiplier(wisdomTier: Int): Double =
        WISDOM_MULTIPLIER[wisdomTier.coerceIn(0, 4)]

    fun rootMultiplier(rootGrade: Int): Double =
        ROOT_MULTIPLIER[rootGrade.coerceIn(0, 6)]

    /**
     * 综合修为效率 —— **六个面板的数值全部汇到这里**。
     *
     * 因子分两层：
     *
     * **先天**（创角时定死）
     *   - 悟性：天纵 1.35 → 愚钝 0.70
     *   - 灵根：神品 2.20 → 废灵根 0.55
     *
     * **后天**（游戏过程中可以改变的，也就是六个面板的意义）
     *   - 境界：让「每次修炼的收益」随突破门槛同比放大
     *   - 洞府：借住山野 1.00 → 福地 1.60
     *   - 州域：青牛村 0.90 → 玄冰原 1.20
     *   - 功法：所习功法加成之和（1 + Σbonus）
     *   - 人际：每位「有交情」的人物 +0.02，上限 +0.08
     *
     * 后天因子的上限大约 2.4 倍 —— 足够让玩家感到「把洞府建起来、
     * 交到朋友、换了州域」确实有用，又不至于压过先天的差距（先天 4 倍）。
     * 这是刻意的：先天的命格定下了起点，后天的经营决定你能走多远。
     */
    fun cultivationEfficiency(state: RunState): Double {
        // 温和指数曲线（1.45^tier），与突破成本（1.9^tier）拉开合理差距而不致后期锁死中下灵根
        val realmFactor = Math.pow(1.45, state.tier.toDouble())
        return wisdomMultiplier(state.wisdomTier) *
            rootMultiplier(state.rootGrade) *
            realmFactor *
            caveMultiplier(state) *
            regionMultiplier(state) *
            techniqueMultiplier(state) *
            affinityMultiplier(state) *
            artifactCultivationMultiplier(state) *
            toxicityMultiplier(state) *
            injuryMultiplier(state) *
            demonPathMultiplier(state) *
            CelestialTide.currentOf(state).qiMult *
            companionCultivationMultiplier(state) *
            buildCultivationMultiplier(state)
    }

    /** 道侣双修共鸣（结道侣后修得 +12%）。 */
    fun companionCultivationMultiplier(state: RunState): Double =
        if (state.companionNpcId.isNotEmpty()) 1.12 else 1.0

    /** 流派词条 Build 对修炼效率的额外加成。 */
    fun buildCultivationMultiplier(state: RunState): Double {
        val build = BuildSynergy.evaluate(state)
        var m = 1.0
        if (build.has2(BuildSynergy.Archetype.BLOOD_DEMON)) m *= 1.15
        if (build.has2(BuildSynergy.Archetype.TOXIC_ALCHEMY) && state.pillToxicity in 40..79) {
            // 抵消 0.85 郁结惩罚并反增 +10%
            m *= (1.10 / 0.85)
        }
        return m
    }

    /** 魔道/邪修「抄近路」修得加成（×1.18），代价是闭关滋生心魔、渡劫更险。 */
    fun demonPathMultiplier(state: RunState): Double =
        if (state.pathToken == "demon" || state.pathToken == "evil") 1.18 else 1.0

    /** 洞府加成（1.00–1.60）。 */
    fun caveMultiplier(state: RunState): Double =
        ContentCatalog.caveOf(state.caveLevel).bonus

    /** 州域灵机加成（0.90–1.20）。 */
    fun regionMultiplier(state: RunState): Double =
        ContentCatalog.regionOf(state.locationId).spirit

    /** 灵根属性与功法属性的契合系数（相合 1.25 / 相滞 0.75 / 无属 1.00）。 */
    fun techniqueElementMultiplier(state: RunState, tech: ContentCatalog.Technique): Double {
        if (tech.element.isEmpty()) return 1.0
        val idx = CharacterGen.ELEMENT_KEYS.indexOf(tech.element)
        if (idx >= 0) {
            val bar = state.rootBars.getOrElse(idx) { 0 }
            return when {
                bar >= 3 -> 1.25
                bar > 0 -> 1.0
                else -> 0.75
            }
        }
        val matchesSpecial = state.rootAttribute.contains(tech.element) || state.rootGrade == 0
        return if (matchesSpecial) 1.25 else 0.85
    }

    /** 某部已习得功法的实际修得加成（含重数、灵根契合与主修加成）。 */
    fun techniqueEffectiveBonus(state: RunState, id: String): Double {
        val tech = ContentCatalog.techniqueOf(id) ?: return 0.0
        val level = state.techLevel(id)
        if (level <= 0) return 0.0
        val levelMult = when (level) {
            1 -> 1.0
            2 -> 1.35
            else -> 1.75
        }
        val elemMult = techniqueElementMultiplier(state, tech)
        val mainMult = if (state.mainTechnique == id) 1.20 else 1.0
        return tech.bonus * levelMult * elemMult * mainMult
    }

    /** 功法加成：1 + 所习各功法的有效加成之和。 */
    fun techniqueMultiplier(state: RunState): Double {
        val sum = state.techniques.sumOf { id -> techniqueEffectiveBonus(state, id) }
        return 1.0 + sum
    }

    /** 佩带法宝对修得效率的加成（含刻纹、本命、受损修正）。 */
    fun artifactCultivationMultiplier(state: RunState): Double {
        val eq = state.equippedArtifact() ?: return 1.0
        val pat = ContentCatalog.artifactOf(eq.catalogId) ?: return 1.0
        if (pat.qiBonusPerRune <= 0.0) return 1.0
        val natalScale = if (eq.natal) 1.5 + state.tier * 0.1 else 1.0
        val flawScale = if (eq.flawed) 0.7 else 1.0
        return 1.0 + pat.qiBonusPerRune * eq.runes * natalScale * flawScale
    }

    /** 经脉丹毒对修得效率的压制：40+ 为郁结（×0.85），80+ 为攻心（×0.65）。 */
    fun toxicityMultiplier(state: RunState): Double = when {
        state.pillToxicity >= 80 -> 0.65
        state.pillToxicity >= 40 -> 0.85
        else -> 1.0
    }

    /** 伤势对修得效率的压制：负伤时 ×0.85。 */
    fun injuryMultiplier(state: RunState): Double =
        if (state.injured) 0.85 else 1.0

    /** 炼丹成丹率（综合丹炉、道途、熟练度与佩带法宝）。 */
    fun alchemySuccessRate(state: RunState, recipe: ContentCatalog.PillRecipe): Double {
        val furnaceBonus = ContentCatalog.furnaceOf(state.furnaceLevel).rateBonus
        val pathBonus = if (state.pathToken == "pill") 0.15 else 0.0
        val xpBonus = (state.alchemyXp * 0.005).coerceAtMost(0.15)
        val eq = state.equippedArtifact()
        val pat = eq?.let { ContentCatalog.artifactOf(it.catalogId) }
        val artBonus = if (pat != null && pat.alchemyBonus > 0.0) {
            pat.alchemyBonus * (if (eq.natal) 1.5 else 1.0) * (if (eq.flawed) 0.7 else 1.0)
        } else {
            0.0
        }
        return (recipe.baseRate + furnaceBonus + pathBonus + xpBonus + artBonus).coerceIn(0.15, 0.96)
    }

    /** 战斗护体/攻伐剖面（汇合功法与佩带法宝，供 [Combat] 使用）。 */
    data class CombatProfile(
        val hurtReducePct: Int,
        val deathReducePct: Int,
        val lootMultiplier: Double,
        val lossReduceRatio: Double,
        val label: String,
    )

    fun combatProfile(state: RunState): CombatProfile {
        var techCombatSum = 0.0
        for (id in state.techniques) {
            val tech = ContentCatalog.techniqueOf(id) ?: continue
            if (tech.combatBonus <= 0.0) continue
            val level = state.techLevel(id)
            val mainMult = if (state.mainTechnique == id) 1.20 else 1.0
            techCombatSum += tech.combatBonus * (1.0 + (level - 1) * 0.25) * mainMult
        }
        val techHurtReduce = (techCombatSum * 50).toInt().coerceAtMost(18)

        val eq = state.equippedArtifact()
        val pat = eq?.let { ContentCatalog.artifactOf(it.catalogId) }
        val natalMult = if (eq?.natal == true) 1.5 + state.tier * 0.05 else 1.0
        val flawMult = if (eq?.flawed == true) 0.7 else 1.0
        val runes = eq?.runes ?: 0

        val artHurtReduce = ((pat?.hurtReducePerRune ?: 0.0) * runes * 100 * natalMult * flawMult).toInt()
        val artDeathReduce = ((pat?.deathReducePerRune ?: 0.0) * runes * 100 * natalMult * flawMult).toInt()
        val artLoot = (pat?.lootBonusPerRune ?: 0.0) * runes * natalMult * flawMult
        val lossReduce = if (eq != null) (0.04 * runes * natalMult * flawMult).coerceAtMost(0.45) else 0.0

        return CombatProfile(
            hurtReducePct = (techHurtReduce + artHurtReduce).coerceAtMost(45),
            deathReducePct = artDeathReduce.coerceAtMost(15),
            lootMultiplier = 1.0 + artLoot + techCombatSum * 0.5,
            lossReduceRatio = lossReduce,
            label = pat?.name.orEmpty(),
        )
    }

    /**
     * 人际加成：每位好感度 ≥ [ContentCatalog.AFFINITY_BONDED] 的人物 +2%，上限 +8%。
     *
     * 只算**真的认识**的人（关系表里有的）。没见过的不会凭空加成。
     */
    fun affinityMultiplier(state: RunState): Double {
        val bonded = state.relations.count { it.affinity >= ContentCatalog.AFFINITY_BONDED }
        val bonus = (bonded * ContentCatalog.AFFINITY_BONUS_EACH)
            .coerceAtMost(ContentCatalog.AFFINITY_BONUS_CAP)
        return 1.0 + bonus
    }

    /** 裁定一次行动。 */
    fun resolve(state: RunState, kind: Kind, rng: Rng): Outcome {
        val tier = state.tier
        return when (kind) {
            Kind.MEDITATE -> {
                val days = 1
                val base = 3.0
                val epiphRate = if (BuildSynergy.evaluate(state).has2(BuildSynergy.Archetype.ASTRAL_VEIN)) 24 else 12
                val epiphany = rng.nextInt(100) < epiphRate
                val gain = (base * cultivationEfficiency(state) * if (epiphany) 2.0 else 1.0).toInt().coerceAtLeast(1)
                val story = if (epiphany) {
                    "你在蒲团上静坐至五更，灵台忽明，真气自成一周天（小有顿悟）。"
                } else {
                    "你在蒲团上坐到天明。真气行过一整个周天，识海里安静了些。"
                }
                Outcome(
                    kind = kind,
                    daysSpent = days,
                    qiGain = gain,
                    stoneGain = 0,
                    attemptBreakthrough = false,
                    narrative = story,
                    chronicleKind = ChronicleEntry.KIND_CULTIVATE,
                )
            }

            Kind.RETREAT -> {
                val days = Lifespan.retreatDaysFor(tier)
                // 闭关的基础收益按「耗时的开方」增长，而不是线性 ——
                // 线性会让「一直闭关」成为唯一最优解，前中期就失去选择意义。
                val base = 18.0 * Math.sqrt(days.toDouble() / Lifespan.DAYS_ONE_YEAR)
                val gain = (base * cultivationEfficiency(state)).toInt().coerceAtLeast(1)
                val reachesThreshold = state.qi + gain >= RealmCatalog.breakthroughCost(tier)
                Outcome(
                    kind = kind,
                    daysSpent = days,
                    qiGain = gain,
                    stoneGain = 0,
                    attemptBreakthrough = reachesThreshold,
                    narrative = "洞府石门落下。钟乳滴水的声响渐渐听不见了，" +
                        "只剩丹田里那一线真气，一年一年地磨。",
                    chronicleKind = ChronicleEntry.KIND_RETREAT,
                )
            }

            Kind.TRAVEL -> {
                val days = Lifespan.DAYS_ONE_MONTH + rng.nextInt(Lifespan.DAYS_ONE_MONTH)
                val base = 8.0 * Math.sqrt(days.toDouble() / Lifespan.DAYS_ONE_MONTH)
                val gain = (base * cultivationEfficiency(state)).toInt().coerceAtLeast(1)
                val found = rng.nextInt(40) + 5

                // ── 拾得物品：六成有收获，其中一成二是丹药 ──
                val drops = mutableListOf<Pair<String, Int>>()
                var itemLine = ""
                if (rng.nextInt(100) < 60) {
                    val pillRoll = rng.nextInt(100)
                    val id = when {
                        pillRoll < 3 -> "xuming_dan"
                        pillRoll < 12 -> "juqi_dan"
                        else -> ContentCatalog.WILD_DROPS[rng.nextInt(ContentCatalog.WILD_DROPS.size)]
                    }
                    drops += id to 1
                    itemLine = "　途中拾得${ContentCatalog.itemOf(id)?.name ?: id}。"
                }

                // ── 人物：当前州域有常驻人物时，三成五遇到 ──
                val here = ContentCatalog.npcsIn(state.locationId)
                val known = state.relations.map { it.npcId }.toSet()
                var npcLine = ""
                val gains = mutableListOf<Pair<String, Int>>()
                var newNpc: String? = null
                if (here.isNotEmpty() && rng.nextInt(100) < 35) {
                    val npc = here[rng.nextInt(here.size)]
                    val delta = 5 + rng.nextInt(8)
                    gains += npc.id to delta
                    if (npc.id in known) {
                        npcLine = "　偶遇${npc.name}，寒暄了几句。"
                    } else {
                        newNpc = npc.id
                        npcLine = "　途中结识了${npc.name}（${npc.role}）。"
                    }
                }

                Outcome(
                    kind = kind,
                    daysSpent = days,
                    qiGain = gain,
                    stoneGain = found,
                    attemptBreakthrough = false,
                    narrative = "你沿着山道走了月余。途中有野观、有荒村、有不知名的兽，" +
                        "也有一小袋被人遗落的灵石。" + itemLine + npcLine,
                    chronicleKind = ChronicleEntry.KIND_ENCOUNTER,
                    itemsGained = drops,
                    affinityGains = gains,
                    newNpcId = newNpc,
                )
            }

            Kind.MARKET -> {
                val days = 5
                // 坊市收入按所在州域的商路通达度缩放 ——
                // 洛水坊市（1.5）就是比玄冰原（0.7）能换到更多灵石
                val trade = ContentCatalog.regionOf(state.locationId).trade
                val earned = (12 * (1.0 + state.tier * 0.5) * trade).toInt()
                Outcome(
                    kind = kind,
                    daysSpent = days,
                    qiGain = 0,
                    stoneGain = earned,
                    attemptBreakthrough = false,
                    narrative = "坊市里人声嘈杂。你把几味多余的材料换成了灵石，不多，但够用一阵。",
                    chronicleKind = ChronicleEntry.KIND_MARKET,
                )
            }
        }
    }

    /** 突破尝试的结果。 */
    data class BreakthroughResult(
        val success: Boolean,
        val newTier: Int,
        val costPaid: Int,
        val extensionDays: Int,
        val narrative: String,
        val tribulationStrikes: Int = 0,
        val hurt: Boolean = false,
        val death: Boolean = false,
    )

    /**
     * 天劫渡劫判定（筑基以上冲关必经雷劫）。
     *
     * 将总过关率平滑拆成 `strikes` 道雷劫，使每道承受力受佩带法宝护体与体修功法加成。
     */
    fun resolveTribulation(state: RunState, fromTier: Int, rng: Rng): BreakthroughResult {
        val cost = RealmCatalog.breakthroughCost(fromTier)
        val next = fromTier + 1
        val strikes = (fromTier + 1).coerceIn(2, 5)
        val profile = combatProfile(state)
        val toxPenalty = if (state.pillToxicity >= 80) 0.10 else 0.0
        val demonPenalty = if (state.innerDemon >= 60) 0.08 else 0.0
        val tideDelta = CelestialTide.currentOf(state).tribulationDelta
        val mentorBonus = if (state.mentorNpcId.isNotEmpty()) 0.05 else 0.0
        val spiritBt = state.natalArtifact()?.spirit?.breakthroughBonus ?: 0.0
        val ironBonus = if (BuildSynergy.evaluate(state).has2(BuildSynergy.Archetype.IRON_BODY)) 0.04 else 0.0
        val totalRate = (
            RealmCatalog.baseSuccessRate(fromTier) +
                state.breakthroughBoost +
                state.breakthroughPity +
                mentorBonus +
                spiritBt +
                ironBonus +
                tideDelta +
                profile.hurtReducePct * 0.002 -
                toxPenalty -
                demonPenalty
            ).coerceIn(0.20, 0.97)
        val perStrike = Math.pow(totalRate, 1.0 / strikes)

        var survived = 0
        for (i in 1..strikes) {
            if (rng.nextDouble() < perStrike) {
                survived++
            } else {
                val dieChance = if (fromTier >= 3 && (state.pillToxicity >= 80 || state.innerDemon >= 60)) {
                    val baseDie = (if (state.pillToxicity >= 80) 0.15 else 0.0) +
                        (if (state.innerDemon >= 60) 0.08 else 0.0)
                    (baseDie - profile.deathReducePct * 0.005).coerceAtLeast(0.03)
                } else {
                    0.0
                }
                val died = rng.nextDouble() < dieChance
                return BreakthroughResult(
                    success = false,
                    newTier = fromTier,
                    costPaid = cost,
                    extensionDays = 0,
                    narrative = "第 $i 道天雷劈落，护体真元溃散，渡${RealmCatalog.nameOf(next)}劫败北${if (died) "，当场形神俱灭" else "，身受内伤"}。",
                    tribulationStrikes = strikes,
                    hurt = true,
                    death = died,
                )
            }
        }
        return BreakthroughResult(
            success = true,
            newTier = next,
            costPaid = cost,
            extensionDays = Lifespan.breakthroughExtensionDays(fromTier, next),
            narrative = "连抗 $strikes 道天雷，劫云散尽。你踏入了${RealmCatalog.nameOf(next)}。",
            tribulationStrikes = strikes,
        )
    }

    /**
     * 尝试突破。
     *
     * 成功：层级 +1、小层归零、修为清空、**寿元上限随之提高**（这是延寿的唯一来源）。
     * 练气→筑基无雷劫；筑基以上冲关必渡天劫。
     */
    /** 预估当前冲关突破成功率（供洞府面板显示，与实际判定同源）。 */
    fun estimatedBreakthroughRate(state: RunState): Double {
        val toxPenalty = if (state.pillToxicity >= 80) 0.10 else 0.0
        val demonPenalty = if (state.innerDemon >= 60) 0.08 else 0.0
        return if (state.tier >= 1) {
            val profile = combatProfile(state)
            (
                RealmCatalog.baseSuccessRate(state.tier) +
                    state.breakthroughBoost +
                    state.breakthroughPity +
                    profile.hurtReducePct * 0.002 -
                    toxPenalty -
                    demonPenalty
                ).coerceIn(0.22, 0.97)
        } else {
            (
                RealmCatalog.baseSuccessRate(state.tier) +
                    state.breakthroughBoost +
                    state.breakthroughPity -
                    toxPenalty -
                    demonPenalty
                ).coerceIn(0.18, 0.98)
        }
    }

    fun attemptBreakthrough(state: RunState, rng: Rng): BreakthroughResult {
        val cost = RealmCatalog.breakthroughCost(state.tier)
        if (state.qi < cost || state.tier >= RealmCatalog.maxTier) {
            return BreakthroughResult(
                success = false,
                newTier = state.tier,
                costPaid = 0,
                extensionDays = 0,
                narrative = "修为尚浅，无从突破。",
            )
        }

        if (state.tier >= 1) {
            return resolveTribulation(state, state.tier, rng)
        }

        val toxPenalty = if (state.pillToxicity >= 80) 0.10 else 0.0
        val demonPenalty = if (state.innerDemon >= 60) 0.08 else 0.0
        val rate = (
            RealmCatalog.baseSuccessRate(state.tier) +
                state.breakthroughBoost +
                state.breakthroughPity -
                toxPenalty -
                demonPenalty
            ).coerceIn(0.18, 0.98)
        val ok = rng.nextDouble() < rate

        return if (ok) {
            val next = state.tier + 1
            BreakthroughResult(
                success = true,
                newTier = next,
                costPaid = cost,
                extensionDays = Lifespan.breakthroughExtensionDays(state.tier, next),
                narrative = "丹田一震，那道坎过去了。你踏入了${RealmCatalog.nameOf(next)}。",
            )
        } else {
            BreakthroughResult(
                success = false,
                newTier = state.tier,
                costPaid = cost,
                extensionDays = 0,
                narrative = "真气冲关，半途溃散。境界未进，但也没伤到根本。",
            )
        }
    }
}
