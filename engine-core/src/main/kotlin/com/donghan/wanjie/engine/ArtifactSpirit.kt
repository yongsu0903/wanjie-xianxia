package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 本命法宝「器灵养成」纯引擎（契合 world/12_法宝与炼器.md）。
 *
 * 本命法宝达 5 纹后可二选一觉醒：
 * - [KIND_NURTURED]（温养自生灵）：随闭关缓慢成长，忠诚护主，绝不反噬。
 * - [KIND_DEMON_BOUND]（强塞妖魂）：即刻提供高额战力与缴获，但每战滋生心魔，败北时有反噬风险。
 */
object ArtifactSpirit {

    const val KIND_NURTURED = "nurtured"
    const val KIND_DEMON_BOUND = "demon_bound"
    const val MIN_RUNES_FOR_SPIRIT = 5

    @Serializable
    data class SpiritState(
        val kind: String,
        val name: String,
        val level: Int = 1,
        val loyalty: Int = 80,
        val demonCharge: Int = 0,
    ) {
        val kindLabel: String
            get() = if (kind == KIND_DEMON_BOUND) "强塞妖魂" else "温养自生灵"

        /** 战斗胜率加成。 */
        val combatWinBonus: Double
            get() = if (kind == KIND_DEMON_BOUND) {
                0.08 + level * 0.02
            } else {
                0.03 + level * 0.015
            }

        /** 战利缴获倍率加成。 */
        val lootBonus: Double
            get() = if (kind == KIND_DEMON_BOUND) 0.25 else 0.05 * level

        /** 闭关/突破稳固加成（温养器灵专属）。 */
        val breakthroughBonus: Double
            get() = if (kind == KIND_NURTURED) 0.02 + level * 0.01 else 0.0
    }

    fun awaken(state: RunState, kind: String): PanelActions.Result {
        if (state.dead) return PanelActions.Result.Rejected("斯人已逝，器灵无主。")
        val natal = state.natalArtifact()
            ?: return PanelActions.Result.Rejected("需先祭炼一件本命法宝，方可孕育器灵。")
        if (natal.runes < MIN_RUNES_FOR_SPIRIT) {
            return PanelActions.Result.Rejected("本命法宝需刻满 $MIN_RUNES_FOR_SPIRIT 纹方可觉醒器灵（当前 ${natal.runes} 纹）。")
        }
        if (natal.spirit != null) {
            return PanelActions.Result.Rejected("本命法宝已孕育器灵「${natal.spirit.name}」。")
        }

        val stoneCost = if (kind == KIND_DEMON_BOUND) 120 else 150
        val matId = if (kind == KIND_DEMON_BOUND) "shougu" else "lingcao"
        val matCount = 3
        if (state.spiritStones < stoneCost) {
            return PanelActions.Result.Rejected("灵石不足：觉醒器灵需 $stoneCost，现有 ${state.spiritStones}。")
        }
        if (state.countOf(matId) < matCount) {
            val matName = if (matId == "shougu") "兽骨" else "灵草"
            return PanelActions.Result.Rejected("${matName}不足：需 $matCount，现有 ${state.countOf(matId)}。")
        }

        val patName = ContentCatalog.artifactOf(natal.catalogId)?.name ?: "本命法宝"
        val spirit = if (kind == KIND_DEMON_BOUND) {
            SpiritState(
                kind = KIND_DEMON_BOUND,
                name = "${patName.take(2)}煞灵",
                level = 1,
                loyalty = 45,
                demonCharge = 20,
            )
        } else {
            SpiritState(
                kind = KIND_NURTURED,
                name = "${patName.take(2)}清灵",
                level = 1,
                loyalty = 95,
                demonCharge = 0,
            )
        }

        val updatedArtifacts = state.artifacts.map {
            if (it.uid == natal.uid) it.copy(spirit = spirit) else it
        }
        var next = state.copy(
            spiritStones = state.spiritStones - stoneCost,
            artifacts = updatedArtifacts,
        ).withItemDelta(matId, -matCount)
        if (kind == KIND_DEMON_BOUND) {
            next = next.withInnerDemonDelta(12)
        }
        val desc = if (kind == KIND_DEMON_BOUND) {
            "强行将妖兽残魂封入「$patName」，「${spirit.name}」凶威顿生（战力大增，心魔 +12）。"
        } else {
            "以心神温养「$patName」，清灵「${spirit.name}」初醒，忠心护主，永不反噬。"
        }
        return PanelActions.Result.Ok(next, desc)
    }

    /** 闭关或打坐时温养自生灵缓慢成长（最高 5 阶）。 */
    fun growOnCultivate(state: RunState, days: Int): Pair<RunState, String?> {
        val natal = state.natalArtifact() ?: return state to null
        val sp = natal.spirit ?: return state to null
        if (sp.kind != KIND_NURTURED || sp.level >= 5 || days < 60) return state to null
        val nextLevel = (sp.level + 1).coerceAtMost(5)
        val nextSp = sp.copy(level = nextLevel, loyalty = (sp.loyalty + 3).coerceAtMost(100))
        val updated = state.artifacts.map { if (it.uid == natal.uid) it.copy(spirit = nextSp) else it }
        return state.copy(artifacts = updated) to "闭关温养之下，本命器灵「${sp.name}」升至第 $nextLevel 阶。"
    }

    /** 强塞妖魂战后判定：每战滋生心魔，战败时可能反噬。 */
    fun afterCombat(state: RunState, lost: Boolean, rng: Rng): Pair<RunState, String?> {
        val natal = state.natalArtifact() ?: return state to null
        val sp = natal.spirit ?: return state to null
        if (sp.kind != KIND_DEMON_BOUND) return state to null
        var next = state.withInnerDemonDelta(4)
        val nextCharge = (sp.demonCharge + 8).coerceAtMost(100)
        val backlash = lost && rng.nextDouble() < (0.25 + nextCharge * 0.004)
        val updated = next.artifacts.map {
            if (it.uid == natal.uid) it.copy(spirit = sp.copy(demonCharge = nextCharge)) else it
        }
        next = next.copy(artifacts = updated)
        return if (backlash) {
            next = next.copy(injured = true).withInnerDemonDelta(10)
            next to "战败之际，「${sp.name}」妖魂反噬心脉，引动旧伤与心魔！"
        } else {
            next to null
        }
    }
}
