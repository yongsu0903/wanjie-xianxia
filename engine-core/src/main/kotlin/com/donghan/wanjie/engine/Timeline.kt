package com.donghan.wanjie.engine

/**
 * 回合推进 —— 把 [ActionResolver] 的裁定结果写回 [RunState]。
 *
 * 这是**唯一**允许改动时间与寿元的入口。界面层不得自行加减天数，
 * 否则寿元的一致就守不住了（项目里踩过的「改在会被覆盖的 map 上」是同类错误）。
 *
 * ## 不变量（[SelfCheck] 逐条断言）
 *
 * 1. `elapsedDays` **只增不减**（突破时通过「加回延寿天数」体现延寿，而不是减）
 * 2. `turn` 每次行动 +1
 * 3. 修为 `qi` 在突破成功时清零，否则只增
 * 4. `tier` 只增不减
 * 5. 寿元归零后 `dead = true`，此后不再接受行动
 */
object Timeline {

    /**
     * 推进一回合并返回新的状态。
     *
     * @return (新状态, 本回合的叙事行)
     */
    fun advance(state: RunState, action: ActionResolver.Kind): Pair<RunState, List<ChronicleEntry>> {
        if (state.dead) {
            return state to listOf(entry(state, "斯人已逝，尘缘已了。", ChronicleEntry.KIND_DEATH))
        }

        // 随机源从状态里恢复 —— 读档后序列接续，不能重新播种
        val rng = Rng(state.rngState)
        val outcome = ActionResolver.resolve(state, action, rng)

        var next = state.copy(
            elapsedDays = state.elapsedDays + outcome.daysSpent,
            qi = state.qi + outcome.qiGain,
            spiritStones = state.spiritStones + outcome.stoneGain,
            turn = state.turn + 1,
            rngState = rng.state,
        )

        // 宗门月例
        PanelActions.stipend(next, outcome.daysSpent).let { st ->
            if (st > 0) next = next.copy(spiritStones = next.spiritStones + st)
        }

        // 拾得物品 / 遇见人物 —— 都走 RunState 的统一入口，不在这里直接改 list
        outcome.itemsGained.forEach { (id, n) -> next = next.withItemDelta(id, n) }
        outcome.affinityGains.forEach { (id, d) -> next = next.withAffinityDelta(id, d) }

        // 同步小层（一层 → 二层 → 三层）
        val prevSublevel = next.sublevel
        next = next.withSyncedSublevel()

        // 化去丹毒 & 闭关疗伤（打坐主打静心化毒 -5）
        val detox = when (action) {
            ActionResolver.Kind.MEDITATE -> -5
            ActionResolver.Kind.RETREAT -> -18
            ActionResolver.Kind.TRAVEL -> -2
            ActionResolver.Kind.MARKET -> 0
        }
        val compMult = if (next.companionNpcId.isNotEmpty()) 2 else 1
        if (detox != 0) next = next.withToxicityDelta(detox * compMult)
        // 心魔消长：魔道/邪修闭关易生心魔（+6），打坐清心可化去心魔（-4，道侣双修翻倍）
        val demonDelta = when {
            action == ActionResolver.Kind.MEDITATE -> -4 * compMult
            action == ActionResolver.Kind.RETREAT && (next.pathToken == "demon" || next.pathToken == "evil") -> 6
            else -> 0
        }
        if (demonDelta != 0) next = next.withInnerDemonDelta(demonDelta)
        val healedByRetreat = action == ActionResolver.Kind.RETREAT && next.injured
        if (healedByRetreat) next = next.copy(injured = false)

        val lines = mutableListOf<ChronicleEntry>()

        // 时间流逝行：让玩家明确感到「时间过去了」
        lines += entry(next, elapsedText(outcome.daysSpent), ChronicleEntry.KIND_EVENT)
        lines += entry(next, outcome.narrative, outcome.chronicleKind)
        if (next.sublevel > prevSublevel) {
            lines += entry(next, "修为日渐充盈，已踏入${next.realmName}。", ChronicleEntry.KIND_BREAKTHROUGH)
        }
        if (healedByRetreat) {
            lines += entry(next, "闭关调息良久，体内旧伤已然痊愈。", ChronicleEntry.KIND_RETREAT)
        }

        // 修为够了就尝试突破（统一走 applyBreakthrough，保持 elapsedDays 单调且失败扣修为+积心得）
        if (outcome.attemptBreakthrough) {
            val (afterBt, _, btLines) = applyBreakthrough(next)
            next = afterBt
            lines += btLines
        }

        // 炼虚「身外化身」挂机代劳：闭关或游历期间自动外采灵材或灵石
        if (!next.dead && next.hasAvatar && (action == ActionResolver.Kind.RETREAT || action == ActionResolver.Kind.TRAVEL)) {
            val avRng = Rng(next.rngState)
            val pickItem = avRng.nextInt(100) < 65
            if (pickItem) {
                val id = ContentCatalog.WILD_DROPS[avRng.nextInt(ContentCatalog.WILD_DROPS.size)]
                next = next.withItemDelta(id, 1).copy(rngState = avRng.state)
                val name = ContentCatalog.itemOf(id)?.name ?: id
                lines += entry(next, "身外化身外出巡山，带回一份「$name」。", ChronicleEntry.KIND_ENCOUNTER)
            } else {
                next = next.copy(spiritStones = next.spiritStones + 30, rngState = avRng.state)
                lines += entry(next, "身外化身代为巡查灵脉，觅得 30 枚灵石。", ChronicleEntry.KIND_ENCOUNTER)
            }
        }

        // 天下周期大事件与动态宿敌同步（与 AiTurn 共用同一权威逻辑）
        val (afterEvent, evEntry) = syncWorldEvent(next)
        next = afterEvent
        if (evEntry != null) lines += evEntry

        val (afterNemesis, nemEntry) = syncNemesis(next)
        next = afterNemesis
        if (nemEntry != null) lines += nemEntry
        next = SectBounty.sync(next)
        val (afterCrisis, crisisEntry) = WorldCrisis.sync(next)
        next = afterCrisis
        if (crisisEntry != null) lines += crisisEntry
        if (action == ActionResolver.Kind.MEDITATE || action == ActionResolver.Kind.RETREAT) {
            val (spState, spNote) = ArtifactSpirit.growOnCultivate(next, outcome.daysSpent)
            next = spState
            if (spNote != null) lines += entry(next, spNote, ChronicleEntry.KIND_CULTIVATE)
        }

        // 坐化判定
        if (Lifespan.isDead(next.elapsedDays, next.tier, next.bonusLifespanDays)) {
            next = next.copy(dead = true)
            lines += entry(next, "寿元耗尽，你于洞府中坐化。享年 ${next.ageYears} 岁。", ChronicleEntry.KIND_DEATH)
        }

        // 纪事入库（只留最近 200 条，免得存档无限膨胀）
        next = next.copy(history = (next.history + lines).takeLast(HISTORY_LIMIT))

        return next to lines
    }

    /**
     * 权威突破结算（供 [Timeline.advance]、[AiTurn.applyWithNotes] 与 [PanelActions.attemptBreakthrough] 共用）：
     * - 成功：境界 +1、小层归零、修为清空、心得清零、不倒扣 elapsedDays（寿元上限随 tier 自然提高），并自动解锁新功法；
     * - 失败：扣除 25%（练气）或 30%（筑基以上渡劫）当前突破门槛修为，并累积 +5% 破境心得（上限 25%）。
     */
    fun applyBreakthrough(state: RunState): Triple<RunState, ActionResolver.BreakthroughResult, List<ChronicleEntry>> {
        val btRng = Rng(state.rngState)
        val result = ActionResolver.attemptBreakthrough(state, btRng)
        var next = state.copy(rngState = btRng.state, breakthroughBoost = 0.0)
        val lines = mutableListOf<ChronicleEntry>()

        if (result.success) {
            val build = BuildSynergy.evaluate(state)
            val tide = CelestialTide.currentOf(state)
            val retainedQi = if (build.has3(BuildSynergy.Archetype.ASTRAL_VEIN) || tide == CelestialTide.Tide.THUNDER_SEASON) {
                (RealmCatalog.breakthroughCost(result.newTier) * 0.15).toInt()
            } else {
                0
            }
            next = next.copy(
                tier = result.newTier,
                sublevel = 0,
                qi = retainedQi,
                breakthroughPity = 0.0,
            )
            if (tide == CelestialTide.Tide.THUNDER_SEASON) {
                next = next.withItemDelta("canjuan", 2)
                lines += entry(next, "秋末劫季渡劫功成，天地馈赠残卷×2 与稳固道基底蕴！", ChronicleEntry.KIND_BREAKTHROUGH)
            }
            lines += entry(next, result.narrative, ChronicleEntry.KIND_BREAKTHROUGH)
            lines += entry(
                next,
                "寿元上限增至 ${next.lifespanCapDays / Lifespan.DAYS_PER_YEAR} 年。",
                ChronicleEntry.KIND_BREAKTHROUGH,
            )
            val unlocked = ContentCatalog.techniquesUnlockedAt(
                next.pathToken, next.tier, next.techniques,
            )
            for (t in unlocked) {
                next = next.withTechnique(t.id)
                lines += entry(
                    next,
                    "你悟出了新的功法：${t.name}。",
                    ChronicleEntry.KIND_BREAKTHROUGH,
                )
            }
        } else if (result.costPaid > 0) {
            val baseRatio = if (state.tier >= 1) 0.30 else 0.25
            val lossRatio = if (state.mentorNpcId.isNotEmpty()) baseRatio * 0.5 else baseRatio
            val qiPenalty = (result.costPaid * lossRatio).toInt().coerceAtLeast(1)
            val nextPity = (next.breakthroughPity + 0.05).coerceAtMost(0.25)
            val savedByAvatar = result.death && next.hasAvatar
            next = next.copy(
                qi = (next.qi - qiPenalty).coerceAtLeast(0),
                breakthroughPity = nextPity,
                injured = next.injured || result.hurt || savedByAvatar,
                hasAvatar = if (savedByAvatar) false else next.hasAvatar,
                dead = next.dead || (result.death && !savedByAvatar),
            )
            val pityPct = Math.round(nextPity * 100)
            val suffix = when {
                savedByAvatar -> "危急之际，身外化身挺身替劫碎裂，保住你本体一命（修为损 $qiPenalty，破境心得累计 +$pityPct%）。"
                result.death -> ""
                else -> "（修为损 $qiPenalty，破境心得累计 +$pityPct%）"
            }
            lines += entry(
                next,
                "${result.narrative}$suffix",
                if (result.death && !savedByAvatar) ChronicleEntry.KIND_DEATH else ChronicleEntry.KIND_BREAKTHROUGH,
            )
        }
        return Triple(next, result, lines)
    }

    /**
     * 天下周期大事件轮换：满 1 年起每过 2 年轮换开启一次，持续 180 天。
     *
     * 供 [Timeline.advance] 与 [AiTurn.applyWithNotes] 共同调用，避免自由输入回合长期停滞。
     */
    fun syncWorldEvent(state: RunState): Pair<RunState, ChronicleEntry?> {
        if (state.dead) return state to null
        var next = state
        if (next.activeWorldEvent.isNotEmpty() && next.elapsedDays >= next.worldEventExpireDays) {
            next = next.copy(
                activeWorldEvent = "",
                worldEventDone = false,
                tournamentRound = 0,
                tournamentWins = 0,
            )
        }
        if (next.activeWorldEvent.isEmpty() && next.elapsedDays >= Lifespan.DAYS_PER_YEAR) {
            val nextTriggerDay = if (next.worldEventExpireDays == 0) {
                Lifespan.DAYS_PER_YEAR
            } else {
                next.worldEventExpireDays + 2 * Lifespan.DAYS_PER_YEAR
            }
            if (next.elapsedDays >= nextTriggerDay) {
                val cycleIdx = (next.elapsedDays / (2 * Lifespan.DAYS_PER_YEAR)) % ContentCatalog.WORLD_EVENTS.size
                val ev = ContentCatalog.WORLD_EVENTS[cycleIdx]
                next = next.copy(
                    activeWorldEvent = ev.id,
                    worldEventExpireDays = next.elapsedDays + 180,
                    worldEventDone = false,
                    tournamentRound = 0,
                    tournamentWins = 0,
                )
                return next to entry(
                    next,
                    "九州风云：${ev.name}即将在${ContentCatalog.regionOf(ev.regionId).name}开启。",
                    ChronicleEntry.KIND_ENCOUNTER,
                )
            }
        }
        return next to null
    }

    private data class NemesisTemplate(
        val name: String,
        val title: String,
        val sectId: String,
        val originNote: String,
    )

    private val NEMESIS_TEMPLATES = listOf(
        NemesisTemplate("沈石", "不照剑客", "qingming", "当年同批试剑，他未能得剑认主，反铸一柄「不照」下山寻你。"),
        NemesisTemplate("陈霖", "北境孤客", "tianzhu", "当年青石盘测灵根，他排在你后头按了第二下，从此一路紧咬不放。"),
        NemesisTemplate("秦墨", "赤炭刀修", "chixiao", "大比看台空蒲团之争结下梁子，此人出刀只认狠、不认善。"),
        NemesisTemplate("陆寒衣", "玄冥剑子", "xuanming", "北渊寒脉争道之时两不相让，从此气机相斥，早晚一决。"),
        NemesisTemplate("谢无涯", "血煞散人", "qingming", "抄近路修血炼之法，与你道途针锋相对，誓要吞你根基。"),
    )

    private fun rivalPathOf(pathToken: String): String = when (pathToken) {
        "spirit" -> "demon"
        "body" -> "sword"
        "pill" -> "evil"
        "sword" -> "body"
        "demon" -> "spirit"
        "evil" -> "pill"
        else -> "sword"
    }

    /**
     * 同步动态宿敌：
     * - 入道满半年后确定性结下一位道途相冲的宿敌；
     * - 宿敌随玩家破境或年份推移同步成长，保持长期压迫感。
     */
    fun syncNemesis(state: RunState): Pair<RunState, ChronicleEntry?> {
        if (state.dead) return state to null
        val existing = state.nemesis
        if (existing == null) {
            if (state.elapsedDays < Lifespan.DAYS_PER_YEAR / 2) return state to null
            val rng = Rng(Rng.derive(state.gameId, "nemesis"))
            val tpl = NEMESIS_TEMPLATES[rng.nextInt(NEMESIS_TEMPLATES.size)]
            val nem = Nemesis(
                name = tpl.name,
                title = tpl.title,
                pathToken = rivalPathOf(state.pathToken),
                sectId = tpl.sectId,
                tier = state.tier,
                rivalry = 30,
                originNote = tpl.originNote,
            )
            val next = state.copy(nemesis = nem)
            return next to entry(
                next,
                "道途宿敌：你听闻「${nem.name}」（${nem.title}，${RealmCatalog.nameOf(nem.tier)}）已踏上与你相冲的道途。",
                ChronicleEntry.KIND_ENCOUNTER,
            )
        }
        if (existing.dead) return state to null
        val ageBasedTier = (state.elapsedDays / (12 * Lifespan.DAYS_PER_YEAR)).coerceAtMost(RealmCatalog.maxTier - 1)
        val targetTier = maxOf(state.tier, ageBasedTier).coerceAtMost(RealmCatalog.maxTier - 1)
        if (targetTier > existing.tier) {
            val promoted = existing.copy(tier = targetTier)
            val next = state.copy(nemesis = promoted)
            return next to entry(
                next,
                "九州传闻：宿敌${promoted.name}已破入${RealmCatalog.nameOf(promoted.tier)}，坊间都在议论你们何日再逢。",
                ChronicleEntry.KIND_ENCOUNTER,
            )
        }
        return state to null
    }

    internal const val HISTORY_LIMIT = 200

    internal fun entry(state: RunState, text: String, kind: String): ChronicleEntry =
        ChronicleEntry(
            turn = state.turn,
            year = state.elapsedDays / Lifespan.DAYS_PER_YEAR,
            month = Lifespan.monthOf(state.elapsedDays),
            text = text,
            kind = kind,
        )

    /**
     * 把天数说成人话。
     *
     * 一律显示「⏳ …」前缀，让时间流逝在叙事流里有稳定的视觉锚点。
     */
    fun elapsedText(days: Int): String = "⏳ " + when {
        days < Lifespan.DAYS_PER_MONTH -> "$days 日过去"
        days < Lifespan.DAYS_ONE_YEAR -> {
            val m = days / Lifespan.DAYS_PER_MONTH
            "$m 个月过去"
        }
        else -> {
            val y = days / Lifespan.DAYS_PER_YEAR
            val remMonths = (days % Lifespan.DAYS_PER_YEAR) / Lifespan.DAYS_PER_MONTH
            if (remMonths > 0) "$y 年 $remMonths 个月过去" else "$y 年过去"
        }
    }

    /** 开一局新游戏（可选承接前世宿缘遗泽）。 */
    fun startNewGame(
        gameId: String,
        name: String,
        title: String,
        origin: CharacterGen.Origin,
        path: CharacterGen.Path,
        root: CharacterGen.SpiritRoot,
        wisdomScore: Int,
        legacy: ReincarnationLegacy? = null,
        applyOriginPerks: Boolean = false,
    ): RunState {
        val seed = Rng.derive(gameId, "init")
        val baseTechs = listOfNotNull(ContentCatalog.startingTechnique(path.token)?.id)
        var st = RunState(
            gameId = gameId,
            name = name,
            title = title,
            originToken = origin.token,
            pathToken = path.token,
            rootGrade = root.grade,
            rootAttribute = root.attribute,
            rootDesc = root.description,
            rootBars = root.bars.toList(),
            rootWaste = root.waste,
            rootForced = root.forced,
            wisdomTier = CharacterGen.wisdomTier(wisdomScore),
            wisdomScore = wisdomScore,
            rngState = seed,
            // 开局就带着本道途的第一部功法 —— 否则「功法」面板一进游戏就是空的，
            // 而玩家会以为是自己漏做了什么
            techniques = baseTechs,
            pastLives = legacy?.pastLives ?: 0,
            legacyNote = legacy?.note.orEmpty(),
            alchemyXp = legacy?.inheritedAlchemyXp ?: 0,
        )
        if (legacy != null) {
            if (legacy.inheritedScrolls > 0) {
                st = st.withItemDelta("canjuan", legacy.inheritedScrolls)
            }
            legacy.inheritedArtifact?.let { art ->
                st = st.copy(
                    artifacts = listOf(art),
                    equippedArtifactId = art.uid,
                )
            }
        }
        if (applyOriginPerks) {
            st = when (origin) {
                CharacterGen.Origin.PEASANT -> st
                    .copy(spiritStones = st.spiritStones + 15)
                    .withItemDelta("lingcao", 2)
                    .withAffinityDelta("liulao", 15)
                CharacterGen.Origin.MERCHANT -> st
                    .copy(spiritStones = st.spiritStones + 60)
                    .withItemDelta("juqi_dan", 1)
                    .withAffinityDelta("zhaozhanggui", 10)
                CharacterGen.Origin.NOBLE -> st
                    .copy(spiritStones = st.spiritStones + 35)
                    .withItemDelta("xuantie", 2)
                    .withItemDelta("canjuan", 1)
                CharacterGen.Origin.ORPHAN -> st
                    .copy(spiritStones = st.spiritStones + 10)
                    .withItemDelta("shougu", 2)
                    .withItemDelta("lingcao", 1)
                    .withItemDelta("huichun_dan", 1)
            }
        }
        return st
    }

    /** 从一局已坐化（或飞升终局）的角色提取下一世可继承的宿缘遗泽。 */
    fun buildReincarnationLegacy(deadState: RunState): ReincarnationLegacy {
        val heirloomSrc = deadState.natalArtifact() ?: deadState.equippedArtifact() ?: deadState.artifacts.firstOrNull()
        val ascended = deadState.ending.isNotEmpty()
        val heirloom = heirloomSrc?.let { src ->
            ArtifactInstance(
                uid = "${src.catalogId}_legacy_${deadState.pastLives + 1}",
                catalogId = src.catalogId,
                runes = if (ascended) 2 else 1,
                flawed = false,
                natal = false,
            )
        }
        val baseScrolls = (deadState.techniques.count { it !in ContentCatalog.techniquesFor(deadState.pathToken).map { p -> p.id } } + 1)
            .coerceIn(1, 3)
        val extraScrolls = if (ascended) 3 else baseScrolls
        val heirloomName = heirloom?.let { ContentCatalog.artifactOf(it.catalogId)?.name }
        val endingTitle = ContentCatalog.endingLabel(deadState.ending)
        val note = buildString {
            append("前世名「${deadState.name}」，修至${deadState.realmName}")
            if (endingTitle.isNotEmpty()) append("并择「$endingTitle」") else append("而终")
            if (heirloomName != null) append("，留下一件灵光未熄的「$heirloomName」")
            append("。")
        }
        return ReincarnationLegacy(
            pastLives = deadState.pastLives + 1,
            pastName = deadState.name,
            pastRealm = deadState.realmName,
            inheritedArtifact = heirloom,
            inheritedScrolls = extraScrolls,
            inheritedAlchemyXp = if (ascended) maxOf(deadState.alchemyXp / 2, 15) else deadState.alchemyXp / 2,
            note = note,
        )
    }
}
