package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 跨十年世界线大危机（三阶段：前兆筹备 3 年 → 决战爆发 1 年 → 战后清算）。
 *
 * 剧本池：
 * - `northern_rift`（北渊天外裂缝）
 * - `sect_war`（九州正魔宗门大战）
 */
object WorldCrisis {

    const val STAGE_OMEN = 1
    const val STAGE_CLIMAX = 2
    const val STAGE_AFTERMATH = 3

    private const val OMEN_DAYS = 3 * Lifespan.DAYS_PER_YEAR
    private const val CLIMAX_DAYS = 1 * Lifespan.DAYS_PER_YEAR
    private const val CRISIS_INTERVAL_DAYS = 30 * Lifespan.DAYS_PER_YEAR

    @Serializable
    data class CrisisState(
        val crisisId: String,
        val name: String,
        val stage: Int = STAGE_OMEN,
        val startDay: Int = 0,
        val stageEndDay: Int = 0,
        val choice: String = "",
        val resolved: Boolean = false,
        val summary: String = "",
    ) {
        val stageLabel: String
            get() = when (stage) {
                STAGE_OMEN -> "前兆筹备期"
                STAGE_CLIMAX -> "决战爆发期"
                else -> "战后清算期"
            }
    }

    /** 危机期间坊市物价溢价倍率。 */
    fun priceMultiplier(state: RunState): Double {
        val c = state.worldCrisis ?: return 1.0
        return when {
            c.resolved -> 1.0
            c.stage == STAGE_OMEN -> 1.15
            c.stage == STAGE_CLIMAX -> 1.35
            else -> 0.90
        }
    }

    /** 随时间推移自动触发与推进三阶段世界危机。 */
    fun sync(state: RunState): Pair<RunState, ChronicleEntry?> {
        if (state.dead) return state to null
        val cur = state.worldCrisis
        if (cur == null) {
            if (state.elapsedDays < 15 * Lifespan.DAYS_PER_YEAR) return state to null
            val cycle = state.elapsedDays / CRISIS_INTERVAL_DAYS
            if (cycle <= state.lastCrisisCycle) return state to null
            val rng = Rng(Rng.derive(state.gameId, "crisis", cycle))
            val isRift = rng.nextInt(2) == 0
            val crisis = CrisisState(
                crisisId = if (isRift) "northern_rift" else "sect_war",
                name = if (isRift) "北渊天外裂缝" else "九州正魔宗门大战",
                stage = STAGE_OMEN,
                startDay = state.elapsedDays,
                stageEndDay = state.elapsedDays + OMEN_DAYS,
            )
            val next = state.copy(worldCrisis = crisis, lastCrisisCycle = cycle)
            val desc = if (isRift) {
                "【九州异变·前兆】玄冰原北渊星轨崩裂，天外浊气渗漏，各宗急征灵材备战（3 年后总爆发）。"
            } else {
                "【九州异变·前兆】正魔七宗边脉摩擦骤起，战云压境，坊市灵材看涨（3 年后全面开战）。"
            }
            return next to Timeline.entry(next, desc, ChronicleEntry.KIND_ENCOUNTER)
        }

        if (cur.resolved) {
            // 清算期结束后清空，等待下一轮三十年大劫
            if (state.elapsedDays >= cur.stageEndDay) {
                return state.copy(worldCrisis = null) to null
            }
            return state to null
        }

        if (cur.stage == STAGE_OMEN && state.elapsedDays >= cur.stageEndDay) {
            val climax = cur.copy(
                stage = STAGE_CLIMAX,
                stageEndDay = state.elapsedDays + CLIMAX_DAYS,
            )
            val next = state.copy(worldCrisis = climax)
            return next to Timeline.entry(
                next,
                "【九州大劫·爆发】「${cur.name}」全面爆发！请前往「九州 → 天下」抉择：参战立功、趁火打劫或避世封山。",
                ChronicleEntry.KIND_ENCOUNTER,
            )
        }

        if (cur.stage == STAGE_CLIMAX && state.elapsedDays >= cur.stageEndDay) {
            // 玩家逾期未抉择，默认按避世封山结算
            val after = cur.copy(
                stage = STAGE_AFTERMATH,
                choice = "seclude",
                resolved = true,
                stageEndDay = state.elapsedDays + Lifespan.DAYS_PER_YEAR,
                summary = "大战落幕，九州灵脉重整，各派残卷流散坊市。",
            )
            val next = state.copy(worldCrisis = after)
            return next to Timeline.entry(
                next,
                "【战后清算】「${cur.name}」尘埃落定，你在洞府避世安然渡过，九州格局已然改写。",
                ChronicleEntry.KIND_ENCOUNTER,
            )
        }
        return state to null
    }

    /** 决战期玩家抉择：`fight`（参战立功）、`plunder`（趁火打劫）、`seclude`（避世封山）。 */
    fun choose(state: RunState, choice: String): PanelActions.Result {
        if (state.dead) return PanelActions.Result.Rejected("斯人已逝，尘世劫波已与你无关。")
        val cur = state.worldCrisis
            ?: return PanelActions.Result.Rejected("当前九州并无大战危机。")
        if (cur.resolved) return PanelActions.Result.Rejected("本次「${cur.name}」已然落幕。")
        if (cur.stage != STAGE_CLIMAX) {
            return PanelActions.Result.Rejected("「${cur.name}」尚处${cur.stageLabel}，待决战爆发时方可下场抉择。")
        }

        val rng = Rng(state.rngState)
        val stance = BuildSynergy.stanceOf(state.combatStance)
        val build = BuildSynergy.evaluate(state)
        return when (choice) {
            "fight" -> {
                val winRate = (0.58 + state.tier * 0.04 + stance.winBonus + build.winBonus).coerceIn(0.25, 0.92)
                val win = rng.nextDouble() < winRate
                val stones = if (win) 260 + state.tier * 60 else 90
                val contrib = if (state.sectId.isNotEmpty()) (if (win) 180 else 60) else 0
                val after = cur.copy(
                    stage = STAGE_AFTERMATH,
                    choice = "fight",
                    resolved = true,
                    stageEndDay = state.elapsedDays + Lifespan.DAYS_PER_YEAR,
                    summary = if (win) "你在「${cur.name}」中力挽狂澜，获九州共尊。" else "你浴血奋战负伤退场，仍得各宗敬重。",
                )
                var next = state.copy(
                    spiritStones = state.spiritStones + stones,
                    sectContribution = state.sectContribution + contrib,
                    injured = state.injured || !win,
                    title = if (win && state.title.isBlank()) "镇岳真人" else state.title,
                    worldCrisis = after,
                    rngState = rng.state,
                ).withItemDelta("canjuan", if (win) 2 else 1)
                val note = if (win) {
                    "你在「${cur.name}」决战中大显神威！获灵石 +$stones、残卷×2" +
                        if (contrib > 0) "、宗门贡献 +$contrib。" else "。"
                } else {
                    "你在「${cur.name}」决战中浴血负伤，获抚恤灵石 +$stones、残卷×1。"
                }
                next = next.copy(history = (next.history + Timeline.entry(next, note, ChronicleEntry.KIND_ENCOUNTER)).takeLast(Timeline.HISTORY_LIMIT))
                PanelActions.Result.Ok(next, note)
            }
            "plunder" -> {
                val stones = 320 + state.tier * 70
                val after = cur.copy(
                    stage = STAGE_AFTERMATH,
                    choice = "plunder",
                    resolved = true,
                    stageEndDay = state.elapsedDays + Lifespan.DAYS_PER_YEAR,
                    summary = "你趁战火洗劫遗宝，满载而归却心魔暗生。",
                )
                var next = state.copy(
                    spiritStones = state.spiritStones + stones,
                    worldCrisis = after,
                    rngState = rng.state,
                ).withItemDelta("xuantie", 2).withItemDelta("canjuan", 1).withInnerDemonDelta(15)
                val note = "你趁「${cur.name}」混战浑水摸鱼，搜刮灵石 +$stones、玄铁×2、残卷×1（心魔 +15）。"
                next = next.copy(history = (next.history + Timeline.entry(next, note, ChronicleEntry.KIND_ENCOUNTER)).takeLast(Timeline.HISTORY_LIMIT))
                PanelActions.Result.Ok(next, note)
            }
            "seclude" -> {
                val after = cur.copy(
                    stage = STAGE_AFTERMATH,
                    choice = "seclude",
                    resolved = true,
                    stageEndDay = state.elapsedDays + Lifespan.DAYS_PER_YEAR,
                    summary = "你紧闭山门静心参道，安然避过劫波。",
                )
                val qiGain = (state.breakthroughCost * 0.12).toInt().coerceAtLeast(15)
                var next = state.copy(
                    qi = state.qi + qiGain,
                    worldCrisis = after,
                    rngState = rng.state,
                ).withInnerDemonDelta(-10).withSyncedSublevel()
                val note = "你封山避世潜修，免遭战火波及，反得修为 +$qiGain、心魔 -10。"
                next = next.copy(history = (next.history + Timeline.entry(next, note, ChronicleEntry.KIND_CULTIVATE)).takeLast(Timeline.HISTORY_LIMIT))
                PanelActions.Result.Ok(next, note)
            }
            else -> PanelActions.Result.Rejected("未知的危机抉择：$choice")
        }
    }
}
