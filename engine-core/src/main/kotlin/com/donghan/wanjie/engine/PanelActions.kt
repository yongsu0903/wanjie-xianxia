package com.donghan.wanjie.engine

/**
 * 面板上的按钮能做的事 —— **纯逻辑，不碰 Canvas**。
 *
 * 三件事：扩建洞府、服用丹药、迁移州域。
 *
 * ## 为什么放在引擎里
 *
 * 这三件事都要**改状态**（灵石 / 物品 / 所在地），而「改了没生效」
 * 或「扣了钱没给东西」这类错不会让编译失败。抽成纯函数之后，
 * 可以无设备断言：灵石不够时不许扩建、丹药吃完要从储物袋里消失、
 * 迁移后所在地真的变了。
 *
 * 界面层只负责把 [Result] 变成一行提示文字。
 */
object PanelActions {

    /** 一次面板操作的结果。 */
    sealed class Result {
        /** 成功。[state] 是新的状态，[message] 直接可以显示给玩家。 */
        data class Ok(val state: RunState, val message: String) : Result()

        /** 被拒绝（钱不够 / 境界不够 / 没这个东西）。[reason] 说清楚为什么。 */
        data class Rejected(val reason: String) : Result()
    }

    /** 迁移州域的路费。 */
    const val MOVE_COST_STONES = 50

    /**
     * 面板按钮统一分发入口 —— 界面层与测试共用，避免各写一份 `when` 漏分支。
     */
    fun dispatch(state: RunState, id: String): Result = when {
        id == "cave:upgrade" -> upgradeCave(state)
        id == "cultivate:breakthrough" -> attemptBreakthrough(state)
        id == "cultivate:avatar" -> forgeAvatar(state)
        id.startsWith("ending:") -> chooseEnding(state, id.removePrefix("ending:"))
        id.startsWith("market:buy:") -> buyMarketItem(state, id.removePrefix("market:buy:"))
        id.startsWith("market:sell:") -> sellMarketItem(state, id.removePrefix("market:sell:"))
        id == "sect:leave" -> leaveSect(state)
        id.startsWith("stance:") -> setCombatStance(state, id.removePrefix("stance:"))
        id == "expedition:start" -> startExpedition(state)
        id.startsWith("expedition:") -> stepExpedition(state, id.removePrefix("expedition:"))
        id == "auction:start" -> startAuction(state)
        id.startsWith("auction:bid:") -> bidAuction(state, id.removePrefix("auction:bid:"))
        id.startsWith("auction:ambush:") -> resolveAuctionAmbush(state, id.removePrefix("auction:ambush:"))
        id.startsWith("spirit:awaken:") -> ArtifactSpirit.awaken(state, id.removePrefix("spirit:awaken:"))
        id.startsWith("crisis:") -> WorldCrisis.choose(state, id.removePrefix("crisis:"))
        id.startsWith("bounty:do:") -> completeBounty(state, id.removePrefix("bounty:do:"))
        id.startsWith("social:mentor:") -> apprenticeMentor(state, id.removePrefix("social:mentor:"))
        id.startsWith("social:companion:") -> bondCompanion(state, id.removePrefix("social:companion:"))
        id.startsWith("pill:") -> consumePill(state, id.removePrefix("pill:"))
        id == "alchemy:furnace" -> upgradeFurnace(state)
        id.startsWith("alchemy:brew:") -> brewPill(state, id.removePrefix("alchemy:brew:"))
        id.startsWith("tech:study:") -> studyScrollTechnique(state, id.removePrefix("tech:study:"))
        id.startsWith("tech:up:") -> upgradeTechnique(state, id.removePrefix("tech:up:"))
        id.startsWith("tech:main:") -> setMainTechnique(state, id.removePrefix("tech:main:"))
        id.startsWith("artifact:craft:") -> craftArtifact(state, id.removePrefix("artifact:craft:"))
        id.startsWith("artifact:equip:") -> toggleEquipArtifact(state, id.removePrefix("artifact:equip:"))
        id.startsWith("artifact:engrave:") -> engraveArtifact(state, id.removePrefix("artifact:engrave:"))
        id.startsWith("artifact:natal:") -> bindNatalArtifact(state, id.removePrefix("artifact:natal:"))
        id.startsWith("move:") -> moveTo(state, id.removePrefix("move:"))
        id.startsWith("sect:join:") -> joinSect(state, id.removePrefix("sect:join:"))
        id == "sect:contribute" -> contributeToSect(state)
        id.startsWith("sect:claim:") -> claimSectOffer(state, id.removePrefix("sect:claim:"))
        id.startsWith("social:gift:") -> giftNpc(state, id.removePrefix("social:gift:"))
        id.startsWith("social:spar:") -> sparNpc(state, id.removePrefix("social:spar:"))
        id.startsWith("social:favor:") -> claimNpcFavor(state, id.removePrefix("social:favor:"))
        id == "nemesis:spar" -> sparNemesis(state)
        id == "nemesis:duel" -> duelNemesis(state)
        id.startsWith("world:event:") -> participateWorldEvent(state, id.removePrefix("world:event:"))
        else -> Result.Rejected("未知的操作：$id")
    }

    private fun checkAlive(state: RunState, verb: String): Result.Rejected? =
        if (state.dead) Result.Rejected("斯人已逝，$verb。") else null

    private fun checkMaterialsAndStones(
        state: RunState,
        stones: Int = 0,
        herbs: Int = 0,
        iron: Int = 0,
        bones: Int = 0,
        scrolls: Int = 0,
    ): Result.Rejected? = when {
        state.countOf("canjuan") < scrolls ->
            Result.Rejected("残卷不足：需 $scrolls，现有 ${state.countOf("canjuan")}。")
        state.countOf("lingcao") < herbs ->
            Result.Rejected("灵草不足：需 $herbs，现有 ${state.countOf("lingcao")}。")
        state.countOf("xuantie") < iron ->
            Result.Rejected("玄铁不足：需 $iron，现有 ${state.countOf("xuantie")}。")
        state.countOf("shougu") < bones ->
            Result.Rejected("兽骨不足：需 $bones，现有 ${state.countOf("shougu")}。")
        state.spiritStones < stones ->
            Result.Rejected("灵石不足：需 $stones，现有 ${state.spiritStones}。")
        else -> null
    }

    private fun deductCosts(
        state: RunState,
        stones: Int = 0,
        herbs: Int = 0,
        iron: Int = 0,
        bones: Int = 0,
        scrolls: Int = 0,
    ): RunState = state
        .copy(spiritStones = state.spiritStones - stones)
        .withItemDelta("lingcao", -herbs)
        .withItemDelta("xuantie", -iron)
        .withItemDelta("shougu", -bones)
        .withItemDelta("canjuan", -scrolls)

    // ── 洞府 ────────────────────────────────────────────────────────

    /**
     * 把洞府扩建一档。
     *
     * 三道门禁，缺一不可：
     *   1. 已到顶（[ContentCatalog.caveUpgradeCost] 返回 null）
     *   2. 境界不够（洞府等级不能超过境界 + 1）
     *   3. 灵石不够
     */
    fun upgradeCave(state: RunState): Result {
        if (state.dead) return Result.Rejected("斯人已逝，洞府已无人居住。")

        val cost = ContentCatalog.caveUpgradeCost(state.caveLevel)
            ?: return Result.Rejected("洞府已是福地，无可再扩。")

        val needTier = ContentCatalog.caveRequiredTier(state.caveLevel + 1)
        if (state.tier < needTier) {
            return Result.Rejected(
                "境界不足：扩建到此档需 ${RealmCatalog.nameOf(needTier)}。",
            )
        }

        if (state.spiritStones < cost) {
            return Result.Rejected(
                "灵石不足：需 $cost，现有 ${state.spiritStones}。",
            )
        }

        val next = state.copy(
            spiritStones = state.spiritStones - cost,
            caveLevel = state.caveLevel + 1,
        )
        val cave = ContentCatalog.caveOf(next.caveLevel)
        return Result.Ok(
            next,
            "洞府扩建为「${cave.name}」，耗灵石 $cost。修得效率提升。",
        )
    }

    // ── 丹药 ────────────────────────────────────────────────────────

    /** 可选：这枚丹药此刻服下会有什么效果（供面板写清楚，而不是让玩家盲猜）。 */
    fun pillEffectText(state: RunState, itemId: String): String {
        val item = ContentCatalog.itemOf(itemId) ?: return ""
        val parts = mutableListOf<String>()
        if (item.qiPercent > 0.0) {
            val gain = (state.breakthroughCost * item.qiPercent).toInt().coerceAtLeast(1)
            parts += "修为 +$gain"
        }
        if (item.lifeDays > 0) {
            parts += "寿元 +${item.lifeDays / Lifespan.DAYS_PER_YEAR} 年"
        }
        if (item.healInjury) {
            parts += "疗愈内伤"
        }
        if (item.breakthroughBonus > 0.0) {
            parts += "突破 +${Math.round(item.breakthroughBonus * 100)}%"
        }
        if (item.toxicity > 0) {
            parts += "丹毒 +${item.toxicity}"
        } else if (item.toxicity < 0) {
            parts += "化毒 ${-item.toxicity}"
        }
        return parts.joinToString(" · ")
    }

    /**
     * 服下一枚丹药。
     *
     * 修为丹补修为；续命丹把已流逝天数**退回**一段；回春丹治伤清毒；破障丹增下次突破率。
     */
    fun consumePill(state: RunState, itemId: String): Result {
        checkAlive(state, "丹药已无用")?.let { return it }

        val item = ContentCatalog.itemOf(itemId)
            ?: return Result.Rejected("没有这种东西。")
        if (item.kind != ContentCatalog.ItemKind.PILL) {
            return Result.Rejected("${item.name}不是丹药，服不得。")
        }
        if (state.countOf(itemId) <= 0) {
            return Result.Rejected("你身上没有${item.name}。")
        }
        if (item.breakthroughBonus > 0.0 && state.breakthroughBoost > 0.0) {
            return Result.Rejected("体内破障药力尚存，不必重复服用。")
        }

        var next = state.withItemDelta(itemId, -1)
        val parts = mutableListOf<String>()

        if (item.qiPercent > 0.0) {
            val gain = (state.breakthroughCost * item.qiPercent).toInt().coerceAtLeast(1)
            next = next.copy(qi = next.qi + gain).withSyncedSublevel()
            parts += "修为 +$gain"
        }
        if (item.lifeDays > 0) {
            next = next.copy(
                bonusLifespanDays = next.bonusLifespanDays + item.lifeDays,
            )
            parts += "寿元上限 +${item.lifeDays / Lifespan.DAYS_PER_YEAR} 年"
        }
        if (item.healInjury && next.injured) {
            next = next.copy(injured = false)
            parts += "内伤已愈"
        } else if (item.healInjury) {
            parts += "气血舒畅"
        }
        if (item.breakthroughBonus > 0.0) {
            next = next.copy(breakthroughBoost = item.breakthroughBonus)
            parts += "下次突破 +${Math.round(item.breakthroughBonus * 100)}%"
        }
        if (item.toxicity != 0) {
            next = next.withToxicityDelta(item.toxicity)
            parts += if (item.toxicity > 0) "丹毒 +${item.toxicity}" else "清毒 ${-item.toxicity}"
        }

        // 服丹之后也可能刚好把寿元补回来，所以不在这里判死。
        return Result.Ok(
            next,
            "服下${item.name}：${parts.joinToString("，")}。尚余 ${next.countOf(itemId)} 枚。",
        )
    }

    // ── 丹房（筑炉与炼丹）───────────────────────────────────────────

    /** 筑起或升级丹炉。 */
    fun upgradeFurnace(state: RunState): Result {
        checkAlive(state, "炉火已冷")?.let { return it }
        val nextLevel = state.furnaceLevel + 1
        if (nextLevel >= ContentCatalog.FURNACES.size) {
            return Result.Rejected("丹炉已是顶阶宝炉，无可再升。")
        }
        val target = ContentCatalog.furnaceOf(nextLevel)
        if (state.tier < target.reqTier) {
            return Result.Rejected("境界不足：筑「${target.name}」需 ${RealmCatalog.nameOf(target.reqTier)}。")
        }
        checkMaterialsAndStones(state, stones = target.stoneCost, iron = target.ironCost)?.let { return it }

        val next = deductCosts(state, stones = target.stoneCost, iron = target.ironCost)
            .copy(furnaceLevel = nextLevel)
            .let { if (nextLevel == 1) it.withRecipe("recipe_juqi").withRecipe("recipe_huichun") else it }
        val msg = if (nextLevel == 1) {
            "筑起「${target.name}」，可自行开炉炼丹了。"
        } else {
            "丹炉升为「${target.name}」，成丹率提升。"
        }
        return Result.Ok(next, msg)
    }

    /** 开炉炼丹（成败走状态里的 [Rng]，会消耗材料并更新炼丹熟练度）。 */
    fun brewPill(state: RunState, recipeId: String): Result {
        checkAlive(state, "炉火已熄")?.let { return it }
        val recipe = ContentCatalog.recipeOf(recipeId)
            ?: return Result.Rejected("没有这张丹方。")
        if (state.furnaceLevel < recipe.reqFurnace) {
            val needFurnace = ContentCatalog.furnaceOf(recipe.reqFurnace)
            return Result.Rejected("丹炉不足：炼${recipe.name.removeSuffix("方")}需「${needFurnace.name}」。")
        }
        if (state.tier < recipe.reqTier) {
            return Result.Rejected("境界不足：需 ${RealmCatalog.nameOf(recipe.reqTier)}。")
        }
        checkMaterialsAndStones(
            state,
            stones = recipe.stones,
            herbs = recipe.herbs,
            bones = recipe.bones,
        )?.let { return it }

        val paid = deductCosts(
            state,
            stones = recipe.stones,
            herbs = recipe.herbs,
            bones = recipe.bones,
        ).withRecipe(recipe.id)

        val rng = Rng(paid.rngState)
        val rate = ActionResolver.alchemySuccessRate(paid, recipe)
        val ok = rng.nextDouble() < rate
        val pillName = ContentCatalog.itemOf(recipe.pillId)?.name ?: recipe.pillId

        return if (ok) {
            val extra = if (paid.furnaceLevel >= 3 && rng.nextDouble() < 0.25) 2 else 1
            val next = paid
                .withItemDelta(recipe.pillId, extra)
                .copy(alchemyXp = paid.alchemyXp + 3, rngState = rng.state)
            val countTag = if (extra > 1) "（一炉双丹！）" else ""
            Result.Ok(next, "火候恰到好处，炼成「$pillName」×$extra$countTag。")
        } else {
            // 炼废也必须返回 Ok（消耗已发生且 rngState 须推进，不能让界面当成没点过）
            val next = paid.copy(alchemyXp = paid.alchemyXp + 1, rngState = rng.state)
            Result.Ok(next, "火候差了一线，开炉只见一团焦黑废丹（心得 +1）。")
        }
    }

    // ── 功法（参悟 / 精进 / 主修）──────────────────────────────────

    /** 消耗残卷与灵石，参悟一部散传功法。 */
    fun studyScrollTechnique(state: RunState, techId: String): Result {
        checkAlive(state, "已无力参悟")?.let { return it }
        val tech = ContentCatalog.techniqueOf(techId)
            ?: return Result.Rejected("没有这部功法。")
        if (tech.source != ContentCatalog.TechSource.SCROLL) {
            return Result.Rejected("「${tech.name}」不可由残卷直接参悟。")
        }
        if (techId in state.techniques) {
            return Result.Rejected("你已习得「${tech.name}」。")
        }
        if (state.tier < tech.minTier) {
            return Result.Rejected("境界不足：参悟「${tech.name}」需 ${RealmCatalog.nameOf(tech.minTier)}。")
        }
        checkMaterialsAndStones(state, stones = tech.stoneCost, scrolls = tech.scrollCost)?.let { return it }

        val next = deductCosts(state, stones = tech.stoneCost, scrolls = tech.scrollCost)
            .withTechnique(tech.id)
        return Result.Ok(next, "枯坐反复推演残卷，悟出了「${tech.name}」。")
    }

    /** 将已学功法精进一重（1→2→3）。 */
    fun upgradeTechnique(state: RunState, techId: String): Result {
        checkAlive(state, "已无力精进")?.let { return it }
        if (techId !in state.techniques) {
            return Result.Rejected("你尚未习得这部功法。")
        }
        val tech = ContentCatalog.techniqueOf(techId)
            ?: return Result.Rejected("未知功法。")
        val cur = state.techLevel(techId)
        val cost = ContentCatalog.techUpgradeCost(cur, tech.minTier)
            ?: return Result.Rejected("「${tech.name}」已臻圆满。")
        val (scrollNeed, stoneNeed, reqTier) = cost
        if (state.tier < reqTier) {
            return Result.Rejected("境界不足：精进「${tech.name}」需 ${RealmCatalog.nameOf(reqTier)}。")
        }
        checkMaterialsAndStones(state, stones = stoneNeed, scrolls = scrollNeed)?.let { return it }

        val nextLvl = cur + 1
        val next = deductCosts(state, stones = stoneNeed, scrolls = scrollNeed)
            .copy(techniqueLevels = state.techniqueLevels + (techId to nextLvl))
        return Result.Ok(next, "「${tech.name}」修至${ContentCatalog.techLevelName(nextLvl)}，行气更顺。")
    }

    /** 切换主修功法（主修额外享 20% 效用加成）。 */
    fun setMainTechnique(state: RunState, techId: String): Result {
        checkAlive(state, "已无从运功")?.let { return it }
        if (techId !in state.techniques) {
            return Result.Rejected("你尚未习得这部功法。")
        }
        val tech = ContentCatalog.techniqueOf(techId)
            ?: return Result.Rejected("未知功法。")
        if (state.mainTechnique == techId) {
            return Result.Rejected("「${tech.name}」本就是你当前主修。")
        }
        return Result.Ok(
            state.copy(mainTechnique = techId),
            "已转以「${tech.name}」为主修功法，修得与斗法皆受其益。",
        )
    }

    // ── 法宝（铸宝 / 佩带 / 刻纹 / 本命）─────────────────────────────

    /** 消耗材料与灵石打造一件法宝。 */
    fun craftArtifact(state: RunState, patternId: String): Result {
        checkAlive(state, "炉火已灭")?.let { return it }
        val pat = ContentCatalog.artifactOf(patternId)
            ?: return Result.Rejected("没有这件法宝图谱。")
        if (state.tier < pat.reqTier) {
            return Result.Rejected("境界不足：炼制「${pat.name}」需 ${RealmCatalog.nameOf(pat.reqTier)}。")
        }
        checkMaterialsAndStones(
            state,
            stones = pat.stoneCost,
            herbs = pat.herbCost,
            iron = pat.ironCost,
            bones = pat.boneCost,
        )?.let { return it }

        val paid = deductCosts(
            state,
            stones = pat.stoneCost,
            herbs = pat.herbCost,
            iron = pat.ironCost,
            bones = pat.boneCost,
        )
        val art = ArtifactInstance(uid = paid.nextArtifactUid(pat.id), catalogId = pat.id, runes = 1)
        val autoEquip = paid.equippedArtifactId.isEmpty()
        val next = paid.copy(
            artifacts = paid.artifacts + art,
            equippedArtifactId = if (autoEquip) art.uid else paid.equippedArtifactId,
        )
        return Result.Ok(
            next,
            "开炉锻成「${pat.name}」（1 纹）${if (autoEquip) "，并已佩在身上。" else "。"}",
        )
    }

    /** 佩带或卸下一件法宝。 */
    fun toggleEquipArtifact(state: RunState, uid: String): Result {
        checkAlive(state, "已无力御器")?.let { return it }
        val art = state.artifacts.firstOrNull { it.uid == uid }
            ?: return Result.Rejected("囊中没有这件法宝。")
        val pat = ContentCatalog.artifactOf(art.catalogId)
            ?: return Result.Rejected("未知法宝。")
        return if (state.equippedArtifactId == uid) {
            Result.Ok(state.copy(equippedArtifactId = ""), "已将「${pat.name}」收进储物袋。")
        } else {
            Result.Ok(state.copy(equippedArtifactId = uid), "已佩带「${pat.name}」（${art.runes} 纹）。")
        }
    }

    /**
     * 为法宝刻下一道灵纹。
     *
     * 1–6 纹稳成；第 7 纹为险刻（需筑基以上），七成成七纹灵器，三成气断成半截纹并受内伤。
     */
    fun engraveArtifact(state: RunState, uid: String): Result {
        checkAlive(state, "已无力刻纹")?.let { return it }
        val art = state.artifacts.firstOrNull { it.uid == uid }
            ?: return Result.Rejected("囊中没有这件法宝。")
        val pat = ContentCatalog.artifactOf(art.catalogId)
            ?: return Result.Rejected("未知法宝。")
        if (art.flawed) {
            return Result.Rejected("「${pat.name}」已留半截断纹，强行再刻只会炸器。")
        }
        val cost = ContentCatalog.engraveCost(art.runes)
            ?: return Result.Rejected("「${pat.name}」已刻满七道灵纹。")
        if (art.runes == 6 && state.tier < 1) {
            return Result.Rejected("七纹凶险，需筑基以上方敢动刀。")
        }
        checkMaterialsAndStones(state, stones = cost.second, iron = cost.first)?.let { return it }

        val paid = deductCosts(state, stones = cost.second, iron = cost.first)
        if (art.runes < 6) {
            val nextArt = art.copy(runes = art.runes + 1)
            val next = paid.copy(artifacts = paid.artifacts.map { if (it.uid == uid) nextArt else it })
            return Result.Ok(next, "一刀落定，「${pat.name}」已成 ${nextArt.runes} 纹。")
        }

        val rng = Rng(paid.rngState)
        val ok = rng.nextDouble() < 0.70
        return if (ok) {
            val nextArt = art.copy(runes = 7)
            val next = paid.copy(
                artifacts = paid.artifacts.map { if (it.uid == uid) nextArt else it },
                rngState = rng.state,
            )
            Result.Ok(next, "险刻第七纹功成！「${pat.name}」隐隐生出灵光。")
        } else {
            val nextArt = art.copy(flawed = true)
            val next = paid.copy(
                artifacts = paid.artifacts.map { if (it.uid == uid) nextArt else it },
                injured = true,
                rngState = rng.state,
            )
            Result.Ok(next, "第七纹半途气断！剑气反撞致内伤，「${pat.name}」成半截纹。")
        }
    }

    /** 筑基之后祭炼一件本命法宝（一人一命，不可兼二）。 */
    fun bindNatalArtifact(state: RunState, uid: String): Result {
        checkAlive(state, "已无本命气机")?.let { return it }
        if (state.tier < 1) {
            return Result.Rejected("筑基之后，方能将一缕气机封入器中祭炼本命法宝。")
        }
        state.natalArtifact()?.let { existing ->
            val eName = ContentCatalog.artifactOf(existing.catalogId)?.name ?: "法宝"
            return Result.Rejected("你已祭炼本命法宝「$eName」，一人一命不可兼二。")
        }
        val art = state.artifacts.firstOrNull { it.uid == uid }
            ?: return Result.Rejected("囊中没有这件法宝。")
        val pat = ContentCatalog.artifactOf(art.catalogId)
            ?: return Result.Rejected("未知法宝。")
        if (art.flawed) {
            return Result.Rejected("半截断纹之器气机逆流，祭作本命必反噬己身。")
        }
        checkMaterialsAndStones(state, stones = ContentCatalog.NATAL_BIND_STONES)?.let { return it }

        val paid = deductCosts(state, stones = ContentCatalog.NATAL_BIND_STONES)
        val nextArt = art.copy(natal = true)
        val next = paid.copy(
            artifacts = paid.artifacts.map { if (it.uid == uid) nextArt else it },
            equippedArtifactId = uid,
        )
        return Result.Ok(next, "一缕本命气机封入「${pat.name}」，从此器在命在。")
    }

    // ── 宗门 ────────────────────────────────────────────────────────

    /** 投一家宗门。门槛不满足就拒绝，并说清差在哪。 */
    fun joinSect(state: RunState, sectId: String): Result {
        if (state.dead) return Result.Rejected("斯人已逝，投门已迟。")
        val sect = ContentCatalog.sectOf(sectId)
            ?: return Result.Rejected("没有这家宗门。")
        if (state.sect != null) {
            return Result.Rejected("你已身在${state.sect!!.name}。先想清楚要不要背出师门。")
        }
        if (sect.id in state.exiledSects) {
            return Result.Rejected("你曾背出${sect.name}，山门再不纳你。")
        }
        if (sect.id in ContentCatalog.RIGHTEOUS_SECTS && state.innerDemon >= 60) {
            return Result.Rejected("你心魔深重（${state.innerDemon}），${sect.name}护山大阵将你拒之门外。")
        }
        if (state.tier < sect.reqTier) {
            return Result.Rejected("境界不足：${sect.name}只收${RealmCatalog.nameOf(sect.reqTier)}以上。")
        }
        if (state.rootGrade > sect.maxRootGrade) {
            return Result.Rejected(
                "灵根不足：${sect.name}最低要" +
                    "${CharacterGen.GRADE_NAMES.getOrElse(sect.maxRootGrade) { "—" }}。",
            )
        }
        val next = SectBounty.sync(state.copy(sectId = sect.id, sectContribution = 0))
        return Result.Ok(next, "你拜入${sect.name}，从外门弟子做起。月例 ${sect.monthlyStones} 灵石。")
    }

    /** 捐灵石换贡献。 */
    fun contributeToSect(state: RunState): Result {
        if (state.dead) return Result.Rejected("斯人已逝。")
        val sect = state.sect ?: return Result.Rejected("你还没有宗门。")
        val cost = 10
        if (state.spiritStones < cost) {
            return Result.Rejected("灵石不足：需 $cost，现有 ${state.spiritStones}。")
        }
        val gain = ContentCatalog.SECT_CONTRIBUTION_PER_10_STONES
        val next = state.copy(
            spiritStones = state.spiritStones - cost,
            sectContribution = state.sectContribution + gain,
        )
        val rank = PanelContent.rankOf(next.sectContribution)
        return Result.Ok(next, "捐 $cost 灵石，${sect.name}记你 $gain 点贡献（共 ${next.sectContribution}，$rank）。")
    }

    /**
     * 宗门月例：过了多少天就发多少个月的灵石。
     *
     * 面板上写着「月例 N 灵石」，不发就是谎话。
     */
    fun stipend(state: RunState, days: Int): Int {
        val sect = state.sect ?: return 0
        if (days <= 0) return 0
        return (days / 30) * sect.monthlyStones
    }

    /** 在宗门库房/传功阁按阶位兑换物资或秘传功法（不扣累计贡献）。 */
    fun claimSectOffer(state: RunState, offerId: String): Result {
        checkAlive(state, "宗门已除名")?.let { return it }
        val sect = state.sect ?: return Result.Rejected("你尚未拜入任何宗门。")
        val offer = ContentCatalog.sectOfferOf(offerId)
            ?: return Result.Rejected("库房里没有这项。")
        if (offer.sectId != sect.id) {
            return Result.Rejected("这是他派秘藏，${sect.name}取不到。")
        }
        if (offer.oneTime && offer.id in state.sectClaimed) {
            return Result.Rejected("你已领过「${offer.name}」。")
        }
        if (offer.techId.isNotEmpty() && offer.techId in state.techniques) {
            return Result.Rejected("你已习得此功法。")
        }
        if (state.sectContribution < offer.reqContribution) {
            return Result.Rejected(
                "门内资历不足：需 ${offer.reqContribution} 贡献（${PanelContent.rankOf(offer.reqContribution)}）。",
            )
        }
        checkMaterialsAndStones(state, stones = offer.stoneCost)?.let { return it }

        var next = deductCosts(state, stones = offer.stoneCost)
        if (offer.itemId.isNotEmpty() && offer.itemCount > 0) {
            next = next.withItemDelta(offer.itemId, offer.itemCount)
        }
        if (offer.techId.isNotEmpty()) {
            next = next.withTechnique(offer.techId)
        }
        if (offer.recipeId.isNotEmpty()) {
            next = next.withRecipe(offer.recipeId)
        }
        if (offer.oneTime) {
            next = next.copy(sectClaimed = next.sectClaimed + offer.id)
        }
        return Result.Ok(next, "凭门内身份换得「${offer.name}」，耗灵石 ${offer.stoneCost}。")
    }

    // ── 天下 ────────────────────────────────────────────────────────

    /**
     * 迁往另一处州域。
     *
     * 收固定路费。州域本身是**取舍**而不是升级链 ——
     * 玄冰原灵机最盛（1.20）但商路最差（0.70），
     * 洛水坊市正相反。所以「搬到最好的地方」并不存在。
     */
    fun moveTo(state: RunState, regionId: String): Result {
        if (state.dead) return Result.Rejected("斯人已逝，无处可去。")

        val region = ContentCatalog.REGIONS.firstOrNull { it.id == regionId }
            ?: return Result.Rejected("没有这处州域。")

        if (region.id == state.locationId) {
            return Result.Rejected("你已身在${region.name}。")
        }
        if (state.spiritStones < MOVE_COST_STONES) {
            return Result.Rejected(
                "盘缠不足：需 $MOVE_COST_STONES 灵石，现有 ${state.spiritStones}。",
            )
        }

        val next = state.copy(
            spiritStones = state.spiritStones - MOVE_COST_STONES,
            locationId = region.id,
        )
        return Result.Ok(
            next,
            "你启程前往${region.name}，耗盘缠 $MOVE_COST_STONES。",
        )
    }

    // ── 人际（赠礼 / 切磋 / 厚礼）────────────────────────────────────

    const val SOCIAL_GIFT_STONES = 20
    const val SOCIAL_SPAR_STONES = 10

    fun giftNpc(state: RunState, npcId: String): Result {
        checkAlive(state, "故人已远")?.let { return it }
        val npc = ContentCatalog.npcOf(npcId) ?: return Result.Rejected("没有这号人物。")
        if (state.affinityOf(npcId) == null) {
            return Result.Rejected("你与${npc.name}尚未相识，先去${ContentCatalog.regionOf(npc.regionId).name}走动吧。")
        }
        checkMaterialsAndStones(state, stones = SOCIAL_GIFT_STONES)?.let { return it }
        val next = deductCosts(state, stones = SOCIAL_GIFT_STONES).withAffinityDelta(npcId, 8)
        return Result.Ok(next, "备礼拜会${npc.name}，好感增至 ${next.affinityOf(npcId)}。")
    }

    fun sparNpc(state: RunState, npcId: String): Result {
        checkAlive(state, "已无力切磋")?.let { return it }
        val npc = ContentCatalog.npcOf(npcId) ?: return Result.Rejected("没有这号人物。")
        if (state.affinityOf(npcId) == null) {
            return Result.Rejected("你与${npc.name}尚未相识。")
        }
        checkMaterialsAndStones(state, stones = SOCIAL_SPAR_STONES)?.let { return it }
        val qiGain = (state.breakthroughCost * 0.04).toInt().coerceAtLeast(2)
        val next = deductCosts(state, stones = SOCIAL_SPAR_STONES)
            .withAffinityDelta(npcId, 4)
            .copy(qi = state.qi + qiGain)
            .withSyncedSublevel()
        return Result.Ok(next, "与${npc.name}论道拆招，修为 +$qiGain，好感增至 ${next.affinityOf(npcId)}。")
    }

    fun claimNpcFavor(state: RunState, npcId: String): Result {
        checkAlive(state, "斯人已逝")?.let { return it }
        val npc = ContentCatalog.npcOf(npcId) ?: return Result.Rejected("没有这号人物。")
        val aff = state.affinityOf(npcId) ?: return Result.Rejected("你与${npc.name}尚未相识。")
        if (aff < ContentCatalog.AFFINITY_FAVOR_THRESHOLD) {
            return Result.Rejected("交情未深：需好感 ${ContentCatalog.AFFINITY_FAVOR_THRESHOLD}，现有 $aff。")
        }
        if (npcId in state.npcGiftsGiven) {
            return Result.Rejected("你已受过${npc.name}的厚礼。")
        }
        val favor = ContentCatalog.npcFavorOf(npcId) ?: return Result.Rejected("${npc.name}眼下无物可赠。")
        val itemName = ContentCatalog.itemOf(favor.itemId)?.name ?: favor.itemId
        val next = state
            .withItemDelta(favor.itemId, favor.count)
            .copy(npcGiftsGiven = state.npcGiftsGiven + npcId)
        return Result.Ok(next, "${favor.note}（得${itemName}×${favor.count}）")
    }

    // ── 天下周期大事件 ──────────────────────────────────────────────

    fun participateWorldEvent(state: RunState, choice: String): Result {
        checkAlive(state, "尘缘已了")?.let { return it }
        val ev = ContentCatalog.worldEventOf(state.activeWorldEvent)
            ?: return Result.Rejected("眼下九州并无盛会。")
        if (state.worldEventDone) {
            return Result.Rejected("本期「${ev.name}」你已参与过了。")
        }
        return when (choice) {
            "auction_scroll" -> {
                if (ev.id != "auction") return Result.Rejected("眼下不是拍卖会。")
                checkMaterialsAndStones(state, stones = 80)?.let { return it }
                val next = deductCosts(state, stones = 80)
                    .withItemDelta("canjuan", 2)
                    .withItemDelta("peiyuan_dan", 1)
                    .copy(worldEventDone = true)
                Result.Ok(next, "你在洛水拍卖会拍下古卷丹匣（残卷×2、培元丹×1）。")
            }
            "auction_iron" -> {
                if (ev.id != "auction") return Result.Rejected("眼下不是拍卖会。")
                checkMaterialsAndStones(state, stones = 150)?.let { return it }
                val next = deductCosts(state, stones = 150)
                    .withItemDelta("xuantie", 4)
                    .withItemDelta("pozhang_dan", 1)
                    .copy(worldEventDone = true)
                Result.Ok(next, "你在洛水拍卖会竞得玄铁宝匣（玄铁×4、破障丹×1）。")
            }
            "tournament" -> {
                if (ev.id != "sect_tournament") return Result.Rejected("眼下不是宗门大比。")
                val round = state.tournamentRound.coerceIn(0, 2)
                val rng = Rng(state.rngState)
                val nem = state.nemesis?.takeIf { !it.dead }
                val opponentTier = when (round) {
                    0 -> (state.tier - 1).coerceAtLeast(0)
                    1 -> state.tier
                    else -> nem?.tier ?: (state.tier + 1).coerceAtMost(RealmCatalog.maxTier - 1)
                }
                val roundTitle = when (round) {
                    0 -> "第一轮·外门筛"
                    1 -> "第二轮·内门抽签"
                    else -> "第三轮·上阶魁首战"
                }
                val opponentLabel = when {
                    round == 2 && nem != null -> "宿敌「${nem.name}」（${RealmCatalog.nameOf(nem.tier)}）"
                    round == 0 -> "外门悍将（${RealmCatalog.nameOf(opponentTier)}）"
                    round == 1 -> "内门亲传（${RealmCatalog.nameOf(opponentTier)}）"
                    else -> "上阶守擂客（${RealmCatalog.nameOf(opponentTier)}）"
                }
                val winRate = Combat.winChanceFor(state, opponentTier)
                val won = rng.nextDouble() < winRate

                if (won) {
                    val stonesGain = when (round) {
                        0 -> 30
                        1 -> 60
                        else -> 120
                    }
                    val contribGain = when (round) {
                        0 -> 8
                        1 -> 15
                        else -> 30
                    }
                    val finished = round >= 2
                    var next = state.copy(
                        spiritStones = state.spiritStones + stonesGain,
                        sectContribution = if (state.sect != null) state.sectContribution + contribGain else state.sectContribution,
                        tournamentRound = round + 1,
                        tournamentWins = state.tournamentWins + 1,
                        worldEventDone = finished,
                        rngState = rng.state,
                    )
                    val extraItemMsg = when (round) {
                        1 -> {
                            next = next.withItemDelta("juqi_dan", 1)
                            "、聚气丹×1"
                        }
                        2 -> {
                            next = next.withItemDelta("pozhang_dan", 1)
                            "、破障丹×1"
                        }
                        else -> ""
                    }
                    if (round == 2 && nem != null) {
                        next = next.copy(
                            nemesis = nem.copy(
                                rivalry = (nem.rivalry + 15).coerceAtMost(100),
                                encounters = nem.encounters + 1,
                                playerWins = nem.playerWins + 1,
                            ),
                        )
                    }
                    val sectMsg = if (state.sect != null) "、宗门贡献 +$contribGain" else ""
                    val tail = if (finished) "力压群雄登临上阶！" else "晋级下一轮（可先调息换器再战）。"
                    Result.Ok(next, "$roundTitle 击败$opponentLabel！获灵石 $stonesGain$extraItemMsg$sectMsg。$tail")
                } else {
                    val qiGain = (state.breakthroughCost * (0.06 + round * 0.03)).toInt().coerceAtLeast(4)
                    val stonesGain = 10 + round * 10
                    val hurt = round >= 2
                    var next = state.copy(
                        qi = state.qi + qiGain,
                        spiritStones = state.spiritStones + stonesGain,
                        injured = state.injured || hurt,
                        tournamentRound = 3,
                        worldEventDone = true,
                        rngState = rng.state,
                    )
                    if (round == 2 && nem != null) {
                        next = next.copy(
                            nemesis = nem.copy(
                                rivalry = (nem.rivalry + 10).coerceAtMost(100),
                                encounters = nem.encounters + 1,
                                nemesisWins = nem.nemesisWins + 1,
                            ),
                        )
                    }
                    val hurtTag = if (hurt) "、带伤下台" else ""
                    Result.Ok(next, "$roundTitle 负于$opponentLabel，止步本届大比（修为 +$qiGain、灵石 $stonesGain$hurtTag）。")
                }
            }
            "secret_realm" -> {
                if (ev.id != "secret_realm") return Result.Rejected("秘境尚未开启。")
                checkMaterialsAndStones(state, stones = 15)?.let { return it }
                val rng = Rng(state.rngState)
                var next = deductCosts(state, stones = 15)
                    .withItemDelta("lingcao", 2)
                    .withItemDelta("xuantie", 2)
                    .withItemDelta("canjuan", 1)
                    .copy(worldEventDone = true)
                val luckyRoll = rng.nextInt(100)
                val bonusMsg = when {
                    luckyRoll < 12 -> {
                        next = next.withItemDelta("xuming_dan", 1)
                        "、续命丹×1"
                    }
                    luckyRoll < 38 -> {
                        next = next.withItemDelta("peiyuan_dan", 1)
                        "、培元丹×1"
                    }
                    else -> ""
                }
                val hurt = rng.nextInt(100) < 25
                if (hurt) next = next.copy(injured = true)
                next = next.copy(rngState = rng.state)
                Result.Ok(next, "深入古修秘境夺得灵草×2、玄铁×2、残卷×1$bonusMsg${if (hurt) "（触动禁制微伤）" else ""}。")
            }
            else -> Result.Rejected("未知的盛会抉择。")
        }
    }

    // ── 道途宿敌（约战 / 生死道争）───────────────────────────────────

    const val NEMESIS_DUEL_RIVALRY = 60

    /** 约战宿敌（点到即止，不致死；胜负均累积恩怨，供大比与生死局铺垫）。 */
    fun sparNemesis(state: RunState): Result {
        checkAlive(state, "道途已断")?.let { return it }
        val nem = state.nemesis ?: return Result.Rejected("你眼下尚无宿敌。")
        if (nem.dead) return Result.Rejected("宿敌${nem.name}已陨落，旧怨已了。")
        val rng = Rng(state.rngState)
        val won = rng.nextDouble() < Combat.winChanceFor(state, nem.tier)
        return if (won) {
            val qiGain = (state.breakthroughCost * 0.10).toInt().coerceAtLeast(6)
            val stonesGain = 25 + nem.tier * 15
            val nextNem = nem.copy(
                rivalry = (nem.rivalry + 12).coerceAtMost(100),
                encounters = nem.encounters + 1,
                playerWins = nem.playerWins + 1,
            )
            val next = state.copy(
                qi = (state.qi + qiGain).coerceAtMost(state.breakthroughCost),
                spiritStones = state.spiritStones + stonesGain,
                nemesis = nextNem,
                rngState = rng.state,
            ).withSyncedSublevel()
            Result.Ok(next, "与宿敌${nem.name}交锋胜出！修为 +$qiGain、灵石 +$stonesGain（恩怨 ${nextNem.rivalry}）。")
        } else {
            val qiLoss = (state.qi * 0.12).toInt()
            val nextNem = nem.copy(
                rivalry = (nem.rivalry + 8).coerceAtMost(100),
                encounters = nem.encounters + 1,
                nemesisWins = nem.nemesisWins + 1,
            )
            val next = state.copy(
                qi = (state.qi - qiLoss).coerceAtLeast(0),
                injured = true,
                nemesis = nextNem,
                rngState = rng.state,
            )
            Result.Ok(next, "不敌宿敌${nem.name}，修为 −$qiLoss 并受内伤（恩怨 ${nextNem.rivalry}）。")
        }
    }

    /** 生死道争（需恩怨 ≥ 60）：胜则斩杀宿敌得厚赏；负则走完整 Combat 败北结算，有陨落风险。 */
    fun duelNemesis(state: RunState): Result {
        checkAlive(state, "尘缘已了")?.let { return it }
        val nem = state.nemesis ?: return Result.Rejected("你眼下尚无宿敌。")
        if (nem.dead) return Result.Rejected("宿敌${nem.name}早已身死道消。")
        if (nem.rivalry < NEMESIS_DUEL_RIVALRY) {
            return Result.Rejected("恩怨未至死局：需恩怨 $NEMESIS_DUEL_RIVALRY，现有 ${nem.rivalry}。")
        }
        val rng = Rng(state.rngState)
        val report = Combat.arbitrateOutcome(
            state,
            Combat.Report(enemy = nem.name, enemyRealm = nem.tier, outcome = "fought"),
            rng,
        )
        val c = Combat.resolve(state, report, rng)
        var next = Combat.apply(state, c).copy(rngState = rng.state)
        return if (report.outcome == "win") {
            val killed = nem.copy(
                rivalry = 100,
                encounters = nem.encounters + 1,
                playerWins = nem.playerWins + 1,
                dead = true,
            )
            next = next
                .copy(nemesis = killed)
                .withItemDelta("canjuan", 2)
                .withItemDelta("pozhang_dan", 1)
            Result.Ok(next, "生死道争斩杀宿敌${nem.name}！${c.summary}，另夺残卷×2、破障丹×1。")
        } else {
            val nextNem = nem.copy(
                rivalry = (nem.rivalry + 10).coerceAtMost(100),
                encounters = nem.encounters + 1,
                nemesisWins = nem.nemesisWins + 1,
            )
            next = next.copy(nemesis = nextNem)
            Result.Ok(next, "生死道争败于宿敌${nem.name}！${c.summary}。")
        }
    }

    // ── 主动冲关破境（无需白耗数年闭关）──────────────────────────────

    /** 修为已满时主动冲关破境：耗时 15 日（练气）或 30 日（筑基以上渡劫），成败走 [Timeline.applyBreakthrough]。 */
    fun attemptBreakthrough(state: RunState): Result {
        checkAlive(state, "已无从破境")?.let { return it }
        if (state.tier >= RealmCatalog.maxTier) {
            return Result.Rejected("你已登临绝顶，无境可破。")
        }
        if (state.qi < state.breakthroughCost) {
            return Result.Rejected("修为尚浅：需 ${state.breakthroughCost}，现有 ${state.qi}。")
        }
        val days = if (state.tier >= 1) Lifespan.DAYS_ONE_MONTH else Lifespan.DAYS_HALF_MONTH
        var next = state.copy(
            elapsedDays = state.elapsedDays + days,
            turn = state.turn + 1,
        ).withToxicityDelta(-4)
        val stipend = stipend(next, days)
        if (stipend > 0) next = next.copy(spiritStones = next.spiritStones + stipend)

        val (afterBt, btRes, btLines) = Timeline.applyBreakthrough(next)
        next = afterBt
        val extra = btLines.toMutableList()
        val (afterEv, evEntry) = Timeline.syncWorldEvent(next)
        next = afterEv
        if (evEntry != null) extra += evEntry
        val (afterNem, nemEntry) = Timeline.syncNemesis(next)
        next = afterNem
        if (nemEntry != null) extra += nemEntry
        if (Lifespan.isDead(next.elapsedDays, next.tier, next.bonusLifespanDays)) {
            next = next.copy(dead = true)
            extra += Timeline.entry(next, "寿元耗尽，你于冲关之际坐化。", ChronicleEntry.KIND_DEATH)
        }
        next = next.copy(history = (next.history + extra).takeLast(Timeline.HISTORY_LIMIT))
        val msg = btLines.firstOrNull()?.text ?: btRes.narrative
        return Result.Ok(next, msg)
    }

    // ── 叛出宗门 ────────────────────────────────────────────────────

    /** 背出师门：清空贡献、记入叛出宗门名录、滋生心魔 +10，此后可改投他派。 */
    fun leaveSect(state: RunState): Result {
        checkAlive(state, "已无师门可背")?.let { return it }
        val sect = state.sect ?: return Result.Rejected("你本就是散修。")
        val next = state.copy(
            sectId = "",
            sectContribution = 0,
            exiledSects = (state.exiledSects + sect.id).distinct(),
        ).withInnerDemonDelta(10)
        val entry = Timeline.entry(next, "你掷下身份玉牌，背出${sect.name}重归散修（心魔 +10）。", ChronicleEntry.KIND_EVENT)
        return Result.Ok(
            next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)),
            "你已背出${sect.name}，过往贡献尽数作废，心魔 +10。",
        )
    }

    // ── 坊市直接买卖（受当前州域商路影响）────────────────────────────

    fun buyMarketItem(state: RunState, itemId: String): Result {
        checkAlive(state, "尘世之物已无用")?.let { return it }
        if (itemId !in ContentCatalog.MARKET_BUY_ITEMS) {
            return Result.Rejected("坊市眼下不卖此物。")
        }
        val item = ContentCatalog.itemOf(itemId) ?: return Result.Rejected("没有这种货色。")
        val price = ContentCatalog.buyPrice(itemId, state.region, CelestialTide.currentOf(state))
        checkMaterialsAndStones(state, stones = price)?.let { return it }
        val next = deductCosts(state, stones = price).withItemDelta(itemId, 1)
        return Result.Ok(next, "在${state.region.name}购入「${item.name}」×1，耗灵石 $price。")
    }

    fun sellMarketItem(state: RunState, itemId: String): Result {
        checkAlive(state, "已无从变现")?.let { return it }
        val item = ContentCatalog.itemOf(itemId) ?: return Result.Rejected("没有这种东西。")
        if (state.countOf(itemId) <= 0) {
            return Result.Rejected("你囊中没有${item.name}。")
        }
        val price = ContentCatalog.sellPrice(itemId, state.region, CelestialTide.currentOf(state))
        val next = state.withItemDelta(itemId, -1).copy(spiritStones = state.spiritStones + price)
        return Result.Ok(next, "在${state.region.name}售出「${item.name}」×1，得灵石 $price。")
    }

    // ── 炼虚专属：凝练身外化身 ──────────────────────────────────────

    const val AVATAR_STONE_COST = 300
    const val AVATAR_IRON_COST = 3
    const val AVATAR_BONE_COST = 2

    /** 炼虚以上凝练一具身外化身：闭关/游历自动采药觅石，且可替本体挡一次战死或雷劫死劫。 */
    fun forgeAvatar(state: RunState): Result {
        checkAlive(state, "已无神识可分")?.let { return it }
        if (state.tier < 5) {
            return Result.Rejected("需修至炼虚境，方能分出一缕神识凝练身外化身。")
        }
        if (state.hasAvatar) {
            return Result.Rejected("你已有一具身外化身在外行走。")
        }
        checkMaterialsAndStones(
            state,
            stones = AVATAR_STONE_COST,
            iron = AVATAR_IRON_COST,
            bones = AVATAR_BONE_COST,
        )?.let { return it }
        val next = deductCosts(
            state,
            stones = AVATAR_STONE_COST,
            iron = AVATAR_IRON_COST,
            bones = AVATAR_BONE_COST,
        ).copy(hasAvatar = true)
        val entry = Timeline.entry(next, "你分出一缕神识寄于器身，凝成「身外化身」。", ChronicleEntry.KIND_BREAKTHROUGH)
        return Result.Ok(
            next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)),
            "身外化身已成！此后闭关游历可代劳采药，危急时亦可替主挡一次死劫。",
        )
    }

    // ── 仙人期终局抉择（飞升上界 / 留世镇脉 / 叩万界之门）───────────

    fun chooseEnding(state: RunState, endingId: String): Result {
        checkAlive(state, "尘缘已定")?.let { return it }
        if (state.tier < RealmCatalog.maxTier) {
            return Result.Rejected("尚未证得仙人之境，无从定夺终局。")
        }
        if (state.ending.isNotEmpty()) {
            return Result.Rejected("本世终局已定。")
        }
        val title = ContentCatalog.endingLabel(endingId)
        if (title.isEmpty()) return Result.Rejected("未知的终局抉择。")
        val desc = when (endingId) {
            "ascend" -> "天门洞开，你一步踏入清算之光，飞升上界，留一缕道果泽被后世。"
            "anchor" -> "你散去飞升之念，以身合九州主灵脉，护此界灵气千年不竭。"
            else -> "你撕开北渊天外裂缝，携本界残法叩开万界之门，步入未知诸天。"
        }
        val next = state.copy(ending = endingId, dead = true)
        val entry = Timeline.entry(next, "终局·$title：$desc", ChronicleEntry.KIND_BREAKTHROUGH)
        return Result.Ok(
            next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)),
            "本世圆满·「$title」：$desc（可携飞升道果开启下一世轮回）",
        )
    }

    // ── 临战三策略切换 ──────────────────────────────────────────────

    fun setCombatStance(state: RunState, stanceId: String): Result {
        checkAlive(state, "已无从布阵")?.let { return it }
        val st = BuildSynergy.stanceOf(stanceId)
        return Result.Ok(state.copy(combatStance = st.id), "临战策略已切为「${st.label}」：${st.desc}")
    }

    // ── 秘境 5 步 Roguelike 探险 ────────────────────────────────────

    fun startExpedition(state: RunState): Result {
        checkAlive(state, "已无力探秘")?.let { return it }
        if (state.activeExpedition != null) {
            return Result.Rejected("你已身处「${state.activeExpedition.realmName}」，请先完成或撤离。")
        }
        checkMaterialsAndStones(state, stones = SecretRealm.ENTRY_STONES)?.let { return it }
        val paid = deductCosts(state, stones = SecretRealm.ENTRY_STONES)
        val rng = Rng(paid.rngState)
        val exp = SecretRealm.start(paid, rng)
        val next = paid.copy(activeExpedition = exp, rngState = rng.state)
        return Result.Ok(next, "踏入「${exp.realmName}」（共 5 步，流速 1:${exp.timeRatio}）！第 1 步：${exp.currentNode?.title}。")
    }

    fun stepExpedition(state: RunState, mode: String): Result {
        checkAlive(state, "斯人已逝")?.let { return it }
        val exp = state.activeExpedition ?: return Result.Rejected("眼下并未身处秘境。")
        if (mode == "extract" && !exp.canExtract) {
            return Result.Rejected("刚入秘境尚未斩获，至少破过第 1 步方可撤离。")
        }
        if (mode !in setOf("assault", "clever", "extract")) {
            return Result.Rejected("未知秘境抉择：$mode")
        }
        val (next, msg) = SecretRealm.resolveChoice(state, mode)
        return Result.Ok(next, msg)
    }

    // ── 宗门悬赏榜交付 ──────────────────────────────────────────────

    fun completeBounty(state: RunState, bountyId: String): Result {
        checkAlive(state, "已无从接榜")?.let { return it }
        val synced = SectBounty.sync(state)
        val b = synced.bounties.firstOrNull { it.id == bountyId }
            ?: return Result.Rejected("悬赏榜上没有这张令。")
        if (b.done) return Result.Rejected("这张悬赏令你已完成过了。")

        if (b.kind == "deliver") {
            if (synced.countOf(b.reqItemId) < b.reqItemCount) {
                val n = ContentCatalog.itemOf(b.reqItemId)?.name ?: b.reqItemId
                return Result.Rejected("上交材料不足：需 $n×${b.reqItemCount}。")
            }
            val nextBounties = synced.bounties.map { if (it.id == b.id) it.copy(done = true) else it }
            val next = synced
                .withItemDelta(b.reqItemId, -b.reqItemCount)
                .copy(
                    sectContribution = synced.sectContribution + b.rewardContribution,
                    spiritStones = synced.spiritStones + b.rewardStones,
                    bounties = nextBounties,
                )
            return Result.Ok(next, "交付悬赏「${b.title}」：宗门贡献 +${b.rewardContribution}、灵石 +${b.rewardStones}。")
        }

        val rng = Rng(synced.rngState)
        val enemyTier = (synced.tier + b.dangerDelta).coerceIn(0, RealmCatalog.maxTier - 1)
        val won = rng.nextDouble() < Combat.winChanceFor(synced, enemyTier)
        val nextBounties = synced.bounties.map { if (it.id == b.id) it.copy(done = true) else it }
        return if (won) {
            val next = synced.copy(
                sectContribution = synced.sectContribution + b.rewardContribution,
                spiritStones = synced.spiritStones + b.rewardStones,
                bounties = nextBounties,
                rngState = rng.state,
            )
            Result.Ok(next, "悬赏「${b.title}」大捷！宗门贡献 +${b.rewardContribution}、灵石 +${b.rewardStones}。")
        } else {
            val next = synced.copy(injured = true, bounties = nextBounties, rngState = rng.state)
            Result.Ok(next, "执行悬赏「${b.title}」失利，带伤撤回山门。")
        }
    }

    // ── 拜师与结道侣 ────────────────────────────────────────────────

    const val MENTOR_AFFINITY = 75
    const val COMPANION_AFFINITY = 85

    fun apprenticeMentor(state: RunState, npcId: String): Result {
        checkAlive(state, "尘缘已了")?.let { return it }
        if (state.mentorNpcId.isNotEmpty()) return Result.Rejected("你已拜入师门，不可二师。")
        val npc = ContentCatalog.npcOf(npcId) ?: return Result.Rejected("没有这号人物。")
        val aff = state.affinityOf(npcId) ?: 0
        if (aff < MENTOR_AFFINITY) return Result.Rejected("交情未至：拜师需好感 $MENTOR_AFFINITY，现有 $aff。")
        val next = state.copy(mentorNpcId = npcId).withItemDelta("canjuan", 1)
        val entry = Timeline.entry(next, "你行拜师大礼，尊${npc.name}为师尊（冲关成率+5%、败损减半，赠残卷×1）。", ChronicleEntry.KIND_ENCOUNTER)
        return Result.Ok(
            next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)),
            "拜${npc.name}为师礼成！得师门残卷×1，此后冲关成率+5%且败损减半。",
        )
    }

    fun bondCompanion(state: RunState, npcId: String): Result {
        checkAlive(state, "尘缘已了")?.let { return it }
        if (state.companionNpcId.isNotEmpty()) return Result.Rejected("你已有道侣相伴，不可负心。")
        val npc = ContentCatalog.npcOf(npcId) ?: return Result.Rejected("没有这号人物。")
        val aff = state.affinityOf(npcId) ?: 0
        if (aff < COMPANION_AFFINITY) return Result.Rejected("情分未深：结为道侣需好感 $COMPANION_AFFINITY，现有 $aff。")
        val next = state.copy(companionNpcId = npcId)
        val entry = Timeline.entry(next, "你与${npc.name}立誓结为道侣（双修修得+12%、丹毒与心魔代谢翻倍）。", ChronicleEntry.KIND_ENCOUNTER)
        return Result.Ok(
            next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)),
            "与${npc.name}结为道侣！双修修得 +12%，丹毒与心魔代谢翻倍。",
        )
    }

    // ── 万宝拍卖会（三轮竞价 + 散场截杀）─────────────────────────────

    fun startAuction(state: RunState): Result {
        val out = AuctionEngine.start(state)
        return if (out.state === state) Result.Rejected(out.message) else Result.Ok(out.state, out.message)
    }

    fun bidAuction(state: RunState, mode: String): Result {
        val out = AuctionEngine.bid(state, mode)
        return if (out.state === state) Result.Rejected(out.message) else Result.Ok(out.state, out.message)
    }

    fun resolveAuctionAmbush(state: RunState, choice: String): Result {
        val out = AuctionEngine.resolveAmbush(state, choice)
        return if (out.state === state) Result.Rejected(out.message) else Result.Ok(out.state, out.message)
    }
}
