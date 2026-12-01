package com.donghan.wanjie.engine

/**
 * 战斗结算 —— 模型讲发生了什么，引擎算这一战要付多少。
 *
 * ## 为什么这样分工
 *
 * 完全交给模型：它说「你一剑斩了化神老怪」，玩家练气一层就赢了，
 * 世界没有重量。
 *
 * 完全交给引擎：一次战斗要额外调一次模型才知道怎么打，成本翻倍。
 *
 * 折中：模型给 `{敌人, 敌方境界, 结果}`，**引擎按境界差算代价**。
 * 故事是模型写的，账是引擎记的 —— 与「数值权威在引擎」的口径一致。
 *
 * ## 代价怎么算
 *
 * | 情形 | 修为 | 灵石 | 受伤 | 死亡 |
 * |---|---|---|---|---|
 * | 打赢比自己弱的 | +小 | +中 | 低 | 否 |
 * | 打赢平级 | +中 | +中 | 中 | 极低 |
 * | 打赢比自己强（越阶） | +大 | +大 | **高** | 有 |
 * | 打输 | −三成 | −三成 | 高 | 按差距（敌强则险） |
 *
 * 「越阶赢」收益最大但代价也最大 —— 这是修仙的爽点，不是白给的。
 */
object Combat {

    /** 模型给的一份战斗描述。 */
    data class Report(
        /** 对手称呼，如「背刀汉子」。 */
        val enemy: String = "",
        /** 敌方境界（0=练气 … 9=仙人）。模型估的，引擎会夹。 */
        val enemyRealm: Int = 0,
        /** win / lose / fought / flee / none */
        val outcome: String = "none",
    ) {
        val fought: Boolean get() = outcome == "win" || outcome == "lose" || outcome == "fought"
    }

    /**
     * 计算玩家对阵指定境界对手的引擎胜率（单一事实源，供 [arbitrateOutcome] 与 [powerAnchor] 共用）。
     */
    fun winChanceFor(
        state: RunState,
        enemyRealm: Int,
        stance: BuildSynergy.CombatStance = BuildSynergy.stanceOf(state.combatStance),
        enemyStance: BuildSynergy.CombatStance? = null,
    ): Double {
        val enemyTier = enemyRealm.coerceIn(0, RealmCatalog.maxTier)
        val gap = (state.tier - enemyTier).coerceIn(-MAX_TIER_GAP, MAX_TIER_GAP)
        val profile = ActionResolver.combatProfile(state)
        val build = BuildSynergy.evaluate(state)

        val swordBonus = if (build.has2(BuildSynergy.Archetype.SWORD_INTENT)) 0.06 else 0.0
        val toxicBonus = if (build.has3(BuildSynergy.Archetype.TOXIC_ALCHEMY)) (state.pillToxicity / 10) * 0.015 else 0.0
        val demonBonus = if (build.has3(BuildSynergy.Archetype.BLOOD_DEMON) && state.innerDemon >= 40) 0.08 else 0.0
        val injuryPen = if (state.injured && !build.has2(BuildSynergy.Archetype.IRON_BODY)) 0.12 else 0.0
        val stanceMod = when (stance) {
            BuildSynergy.CombatStance.AGGRESSIVE -> 0.06
            BuildSynergy.CombatStance.DEFENSIVE -> -0.04
            BuildSynergy.CombatStance.GAMBIT -> if (gap < 0) 0.12 else 0.0
        }
        val counterMod = if (enemyStance != null) BuildSynergy.stanceCounterDelta(stance, enemyStance) else 0.0

        return (
            0.55 +
                gap * 0.16 +
                profile.hurtReducePct * 0.004 +
                (profile.lootMultiplier - 1.0) * 0.12 +
                swordBonus +
                toxicBonus +
                demonBonus +
                stanceMod +
                counterMod -
                injuryPen -
                (if (state.pillToxicity >= 80) 0.08 else 0.0)
            ).coerceIn(0.08, 0.95)
    }

    /**
     * 给 [AiTurn.turnPrompt] 注入的战力尺度锚点，让模型按引擎真实实力写交锋，不致出现「练气秒杀金丹」的文账割裂。
     */
    fun powerAnchor(state: RunState): String {
        val samePct = Math.round(winChanceFor(state, state.tier) * 100)
        val higherTier = (state.tier + 1).coerceAtMost(RealmCatalog.maxTier)
        val higherPct = Math.round(winChanceFor(state, higherTier) * 100)
        val higherName = RealmCatalog.nameOf(higherTier)
        val stance = when {
            samePct >= 70 -> "同阶占优"
            samePct >= 50 -> "同阶势均"
            else -> "体况受制、同阶吃紧"
        }
        return if (higherTier > state.tier) {
            "同阶（${RealmCatalog.nameOf(state.tier)}）胜算约 $samePct%（$stance）；越一阶战${higherName}胜算约 $higherPct%"
        } else {
            "同阶（${RealmCatalog.nameOf(state.tier)}）胜算约 $samePct%（$stance）"
        }
    }

    /**
     * 引擎裁定战斗胜负（当模型交回 `outcome = "fought"` 时由引擎按境界差与装备掷骰定死输赢）。
     *
     * 已有显式 `"win"` / `"lose"` 保持原样，不破坏既有单测契约。
     */
    fun arbitrateOutcome(state: RunState, report: Report, rng: Rng): Report {
        if (report.outcome != "fought") return report
        val winChance = winChanceFor(state, report.enemyRealm)
        val won = rng.nextDouble() < winChance
        return report.copy(outcome = if (won) "win" else "lose")
    }

    /** 一次战斗对状态的影响。 */
    data class Consequence(
        val qiDelta: Int = 0,
        val stonesDelta: Int = 0,
        /** 是否受伤（叙事用，也影响描述）。 */
        val hurt: Boolean = false,
        /** 引擎判定死亡。 */
        val death: Boolean = false,
        /** 给玩家看的一行账。 */
        val summary: String = "",
    )

    /** 境界差上限：模型不该让练气一层去打渡劫老怪。 */
    private const val MAX_TIER_GAP = 4

    /**
     * 结算一场战斗。
     *
     * 纯函数，全部随机走传入的 [rng]，可复现。
     */
    fun resolve(state: RunState, report: Report, rng: Rng): Consequence {
        if (!report.fought) return Consequence()
        if (state.dead) return Consequence()

        val enemyTier = report.enemyRealm.coerceIn(0, RealmCatalog.maxTier)
        // gap > 0 表示对手比玩家境界高；gap < 0 表示对手比玩家弱
        val gap = (enemyTier - state.tier).coerceIn(-MAX_TIER_GAP, MAX_TIER_GAP)
        val won = report.outcome == "win"
        val enemyName = report.enemy.ifBlank { "对手" }
        val profile = ActionResolver.combatProfile(state)

        return if (won) {
            // 越阶 = 打赢比自己**境界更高**的对手。gap > 0 才是越阶。
            // （原来写成 gap < 0，结果打弱的反而拿越阶奖励 —— 测试抓出来的。）
            val overpowered = gap > 0
            val qiGain = if (overpowered) (state.breakthroughCost * 0.18).toInt() else
                (state.breakthroughCost * 0.06).toInt()
            val baseStones = if (overpowered) 40 + rng.nextInt(60) else 10 + rng.nextInt(30)
            val stance = BuildSynergy.stanceOf(state.combatStance)
            val build = BuildSynergy.evaluate(state)
            val stanceLoot = when (stance) {
                BuildSynergy.CombatStance.AGGRESSIVE -> if (build.has2(BuildSynergy.Archetype.SWORD_INTENT)) 1.55 else 1.25
                BuildSynergy.CombatStance.GAMBIT -> 1.80
                else -> 1.0
            }
            val stones = (baseStones * profile.lootMultiplier * stanceLoot * CelestialTide.currentOf(state).lootMult)
                .toInt().coerceAtLeast(1)

            // 受伤概率：越阶 55%，平级 20%，打弱的 5%（受法宝与功法护体减免）
            val baseHurtChance = when {
                overpowered -> 55
                gap == 0 -> 20
                else -> 5
            }
            val hurtChance = (baseHurtChance - profile.hurtReducePct).coerceAtLeast(0)
            val hurt = rng.nextInt(100) < hurtChance

            // 死亡：只有越阶赢且差距 >= 3 时才有，且很低
            val baseDieChance = if (overpowered && gap >= 3) 6 else 0
            val dieChance = (baseDieChance - profile.deathReducePct).coerceAtLeast(0)
            val death = rng.nextInt(100) < dieChance

            Consequence(
                qiDelta = qiGain,
                stonesDelta = stones,
                hurt = hurt,
                death = death,
                summary = buildString {
                    append("胜$enemyName：修为 +$qiGain，灵石 +$stones")
                    if (profile.label.isNotEmpty()) append("（${profile.label}助阵）")
                    if (hurt) append("，负伤")
                    if (death) append("，伤重不治")
                },
            )
        } else {
            // 打输：修为与灵石各掉三成（法宝护体可减轻部分损失）；对手境界越高越容易陨落
            val lossRate = (0.3 * (1.0 - profile.lossReduceRatio)).coerceIn(0.15, 0.30)
            val qiLoss = (state.qi * lossRate).toInt()
            val stoneLoss = (state.spiritStones * lossRate).toInt()
            // gap = enemyTier - state.tier：gap >= 3 为高 3 境以上强敌，gap >= 1 为高 1–2 境对手
            val baseDieChance = when {
                gap >= 3 -> 22
                gap >= 1 -> 10
                else -> 4
            }
            val iron3 = BuildSynergy.evaluate(state).has3(BuildSynergy.Archetype.IRON_BODY)
            val dieChance = if (iron3) 0 else (baseDieChance - profile.deathReducePct).coerceAtLeast(1)
            val death = dieChance > 0 && rng.nextInt(100) < dieChance

            Consequence(
                qiDelta = -qiLoss,
                stonesDelta = -stoneLoss,
                hurt = true,
                death = death,
                summary = buildString {
                    append("负于$enemyName：修为 −$qiLoss，灵石 −$stoneLoss")
                    if (profile.label.isNotEmpty()) append("（${profile.label}护体）")
                    if (death) append("，当场殒命")
                },
            )
        }
    }

    /** 把结算结果落到状态上。修为仍夹在 0..突破价。 */
    fun apply(state: RunState, c: Consequence): RunState {
        if (state.dead) return state
        // 回合数不在这里加 —— AiTurn.apply 已经加过一次
        var next = state.copy(
            qi = (state.qi + c.qiDelta).coerceIn(0, state.breakthroughCost),
            spiritStones = (state.spiritStones + c.stonesDelta).coerceAtLeast(0),
            injured = state.injured || c.hurt,
        ).withSyncedSublevel()
        val lifespanEnded = Lifespan.isDead(next.elapsedDays, next.tier, next.bonusLifespanDays)
        if (c.death && !lifespanEnded && next.hasAvatar) {
            // 炼虚身外化身替死：化身碎裂，本体带伤脱险
            next = next.copy(hasAvatar = false, injured = true)
        } else if (c.death || lifespanEnded) {
            next = next.copy(dead = true)
        }
        return next
    }
}
