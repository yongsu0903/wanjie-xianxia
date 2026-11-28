package com.donghan.wanjie.engine

/**
 * 种子化随机源。
 *
 * ## 为什么全工程只留这一个随机源
 *
 * 项目 CLAUDE.md 的教训：不收敛的随机源会让「同一次突破重试结果不同」——
 * 玩家重发一次请求，天劫就重掷一次；测试也写不成确定性断言。
 *
 * 所以约定：
 *   - 产品代码**只**通过本类取随机数，不直接碰 `kotlin.random.Random` / `Math.random()`
 *   - 种子由 [derive] 从「局号 + 回合 + 行动」算出，同样的输入得到同样的结果
 *
 * ## 算法
 *
 * SplitMix64：实现短、状态只有 64 位、分布质量足够好，且能整段存进存档
 * （[state] 可直接序列化，读档后随机序列无缝接续）。
 */
class Rng(seed: Long) {

    /** 当前内部状态。存档时保存它，读档后随机序列可以接续。 */
    var state: Long = seed
        private set

    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }

    /** [0.0, 1.0) 的均匀分布。取高 53 位，与 IEEE754 双精度尾数长度一致。 */
    fun nextDouble(): Double = (nextLong() ushr 11) * DOUBLE_UNIT

    /** [0, bound) 的均匀整数。bound <= 0 时返回 0。 */
    fun nextInt(bound: Int): Int {
        if (bound <= 0) return 0
        // 拒绝采样消除取模偏差（简单取模会让小余数略偏多）
        val limit = Long.MAX_VALUE - (Long.MAX_VALUE % bound)
        while (true) {
            val v = nextLong() ushr 1
            if (v < limit) return (v % bound).toInt()
        }
    }

    /** 按权重抽一个下标。[weights] 全为 0 或为空时返回 0。 */
    fun pickWeighted(weights: IntArray): Int {
        val total = weights.sum()
        if (total <= 0) return 0
        var r = nextDouble() * total
        var acc = 0.0
        for (i in weights.indices) {
            acc += weights[i]
            if (r < acc) return i
        }
        // 浮点累计误差的兜底：返回最后一个非零权重项
        return weights.indexOfLast { it > 0 }.coerceAtLeast(0)
    }

    companion object {
        private val GOLDEN_GAMMA = 0x9E3779B97F4A7C15uL.toLong()
        private val MIX_1 = 0xBF58476D1CE4E5B9uL.toLong()
        private val MIX_2 = 0x94D049BB133111EBuL.toLong()
        private const val DOUBLE_UNIT = 1.0 / (1L shl 53)

        /**
         * 从若干标签派生种子。
         *
         * 同样的 (局号, 回合, 行动) 必然得到同样的随机序列 —— 这是「可复现」的全部来源。
         * 用 FNV-1a 逐段混入，避免简单相加导致换序后撞种子。
         */
        fun derive(vararg parts: Any?): Long {
            var h = -0x340d631b7bdddcdbL // FNV-1a 64 位偏移基
            for (p in parts) {
                val s = p?.toString() ?: "\u0000null"
                for (c in s) {
                    h = h xor c.code.toLong()
                    h *= 0x100000001b3L
                }
                // 段分隔符：防止 ("ab","c") 与 ("a","bc") 撞成同一个种子
                h = h xor 0x1F
                h *= 0x100000001b3L
            }
            return h
        }
    }
}
