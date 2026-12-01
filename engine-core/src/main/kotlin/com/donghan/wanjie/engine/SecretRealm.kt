package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 秘境 5 步 Roguelike 步进探险（契合 world/24_秘境.md & 33_死地.md）。
 *
 * Push-Your-Luck 核心循环：
 * - 5 步路径：古阵禁制 → 妖兽巢穴 → 坐化洞府 → 同道截杀 → 秘境核心
 * - 每步可选「强行破关 / 巧取绕行 / 见好就收·携宝撤离（第 2 步起）」
 * - 秘境时间流速 1:10，撤离或通关后一次性结算外界流逝天数与战利品
 */
object SecretRealm {

    @Serializable
    data class Node(
        val step: Int,
        val kind: String,
        val title: String,
        val desc: String,
        val dangerDelta: Int,
    )

    @Serializable
    data class ExpeditionState(
        val realmName: String,
        val step: Int = 0,
        val nodes: List<Node>,
        val lootStones: Int = 0,
        val lootItems: Map<String, Int> = emptyMap(),
        val tension: Int = 0,
        val timeRatio: Int = 10,
    ) {
        val currentNode: Node? get() = nodes.getOrNull(step)
        val canExtract: Boolean get() = step >= 1
    }

    const val ENTRY_STONES = 25

    private val REALM_NAMES = listOf("断灵残殿", "沧溟古窟", "紫微星冢", "无归剑墟")

    /** 开启一次 5 步秘境探险（确定性生成节点链）。 */
    fun start(state: RunState, rng: Rng, customName: String = ""): ExpeditionState {
        val name = customName.ifBlank { REALM_NAMES[rng.nextInt(REALM_NAMES.size)] }
        val nodes = listOf(
            Node(0, "array", "入口古阵", "残破星纹禁制封住石门，灵气隐隐外泄。", -1),
            Node(1, "beast", "守秘妖窟", "一头盘踞灵脉支流的荒古妖兽拦住去路。", 0),
            Node(2, "ruin", "坐化洞府", "石室端坐金丹枯骨，掌心玉匣尚有余光。", 0),
            Node(3, "ambush", "同道截杀", "数名红了眼的散修埋伏在回廊暗处。", 0),
            Node(4, "core", "秘境核心", "阵眼石台浮着古修遗珍，煞气已聚至顶点。", 1),
        )
        return ExpeditionState(realmName = name, step = 0, nodes = nodes)
    }

    /** 结算推进或撤离，返回 (新 RunState, 简报文案)。 */
    fun resolveChoice(state: RunState, mode: String): Pair<RunState, String> {
        val exp = state.activeExpedition ?: return state to "眼下并未身处秘境。"
        val node = exp.currentNode ?: return state.copy(activeExpedition = null) to "秘境已然崩塌。"
        val rng = Rng(state.rngState)
        val tide = CelestialTide.currentOf(state)

        // 1. 见好就收 · 携宝撤离
        if (mode == "extract") {
            val days = (exp.step.coerceAtLeast(1) * exp.timeRatio)
            var next = state.copy(
                elapsedDays = state.elapsedDays + days,
                spiritStones = state.spiritStones + exp.lootStones,
                activeExpedition = null,
                worldEventDone = if (state.activeWorldEvent == "secret_realm") true else state.worldEventDone,
                rngState = rng.state,
            )
            for ((k, v) in exp.lootItems) next = next.withItemDelta(k, v)
            val summary = "你在「${exp.realmName}」见好就收，携灵石 ${exp.lootStones} 与 ${exp.lootItems.values.sum()} 件灵物安然脱身（外界已过 $days 日）。"
            val entry = Timeline.entry(next, summary, ChronicleEntry.KIND_ENCOUNTER)
            return next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)) to summary
        }

        val enemyTier = (state.tier + node.dangerDelta).coerceIn(0, RealmCatalog.maxTier - 1)
        val clever = mode == "clever"
        val baseChance = if (clever) {
            (0.62 + (4 - state.wisdomTier) * 0.07 - exp.tension * 0.001).coerceIn(0.35, 0.94)
        } else {
            (Combat.winChanceFor(state, enemyTier) - exp.tension * 0.0015).coerceIn(0.18, 0.94)
        }
        val ok = rng.nextDouble() < baseChance

        if (!ok) {
            val isCore = node.step >= exp.nodes.lastIndex
            if (isCore) {
                // 贪进核心战败：丢失 60% 暂存战利并带伤逃出
                val keptStones = (exp.lootStones * 0.4).toInt()
                val days = 5 * exp.timeRatio
                val next = state.copy(
                    elapsedDays = state.elapsedDays + days,
                    spiritStones = state.spiritStones + keptStones,
                    injured = true,
                    activeExpedition = null,
                    worldEventDone = if (state.activeWorldEvent == "secret_realm") true else state.worldEventDone,
                    rngState = rng.state,
                )
                val msg = "「${exp.realmName}」核心失利！带伤突围仅保住 $keptStones 灵石（外界已过 $days 日）。"
                val entry = Timeline.entry(next, msg, ChronicleEntry.KIND_EVENT)
                return next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)) to msg
            } else {
                // 中途失利：带伤、煞气大涨，但仍推进至下一步（玩家可立刻决定撤离）
                val nextExp = exp.copy(
                    step = exp.step + 1,
                    tension = (exp.tension + 20).coerceAtMost(100),
                )
                val next = state.copy(injured = true, activeExpedition = nextExp, rngState = rng.state)
                return next to "「${node.title}」受挫负伤（煞气 ${nextExp.tension}%），你强稳气机退入下一层，可考虑携宝撤离。"
            }
        }

        // 成功：累进暂存战利品
        val baseStones = if (clever) 22 + state.tier * 12 else 40 + state.tier * 20
        val gainStones = (baseStones * tide.lootMult).toInt()
        val dropId = when {
            node.step >= exp.nodes.lastIndex -> if (rng.nextInt(100) < 35) "xuming_dan" else "pozhang_dan"
            clever -> if (rng.nextInt(100) < 55) "canjuan" else "lingcao"
            else -> ContentCatalog.WILD_DROPS[rng.nextInt(ContentCatalog.WILD_DROPS.size)]
        }
        val nextLootItems = exp.lootItems.toMutableMap()
        nextLootItems[dropId] = (nextLootItems[dropId] ?: 0) + 1
        val nextStones = exp.lootStones + gainStones
        val nextTension = (exp.tension + if (clever) 6 else 18).coerceAtMost(100)
        val dropName = ContentCatalog.itemOf(dropId)?.name ?: dropId

        // 若通关第 5 步核心，自动全额带出并额外奖励残卷×1
        if (node.step >= exp.nodes.lastIndex) {
            val days = 5 * exp.timeRatio
            nextLootItems["canjuan"] = (nextLootItems["canjuan"] ?: 0) + 1
            var next = state.copy(
                elapsedDays = state.elapsedDays + days,
                spiritStones = state.spiritStones + nextStones,
                activeExpedition = null,
                secretRealmsCleared = state.secretRealmsCleared + 1,
                worldEventDone = if (state.activeWorldEvent == "secret_realm") true else state.worldEventDone,
                rngState = rng.state,
            )
            for ((k, v) in nextLootItems) next = next.withItemDelta(k, v)
            val msg = "打穿「${exp.realmName}」核心！全额带出灵石 $nextStones、$dropName 及古修残卷（外界已过 $days 日）。"
            val entry = Timeline.entry(next, msg, ChronicleEntry.KIND_BREAKTHROUGH)
            return next.copy(history = (next.history + entry).takeLast(Timeline.HISTORY_LIMIT)) to msg
        }

        val nextExp = exp.copy(
            step = exp.step + 1,
            lootStones = nextStones,
            lootItems = nextLootItems,
            tension = nextTension,
        )
        val next = state.copy(activeExpedition = nextExp, rngState = rng.state)
        return next to "${if (clever) "巧过" else "强破"}「${node.title}」！暂存灵石 +$gainStones、$dropName×1（煞气 $nextTension%）。"
    }
}
