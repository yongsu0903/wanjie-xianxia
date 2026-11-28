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

        // 化去丹毒 & 闭关疗伤
        val detox = when (action) {
            ActionResolver.Kind.MEDITATE -> -3
            ActionResolver.Kind.RETREAT -> -18
            ActionResolver.Kind.TRAVEL -> -2
            ActionResolver.Kind.MARKET -> 0
        }
        if (detox != 0) next = next.withToxicityDelta(detox)
        val healedByRetreat = action == ActionResolver.Kind.RETREAT && next.injured
        if (healedByRetreat) next = next.copy(injured = false)

        val lines = mutableListOf<ChronicleEntry>()

        // 时间流逝行：让玩家明确感到「时间过去了」
        lines += entry(next, elapsedText(outcome.daysSpent), ChronicleEntry.KIND_EVENT)
        lines += entry(next, outcome.narrative, outcome.chronicleKind)
        if (healedByRetreat) {
            lines += entry(next, "闭关调息良久，体内旧伤已然痊愈。", ChronicleEntry.KIND_RETREAT)
        }

        // 修为够了就尝试突破
        if (outcome.attemptBreakthrough) {
            val btRng = Rng(next.rngState)
            val result = ActionResolver.attemptBreakthrough(next, btRng)
            // 破障丹药力随本次冲关消耗，不论成败均清零
            next = next.copy(rngState = btRng.state, breakthroughBoost = 0.0)

            if (result.success) {
                // 关键：延寿通过「把已流逝天数回退一段」体现。
                // 这样 elapsedDays 的语义仍是「净消耗」，而剩余寿元凭空多出来了。
                next = next.copy(
                    tier = result.newTier,
                    sublevel = 0,
                    qi = 0,
                    elapsedDays = (next.elapsedDays - result.extensionDays).coerceAtLeast(0),
                )
                lines += entry(next, result.narrative, ChronicleEntry.KIND_BREAKTHROUGH)
                lines += entry(
                    next,
                    "寿元上限增至 ${Lifespan.capDaysFor(result.newTier) / Lifespan.DAYS_PER_YEAR} 年。",
                    ChronicleEntry.KIND_BREAKTHROUGH,
                )

                // 境界到了，功法自然跟着上台阶 —— 这是「功法」面板唯一的来源，
                // 所以必须在产品路径上，而不是留给界面去调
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
            } else {
                // 失败不退还修为 —— 否则可以无限重试刷突破；渡劫失败可能负伤或陨落
                if (result.hurt) next = next.copy(injured = true)
                if (result.death) next = next.copy(dead = true)
                lines += entry(
                    next,
                    result.narrative,
                    if (result.death) ChronicleEntry.KIND_DEATH else ChronicleEntry.KIND_BREAKTHROUGH,
                )
            }
        }

        // 天下周期大事件：满 1 年起每过 2 年轮换开启一次，持续 180 天
        if (!next.dead) {
            if (next.activeWorldEvent.isNotEmpty() && next.elapsedDays >= next.worldEventExpireDays) {
                next = next.copy(activeWorldEvent = "", worldEventDone = false)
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
                    )
                    lines += entry(
                        next,
                        "九州风云：${ev.name}即将在${ContentCatalog.regionOf(ev.regionId).name}开启。",
                        ChronicleEntry.KIND_ENCOUNTER,
                    )
                }
            }
        }

        // 坐化判定
        if (Lifespan.isDead(next.elapsedDays, next.tier)) {
            next = next.copy(dead = true)
            lines += entry(next, "寿元耗尽，你于洞府中坐化。享年 ${next.ageYears} 岁。", ChronicleEntry.KIND_DEATH)
        }

        // 纪事入库（只留最近 200 条，免得存档无限膨胀）
        next = next.copy(history = (next.history + lines).takeLast(HISTORY_LIMIT))

        return next to lines
    }

    private const val HISTORY_LIMIT = 200

    private fun entry(state: RunState, text: String, kind: String): ChronicleEntry =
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
        return st
    }

    /** 从一局已坐化（或兵解）的角色提取下一世可继承的一件宿缘遗泽。 */
    fun buildReincarnationLegacy(deadState: RunState): ReincarnationLegacy {
        val heirloomSrc = deadState.natalArtifact() ?: deadState.equippedArtifact() ?: deadState.artifacts.firstOrNull()
        val heirloom = heirloomSrc?.let { src ->
            ArtifactInstance(
                uid = "${src.catalogId}_legacy_${deadState.pastLives + 1}",
                catalogId = src.catalogId,
                runes = 1,
                flawed = false,
                natal = false,
            )
        }
        val extraScrolls = (deadState.techniques.count { it !in ContentCatalog.techniquesFor(deadState.pathToken).map { p -> p.id } } + 1)
            .coerceIn(1, 3)
        val heirloomName = heirloom?.let { ContentCatalog.artifactOf(it.catalogId)?.name }
        val note = buildString {
            append("前世名「${deadState.name}」，修至${deadState.realmName}而终")
            if (heirloomName != null) append("，留下一件灵光未熄的「$heirloomName」")
            append("。")
        }
        return ReincarnationLegacy(
            pastLives = deadState.pastLives + 1,
            pastName = deadState.name,
            pastRealm = deadState.realmName,
            inheritedArtifact = heirloom,
            inheritedScrolls = extraScrolls,
            inheritedAlchemyXp = deadState.alchemyXp / 2,
            note = note,
        )
    }
}
