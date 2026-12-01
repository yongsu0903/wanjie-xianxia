package com.donghan.wanjie.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * AI 裁决的一回合。
 *
 * ## 这是「自由输入」的正解，不是修饰
 *
 * 早先的循环是：输入 → 关键词匹配 → 固定动作 → 固定结果 → AI 润色。
 * 那样玩家只能做引擎预先写死的四件事，写别的就「没听懂」——
 * 三国那条线的核心是**模型裁决世界**：
 *
 *   玩家写什么 → 模型理解并裁定结果 → 返回结构化 state_changes → 引擎校验落账
 *
 * ## 引擎仍然是权威
 *
 * 模型给的数值一律**过夹逼**：修为不能超过突破价、天数不能为负、
 * 灵石不能透支、物品只能增不能凭空扣。`audit.verdict = rejected` 时全部归零。
 * 这三条是「模型可以讲故事，但不能作弊」的底线。
 */
object AiTurn {

    /** 模型声明的一回合变动。全部可为 null（= 没变）。 */
    data class Changes(
        val spiritStones: Int = 0,
        val days: Int = 0,
        /** 物品增量：id → 数量（只增不减，扣物走面板动作）。 */
        val items: Map<String, Int> = emptyMap(),
        /** 好感增量：npcId → 值。 */
        val affinity: Map<String, Int> = emptyMap(),
        /** 是否发生突破（由引擎判定是否真的够格）。 */
        val breakthrough: Boolean = false,
        /** 模型认为寿元已尽。 */
        val death: Boolean = false,
        /** 本回合到达的新地点（模型取名，引擎审核后存）。 */
        val place: String? = null,
        /** 本回合发生过的战斗（引擎按境界差算代价）。 */
        val combat: Combat.Report = Combat.Report(),
    )

    data class Verdict(val ok: Boolean, val rejected: Boolean, val reason: String)

    data class SceneInfo(
        val location: String = "",
        val weather: String = "",
        val time: String = "",
    )

    data class EncounterEntry(
        val idOrName: String,
        val level: String = "相识",
        val note: String = "",
    )

    data class BattlePhase(val name: String, val text: String)

    data class BattleDetail(
        val enemy: String = "",
        val enemyRealm: Int = 0,
        val outcome: String = "",
        val place: String = "",
        val tactics: String = "",
        val phases: List<BattlePhase> = emptyList(),
        val summary: String = "",
        val ourRealmName: String = "",
        val ourTechnique: String = "",
        val ourArtifact: String = "",
    )

    data class AppliedTurn(
        val state: RunState,
        val combatNote: String,
        val battleDetail: BattleDetail? = null,
    )

    data class Result(
        val narrative: String,
        val changes: Changes,
        val verdict: Verdict,
        val hint: String = "",
        val choices: List<String> = emptyList(),
        val memory: String = "",
        val scene: SceneInfo = SceneInfo(),
        val encounters: List<EncounterEntry> = emptyList(),
        val deeds: Map<String, String> = emptyMap(),
        val battlePhases: List<BattlePhase> = emptyList(),
        val battleTactics: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 一回合最多推进多少天 —— 防模型写出「闭关八十年」。 */
    private const val MAX_DAYS = 3650

    /**
     * 解析模型返回。
     *
     * 失败返回 null —— 调用方回退到模板叙述，不要拿半截 JSON 去落账。
     */
    fun parse(raw: String): Result? {
        val trimmed = raw.trim().removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        val body = when {
            start >= 0 && end > start -> trimmed.substring(start, end + 1)
            start >= 0 -> trimmed.substring(start)
            else -> trimmed
        }
        val obj: JsonObject = runCatching {
            json.parseToJsonElement(body).jsonObject
        }.getOrNull() ?: runCatching {
            json.parseToJsonElement(repairJson(body)).jsonObject
        }.getOrNull() ?: run {
            val recovered = extractNarrativeFallback(body) ?: return null
            return Result(
                narrative = recovered,
                changes = Changes(),
                verdict = Verdict(ok = true, rejected = false, reason = "recovered_partial_json"),
            )
        }

        val narrative = obj["narrative"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: obj["narration"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: return null
        if (narrative.isBlank()) return null

        val hint = obj["hint"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val memory = obj["memory"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val choices = runCatching {
            obj["choices"]?.jsonArray?.mapNotNull {
                it.jsonPrimitive.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() }
            }?.take(3)
        }.getOrNull() ?: emptyList()

        val sceneObj = obj["scene"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val scene = if (sceneObj != null) {
            SceneInfo(
                location = sceneObj["location"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                weather = sceneObj["weather"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                time = sceneObj["time"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
            )
        } else {
            SceneInfo()
        }

        val encounters = runCatching {
            obj["encounter"]?.jsonArray?.mapNotNull { el ->
                val eo = el.jsonObject
                val idOrName = eo["id"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: eo["name"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: return@mapNotNull null
                if (idOrName.isEmpty()) return@mapNotNull null
                EncounterEntry(
                    idOrName = idOrName,
                    level = eo["level"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "相识" },
                    note = eo["note"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                )
            }
        }.getOrNull() ?: emptyList()

        val deeds = buildMap<String, String> {
            val dObj = obj["deeds"]?.let { runCatching { it.jsonObject }.getOrNull() }
            if (dObj != null) {
                for ((k, v) in dObj.entries) {
                    val txt = runCatching { v.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                    if (!txt.isNullOrEmpty()) put(k, txt.take(40))
                }
            }
        }

        val audit = obj["audit"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val verdictStr = audit?.get("verdict")?.jsonPrimitive?.contentOrNull ?: "ok"
        val reason = audit?.get("reason")?.jsonPrimitive?.contentOrNull ?: ""
        val rejected = verdictStr == "rejected"

        // rejected = 模型自己判定本回合不应改变世界
        if (rejected) {
            return Result(
                narrative = narrative,
                changes = Changes(),
                verdict = Verdict(ok = false, rejected = true, reason = reason),
                hint = hint,
                choices = choices,
                memory = memory,
                scene = scene,
            )
        }

        val sc = obj["state_changes"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val combatEl = sc?.get("combat") ?: obj["battle"]
        val combatObj = combatEl?.let { runCatching { it.jsonObject }.getOrNull() }
        val battlePhases = runCatching {
            combatObj?.get("phases")?.jsonArray?.mapNotNull { el ->
                val po = el.jsonObject
                val pName = po["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val pText = po["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (pText.isEmpty()) null else BattlePhase(pName.ifEmpty { "交锋" }, pText)
            }
        }.getOrNull() ?: emptyList()
        val battleTactics = combatObj?.get("tactics")?.let {
            runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
        }.orEmpty()

        val changes = if (sc == null) {
            Changes()
        } else {
            Changes(
                spiritStones = sc.intOr("spirit_stones"),
                days = sc.intOr("days"),
                items = sc.mapOrEmpty("items"),
                affinity = sc.mapOrEmpty("affinity"),
                breakthrough = sc.boolOr("breakthrough"),
                death = sc.boolOr("death"),
                place = sc["place"]?.jsonPrimitive?.contentOrNull ?: scene.location.takeIf { it.isNotBlank() },
                combat = combatObj?.let { o ->
                    Combat.Report(
                        enemy = o["enemy"]?.jsonPrimitive?.contentOrNull ?: "",
                        enemyRealm = runCatching { o["enemy_realm"]?.jsonPrimitive?.int }.getOrNull() ?: 0,
                        outcome = o["outcome"]?.jsonPrimitive?.contentOrNull ?: "none",
                    )
                } ?: Combat.Report(),
            )
        }
        return Result(
            narrative = narrative,
            changes = changes,
            verdict = Verdict(ok = true, rejected = false, reason = reason),
            hint = hint,
            choices = choices,
            memory = memory,
            scene = scene,
            encounters = encounters,
            deeds = deeds,
            battlePhases = battlePhases,
            battleTactics = battleTactics,
        )
    }

    /**
     * 把变动落到状态上。**所有数值都过夹逼**。
     */
    fun apply(state: RunState, changes: Changes): RunState = applyWithNotes(state, changes).first

    /**
     * 与 [apply] 相同，但额外返回一行「战斗结算」说明，供推演卡显示。
     *
     * 战斗的随机走状态里的 [RunState.rngState]，用完后写回 —— 读档后序列能接续。
     */
    fun applyWithNotes(state: RunState, changes: Changes): Pair<RunState, String> {
        if (state.dead) return state to ""

        // 修为**不从这里来** —— 修炼是引擎的账。模型碰不到 qi。
        var next = state.copy(
            // 回合数必须自己加：AI 回合不经过 Timeline，不在这里加就永远不涨。
            // 真机测出的：十轮剧情跑完，turn 还停在 5，压缩摘要的「回合 1-5」
            // 标签因此全错。
            turn = state.turn + 1,
            spiritStones = (state.spiritStones + changes.spiritStones).coerceAtLeast(0),
            elapsedDays = (state.elapsedDays + changes.days.coerceIn(0, MAX_DAYS))
                .coerceAtLeast(0),
        )

        // 物品只能增；扣物是面板动作的事，不让模型凭空扣掉玩家东西
        for ((id, n) in changes.items) {
            if (n > 0 && ContentCatalog.itemOf(id) != null) next = next.withItemDelta(id, n)
        }
        for ((id, n) in changes.affinity) {
            if (ContentCatalog.npcOf(id) != null) next = next.withAffinityDelta(id, n)
        }

        // 到达新地点：命名权给模型，存储与合规由引擎管。
        // 州域**不跟着变** —— 跨州域要玩家自己在面板上走。
        Places.sanitize(changes.place)?.let { name ->
            if (name != state.currentPlace) {
                next = next.copy(
                    currentPlace = name,
                    places = Places.arrive(next.places, name, next.locationId, "", next.turn),
                )
            }
        }

        val extraHistory = mutableListOf<ChronicleEntry>()

        // 宗门月例与丹毒自然代谢：随自由输入经过的天数同步结算
        val gainedDays = next.elapsedDays - state.elapsedDays
        val stipend = PanelActions.stipend(next, gainedDays)
        if (stipend > 0) {
            next = next.copy(spiritStones = next.spiritStones + stipend)
        }
        if (gainedDays >= 5 && next.pillToxicity > 0) {
            val naturalDetox = (gainedDays / 5).coerceAtMost(20)
            next = next.withToxicityDelta(-naturalDetox)
        }

        // 战斗：引擎裁定「fought」胜负并按境界差与法宝算代价
        var note = ""
        if (changes.combat.fought) {
            val rng = Rng(next.rngState)
            val resolvedReport = Combat.arbitrateOutcome(next, changes.combat, rng)
            val c = Combat.resolve(next, resolvedReport, rng)
            next = Combat.apply(next, c).copy(rngState = rng.state)
            note = c.summary
        }

        // 突破意向：统一交由 Timeline.applyBreakthrough 裁定（不倒扣 elapsedDays，失败扣修为并积心得）
        if (changes.breakthrough && !next.dead && next.qi >= next.breakthroughCost && next.tier < RealmCatalog.maxTier) {
            val (afterBt, _, btLines) = Timeline.applyBreakthrough(next)
            next = afterBt
            extraHistory += btLines
        }

        // 天下周期大事件与动态宿敌同步（与 Timeline 保持同一口径）
        val (afterEvent, evEntry) = Timeline.syncWorldEvent(next)
        next = afterEvent
        if (evEntry != null) extraHistory += evEntry

        val (afterNemesis, nemEntry) = Timeline.syncNemesis(next)
        next = afterNemesis
        if (nemEntry != null) extraHistory += nemEntry
        val (afterCrisis, crisisEntry) = WorldCrisis.sync(next)
        next = afterCrisis
        if (crisisEntry != null) extraHistory += crisisEntry

        // 死亡只认引擎判定：模型说死，但寿元还活着，不算。
        // 反过来寿元归零，模型没说死，也算。
        if (Lifespan.isDead(next.elapsedDays, next.tier, next.bonusLifespanDays)) {
            next = next.copy(dead = true)
            extraHistory += Timeline.entry(
                next,
                "寿元耗尽，你于途次坐化。享年 ${next.ageYears} 岁。",
                ChronicleEntry.KIND_DEATH,
            )
        }

        if (extraHistory.isNotEmpty()) {
            next = next.copy(history = (next.history + extraHistory).takeLast(Timeline.HISTORY_LIMIT))
        }
        return next to note
    }

    /**
     * 完整回合落账（对齐三国模拟器）：除数值外，同步落盘 `encounter` 相识分级、`deeds` 人物事迹、`scene` 气象时辰与确定性三层记忆。
     */
    fun applyTurn(state: RunState, result: Result, userInput: String = ""): AppliedTurn {
        val (baseNext, combatNote) = applyWithNotes(state, result.changes)
        var next = baseNext

        if (result.scene.weather.isNotBlank() || result.scene.time.isNotBlank()) {
            next = next.copy(
                sceneWeather = result.scene.weather.ifBlank { next.sceneWeather }.take(12),
                sceneTime = result.scene.time.ifBlank { next.sceneTime }.take(12),
            )
        }

        // 相识分级（一面之缘 / 结交 / 深交）
        if (result.encounters.isNotEmpty()) {
            val lvMap = next.npcRelationLevels.toMutableMap()
            for (enc in result.encounters) {
                val npc = ContentCatalog.npcOf(enc.idOrName)
                    ?: ContentCatalog.NPCS.firstOrNull { it.name == enc.idOrName }
                    ?: continue
                val normalizedLevel = normalizeEncounterLevel(enc.level)
                lvMap[npc.id] = normalizedLevel
                if (normalizedLevel != "一面之缘" && next.relations.none { it.npcId == npc.id }) {
                    next = next.withAffinityDelta(npc.id, 3)
                }
            }
            next = next.copy(npcRelationLevels = lvMap)
        }

        // 人物事迹（每人最多留 12 条，去重）
        if (result.deeds.isNotEmpty()) {
            val dMap = next.npcDeeds.toMutableMap()
            for ((k, deedText) in result.deeds) {
                val npc = ContentCatalog.npcOf(k)
                    ?: ContentCatalog.NPCS.firstOrNull { it.name == k }
                    ?: continue
                val list = (dMap[npc.id] ?: emptyList()).toMutableList()
                if (deedText !in list) {
                    list += deedText
                    dMap[npc.id] = list.takeLast(12)
                }
            }
            next = next.copy(npcDeeds = dMap)
        }

        // 确定性三层记忆入账
        val year = next.elapsedDays / Lifespan.DAYS_PER_YEAR
        val month = Lifespan.monthOf(next.elapsedDays)
        val place = next.currentPlace.ifBlank { next.region.name }
        next = next.copy(
            memory = next.memory.appendTurn(
                turn = next.turn,
                year = year,
                month = month,
                place = place,
                input = userInput,
                narration = result.narrative,
                memoryLine = result.memory,
                battleSummary = combatNote,
            ),
        )

        val detail = if (result.changes.combat.fought && combatNote.isNotBlank()) {
            val outcomeLabel = when {
                combatNote.startsWith("胜") -> "胜出"
                combatNote.startsWith("负") -> "败北"
                else -> "遁走"
            }
            val techName = ContentCatalog.techniqueOf(state.effectiveMainTechnique())?.name ?: "基础吐纳"
            val eq = state.equippedArtifact()
            val artName = eq?.let { ContentCatalog.artifactOf(it.catalogId)?.name } ?: "无"
            BattleDetail(
                enemy = result.changes.combat.enemy.ifBlank { "无名修士" },
                enemyRealm = result.changes.combat.enemyRealm,
                outcome = outcomeLabel,
                place = place,
                tactics = result.battleTactics,
                phases = result.battlePhases,
                summary = combatNote,
                ourRealmName = state.realmName,
                ourTechnique = techName,
                ourArtifact = artName,
            )
        } else {
            null
        }

        return AppliedTurn(state = next, combatNote = combatNote, battleDetail = detail)
    }

    private fun normalizeEncounterLevel(raw: String): String = when {
        raw.contains("深") || raw.contains("知己") || raw.contains("道侣") || raw.contains("师徒") -> "深交"
        raw.contains("一面") || raw.contains("照面") || raw.contains("耳闻") -> "一面之缘"
        else -> "结交"
    }

    /**
     * 纯 Kotlin 轻量 JSON 修复：
     * 1) 把字符串字面量内的未转义换行/制表符转义；
     * 2) 若响应被 max_tokens 截断，补齐未闭合的引号与花/方括号。
     */
    internal fun repairJson(src: String): String {
        val sb = StringBuilder(src.length + 16)
        var inStr = false
        var esc = false
        val stack = ArrayDeque<Char>()
        for (ch in src) {
            if (inStr) {
                if (esc) {
                    sb.append(ch)
                    esc = false
                } else when (ch) {
                    '\\' -> {
                        sb.append(ch)
                        esc = true
                    }
                    '"' -> {
                        sb.append(ch)
                        inStr = false
                    }
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> sb.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> {
                        inStr = true
                        sb.append(ch)
                    }
                    '{' -> {
                        stack.addLast('}')
                        sb.append(ch)
                    }
                    '[' -> {
                        stack.addLast(']')
                        sb.append(ch)
                    }
                    '}', ']' -> {
                        if (stack.isNotEmpty() && stack.last() == ch) stack.removeLast()
                        sb.append(ch)
                    }
                    else -> sb.append(ch)
                }
            }
        }
        if (inStr) sb.append('"')
        while (sb.isNotEmpty() && (sb.last().isWhitespace() || sb.last() == ',')) {
            sb.setLength(sb.length - 1)
        }
        while (stack.isNotEmpty()) {
            sb.append(stack.removeLast())
        }
        return sb.toString()
    }

    /** 最坏情况兜底：即使尾部 JSON 严重截断，只要能抽出 narrative 文本也不让本回合白等。 */
    private fun extractNarrativeFallback(src: String): String? {
        val m = Regex(""""(?:narrative|narration)"\s*:\s*"((?:\\.|[^"\\])+)""").find(src) ?: return null
        val raw = m.groupValues[1]
        val unescaped = raw
            .replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .trim()
        return unescaped.takeIf { it.length >= 12 }
    }

    // ── 读 JSON 的小工具 ─────────────────────────────────────────

    private fun JsonObject.intOr(key: String): Int =
        runCatching { this[key]?.jsonPrimitive?.int }.getOrNull() ?: 0

    private fun JsonObject.boolOr(key: String): Boolean =
        runCatching { this[key]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false

    private fun JsonObject.mapOrEmpty(key: String): Map<String, Int> {
        val o = runCatching { this[key]?.jsonObject }.getOrNull() ?: return emptyMap()
        return o.entries.mapNotNull { (k, v) ->
            runCatching { k to v.jsonPrimitive.int }.getOrNull()
        }.toMap()
    }

    // ── 提示词 ────────────────────────────────────────────────────

    /**
     * 静态规则（世界观 + 写法 + JSON 契约）。
     *
     * 白名单直接由 [ContentCatalog] 动态拼装，保证单一事实源、扩写条目不漏同步。
     */
    fun systemPrompt(
        narrativeLength: String = WritingStyles.DEFAULT_LENGTH_ID,
        writingStyle: String = WritingStyles.DEFAULT_ID,
    ): String {
        val styleBlock = WritingStyles.blockLines(writingStyle, narrativeLength).joinToString("\n")
        val itemIds = ContentCatalog.ITEMS.joinToString(" / ") { it.id }
        val npcIds = ContentCatalog.NPCS.joinToString(" / ") { it.id }
        return """
你是《万界模拟器·修仙》的裁定者与叙事者。玩家每回合写一句话想做点什么，
你既要判断这件事会造成什么后果，也要把它写成一段有声有色的修仙故事。

════ 世界观 ════
九州之上，灵气自天外垂落，聚成灵脉。凡人饮露食谷，修士吐纳炼气。
修行九境：练气、筑基、金丹、元婴、化神、炼虚、合体、大乘、渡劫。
每过一境，寿元骤增一截，凡俗百年，大能万载。
宗门据灵脉而建，散修游走坊市与荒野。有秘境自成一界，有妖属生于深山，
有魔道以血炼丹，有天劫专劈逆天之人。
坊市用灵石；闭关一年不过弹指；一条命，抵不过一次抢来的机缘。

════ 爽点（每回合至少沾一样）════
· 越阶：修为不如人，靠心性、诡计、地形或一件法宝翻盘
· 机缘：意外得宝、窥见残篇、撞破他人秘密、被高人看中
· 打脸：先前轻看你的人，此刻哑口
· 悟道：一招之间想通某个道理，天地为之一静
· 杀气：该狠的时候狠得下来，且写得干净利落
· 代价：修仙没有白拿的好处，赢也要付出点什么

════ 文风与篇幅 ════
$styleBlock
- 第二人称「你」。简体中文。不写标题、不出现数字属性面板词、不出现「系统」。
- 写**感官**：灵气的温度、剑锋的寒意、丹炉的苦香、对手瞳孔里的惧。
- 留白与衔接：紧承上一回合的落点往下写，不重演已发生的事。

════ 裁定分寸 ════
- 玩家做得到，就让他做到，但写出代价；
- 玩家做不到（「我一拳打爆仙门」），就写他失败、被拦下或反噬，数值不给正向收益；
- 玩家想跳过过程直接变强，拒绝。修行没有捷径，只有代价。
- **不要给修为**：修炼（打坐/闭关/吐纳）由系统结算，你只负责探索、战斗与遭遇。
  玩家要求打坐闭关时，写他在做的场景，state_changes 全部留 0。
- **战斗胜负由引擎定（防文账割裂）**：若发生交手，在 combat.outcome 填 "fought"（由引擎按境界差、功法与法宝定输赢），若单纯逃遁填 "flee"。
  填 "fought" 时，**正文与 phases 须写到杀招相撞、气机骤崩的悬念一刻即止，不得提前写死对手或自封完胜**，最终输赢与代价由下方战报揭晓；请参考【战力尺度】把握交锋压迫感。

════ 输出格式 ════
只输出一个 JSON 对象，不要别的话、不要代码块围栏：

{
  "narrative": "本回合剧情",
  "hint": "旁白提示（40~90字，陈述眼下处境与 2~3 条可走的路，末句「先走哪一步，全在你。」）",
  "choices": ["可选去路1", "可选去路2", "可选去路3"],
  "memory": "一句话总结本回合最值得记住的事实（人物/承诺/恩怨/得失，≤50字）",
  "scene": { "location": "当前所在具体地名", "weather": "天气", "time": "时段" },
  "encounter": [ { "id": "人物id或姓名", "level": "一面之缘|结交|深交", "note": "一句话缘由" } ],
  "deeds": { "人物姓名或id": "本回合此人做了什么（≤30字，没有则省略）" },
  "state_changes": {
    "spirit_stones": 0,
    "days": 0,
    "items": {},
    "affinity": {},
    "breakthrough": false,
    "death": false,
    "place": "",
    "combat": {
      "enemy": "",
      "enemy_realm": 0,
      "outcome": "none",
      "tactics": "战法（没打不写）",
      "phases": [ { "name": "试探|交锋|决胜一瞬", "text": "交手经过（两三句，fought 时停在胜负分晓前的骤撞）" } ]
    }
  },
  "audit": { "verdict": "ok", "reason": "" }
}

字段规则：
- hint：第二人称旁白口吻，不用「建议/不妨/请」，末句固定「先走哪一步，全在你。」。
- choices：给出 3 条此刻合理可行的行动短语（每条 8~20 字），供玩家点选或自行输入。
- spirit_stones：灵石增减。得宝给 10–80，被抢可负，但不要超过 ±200。
- days：本回合过去多少天。探索 3–30，远行 30–60，战斗 1–3。
- items：键只能用 $itemIds。
  数量 1–2。**只有剧情里真的拿到了才给**，别顺手送。
- affinity：键只能用 $npcIds。每次 ±3–8。
- encounter：只写本回合确实打过照面或互动的人物。
- breakthrough：**只有玩家修为已满且剧情上确实冲关**才 true。成败与雷劫仍由引擎裁定。
- death：只在寿元耗尽时 true。
- audit.verdict：写不出合理后果时置 "rejected"，此时所有数值必须为 0。
""".trimIndent()
    }

    /** 本回合的变量。只放变化相关的东西，不塞整份存档。 */
    fun turnPrompt(
        state: RunState,
        action: String,
        lore: String = "",
        writingStyle: String = WritingStyles.DEFAULT_ID,
    ): String = buildString {
        // ── 缓存稳定前缀：整局不变的角色底档 + 只追加的阶段纪要与旧事摘要 ──
        appendLine("【角色】${state.name}，${state.origin?.label ?: "来历不明"}，" +
            "${state.path?.label ?: "散修"}，${CharacterGen.GRADE_NAMES.getOrElse(state.rootGrade) { "凡体" }}" +
            "${state.rootAttribute}")
        if (state.legacyNote.isNotBlank()) {
            appendLine("【前世宿缘】${state.legacyNote}")
        }
        val stableMem = NarrativeMemory.stablePrefixSection(state.memory)
        if (stableMem.isNotEmpty()) {
            appendLine()
            appendLine(stableMem)
        }
        // ── 以下为每回合易变区（紧贴尾部，不打断前半段 KV Cache）──
        val recentMem = NarrativeMemory.volatileRecentSection(state.memory)
        if (recentMem.isNotEmpty()) {
            appendLine()
            appendLine(recentMem)
        }
        appendLine()
        appendLine("【境界】${state.realmName}（修为 ${state.qi}/${state.breakthroughCost}）")
        appendLine("【战力尺度】${Combat.powerAnchor(state)}")
        appendLine("【所在】${state.region.name}：${state.region.desc}")
        val placeSec = Places.promptSection(
            state.places, state.currentPlace, state.locationId, state.region.name,
        )
        if (placeSec.isNotEmpty()) {
            append(placeSec)
        }
        if (state.sceneWeather.isNotBlank() || state.sceneTime.isNotBlank()) {
            appendLine("【天时气象】${listOf(state.sceneTime, state.sceneWeather).filter { it.isNotBlank() }.joinToString(" · ")}")
        }
        appendLine("【灵石】${state.spiritStones}")
        appendLine("【寿元】余 ${(state.lifespanLeftDays / Lifespan.DAYS_PER_YEAR).coerceAtLeast(0)} 年")
        val mainTech = ContentCatalog.techniqueOf(state.effectiveMainTechnique())
        if (mainTech != null) {
            appendLine("【主修功法】${mainTech.name}（${ContentCatalog.techLevelName(state.techLevel(mainTech.id))}）")
        }
        val eq = state.equippedArtifact()
        if (eq != null) {
            val pat = ContentCatalog.artifactOf(eq.catalogId)
            if (pat != null) {
                appendLine("【佩带法宝】${pat.name}（${eq.runes}纹${if (eq.natal) "·本命" else ""}${if (eq.flawed) "·半截纹" else ""}）")
            }
        }
        if (state.injured || state.pillToxicity >= 40 || state.innerDemon >= 30 || state.hasAvatar) {
            val flags = buildList {
                if (state.injured) add("内腑带伤")
                if (state.pillToxicity >= 80) add("丹毒攻心")
                else if (state.pillToxicity >= 40) add("丹毒郁结")
                if (state.innerDemon >= 60) add("心魔蚀心")
                else if (state.innerDemon >= 30) add("心魔蠢动")
                if (state.hasAvatar) add("身外化身在外")
            }
            appendLine("【体况】${flags.joinToString("、")}")
        }
        val curTide = CelestialTide.currentOf(state)
        val crisisTag = state.worldCrisis?.takeIf { !it.resolved }?.let { " · 危机：${it.name}（${it.stageLabel}）" } ?: ""
        appendLine("【天象】${curTide.label}（${curTide.desc}）$crisisTag")
        val activeBuild = BuildSynergy.evaluate(state)
        if (activeBuild.active.isNotEmpty()) {
            appendLine("【流派】${activeBuild.summaryLabel()} · 临战偏好：${BuildSynergy.stanceOf(state.combatStance).label}")
        }
        val bondParts = buildList {
            if (state.mentorNpcId.isNotEmpty()) add("师尊：${ContentCatalog.npcOf(state.mentorNpcId)?.name ?: state.mentorNpcId}")
            if (state.companionNpcId.isNotEmpty()) add("道侣：${ContentCatalog.npcOf(state.companionNpcId)?.name ?: state.companionNpcId}")
        }
        if (bondParts.isNotEmpty()) appendLine("【羁绊】${bondParts.joinToString(" · ")}")
        state.nemesis?.let { nem ->
            val status = if (nem.dead) "已陨落于你手" else "${RealmCatalog.nameOf(nem.tier)}，恩怨 ${nem.rivalry}"
            appendLine("【道途宿敌】${nem.name}（${nem.title}，$status）")
        }
        ContentCatalog.worldEventOf(state.activeWorldEvent)?.let { ev ->
            if (!state.worldEventDone) {
                val roundHint = if (ev.id == "sect_tournament") "（当前第 ${state.tournamentRound + 1}/3 轮）" else ""
                appendLine("【九州大事】${ev.name}正在${ContentCatalog.regionOf(ev.regionId).name}进行中$roundHint。")
            }
        }
        if (state.relations.isNotEmpty()) {
            val rel = state.relations.mapNotNull { r ->
                ContentCatalog.npcOf(r.npcId)?.let { npc ->
                    val lv = state.npcRelationLevels[r.npcId]
                    val lvTag = if (!lv.isNullOrBlank()) "·$lv" else ""
                    "${npc.name}(${npc.role}$lvTag)好感${r.affinity}"
                }
            }
            if (rel.isNotEmpty()) appendLine("【相识】${rel.joinToString("、")}")
        }
        val bag = state.items.mapNotNull { s ->
            ContentCatalog.itemOf(s.id)?.let { "${it.name}×${s.count}" }
        }
        appendLine("【随身】${if (bag.isEmpty()) "空无一物" else bag.joinToString("、")}")
        appendLine()
        if (lore.isNotEmpty()) {
            appendLine()
            appendLine("【与此地此人相关的设定】（只作为背景约束，不要照抄、不要逐条复述）")
            appendLine(lore)
        }
        val anchor = NarrativeMemory.continuityAnchor(state)
        if (anchor.isNotEmpty()) {
            appendLine()
            appendLine(anchor)
        }
        appendLine()
        appendLine("【玩家这一回合做的事】$action")
        appendLine()
        appendLine(WritingStyles.tailReminder(writingStyle))
        append("按 system 里的 JSON 格式给出裁定与叙事。")
    }
}
