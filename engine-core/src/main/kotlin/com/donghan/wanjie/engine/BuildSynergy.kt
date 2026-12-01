package com.donghan.wanjie.engine

/**
 * 流派词条 Build 共鸣与临战三策略体系（纯 JVM Kotlin）。
 *
 * 将「道途 / 圆满功法 / 佩带与本命法宝 / 体况 / 洞府」编织为 5 条可叠加的流派羁绊：
 * 凑齐 2 件激活小共鸣，凑齐 3 件激活终极共鸣；并在斗法前通过「强攻 / 守御 / 险招」三策略克制兑现。
 */
object BuildSynergy {

    enum class Archetype(val id: String, val label: String, val bonus2: String, val bonus3: String) {
        SWORD_INTENT("sword_intent", "剑意凌霄", "斗法胜率+6% · 强攻缴获+30%", "越阶胜出免负伤"),
        TOXIC_ALCHEMY("toxic_alchemy", "以毒养丹", "丹毒40–79反增修得+10%", "丹毒转斗法胜率且胜后清毒-10"),
        IRON_BODY("iron_body", "铜骨镇岳", "负伤不降胜率 · 渡劫+4%", "败北损失减半 · 普通斗法免陨落"),
        BLOOD_DEMON("blood_demon", "燃寿魔道", "闭关修得+15%", "心魔≥40额外增斗法胜率+8%"),
        ASTRAL_VEIN("astral_vein", "星穹灵脉", "打坐顿悟率翻倍(24%)", "破境返还15%下一境修为底蕴"),
    }

    /** 临战三策略（强攻克守御、守御克险招、险招克强攻）。 */
    enum class CombatStance(val id: String, val label: String, val desc: String, val winBonus: Double) {
        AGGRESSIVE("aggressive", "强攻压制", "胜率+6%、缴获+25%，负伤率+15%（克守御）", 0.06),
        DEFENSIVE("defensive", "守御待机", "负伤率-20%、败损减半，胜率-4%（克险招）", -0.04),
        GAMBIT("gambit", "搏命险招", "越阶胜率+12%、胜出双倍收益，败必重伤（克强攻）", 0.08),
    }

    fun stanceOf(id: String?): CombatStance =
        CombatStance.entries.firstOrNull { it.id == id } ?: CombatStance.AGGRESSIVE

    data class ActiveBuild(
        val counts: Map<Archetype, Int>,
        val active: List<Pair<Archetype, Int>>,
    ) {
        fun tierOf(a: Archetype): Int = (counts[a] ?: 0).coerceAtMost(3)
        fun has2(a: Archetype): Boolean = tierOf(a) >= 2
        fun has3(a: Archetype): Boolean = tierOf(a) >= 3
        val winBonus: Double
            get() = (if (has2(Archetype.SWORD_INTENT)) 0.06 else 0.0) +
                (if (has3(Archetype.TOXIC_ALCHEMY)) 0.04 else 0.0)

        fun summaryLabel(): String =
            if (active.isEmpty()) "尚未成型" else active.joinToString(" · ") { "${it.first.label}(${it.second}/3)" }
    }

    private val SWORD_ARTS = setOf("sword_xuantie", "sword_zhaoye", "swordbox_baina", "jade_tingshuang")
    private val DEMON_ARTS = setOf("banner_shougu", "blade_liaoyuan")

    /** 确定性计算当前角色的流派词条激活态。 */
    fun evaluate(state: RunState): ActiveBuild {
        val counts = mutableMapOf<Archetype, Int>()
        fun add(a: Archetype, n: Int = 1) {
            counts[a] = (counts[a] ?: 0) + n
        }

        val eq = state.equippedArtifact()
        val mainId = state.effectiveMainTechnique()
        val mainMaxed = mainId.isNotEmpty() && state.techLevel(mainId) >= 3

        // 1. 剑意凌霄
        if (state.pathToken == "sword") add(Archetype.SWORD_INTENT)
        if (eq != null && eq.catalogId in SWORD_ARTS && eq.runes >= 3) add(Archetype.SWORD_INTENT)
        if (eq != null && eq.natal && eq.catalogId in SWORD_ARTS) add(Archetype.SWORD_INTENT)
        if (state.pathToken == "sword" && mainMaxed) add(Archetype.SWORD_INTENT)

        // 2. 以毒养丹
        if (state.pathToken == "pill") add(Archetype.TOXIC_ALCHEMY)
        if (eq != null && eq.catalogId == "cauldron_tripod" && eq.runes >= 2) add(Archetype.TOXIC_ALCHEMY)
        if (state.pillToxicity in 40..79) add(Archetype.TOXIC_ALCHEMY)
        if (state.furnaceLevel >= 3) add(Archetype.TOXIC_ALCHEMY)

        // 3. 铜骨镇岳
        if (state.pathToken == "body") add(Archetype.IRON_BODY)
        if (eq != null && eq.catalogId == "mirror_huxin" && eq.runes >= 2) add(Archetype.IRON_BODY)
        if ("scroll_guixi" in state.techniques) add(Archetype.IRON_BODY)
        if (state.pathToken == "body" && mainMaxed) add(Archetype.IRON_BODY)

        // 4. 燃寿魔道
        if (state.pathToken == "demon" || state.pathToken == "evil") add(Archetype.BLOOD_DEMON)
        if (eq != null && eq.catalogId in DEMON_ARTS && eq.runes >= 2) add(Archetype.BLOOD_DEMON)
        if (state.innerDemon >= 40) add(Archetype.BLOOD_DEMON)

        // 5. 星穹灵脉
        if (state.pathToken == "spirit") add(Archetype.ASTRAL_VEIN)
        if (eq != null && eq.catalogId == "jade_peizhu" && eq.runes >= 2) add(Archetype.ASTRAL_VEIN)
        if (state.caveLevel >= 4) add(Archetype.ASTRAL_VEIN)
        if (state.rootGrade <= 1) add(Archetype.ASTRAL_VEIN)

        val active = counts.entries
            .filter { it.value >= 2 }
            .sortedByDescending { it.value }
            .map { it.key to it.value.coerceAtMost(3) }
        return ActiveBuild(counts = counts, active = active)
    }

    /** 策略克制判定：返回我方胜率修正（+0.06 克制 / -0.05 被克 / 0.0 同招）。 */
    fun stanceCounterDelta(ours: CombatStance, enemy: CombatStance): Double = when {
        ours == CombatStance.AGGRESSIVE && enemy == CombatStance.DEFENSIVE -> 0.06
        ours == CombatStance.DEFENSIVE && enemy == CombatStance.GAMBIT -> 0.06
        ours == CombatStance.GAMBIT && enemy == CombatStance.AGGRESSIVE -> 0.06
        ours == enemy -> 0.0
        else -> -0.05
    }
}
