package com.donghan.wanjie.engine

/**
 * 境界目录。
 *
 * tier 是全局唯一的境界序号（0 起），[Lifespan.CAP_BY_TIER] 与之同序对应 ——
 * 两张表必须一起改，[SelfCheck] 里有断言守住这条。
 */
object RealmCatalog {

    /** 每个大境界内的小层数。 */
    const val SUBLEVELS_PER_TIER = 3

    val NAMES = arrayOf(
        "练气", "筑基", "金丹", "元婴", "化神", "炼虚", "合体", "大乘", "渡劫", "仙人",
    )

    /** 小层的汉名（一至三层）。 */
    val SUBLEVEL_NAMES = arrayOf("一层", "二层", "三层")

    fun nameOf(tier: Int): String = NAMES[tier.coerceIn(0, NAMES.lastIndex)]

    /** 「筑基三层」这样的完整称呼。 */
    fun fullNameOf(tier: Int, sublevel: Int): String {
        val t = tier.coerceIn(0, NAMES.lastIndex)
        val s = sublevel.coerceIn(0, SUBLEVELS_PER_TIER - 1)
        return NAMES[t] + SUBLEVEL_NAMES[s]
    }

    val maxTier: Int get() = NAMES.lastIndex

    /**
     * 突破到下一境界需要累积的修为。
     *
     * 线性 ×1.9 递增（实测比指数曲线更好调：前中期不至于太快，后期不至于卡死）。
     * 练气 100 → 筑基 190 → 金丹 361 → … → 仙人前一级约 100×1.9^8 ≈ 16983。
     */
    fun breakthroughCost(fromTier: Int): Int {
        val t = fromTier.coerceIn(0, NAMES.lastIndex)
        return (100 * Math.pow(1.9, t.toDouble())).toInt()
    }

    /**
     * 突破的基础成功率。
     *
     * 境界越高越难，但有下限 —— 否则后期会变成纯粹拼运气，玩家体验很差。
     */
    fun baseSuccessRate(fromTier: Int): Double {
        val t = fromTier.coerceIn(0, NAMES.lastIndex)
        return (0.92 - t * 0.06).coerceAtLeast(0.35)
    }

    /** 按当前境界修为完成度推算小层（0=一层，1=二层，2=三层）。 */
    fun sublevelForProgress(qi: Int, tier: Int): Int {
        val cost = breakthroughCost(tier)
        if (cost <= 0) return SUBLEVELS_PER_TIER - 1
        val ratio = qi.toDouble() / cost
        return when {
            ratio >= 2.0 / 3.0 -> 2
            ratio >= 1.0 / 3.0 -> 1
            else -> 0
        }
    }
}
