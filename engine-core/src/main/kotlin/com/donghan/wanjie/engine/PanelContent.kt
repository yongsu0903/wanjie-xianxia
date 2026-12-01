package com.donghan.wanjie.engine

/**
 * 面板内容 —— **纯数据，不碰 Canvas**。
 *
 * 八个面板全部由这里产出 `Row`（文字行）与 `Action`（按钮）。
 * 视图层只负责画出来，不参与任何判断。
 *
 * ## 为什么要抽出来
 *
 * 「面板显示什么」最容易出的错是**读错字段**：把寿元上限当剩余、
 * 把灵根品阶（越小越好）当越高越好、把「已习得」当成「可习得」。
 * 这类错不会让编译失败，界面上看着也是一片正常的中文。
 *
 * 抽成纯函数之后可以逐条断言，无设备也能验证。
 */
object PanelContent {

    /** 一行的样式，决定颜色与字号。 */
    enum class Kind {
        /** 分区标题（如「身份」「寿元」）。 */
        SECTION,

        /** 普通键值行。 */
        FIELD,

        /** 强调行（如境界、寿元）。 */
        EMPHASIS,

        /** 警示行（如废灵根、寿元将尽）。 */
        WARN,
    }

    /** 一行内容。 */
    data class Row(
        val kind: Kind,
        val label: String,
        val value: String,
    )

    /**
     * 面板上的一个按钮。
     *
     * @param id      给界面回传用（见 [PanelActions]）
     * @param enabled 不可用时画成灰的，且点不动
     * @param detail  代价/条件说明，让玩家知道为什么不能点
     */
    data class Action(
        val id: String,
        val label: String,
        val detail: String,
        val enabled: Boolean,
    )

    /** 一个面板的完整内容。 */
    data class Panel(
        val title: String,
        val rows: List<Row>,
        val actions: List<Action> = emptyList(),
    )

    /** 面板序号 —— 与 [PortraitLayout.PANELS] 的顺序一一对应。 */
    const val PANEL_BODY = 0
    const val PANEL_TECHNIQUE = 1
    const val PANEL_ARTIFACT = 2
    const val PANEL_STORAGE = 3
    const val PANEL_ALCHEMY = 4
    const val PANEL_CAVE = 5
    const val PANEL_SOCIAL = 6
    const val PANEL_SECT = 7
    const val PANEL_WORLD = 8
    const val PANEL_CHRONICLE = 9

    /**
     * 面板标题（画在内容区顶部）。
     */
    fun titleOf(panel: Int): String = when (panel) {
        PANEL_BODY -> "道 体"
        PANEL_TECHNIQUE -> "功 法"
        PANEL_ARTIFACT -> "法 宝"
        PANEL_STORAGE -> "储 物"
        PANEL_ALCHEMY -> "丹 房"
        PANEL_CAVE -> "洞 府"
        PANEL_SOCIAL -> "人 际"
        PANEL_SECT -> "宗 门"
        PANEL_WORLD -> "天 下"
        PANEL_CHRONICLE -> "纪 事"
        else -> "道 体"
    }

    /** 取某个面板的完整内容。 */
    fun of(panel: Int, state: RunState): Panel = when (panel) {
        PANEL_BODY -> Panel(titleOf(panel), bodyRows(state), bodyActions(state))
        PANEL_TECHNIQUE -> Panel(titleOf(panel), techniqueRows(state), techniqueActions(state))
        PANEL_ARTIFACT -> Panel(titleOf(panel), artifactRows(state), artifactActions(state))
        PANEL_STORAGE -> Panel(titleOf(panel), storageRows(state), storageActions(state))
        PANEL_ALCHEMY -> Panel(titleOf(panel), alchemyRows(state), alchemyActions(state))
        PANEL_CAVE -> Panel(titleOf(panel), caveRows(state), caveActions(state))
        PANEL_SOCIAL -> Panel(titleOf(panel), socialRows(state), socialActions(state))
        PANEL_SECT -> Panel(titleOf(panel), sectRows(state), sectActions(state))
        PANEL_WORLD -> Panel(titleOf(panel), worldRows(state), worldActions(state))
        PANEL_CHRONICLE -> Panel(titleOf(panel), chronicleRows(state), chronicleActions(state))
        else -> Panel(titleOf(PANEL_BODY), bodyRows(state))
    }

    enum class BadgeTone { NONE, GOLD, JADE, DANGER }

    /** 面板角标状态（纯逻辑，供底栏与子页签微点提示，无设备可测）。 */
    fun panelBadge(panel: Int, s: RunState): BadgeTone {
        if (s.dead) return BadgeTone.NONE
        return when (panel) {
            PANEL_BODY -> if (s.tier >= RealmCatalog.maxTier && s.ending.isEmpty()) BadgeTone.GOLD else BadgeTone.NONE
            PANEL_CAVE -> {
                val canBt = s.tier < RealmCatalog.maxTier && s.qi >= s.breakthroughCost
                val canAvatar = s.tier >= 5 && !s.hasAvatar &&
                    s.spiritStones >= PanelActions.AVATAR_STONE_COST &&
                    s.countOf("xuantie") >= PanelActions.AVATAR_IRON_COST &&
                    s.countOf("shougu") >= PanelActions.AVATAR_BONE_COST
                if (canBt || canAvatar) BadgeTone.GOLD else BadgeTone.NONE
            }
            PANEL_WORLD -> if (s.activeWorldEvent.isNotEmpty() && !s.worldEventDone) BadgeTone.JADE else BadgeTone.NONE
            PANEL_SOCIAL -> {
                val hasFavor = s.relations.any {
                    it.affinity >= ContentCatalog.AFFINITY_FAVOR_THRESHOLD && it.npcId !in s.npcGiftsGiven
                }
                val canDuel = s.nemesis?.let { !it.dead && it.rivalry >= PanelActions.NEMESIS_DUEL_RIVALRY } == true
                if (hasFavor || canDuel) BadgeTone.DANGER else BadgeTone.NONE
            }
            else -> BadgeTone.NONE
        }
    }

    /** 聚合四大入口（0=修行 / 1=百宝 / 2=红尘 / 3=九州）的最高优先级角标。 */
    fun categoryBadge(catIndex: Int, s: RunState): BadgeTone {
        val cat = PortraitLayout.CATEGORIES.getOrNull(catIndex) ?: return BadgeTone.NONE
        var best = BadgeTone.NONE
        for (p in cat.panels) {
            val t = panelBadge(p, s)
            if (t.ordinal > best.ordinal) best = t
        }
        return best
    }

    private fun pct(x: Double): String = "${Math.round(x * 100)}%"

    // ── 道体 ────────────────────────────────────────────────────────

    fun bodyRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()

        out += Row(Kind.SECTION, "身份", "")
        out += Row(
            Kind.FIELD, "姓名",
            if (s.title.isBlank()) s.name else "${s.name} · ${s.title}",
        )
        out += Row(Kind.FIELD, "出身", s.origin?.label ?: "—")
        out += Row(Kind.FIELD, "道途", s.path?.label ?: "—")
        out += Row(Kind.FIELD, "所在", s.region.name)

        out += Row(Kind.SECTION, "境界", "")
        out += Row(Kind.EMPHASIS, "境界", s.realmName)
        out += Row(Kind.FIELD, "修为", "${s.qi} / ${s.breakthroughCost}")
        out += Row(Kind.FIELD, "灵石", "${s.spiritStones}")

        out += Row(Kind.SECTION, "灵根", "")
        out += Row(
            Kind.FIELD, "品阶",
            CharacterGen.GRADE_NAMES.getOrElse(s.rootGrade) { "—" },
        )
        out += Row(Kind.FIELD, "属性", s.rootAttribute)

        val bars = s.rootBars
        if (bars.size >= 5) {
            out += Row(
                Kind.FIELD,
                "五行",
                CharacterGen.ELEMENT_KEYS
                    .mapIndexed { i, k -> "$k${bars.getOrElse(i) { 0 }}" }
                    .joinToString("  "),
            )
        }

        if (s.rootWaste) {
            out += Row(Kind.WARN, "废灵根", "正道难行，但逆天改命之人往往从此起步")
        }
        if (s.rootForced) {
            out += Row(Kind.FIELD, "来历", "强引而来")
        }

        out += Row(Kind.SECTION, "悟性", "")
        out += Row(Kind.FIELD, "等第", CharacterGen.wisdomGrade(s.wisdomTier))
        out += Row(Kind.FIELD, "五问得分", "${s.wisdomScore} / 15")

        out += Row(Kind.SECTION, "寿元", "")
        out += Row(Kind.EMPHASIS, "年龄", "${s.ageYears} 岁")
        val capYears = s.lifespanCapDays / Lifespan.DAYS_PER_YEAR
        val leftYears = (s.lifespanLeftDays / Lifespan.DAYS_PER_YEAR).coerceAtLeast(0)
        out += Row(Kind.FIELD, "上限", "$capYears 年")
        out += Row(
            if (s.lifespanRatio <= 0.1f) Kind.WARN else Kind.FIELD,
            "余下", "$leftYears 年",
        )
        out += Row(Kind.FIELD, "已过", "${s.elapsedDays} 日")
        out += Row(Kind.FIELD, "历经", "${s.turn} 回合")

        out += Row(Kind.SECTION, "近况", "")
        out += Row(
            if (s.injured) Kind.WARN else Kind.FIELD,
            "伤势",
            if (s.injured) "内腑受损（效率×0.85 · 闭关或回春丹可愈）" else "无恙",
        )
        out += Row(
            if (s.pillToxicity >= 40) Kind.WARN else Kind.FIELD,
            "丹毒",
            toxicityLabel(s.pillToxicity),
        )
        val demonLabel = when {
            s.innerDemon >= 60 -> "${s.innerDemon}/100 · 蚀心（突破−8% · 正派拒收）"
            s.innerDemon >= 30 -> "${s.innerDemon}/100 · 蠢动（打坐可化）"
            else -> "${s.innerDemon}/100 · 清净"
        }
        out += Row(if (s.innerDemon >= 60) Kind.WARN else Kind.FIELD, "心魔", demonLabel)
        if (s.tier >= 5 || s.hasAvatar) {
            out += Row(
                if (s.hasAvatar) Kind.EMPHASIS else Kind.FIELD,
                "身外化身",
                if (s.hasAvatar) "已成（代劳采药 · 可挡一次死劫）" else "未凝（炼虚以上可在洞府凝练）",
            )
        }
        if (s.ending.isNotEmpty()) {
            out += Row(Kind.EMPHASIS, "本世终局", ContentCatalog.endingLabel(s.ending))
        }
        val build = BuildSynergy.evaluate(s)
        out += Row(if (build.active.isNotEmpty()) Kind.EMPHASIS else Kind.FIELD, "流派共鸣", build.summaryLabel())
        val stance = BuildSynergy.stanceOf(s.combatStance)
        out += Row(Kind.FIELD, "临战策略", "${stance.label}（${stance.desc}）")
        if (s.mentorNpcId.isNotEmpty()) {
            val mName = ContentCatalog.npcOf(s.mentorNpcId)?.name ?: s.mentorNpcId
            out += Row(Kind.EMPHASIS, "师尊", "$mName（冲关+5% · 败损减半）")
        }
        if (s.companionNpcId.isNotEmpty()) {
            val cName = ContentCatalog.npcOf(s.companionNpcId)?.name ?: s.companionNpcId
            out += Row(Kind.EMPHASIS, "道侣", "$cName（双修+12% · 化毒清魔翻倍）")
        }
        val mainTech = ContentCatalog.techniqueOf(s.mainTechnique)
        out += Row(Kind.FIELD, "主修", mainTech?.name ?: "未指定（各法兼修）")
        val eq = s.equippedArtifact()
        val eqName = eq?.let { ContentCatalog.artifactOf(it.catalogId)?.name }
        out += Row(
            Kind.FIELD,
            "佩宝",
            if (eq != null && eqName != null) {
                "$eqName · ${eq.runes}纹${if (eq.natal) " · 本命" else ""}"
            } else {
                "空手未佩"
            },
        )
        if (s.breakthroughBoost > 0.0) {
            out += Row(Kind.EMPHASIS, "破障", "下次突破 +${pct(s.breakthroughBoost)}")
        }
        if (s.pastLives > 0 || s.legacyNote.isNotBlank()) {
            out += Row(Kind.FIELD, "轮回", "第 ${s.pastLives + 1} 世${if (s.legacyNote.isNotBlank()) " · ${s.legacyNote}" else ""}")
        }

        return out
    }

    private fun bodyActions(s: RunState): List<Action> {
        if (s.dead) {
            val lbl = if (s.ending.isNotEmpty()) "携飞升道果转世" else "兵解转世（重入轮回）"
            val dtl = if (s.ending.isNotEmpty()) "带 2 纹传世法宝与 3 卷残篇再修一世" else "带一件宿缘遗泽再修一世"
            return listOf(Action(id = "system:reincarnate", label = lbl, detail = dtl, enabled = true))
        }
        if (s.tier >= RealmCatalog.maxTier && s.ending.isEmpty()) {
            return listOf(
                Action("ending:ascend", "终局·飞升上界", "登天梯应清算，留道果于后世", true),
                Action("ending:anchor", "终局·留世镇脉", "以身合九州灵脉，护苍生千年", true),
                Action("ending:gate", "终局·叩万界之门", "携本界残法步入诸天裂缝", true),
            )
        }
        return BuildSynergy.CombatStance.entries.map { st ->
            Action(
                id = "stance:${st.id}",
                label = if (s.combatStance == st.id) "✦ ${st.label}" else "切${st.label}",
                detail = if (s.combatStance == st.id) "当前临战策略" else st.desc.take(14),
                enabled = s.combatStance != st.id,
            )
        }
    }

    private fun toxicityLabel(tox: Int): String = when {
        tox >= 80 -> "$tox/100 · 攻心（效率×0.65 · 突破−10%）"
        tox >= 40 -> "$tox/100 · 郁结（效率×0.85）"
        else -> "$tox/100 · 清净"
    }

    // ── 功法 ────────────────────────────────────────────────────────

    fun techniqueRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()
        val pathAll = ContentCatalog.techniquesFor(s.pathToken)

        out += Row(Kind.SECTION, "所习", "")
        val learned = s.techniques.mapNotNull { ContentCatalog.techniqueOf(it) }
        if (learned.isEmpty()) {
            out += Row(Kind.WARN, "尚无功法", "这不该发生：开局必带一部")
        } else {
            for (t in learned) {
                val lvl = s.techLevel(t.id)
                val lvlName = ContentCatalog.techLevelName(lvl)
                val eff = ActionResolver.techniqueEffectiveBonus(s, t.id)
                val isMain = s.mainTechnique == t.id
                val elemMult = ActionResolver.techniqueElementMultiplier(s, t)
                val elemTag = when {
                    t.element.isEmpty() -> ""
                    elemMult > 1.0 -> " · ${t.element}相合"
                    elemMult < 1.0 -> " · ${t.element}稍滞"
                    else -> " · ${t.element}属"
                }
                val mainTag = if (isMain) " · 主修" else ""
                val combatTag = if (t.combatBonus > 0.0) " · 斗法护体" else ""
                out += Row(
                    if (isMain) Kind.EMPHASIS else Kind.FIELD,
                    t.name,
                    "${t.rank}·$lvlName$mainTag$elemTag · 修得 +${pct(eff)}$combatTag",
                )
                out += Row(Kind.FIELD, "", t.desc)
            }
        }

        val lockedPath = pathAll.filter { it.id !in s.techniques }
        if (lockedPath.isNotEmpty()) {
            out += Row(Kind.SECTION, "道途进阶", "")
            for (t in lockedPath) {
                out += Row(
                    Kind.FIELD, t.name,
                    "${t.rank} · 需 ${RealmCatalog.nameOf(t.minTier)} 自悟",
                )
            }
        }

        val unlearnedScrolls = ContentCatalog.scrollTechniques().filter { it.id !in s.techniques }
        if (unlearnedScrolls.isNotEmpty()) {
            out += Row(Kind.SECTION, "残卷秘传", "")
            for (t in unlearnedScrolls) {
                val elemTag = if (t.element.isNotEmpty()) "${t.element}属 · " else ""
                out += Row(
                    Kind.FIELD, t.name,
                    "${t.rank} · $elemTag 残卷×${t.scrollCost} + ${t.stoneCost}灵石 · 需${RealmCatalog.nameOf(t.minTier)}",
                )
                out += Row(Kind.FIELD, "", t.desc)
            }
        }

        out += Row(Kind.SECTION, "合计", "")
        out += Row(
            Kind.EMPHASIS, "功法加成",
            "×${String.format("%.2f", ActionResolver.techniqueMultiplier(s))}",
        )
        out += Row(Kind.FIELD, "残卷", "现有 ${s.countOf("canjuan")} 份（可参悟新法或精进重数）。")
        return out
    }

    private fun techniqueActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        val scrolls = s.countOf("canjuan")

        for (id in s.techniques) {
            val t = ContentCatalog.techniqueOf(id) ?: continue
            if (s.mainTechnique != t.id) {
                out += Action(
                    id = "tech:main:${t.id}",
                    label = "主修：${t.name}",
                    detail = if (s.dead) "斯人已逝" else "修得额外 +20%",
                    enabled = !s.dead,
                )
            }
            val lvl = s.techLevel(t.id)
            val cost = ContentCatalog.techUpgradeCost(lvl, t.minTier)
            if (cost != null) {
                val (sNeed, stNeed, reqTier) = cost
                val ok = !s.dead && s.tier >= reqTier && scrolls >= sNeed && s.spiritStones >= stNeed
                val detail = when {
                    s.dead -> "斯人已逝"
                    s.tier < reqTier -> "需 ${RealmCatalog.nameOf(reqTier)}"
                    scrolls < sNeed -> "残卷不足（$sNeed）"
                    s.spiritStones < stNeed -> "灵石不足（$stNeed）"
                    else -> "残卷×$sNeed · ${stNeed}灵石"
                }
                out += Action(
                    id = "tech:up:${t.id}",
                    label = "精进${t.name}→${ContentCatalog.techLevelName(lvl + 1)}",
                    detail = detail,
                    enabled = ok,
                )
            }
        }

        for (t in ContentCatalog.scrollTechniques()) {
            if (t.id in s.techniques) continue
            val ok = !s.dead && s.tier >= t.minTier && scrolls >= t.scrollCost && s.spiritStones >= t.stoneCost
            val detail = when {
                s.dead -> "斯人已逝"
                s.tier < t.minTier -> "需 ${RealmCatalog.nameOf(t.minTier)}"
                scrolls < t.scrollCost -> "残卷不足（${t.scrollCost}）"
                s.spiritStones < t.stoneCost -> "灵石不足（${t.stoneCost}）"
                else -> "残卷×${t.scrollCost} · ${t.stoneCost}灵石"
            }
            out += Action(
                id = "tech:study:${t.id}",
                label = "参悟${t.name}",
                detail = detail,
                enabled = ok,
            )
        }
        return out
    }

    // ── 法宝 ────────────────────────────────────────────────────────

    fun artifactRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()

        out += Row(Kind.SECTION, "佩带", "")
        val eq = s.equippedArtifact()
        if (eq == null) {
            out += Row(Kind.FIELD, "当前", "未佩法宝。可从下方铸宝或择一佩带。")
        } else {
            val pat = ContentCatalog.artifactOf(eq.catalogId)
            val tags = buildList {
                add("${eq.runes}/${ContentCatalog.MAX_RUNES} 纹")
                if (eq.natal) add("本命")
                if (eq.flawed) add("半截纹")
            }.joinToString(" · ")
            out += Row(
                if (eq.flawed) Kind.WARN else Kind.EMPHASIS,
                pat?.name ?: eq.catalogId,
                tags,
            )
            if (pat != null) {
                out += Row(Kind.FIELD, "效用", artifactEffectText(pat, eq))
            }
        }

        if (s.artifacts.isNotEmpty()) {
            out += Row(Kind.SECTION, "囊中", "")
            for (art in s.artifacts) {
                val pat = ContentCatalog.artifactOf(art.catalogId) ?: continue
                val status = buildList {
                    if (art.uid == s.equippedArtifactId) add("佩带中")
                    if (art.natal) add("本命")
                    if (art.flawed) add("半截纹")
                }.joinToString(" · ").ifEmpty { "闲置" }
                out += Row(
                    if (art.natal) Kind.EMPHASIS else Kind.FIELD,
                    "${pat.name}（${art.runes}纹）",
                    status,
                )
            }
        }

        out += Row(Kind.SECTION, "炼器图谱", "")
        out += Row(
            Kind.FIELD, "材料",
            "玄铁 ×${s.countOf("xuantie")} · 兽骨 ×${s.countOf("shougu")} · 灵草 ×${s.countOf("lingcao")}",
        )
        for (pat in ContentCatalog.ARTIFACTS) {
            val cost = formatCraftCost(pat)
            out += Row(Kind.FIELD, pat.name, "$cost · 需${RealmCatalog.nameOf(pat.reqTier)}")
            out += Row(Kind.FIELD, "", pat.desc)
        }
        out += Row(Kind.FIELD, "规矩", "六纹稳，七纹险（三成折损反噬）；筑基后可祭一件本命法宝。")
        return out
    }

    private fun artifactEffectText(pat: ContentCatalog.ArtifactPattern, art: ArtifactInstance): String {
        val parts = mutableListOf<String>()
        val scale = (if (art.natal) 1.5 else 1.0) * (if (art.flawed) 0.7 else 1.0)
        if (pat.qiBonusPerRune > 0.0) parts += "修得 +${pct(pat.qiBonusPerRune * art.runes * scale)}"
        if (pat.hurtReducePerRune > 0.0) parts += "降伤 ${Math.round(pat.hurtReducePerRune * art.runes * 100 * scale)}%"
        if (pat.deathReducePerRune > 0.0) parts += "护命 +${Math.round(pat.deathReducePerRune * art.runes * 100 * scale)}%"
        if (pat.lootBonusPerRune > 0.0) parts += "缴获 +${pct(pat.lootBonusPerRune * art.runes * scale)}"
        if (pat.alchemyBonus > 0.0) parts += "成丹 +${pct(pat.alchemyBonus * scale)}"
        return parts.joinToString(" · ").ifEmpty { pat.desc }
    }

    private fun formatCraftCost(pat: ContentCatalog.ArtifactPattern): String = buildList {
        if (pat.ironCost > 0) add("玄铁${pat.ironCost}")
        if (pat.boneCost > 0) add("兽骨${pat.boneCost}")
        if (pat.herbCost > 0) add("灵草${pat.herbCost}")
        add("${pat.stoneCost}灵石")
    }.joinToString("·")

    private fun artifactActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        val iron = s.countOf("xuantie")
        val bones = s.countOf("shougu")
        val herbs = s.countOf("lingcao")

        for (art in s.artifacts) {
            val pat = ContentCatalog.artifactOf(art.catalogId) ?: continue
            val isEq = s.equippedArtifactId == art.uid
            out += Action(
                id = "artifact:equip:${art.uid}",
                label = if (isEq) "卸下${pat.name}" else "佩带${pat.name}（${art.runes}纹）",
                detail = if (s.dead) "斯人已逝" else if (isEq) "收进储物" else "生效中",
                enabled = !s.dead,
            )
            if (!art.flawed && art.runes < ContentCatalog.MAX_RUNES) {
                val cost = ContentCatalog.engraveCost(art.runes)
                if (cost != null) {
                    val isRisky = art.runes == 6
                    val tierOk = !isRisky || s.tier >= 1
                    val ok = !s.dead && tierOk && iron >= cost.first && s.spiritStones >= cost.second
                    val detail = when {
                        s.dead -> "斯人已逝"
                        !tierOk -> "七纹需筑基"
                        iron < cost.first -> "玄铁不足（${cost.first}）"
                        s.spiritStones < cost.second -> "灵石不足（${cost.second}）"
                        isRisky -> "玄铁${cost.first}·${cost.second}灵石（险）"
                        else -> "玄铁${cost.first}·${cost.second}灵石"
                    }
                    out += Action(
                        id = "artifact:engrave:${art.uid}",
                        label = "刻纹：${pat.name}（${art.runes}→${art.runes + 1}）",
                        detail = detail,
                        enabled = ok,
                    )
                }
            }
            if (art.natal && art.runes >= ArtifactSpirit.MIN_RUNES_FOR_SPIRIT && art.spirit == null) {
                out += Action(
                    id = "spirit:awaken:${ArtifactSpirit.KIND_NURTURED}",
                    label = "温养自生器灵",
                    detail = "耗 150 灵石 + 灵草×3 · 忠心护主，随闭关成长永不反噬",
                    enabled = !s.dead && s.spiritStones >= 150 && s.countOf("lingcao") >= 3,
                )
                out += Action(
                    id = "spirit:awaken:${ArtifactSpirit.KIND_DEMON_BOUND}",
                    label = "强塞妖魂入器",
                    detail = "耗 120 灵石 + 兽骨×3 · 战力暴涨，每战滋生心魔且败北或反噬",
                    enabled = !s.dead && s.spiritStones >= 120 && s.countOf("shougu") >= 3,
                )
            }
            if (s.natalArtifact() == null && !art.flawed) {
                val ok = !s.dead && s.tier >= 1 && s.spiritStones >= ContentCatalog.NATAL_BIND_STONES
                val detail = when {
                    s.dead -> "斯人已逝"
                    s.tier < 1 -> "需筑基以上"
                    s.spiritStones < ContentCatalog.NATAL_BIND_STONES -> "灵石不足（${ContentCatalog.NATAL_BIND_STONES}）"
                    else -> "耗 ${ContentCatalog.NATAL_BIND_STONES} 灵石"
                }
                out += Action(
                    id = "artifact:natal:${art.uid}",
                    label = "祭本命：${pat.name}",
                    detail = detail,
                    enabled = ok,
                )
            }
        }

        for (pat in ContentCatalog.ARTIFACTS) {
            val ok = !s.dead && s.tier >= pat.reqTier &&
                iron >= pat.ironCost && bones >= pat.boneCost && herbs >= pat.herbCost &&
                s.spiritStones >= pat.stoneCost
            val detail = when {
                s.dead -> "斯人已逝"
                s.tier < pat.reqTier -> "需 ${RealmCatalog.nameOf(pat.reqTier)}"
                iron < pat.ironCost -> "缺玄铁（${pat.ironCost}）"
                bones < pat.boneCost -> "缺兽骨（${pat.boneCost}）"
                herbs < pat.herbCost -> "缺灵草（${pat.herbCost}）"
                s.spiritStones < pat.stoneCost -> "缺灵石（${pat.stoneCost}）"
                else -> formatCraftCost(pat)
            }
            out += Action(
                id = "artifact:craft:${pat.id}",
                label = "铸${pat.name}",
                detail = detail,
                enabled = ok,
            )
        }
        return out
    }

    // ── 储物 ────────────────────────────────────────────────────────

    fun storageRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()

        out += Row(Kind.SECTION, "灵石", "")
        out += Row(Kind.EMPHASIS, "持有", "${s.spiritStones} 枚")

        val things = s.items.sortedBy { it.id }
        if (things.isEmpty()) {
            out += Row(Kind.SECTION, "囊中", "")
            out += Row(Kind.FIELD, "", "空空如也。游历途中或有所得。")
            return out
        }

        // 按类别分组：灵材、典籍、丹药分开列，各自点明去处
        val pills = things.filter {
            ContentCatalog.itemOf(it.id)?.kind == ContentCatalog.ItemKind.PILL
        }
        val scrolls = things.filter {
            ContentCatalog.itemOf(it.id)?.kind == ContentCatalog.ItemKind.SCROLL
        }
        val materials = things.filter {
            ContentCatalog.itemOf(it.id)?.kind == ContentCatalog.ItemKind.MATERIAL
        }

        if (materials.isNotEmpty()) {
            out += Row(Kind.SECTION, "灵材", "")
            for (stack in materials) {
                val item = ContentCatalog.itemOf(stack.id) ?: continue
                out += Row(Kind.FIELD, item.name, "×${stack.count}")
                out += Row(Kind.FIELD, "", item.desc)
            }
            out += Row(Kind.FIELD, "用处", "灵草兽骨可去「丹房」开炉；玄铁兽骨可去「法宝」铸器。")
        }
        if (scrolls.isNotEmpty()) {
            out += Row(Kind.SECTION, "典籍", "")
            for (stack in scrolls) {
                val item = ContentCatalog.itemOf(stack.id) ?: continue
                out += Row(Kind.FIELD, item.name, "×${stack.count}")
                out += Row(Kind.FIELD, "", item.desc)
            }
        }
        if (pills.isNotEmpty()) {
            out += Row(Kind.SECTION, "丹药", "")
            for (stack in pills) {
                val item = ContentCatalog.itemOf(stack.id) ?: continue
                out += Row(Kind.FIELD, item.name, "×${stack.count}")
                out += Row(Kind.FIELD, "", item.desc)
            }
            out += Row(Kind.FIELD, "服用", "在「丹房」页服用。")
        }
        out += Row(Kind.SECTION, "坊市行情（${s.region.name}）", "")
        out += Row(
            Kind.FIELD, "商路",
            "×${String.format("%.2f", s.region.trade)}（下方可直接买卖丹药与灵材）",
        )
        return out
    }

    private fun storageActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        for (id in ContentCatalog.MARKET_BUY_ITEMS) {
            val item = ContentCatalog.itemOf(id) ?: continue
            val price = ContentCatalog.buyPrice(id, s.region)
            out += Action(
                id = "market:buy:$id",
                label = "买${item.name}",
                detail = if (s.dead) "斯人已逝" else if (s.spiritStones < price) "灵石不足($price)" else "耗 $price 灵石",
                enabled = !s.dead && s.spiritStones >= price,
            )
        }
        for (stack in s.items.sortedBy { it.id }) {
            val item = ContentCatalog.itemOf(stack.id) ?: continue
            if (item.kind != ContentCatalog.ItemKind.MATERIAL) continue
            val price = ContentCatalog.sellPrice(stack.id, s.region)
            out += Action(
                id = "market:sell:${stack.id}",
                label = "卖${item.name}×1",
                detail = if (s.dead) "斯人已逝" else "得 $price 灵石（余 ${stack.count}）",
                enabled = !s.dead && stack.count > 0,
            )
        }
        return out
    }

    // ── 丹房 ────────────────────────────────────────────────────────

    fun alchemyRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()
        val pills = s.items
            .mapNotNull { ContentCatalog.itemOf(it.id) }
            .filter { it.kind == ContentCatalog.ItemKind.PILL }

        out += Row(Kind.SECTION, "丹药", "")
        if (pills.isEmpty()) {
            out += Row(Kind.FIELD, "", "药囊已空。可筑炉自炼，或从坊市与奇遇得来。")
        } else {
            for (item in pills) {
                out += Row(Kind.FIELD, item.name, "×${s.countOf(item.id)}")
                out += Row(Kind.FIELD, "", item.desc)
                out += Row(
                    Kind.EMPHASIS, "", "服下可 ${PanelActions.pillEffectText(s, item.id)}",
                )
            }
        }

        out += Row(Kind.SECTION, "炉火与经脉", "")
        val furnace = ContentCatalog.furnaceOf(s.furnaceLevel)
        out += Row(
            if (s.furnaceLevel > 0) Kind.EMPHASIS else Kind.FIELD,
            "丹炉",
            "${furnace.name}${if (furnace.rateBonus > 0.0) "（成丹 +${pct(furnace.rateBonus)}）" else ""}",
        )
        out += Row(Kind.FIELD, "", furnace.desc)
        out += Row(Kind.FIELD, "心得", "炼丹造诣 ${s.alchemyXp}（最高加成 +15%）")
        out += Row(
            if (s.pillToxicity >= 40) Kind.WARN else Kind.FIELD,
            "丹毒",
            toxicityLabel(s.pillToxicity),
        )
        out += Row(
            Kind.FIELD, "药材",
            "灵草 ×${s.countOf("lingcao")} · 兽骨 ×${s.countOf("shougu")} · 玄铁 ×${s.countOf("xuantie")}",
        )

        out += Row(Kind.SECTION, "丹方", "")
        for (r in ContentCatalog.RECIPES) {
            val rate = pct(ActionResolver.alchemySuccessRate(s, r))
            val reqF = ContentCatalog.furnaceOf(r.reqFurnace).name
            val costStr = buildList {
                add("灵草${r.herbs}")
                if (r.bones > 0) add("兽骨${r.bones}")
                add("${r.stones}灵石")
            }.joinToString("·")
            out += Row(
                Kind.FIELD,
                r.name.removeSuffix("方"),
                "$costStr · 成丹约 $rate · 需$reqF/${RealmCatalog.nameOf(r.reqTier)}",
            )
        }
        return out
    }

    private fun alchemyActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        for (stack in s.items) {
            val item = ContentCatalog.itemOf(stack.id) ?: continue
            if (item.kind != ContentCatalog.ItemKind.PILL) continue
            val blockedByBoost = item.breakthroughBonus > 0.0 && s.breakthroughBoost > 0.0
            out += Action(
                id = "pill:${item.id}",
                label = "服下${item.name}",
                detail = if (blockedByBoost) "已有破障药力" else PanelActions.pillEffectText(s, item.id),
                enabled = !s.dead && s.countOf(item.id) > 0 && !blockedByBoost,
            )
        }

        val nextLevel = s.furnaceLevel + 1
        if (nextLevel < ContentCatalog.FURNACES.size) {
            val target = ContentCatalog.furnaceOf(nextLevel)
            val iron = s.countOf("xuantie")
            val ok = !s.dead && s.tier >= target.reqTier && iron >= target.ironCost && s.spiritStones >= target.stoneCost
            val detail = when {
                s.dead -> "斯人已逝"
                s.tier < target.reqTier -> "需 ${RealmCatalog.nameOf(target.reqTier)}"
                iron < target.ironCost -> "玄铁不足（${target.ironCost}）"
                s.spiritStones < target.stoneCost -> "灵石不足（${target.stoneCost}）"
                else -> buildList {
                    if (target.ironCost > 0) add("玄铁${target.ironCost}")
                    add("${target.stoneCost}灵石")
                }.joinToString("·")
            }
            out += Action(
                id = "alchemy:furnace",
                label = if (s.furnaceLevel == 0) "筑炉：${target.name}" else "升炉：${target.name}",
                detail = detail,
                enabled = ok,
            )
        }

        if (s.furnaceLevel > 0) {
            val herbs = s.countOf("lingcao")
            val bones = s.countOf("shougu")
            for (r in ContentCatalog.RECIPES) {
                val ok = !s.dead && s.furnaceLevel >= r.reqFurnace && s.tier >= r.reqTier &&
                    herbs >= r.herbs && bones >= r.bones && s.spiritStones >= r.stones
                val detail = when {
                    s.dead -> "斯人已逝"
                    s.furnaceLevel < r.reqFurnace -> "需${ContentCatalog.furnaceOf(r.reqFurnace).name}"
                    s.tier < r.reqTier -> "需 ${RealmCatalog.nameOf(r.reqTier)}"
                    herbs < r.herbs -> "灵草不足（${r.herbs}）"
                    bones < r.bones -> "兽骨不足（${r.bones}）"
                    s.spiritStones < r.stones -> "灵石不足（${r.stones}）"
                    else -> "成丹 ${pct(ActionResolver.alchemySuccessRate(s, r))}"
                }
                out += Action(
                    id = "alchemy:brew:${r.id}",
                    label = "开炉炼${r.name.removeSuffix("方")}",
                    detail = detail,
                    enabled = ok,
                )
            }
        }
        return out
    }

    // ── 洞府 ────────────────────────────────────────────────────────

    fun caveRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()
        val cave = s.cave

        out += Row(Kind.SECTION, "当前", "")
        out += Row(Kind.EMPHASIS, "洞府", cave.name)
        out += Row(Kind.FIELD, "", cave.desc)
        out += Row(Kind.FIELD, "修得加成", "×${String.format("%.2f", cave.bonus)}")

        out += Row(Kind.SECTION, "扩建", "")
        val cost = ContentCatalog.caveUpgradeCost(s.caveLevel)
        if (cost == null) {
            out += Row(Kind.EMPHASIS, "", "已是福地，无可再扩。")
        } else {
            val nextCave = ContentCatalog.caveOf(s.caveLevel + 1)
            val needTier = ContentCatalog.caveRequiredTier(s.caveLevel + 1)
            out += Row(Kind.FIELD, "下一档", nextCave.name)
            out += Row(
                Kind.FIELD, "修得加成",
                "×${String.format("%.2f", cave.bonus)} → ×${String.format("%.2f", nextCave.bonus)}",
            )
            out += Row(Kind.FIELD, "耗灵石", "$cost（现有 ${s.spiritStones}）")
            out += Row(
                if (s.tier < needTier) Kind.WARN else Kind.FIELD,
                "所需境界", RealmCatalog.nameOf(needTier),
            )
            out += Row(Kind.FIELD, "", nextCave.desc)
        }
        return out
    }

    private fun caveActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        if (!s.dead && s.tier < RealmCatalog.maxTier && s.qi >= s.breakthroughCost) {
            val pctRate = Math.round(ActionResolver.estimatedBreakthroughRate(s) * 100)
            val nextName = RealmCatalog.nameOf(s.tier + 1)
            val pityTag = if (s.breakthroughPity > 0.0) "·含心得" else ""
            out += Action(
                id = "cultivate:breakthrough",
                label = "冲关破入$nextName",
                detail = "成率约 $pctRate%$pityTag · 耗${if (s.tier >= 1) "30" else "15"}日",
                enabled = true,
            )
        }
        val cost = ContentCatalog.caveUpgradeCost(s.caveLevel)
        if (cost != null) {
            val needTier = ContentCatalog.caveRequiredTier(s.caveLevel + 1)
            val nextCave = ContentCatalog.caveOf(s.caveLevel + 1)
            val enabled = !s.dead && s.tier >= needTier && s.spiritStones >= cost
            val detail = when {
                s.dead -> "斯人已逝"
                s.tier < needTier -> "需 ${RealmCatalog.nameOf(needTier)}"
                s.spiritStones < cost -> "灵石不足（$cost）"
                else -> "耗灵石 $cost"
            }
            out += Action(
                id = "cave:upgrade",
                label = "扩建为${nextCave.name}",
                detail = detail,
                enabled = enabled,
            )
        }
        if (!s.dead && s.tier >= 5 && !s.hasAvatar) {
            val ok = s.spiritStones >= PanelActions.AVATAR_STONE_COST &&
                s.countOf("xuantie") >= PanelActions.AVATAR_IRON_COST &&
                s.countOf("shougu") >= PanelActions.AVATAR_BONE_COST
            out += Action(
                id = "cultivate:avatar",
                label = "凝练身外化身",
                detail = if (ok) "300灵石·玄铁3·兽骨2" else "需300灵石/玄铁3/兽骨2",
                enabled = ok,
            )
        }
        return out
    }

    // ── 人际 ────────────────────────────────────────────────────────

    fun socialRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()

        s.nemesis?.let { nem ->
            out += Row(Kind.SECTION, "道途宿敌", "")
            val status = if (nem.dead) "已陨落" else "${RealmCatalog.nameOf(nem.tier)} · 恩怨 ${nem.rivalry}"
            out += Row(if (nem.dead) Kind.FIELD else Kind.WARN, "${nem.name}（${nem.title}）", status)
            if (nem.originNote.isNotBlank()) {
                out += Row(Kind.FIELD, "", nem.originNote)
            }
            if (nem.encounters > 0) {
                out += Row(Kind.FIELD, "交锋", "共 ${nem.encounters} 战 · 胜 ${nem.playerWins} 负 ${nem.nemesisWins}")
            }
        }

        out += Row(Kind.SECTION, "相识", "")
        val known = s.relations.sortedByDescending { it.affinity }
        if (known.isEmpty()) {
            out += Row(Kind.FIELD, "", "你尚未结识任何人。游历时或能遇上。")
        } else {
            for (rel in known) {
                val npc = ContentCatalog.npcOf(rel.npcId) ?: continue
                val bonded = rel.affinity >= ContentCatalog.AFFINITY_BONDED
                val lv = s.npcRelationLevels[rel.npcId]
                val lvTag = if (!lv.isNullOrBlank()) "$lv · " else ""
                out += Row(
                    if (bonded) Kind.EMPHASIS else Kind.FIELD,
                    npc.name,
                    "${lvTag}好感 ${rel.affinity}${if (bonded) " · 有交情" else ""}",
                )
                out += Row(Kind.FIELD, "", "${npc.role} · ${npc.desc}")
                val deeds = s.npcDeeds[rel.npcId].orEmpty().takeLast(3)
                for (d in deeds) {
                    out += Row(Kind.FIELD, "事迹", d)
                }
            }
        }

        out += Row(Kind.SECTION, "加成", "")
        out += Row(
            Kind.EMPHASIS, "修得加成",
            "×${String.format("%.2f", ActionResolver.affinityMultiplier(s))}",
        )
        out += Row(
            Kind.FIELD, "说明",
            "好感度达到 ${ContentCatalog.AFFINITY_BONDED} 视为有交情，" +
                "每位 +${pct(ContentCatalog.AFFINITY_BONUS_EACH)}，上限 " +
                "+${pct(ContentCatalog.AFFINITY_BONUS_CAP)}。",
        )

        // 把「还没见过的人」也列出来 —— 否则玩家不知道去哪个州域能遇到谁
        val unmet = ContentCatalog.NPCS.filter { it.id !in s.relations.map { r -> r.npcId } }
        if (unmet.isNotEmpty()) {
            out += Row(Kind.SECTION, "传闻", "")
            for (npc in unmet) {
                val region = ContentCatalog.regionOf(npc.regionId)
                out += Row(Kind.FIELD, npc.name, "常驻${region.name}")
            }
        }
        return out
    }

    private fun socialActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        s.nemesis?.takeIf { !it.dead }?.let { nem ->
            out += Action(
                id = "nemesis:spar",
                label = "约战${nem.name}",
                detail = if (s.dead) "斯人已逝" else "${RealmCatalog.nameOf(nem.tier)} · 胜率约${Math.round(Combat.winChanceFor(s, nem.tier) * 100)}%",
                enabled = !s.dead,
            )
            val duelOk = !s.dead && nem.rivalry >= PanelActions.NEMESIS_DUEL_RIVALRY
            out += Action(
                id = "nemesis:duel",
                label = "生死道争",
                detail = if (s.dead) "斯人已逝" else if (nem.rivalry < PanelActions.NEMESIS_DUEL_RIVALRY) "需恩怨${PanelActions.NEMESIS_DUEL_RIVALRY}" else "一决生死 · 夺残卷破障丹",
                enabled = duelOk,
            )
        }
        if (s.relations.isEmpty()) return out
        for (rel in s.relations.sortedByDescending { it.affinity }) {
            val npc = ContentCatalog.npcOf(rel.npcId) ?: continue
            out += Action(
                id = "social:gift:${npc.id}",
                label = "赠礼${npc.name}",
                detail = if (s.dead) "斯人已逝" else if (s.spiritStones < PanelActions.SOCIAL_GIFT_STONES) "灵石不足" else "${PanelActions.SOCIAL_GIFT_STONES}灵石 · 好感+8",
                enabled = !s.dead && s.spiritStones >= PanelActions.SOCIAL_GIFT_STONES,
            )
            out += Action(
                id = "social:spar:${npc.id}",
                label = "请教${npc.name}",
                detail = if (s.dead) "斯人已逝" else if (s.spiritStones < PanelActions.SOCIAL_SPAR_STONES) "灵石不足" else "${PanelActions.SOCIAL_SPAR_STONES}灵石 · 增修为",
                enabled = !s.dead && s.spiritStones >= PanelActions.SOCIAL_SPAR_STONES,
            )
            if (rel.npcId !in s.npcGiftsGiven && ContentCatalog.npcFavorOf(npc.id) != null) {
                val ok = !s.dead && rel.affinity >= ContentCatalog.AFFINITY_FAVOR_THRESHOLD
                out += Action(
                    id = "social:favor:${npc.id}",
                    label = "求取${npc.name}厚礼",
                    detail = if (s.dead) "斯人已逝" else if (rel.affinity < ContentCatalog.AFFINITY_FAVOR_THRESHOLD) "需好感${ContentCatalog.AFFINITY_FAVOR_THRESHOLD}" else "可得珍藏",
                    enabled = ok,
                )
            }
            if (!s.dead && s.mentorNpcId.isEmpty() && rel.affinity >= PanelActions.MENTOR_AFFINITY) {
                out += Action("social:mentor:${npc.id}", "拜${npc.name}为师", "冲关+5%·败损减半", true)
            }
            if (!s.dead && s.companionNpcId.isEmpty() && rel.affinity >= PanelActions.COMPANION_AFFINITY) {
                out += Action("social:companion:${npc.id}", "与${npc.name}结道侣", "双修+12%·化毒翻倍", true)
            }
        }
        return out
    }

    // ── 宗门 ────────────────────────────────────────────────────────

    fun sectRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()
        val mine = s.sect

        if (mine == null) {
            out += Row(Kind.SECTION, "散修", "")
            out += Row(Kind.FIELD, "", "你尚无门无派。散修自由，也没人替你收尸。")
            out += Row(Kind.SECTION, "可投之门", "")
            for (sect in ContentCatalog.SECTS) {
                val ok = canJoin(s, sect)
                val req = buildString {
                    append("需 ${RealmCatalog.nameOf(sect.reqTier)}")
                    if (sect.maxRootGrade < 6) {
                        append(" · 灵根${CharacterGen.GRADE_NAMES.getOrElse(sect.maxRootGrade) { "—" }}以上")
                    }
                }
                out += Row(if (ok) Kind.EMPHASIS else Kind.FIELD, sect.name, req)
                out += Row(Kind.FIELD, "", sect.desc)
                out += Row(Kind.FIELD, "", "月例 ${sect.monthlyStones} 灵石 · ${sect.trait}")
            }
            return out
        }

        out += Row(Kind.SECTION, "本门", "")
        out += Row(Kind.EMPHASIS, "宗门", mine.name)
        out += Row(Kind.FIELD, "", mine.desc)
        out += Row(Kind.FIELD, "门风", mine.trait)
        out += Row(Kind.FIELD, "月例", "${mine.monthlyStones} 灵石")
        out += Row(Kind.FIELD, "贡献", "${s.sectContribution}")
        out += Row(Kind.SECTION, "地位", "")
        val rank = rankOf(s.sectContribution)
        out += Row(Kind.EMPHASIS, "身份", rank)
        val next = RANKS.firstOrNull { it.second > s.sectContribution }
        if (next != null) {
            out += Row(Kind.FIELD, "下一阶", "${next.first}（需 ${next.second} 贡献）")
        } else {
            out += Row(Kind.FIELD, "", "已至门内最高。")
        }
        out += Row(Kind.SECTION, "捐献", "")
        out += Row(
            Kind.FIELD, "方式",
            "每 ${ContentCatalog.SECT_CONTRIBUTION_PER_10_STONES * 10} 灵石换 " +
                "${ContentCatalog.SECT_CONTRIBUTION_PER_10_STONES} 点贡献（累计不减）。",
        )
        out += Row(Kind.SECTION, "库房与传功", "")
        for (offer in ContentCatalog.sectOffersFor(mine.id)) {
            val claimed = (offer.oneTime && offer.id in s.sectClaimed) ||
                (offer.techId.isNotEmpty() && offer.techId in s.techniques)
            val reqLabel = if (offer.reqContribution >= 30) {
                "需${rankOf(offer.reqContribution)}(${offer.reqContribution})"
            } else {
                "需 ${offer.reqContribution} 贡献"
            }
            val status = if (claimed) "已领" else "$reqLabel · ${offer.stoneCost}灵石"
            out += Row(Kind.FIELD, offer.name, status)
            out += Row(Kind.FIELD, "", offer.desc)
        }
        return out
    }

    val RANKS = listOf(
        "外门弟子" to 0,
        "内门弟子" to 30,
        "亲传弟子" to 80,
        "执事" to 160,
        "长老" to 300,
    )

    /** 贡献对应的门内身份。 */
    fun rankOf(contribution: Int): String =
        RANKS.lastOrNull { contribution >= it.second }?.first ?: RANKS.first().first

    /** 能不能投这家：境界够、灵根达标、未曾叛出、且心魔未被正派拒斥。 */
    fun canJoin(s: RunState, sect: ContentCatalog.Sect): Boolean =
        s.tier >= sect.reqTier &&
            s.rootGrade <= sect.maxRootGrade &&
            sect.id !in s.exiledSects &&
            !(sect.id in ContentCatalog.RIGHTEOUS_SECTS && s.innerDemon >= 60)

    private fun sectActions(s: RunState): List<Action> {
        if (s.dead) return emptyList()
        val mine = s.sect
        if (mine != null) {
            val out = mutableListOf<Action>()
            val cost = 10
            out += Action(
                id = "sect:contribute",
                label = "捐献 10 灵石",
                detail = if (s.spiritStones < cost) "灵石不足" else "换 1 点贡献",
                enabled = s.spiritStones >= cost,
            )
            for (offer in ContentCatalog.sectOffersFor(mine.id)) {
                val claimed = (offer.oneTime && offer.id in s.sectClaimed) ||
                    (offer.techId.isNotEmpty() && offer.techId in s.techniques)
                if (claimed) continue
                val ok = s.sectContribution >= offer.reqContribution && s.spiritStones >= offer.stoneCost
                val detail = when {
                    s.sectContribution < offer.reqContribution ->
                        if (offer.reqContribution >= 30) {
                            "需${rankOf(offer.reqContribution)}（${offer.reqContribution}）"
                        } else {
                            "需 ${offer.reqContribution} 贡献"
                        }
                    s.spiritStones < offer.stoneCost -> "灵石不足（${offer.stoneCost}）"
                    else -> "耗 ${offer.stoneCost} 灵石"
                }
                out += Action(
                    id = "sect:claim:${offer.id}",
                    label = offer.name,
                    detail = detail,
                    enabled = ok,
                )
            }
            val synced = SectBounty.sync(s)
            for (b in synced.bounties.filter { !it.done }) {
                val ok = if (b.kind == "deliver") s.countOf(b.reqItemId) >= b.reqItemCount else true
                out += Action(
                    id = "bounty:do:${b.id}",
                    label = "悬赏·${b.title}",
                    detail = if (ok) "贡献+${b.rewardContribution}·灵石+${b.rewardStones}" else "材料不足",
                    enabled = ok,
                )
            }
            out += Action(
                id = "sect:leave",
                label = "背出${mine.name}",
                detail = "清贡献·心魔+10·不可重投",
                enabled = true,
            )
            return out
        }
        return ContentCatalog.SECTS.map { sect ->
            val ok = canJoin(s, sect)
            Action(
                id = "sect:join:${sect.id}",
                label = "投${sect.name}",
                detail = when {
                    s.tier < sect.reqTier -> "需 ${RealmCatalog.nameOf(sect.reqTier)}"
                    s.rootGrade > sect.maxRootGrade -> "灵根不足"
                    else -> "可入"
                },
                enabled = ok,
            )
        }
    }

    // ── 天下 ────────────────────────────────────────────────────────

    fun worldRows(s: RunState): List<Row> {
        val out = mutableListOf<Row>()
        val here = s.region
        val crisis = s.worldCrisis
        if (crisis != null) {
            out += Row(Kind.SECTION, "", "九州大劫")
            out += Row(
                if (crisis.stage == WorldCrisis.STAGE_CLIMAX && !crisis.resolved) Kind.WARN else Kind.EMPHASIS,
                crisis.name,
                "${crisis.stageLabel}" + if (crisis.summary.isNotBlank()) " · ${crisis.summary}" else "",
            )
        }
        val auc = s.activeAuction
        if (auc != null) {
            out += Row(Kind.SECTION, "", "万宝拍卖会")
            val aucStatus = if (auc.wonPendingAmbush) {
                "已落槌成交（${auc.currentBid} 灵石）· 散场杀机四伏！"
            } else {
                "第 ${auc.round}/${auc.maxRounds} 轮 · 当前价 ${auc.currentBid} 灵石"
            }
            out += Row(Kind.EMPHASIS, auc.lotName, aucStatus)
            auc.log.takeLast(2).forEach { line ->
                out += Row(Kind.FIELD, "拍卖录", line)
            }
        }
        val tide = CelestialTide.currentOf(s)
        out += Row(Kind.SECTION, "十年天象", "")
        out += Row(Kind.EMPHASIS, tide.label, "余约 ${CelestialTide.yearsUntilNext(s.elapsedDays)} 年 · 修得×${String.format("%.2f", tide.qiMult)}")
        out += Row(Kind.FIELD, "", tide.desc)
        s.activeExpedition?.let { exp ->
            out += Row(Kind.SECTION, "秘境探险 · ${exp.realmName}", "")
            out += Row(Kind.EMPHASIS, "第 ${exp.step + 1}/5 步", "${exp.currentNode?.title ?: "核心"} · 煞气 ${exp.tension}%")
            out += Row(Kind.FIELD, "暂存战利", "灵石 ${exp.lootStones} · 灵物 ${exp.lootItems.values.sum()} 件")
        }

        ContentCatalog.worldEventOf(s.activeWorldEvent)?.let { ev ->
            val leftDays = (s.worldEventExpireDays - s.elapsedDays).coerceAtLeast(0)
            out += Row(Kind.SECTION, "九州盛会", "")
            val roundTag = if (ev.id == "sect_tournament" && !s.worldEventDone) {
                " · 第${s.tournamentRound + 1}/3轮"
            } else {
                ""
            }
            out += Row(
                if (s.worldEventDone) Kind.FIELD else Kind.EMPHASIS,
                ev.name,
                "${ContentCatalog.regionOf(ev.regionId).name} · ${if (s.worldEventDone) "已参与" else "余 $leftDays 日$roundTag"}",
            )
            out += Row(Kind.FIELD, "", ev.desc)
        }

        out += Row(Kind.SECTION, "所在", "")
        out += Row(Kind.EMPHASIS, "州域", here.name)
        out += Row(Kind.FIELD, "", here.desc)
        out += Row(Kind.FIELD, "灵机", "×${String.format("%.2f", here.spirit)}（修得效率）")
        out += Row(Kind.FIELD, "商路", "×${String.format("%.2f", here.trade)}（坊市收入）")

        out += Row(Kind.SECTION, "诸域", "")
        for (r in ContentCatalog.REGIONS) {
            // 「此处」放在值里，**不拼进名字**。
            // 拼进名字会让这一行的标签变成 7 个字，超出标签列、被右侧数值压住
            // （真机上实测就是这个样子：显示成「青牛村（此」+ 一截重叠）。
            val here = r.id == s.locationId
            val mark = if (here) "◀ 此处 · " else ""
            out += Row(
                if (here) Kind.EMPHASIS else Kind.FIELD,
                r.name,
                "$mark 灵机 ×${String.format("%.2f", r.spirit)} · 商路 ×${String.format("%.2f", r.trade)}",
            )
            out += Row(Kind.FIELD, "", r.desc)
        }

        out += Row(Kind.SECTION, "行程", "")
        out += Row(
            Kind.FIELD, "盘缠",
            "迁往他处需 ${PanelActions.MOVE_COST_STONES} 灵石（现有 ${s.spiritStones}）。",
        )
        return out
    }

    private fun worldActions(s: RunState): List<Action> {
        val out = mutableListOf<Action>()
        val crisis = s.worldCrisis
        if (crisis != null && crisis.stage == WorldCrisis.STAGE_CLIMAX && !crisis.resolved) {
            out += Action("crisis:fight", "大劫·参战立功", "直面「${crisis.name}」，胜则得重赏与封号", !s.dead)
            out += Action("crisis:plunder", "大劫·趁火打劫", "搜刮战火遗宝（丰厚灵石玄铁，心魔 +15）", !s.dead)
            out += Action("crisis:seclude", "大劫·避世封山", "静心潜修避劫（得修为且清心魔）", !s.dead)
        }
        val auc = s.activeAuction
        if (auc != null) {
            if (auc.wonPendingAmbush) {
                val fee = (auc.currentBid * 0.20).toInt().coerceAtLeast(25)
                out += Action("auction:ambush:escort", "散场·雇护卫 ($fee 灵石)", "花钱消灾，稳妥携宝回府", !s.dead && s.spiritStones >= fee)
                out += Action("auction:ambush:disguise", "散场·乔装绕道", "凭境界隐匿身形脱身", !s.dead)
                out += Action("auction:ambush:fight", "散场·正面反杀", "以当前临战策略反杀劫修夺宝", !s.dead)
            } else {
                val rBid = (auc.currentBid * 1.15).toInt().coerceAtLeast(auc.currentBid + 15)
                val sBid = (auc.currentBid * 1.35).toInt().coerceAtLeast(auc.currentBid + 15)
                out += Action("auction:bid:raise", "举牌加价 ($rBid 灵石)", "稳步跟价（+15%）", !s.dead && s.spiritStones >= rBid)
                out += Action("auction:bid:sealed", "暗标镇场 ($sBid 灵石)", "高价震慑宗门托儿（+35%）", !s.dead && s.spiritStones >= sBid)
                out += Action("auction:bid:withdraw", "放下号牌离场", "放弃本次竞拍，无损失", !s.dead)
            }
        } else if (s.tier >= 1) {
            out += Action("auction:start", "步入万宝拍卖会", "开启 3 轮压轴珍宝竞拍（含散场截杀博弈）", !s.dead)
        }
        val exp = s.activeExpedition
        if (exp != null && !s.dead) {
            out += Action("expedition:assault", "秘境·强行破关", "高回报 · 煞气+18", true)
            out += Action("expedition:clever", "秘境·巧取绕行", "稳妥 · 靠悟性", true)
            if (exp.canExtract) {
                out += Action("expedition:extract", "见好就收·携宝撤离", "带走 ${exp.lootStones} 灵石", true)
            }
        } else if (!s.dead) {
            out += Action(
                "expedition:start",
                "深入古修秘境（5步）",
                if (s.spiritStones < SecretRealm.ENTRY_STONES) "灵石不足(${SecretRealm.ENTRY_STONES})" else "${SecretRealm.ENTRY_STONES}灵石 · 步进夺宝",
                s.spiritStones >= SecretRealm.ENTRY_STONES,
            )
        }
        val ev = ContentCatalog.worldEventOf(s.activeWorldEvent)
        if (ev != null && !s.worldEventDone) {
            when (ev.id) {
                "auction" -> {
                    out += Action(
                        id = "world:event:auction_scroll",
                        label = "拍古卷丹匣",
                        detail = if (s.dead) "斯人已逝" else if (s.spiritStones < 80) "灵石不足(80)" else "80灵石·残卷2+培元丹",
                        enabled = !s.dead && s.spiritStones >= 80,
                    )
                    out += Action(
                        id = "world:event:auction_iron",
                        label = "拍玄铁宝匣",
                        detail = if (s.dead) "斯人已逝" else if (s.spiritStones < 150) "灵石不足(150)" else "150灵石·玄铁4+破障丹",
                        enabled = !s.dead && s.spiritStones >= 150,
                    )
                }
                "sect_tournament" -> {
                    val (lbl, dtl) = when (s.tournamentRound.coerceIn(0, 2)) {
                        0 -> "大比·外门筛" to "第1/3轮 · 胜得灵石30/贡献8"
                        1 -> "大比·内门抽签" to "第2/3轮 · 胜得灵石60/聚气丹"
                        else -> "大比·上阶魁首战" to "第3/3轮 · 胜得灵石120/破障丹"
                    }
                    out += Action(
                        id = "world:event:tournament",
                        label = lbl,
                        detail = if (s.dead) "斯人已逝" else dtl,
                        enabled = !s.dead,
                    )
                }
                "secret_realm" -> out += Action(
                    id = "world:event:secret_realm",
                    label = "入上古秘境探宝",
                    detail = if (s.dead) "斯人已逝" else if (s.spiritStones < 15) "灵石不足(15)" else "15灵石·夺灵材奇丹",
                    enabled = !s.dead && s.spiritStones >= 15,
                )
            }
        }
        for (r in ContentCatalog.REGIONS.filter { it.id != s.locationId }) {
            out += Action(
                id = "move:${r.id}",
                label = "前往${r.name}",
                detail = when {
                    s.dead -> "斯人已逝"
                    s.spiritStones < PanelActions.MOVE_COST_STONES -> "盘缠不足"
                    else -> "耗 ${PanelActions.MOVE_COST_STONES} 灵石"
                },
                enabled = !s.dead && s.spiritStones >= PanelActions.MOVE_COST_STONES,
            )
        }
        return out
    }

    // ── 纪事（仙途书卷：三层回看 + 过滤） ────────────────────────────

    const val CHRONICLE_ALL = 0
    const val CHRONICLE_STORY = 1
    const val CHRONICLE_MAJOR = 2

    fun chronicleRows(s: RunState, limit: Int = 60): List<Row> =
        chronicleRowsFiltered(s, CHRONICLE_ALL, limit)

    fun chronicleRowsFiltered(s: RunState, filter: Int, limit: Int = 60): List<Row> {
        val out = mutableListOf<Row>()

        // 1. 阶段纪要（每 30 回合一卷）
        if (filter != CHRONICLE_MAJOR && s.memory.chapters.isNotEmpty()) {
            out += Row(Kind.SECTION, "卷 · 阶段纪要", "")
            for (c in s.memory.chapters.reversed()) {
                out += Row(
                    Kind.EMPHASIS,
                    "第 ${c.fromStep}–${c.toStep} 回合",
                    c.text,
                )
            }
        }

        // 2. 近十回剧情原文预览（可点下方按钮重温完整行止录）
        val fullTurns = s.memory.turns.filter { it.narration.isNotBlank() }.reversed()
        if (filter != CHRONICLE_MAJOR && fullTurns.isNotEmpty()) {
            out += Row(Kind.SECTION, "近十回 · 剧情原文", "")
            for (t in fullTurns) {
                val head = buildString {
                    append("第 ${t.step} 回")
                    if (t.year > 0) append(" · 第${t.year + 1}年${Lifespan.monthName(t.month)}")
                    if (t.place.isNotBlank()) append(" · ${t.place}")
                }
                val preview = t.narration.replace('\n', ' ').trim().let {
                    if (it.length > 90) it.take(90) + "…" else it
                }
                val prefix = if (t.input.isNotBlank()) "〔你〕${t.input}\n" else ""
                val battleTag = if (t.battleSummary.isNotBlank()) "\n⚔ ${t.battleSummary}" else ""
                out += Row(Kind.EMPHASIS, head, "$prefix$preview$battleTag")
            }
        }

        // 3. 往事一行摘要 + 系统编年（可按大事筛选）
        val olderTurns = s.memory.turns.filter { it.narration.isBlank() }.reversed()
        if (filter == CHRONICLE_ALL && olderTurns.isNotEmpty()) {
            out += Row(Kind.SECTION, "往事摘要", "")
            for (t in olderTurns.take(30)) {
                val ym = if (t.year > 0) "第 ${t.year + 1} 年" else "第 ${t.step} 回"
                out += Row(Kind.FIELD, "$ym · ${t.input.take(12)}", t.event)
            }
        }

        if (filter != CHRONICLE_STORY && s.history.isNotEmpty()) {
            val hist = if (filter == CHRONICLE_MAJOR) {
                s.history.filter {
                    it.kind == ChronicleEntry.KIND_BREAKTHROUGH ||
                        it.kind == ChronicleEntry.KIND_DEATH ||
                        it.kind == ChronicleEntry.KIND_ENCOUNTER
                }
            } else {
                s.history
            }
            if (hist.isNotEmpty()) {
                out += Row(Kind.SECTION, if (filter == CHRONICLE_MAJOR) "大事记" else "编年记事", "")
                for (e in hist.takeLast(limit).reversed()) {
                    out += Row(
                        when (e.kind) {
                            ChronicleEntry.KIND_BREAKTHROUGH -> Kind.EMPHASIS
                            ChronicleEntry.KIND_DEATH -> Kind.WARN
                            else -> Kind.FIELD
                        },
                        "第 ${e.year + 1} 年",
                        e.text,
                    )
                }
            }
        }

        if (out.isEmpty()) {
            out += Row(Kind.FIELD, "", "尚无符合条件的记录。")
        }
        return out
    }

    private fun chronicleActions(s: RunState): List<Action> {
        val fullTurns = s.memory.turns.filter { it.narration.isNotBlank() }.reversed()
        if (fullTurns.isEmpty()) return emptyList()
        return fullTurns.take(6).map { t ->
            Action(
                id = "chronicle:turn:${t.step}",
                label = "重温第${t.step}回",
                detail = t.input.ifBlank { t.place }.take(12),
                enabled = true,
            )
        }
    }
}
