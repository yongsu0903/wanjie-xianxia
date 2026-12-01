package com.donghan.wanjie.engine

/**
 * 寿元与时间推进。
 *
 * ## 为什么单独一个文件
 *
 * 用户点名这轮最难的一点：「时间推进方式反而会很模糊，怎么让引擎拿捏时间流逝是一个很困难的点」。
 *
 * 难点在于**三件事必须各自独立**，混在一起写就一定会失控：
 *
 * | | 取决于 | 变化时机 |
 * |---|---|---|
 * | [lifespanMax] 上限 | 境界 | 突破时提高 |
 * | [age] 已用寿命 | 行动累计耗时 | 每次行动 |
 * | [elapsedDays] 总流逝 | 行动累计耗时 | 每次行动 |
 *
 * 如果只用一个「剩余寿元」字段、每次行动都减，那么「闭关三年」在前期就是
 * 「扣掉生命的一个零头」、在后期是「扣掉大半条命」——两条曲线绑死了没法调参。
 *
 * 拆开之后：
 *   - 境界决定上限（练气 120 → 筑基 200 → 金丹 300 …）
 *   - 行动耗时决定消耗（打坐一夜 = 1 天，闭关突破 = 3~10 年）
 *   - 突破成功时上限提高，**剩余寿元随之回补** —— 这就是「延寿」的手感
 *
 * ## 单位约定
 *
 * 内部**一律用「天」**做时间单位。年是显示层的事。
 * 用「年」做单位会把「打坐一夜」这种短行动抹成 0，前期完全没有时间流逝的实感。
 */
object Lifespan {

    /** 一年按 365 天记（不做闰年，简化且与显示一致）。 */
    const val DAYS_PER_YEAR = 365

    /** 一个月按 30 天记。显示「第 X 年 · 三月」时用它换算。 */
    const val DAYS_PER_MONTH = 30

    /** 各境界的寿元上限（年）。下标与 [RealmCatalog] 的 tier 对应。 */
    val CAP_BY_TIER = intArrayOf(
        120, // 0 练气
        200, // 1 筑基
        300, // 2 金丹
        500, // 3 元婴
        800, // 4 化神
        1200, // 5 炼虚
        1800, // 6 合体
        2600, // 7 大乘
        3500, // 8 渡劫
        5000, // 9 仙人
    )

    /** 某境界的寿元上限（天）。 */
    fun capDaysFor(tier: Int): Int {
        val t = tier.coerceIn(0, CAP_BY_TIER.lastIndex)
        return CAP_BY_TIER[t] * DAYS_PER_YEAR
    }

    /**
     * 把「已流逝天数」换算成岁数。
     *
     * 入道时已有 [startAgeYears] 岁（凡人起步，不是 0 岁）。
     */
    fun ageYears(elapsedDays: Int, startAgeYears: Int): Int =
        startAgeYears + elapsedDays / DAYS_PER_YEAR

    /**
     * 剩余寿元（天）。可为负 —— 调用方用 [isDead] 判断坐化。
     *
     * ⚠ 只扣**入道之后**流逝的那些年。
     *   这里最初写成 `cap - ageYears * DAYS_PER_YEAR`，减掉的是含入道年龄的**全部岁数**，
     *   于是练气期过 10 年算出「剩 34310 天」（约 94 年）而不是 110 年 ——
     *   凭空少了 16 年。更糟的是它和 [RunState.lifespanLeftDays] 算法不一致，
     *   同一件事两处实现、两处结果，界面上和判定上会各说各话。
     *   现在两处都只减「已流逝天数」。
     *
     * 参数里**没有** startAgeYears：入道年龄只影响「显示为几岁」，不影响还能活多久。
     * 留一个不起作用的参数，会让调用方以为它在起作用。
     */
    fun remainingDays(elapsedDays: Int, tier: Int, bonusDays: Int = 0): Int =
        capDaysFor(tier) + bonusDays - elapsedDays

    fun isDead(elapsedDays: Int, tier: Int, bonusDays: Int = 0): Boolean =
        remainingDays(elapsedDays, tier, bonusDays) <= 0

    /**
     * 突破成功后的延寿回补量（天）。
     *
     * 返回**上限的提升量**。突破时把这部分直接加到已流逝天数上「抵掉」——
     * 等价于剩余寿元凭空多出这么多，但保持了「已流逝天数只增不减」这个不变量
     * （只有一个方向变化的量才好推理）。
     */
    fun breakthroughExtensionDays(fromTier: Int, toTier: Int): Int =
        (capDaysFor(toTier) - capDaysFor(fromTier)).coerceAtLeast(0)

    /** 出生年龄：凡人入道通常在十六七岁。 */
    const val DEFAULT_START_AGE = 16

    // ── 时间的显示换算 ────────────────────────────────────────────────
    // 内部只有「已流逝天数」一个量。年/月/日都是它的派生物，不单独存 ——
    // 存三份互相推导的字段迟早会不一致。

    fun yearOf(elapsedDays: Int, startAgeYears: Int = DEFAULT_START_AGE): Int =
        startAgeYears + elapsedDays / DAYS_PER_YEAR

    /** 一年中的第几天（0 起）。 */
    fun dayOfYear(elapsedDays: Int): Int = elapsedDays % DAYS_PER_YEAR

    /** 月（1–12）。按 30 天一个月折算，一年 365 天时最后一个月略长，可接受。 */
    fun monthOf(elapsedDays: Int): Int = (dayOfYear(elapsedDays) / DAYS_PER_MONTH + 1).coerceIn(1, 12)

    fun dayOfMonth(elapsedDays: Int): Int = (dayOfYear(elapsedDays) % DAYS_PER_MONTH) + 1

    /** 汉字的月名，供顶栏显示「第 12 年 · 三月」。 */
    private val MONTH_NAMES = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )

    fun monthName(month: Int): String = MONTH_NAMES[(month - 1).coerceIn(0, 11)]

    // ── 行动耗时的口径 ────────────────────────────────────────────────
    // 这里只放**引擎裁定**的耗时。具体行动表在 ActionResolver。

    const val DAYS_HALF_MONTH = 15
    const val DAYS_ONE_MONTH = 30
    const val DAYS_SEASON = 90
    const val DAYS_HALF_YEAR = 182
    const val DAYS_ONE_YEAR = 365

    /**
     * 按境界缩放闭关耗时。
     *
     * 设计约束：**闭关耗时占寿元上限的比例必须随境界递减**。
     * 否则越练越亏，玩家会觉得修行到后期没有意义。
     *
     * 第一版写的是「每境界 ×1.6」，实测反而是反的 ——
     * 上限增幅从 1.67 一路降到 1.43，而耗时按 1.6 稳定上涨，
     * 结果占比从 0.83% 涨到 1.37%（后段比前段更亏 65%）。
     *
     * 现在改成「上限 × 基准比例」，比例本身按 [RETREAT_RATIO_DECAY] 衰减：
     *
     *   练气  上限 120年 · 闭关  1.0年 · 占比 0.85%
     *   金丹  上限 300年 · 闭关  2.2年 · 占比 0.74%
     *   大乘  上限2600年 · 闭关 13.3年 · 占比 0.51%
     *   仙人  上限5000年 · 闭关 22.1年 · 占比 0.44%
     *
     * 时长有成长感（1 年 → 22 年），占比单调递减，两头都站得住。
     */
    fun retreatDaysFor(tier: Int, ratioScale: Double = 1.0): Int {
        val t = tier.coerceIn(0, CAP_BY_TIER.lastIndex)
        val ratio = RETREAT_BASE_RATIO * Math.pow(RETREAT_RATIO_DECAY, t.toDouble())
        return (capDaysFor(t) * ratio * ratioScale).toInt().coerceAtLeast(1)
    }

    /** 练气期闭关耗时占寿元上限的比例（1 年 / 120 年 ≈ 0.83%）。 */
    private const val RETREAT_BASE_RATIO = 0.0085

    /** 每提升一个境界，闭关占比衰减为上一档的 0.93 倍。 */
    private const val RETREAT_RATIO_DECAY = 0.93
}
