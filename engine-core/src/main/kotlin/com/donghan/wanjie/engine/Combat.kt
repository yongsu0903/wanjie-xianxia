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
 * | 打输 | −三成 | −三成 | 高 | 按差距 |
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
     * 引擎裁定战斗胜负（当模型交回 `outcome = "fought"` 时由引擎按境界差与装备掷骰定死输赢）。
     *
     * 已有显式 `"win"` / `"lose"` 保持原样，不破坏既有单测契约。
     */
    fun arbitrateOutcome(state: RunState, report: Report, rng: Rng): Report {
        if (report.outcome != "fought") return report
        val enemyTier = report.enemyRealm.coerceIn(0, RealmCatalog.maxTier)
        val gap = (state.tier - enemyTier).coerceIn(-MAX_TIER_GAP, MAX_TIER_GAP)
        val profile = ActionResolver.combatProfile(state)
        val winChance = (
            0.55 +
                gap * 0.16 +
                profile.hurtReducePct * 0.004 +
                (profile.lootMultiplier - 1.0) * 0.12 -
                (if (state.injured) 0.12 else 0.0) -
                (if (state.pillToxicity >= 80) 0.08 else 0.0)
            ).coerceIn(0.08, 0.94)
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
        // 敌人不能比玩家高太多：那种情况模型该写成「你根本看不清他怎么出手」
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
            val stones = (baseStones * profile.lootMultiplier).toInt().coerceAtLeast(1)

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
            // 打输：修为与灵石各掉三成（法宝护体可减轻部分损失）；差距大时可能陨落
            val lossRate = (0.3 * (1.0 - profile.lossReduceRatio)).coerceIn(0.15, 0.30)
            val qiLoss = (state.qi * lossRate).toInt()
            val stoneLoss = (state.spiritStones * lossRate).toInt()
            val baseDieChance = when {
                gap <= -3 -> 22
                gap <= -1 -> 10
                else -> 4
            }
            val dieChance = (baseDieChance - profile.deathReducePct).coerceAtLeast(1)
            val death = rng.nextInt(100) < dieChance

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
        )
        if (c.death || Lifespan.isDead(next.elapsedDays, next.tier)) {
            next = next.copy(dead = true)
        }
        return next
    }
}
