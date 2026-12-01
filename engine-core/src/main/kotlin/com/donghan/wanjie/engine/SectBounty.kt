package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 宗门悬赏榜（每半年按宗门性格刷新 3 张悬赏令，打破只能干捐灵石的单一贡献循环）。
 */
object SectBounty {

    @Serializable
    data class Bounty(
        val id: String,
        val title: String,
        val desc: String,
        /** "deliver"（上交材料）或 "hunt"（清剿斗法） */
        val kind: String,
        val reqItemId: String = "",
        val reqItemCount: Int = 0,
        val dangerDelta: Int = 0,
        val rewardContribution: Int,
        val rewardStones: Int,
        val done: Boolean = false,
    )

    const val REFRESH_DAYS = 180

    fun generateFor(state: RunState): List<Bounty> {
        val sect = state.sect ?: return emptyList()
        val cycle = state.elapsedDays / REFRESH_DAYS
        val tide = CelestialTide.currentOf(state)
        val bMult = tide.bountyMult
        fun sc(v: Int) = (v * bMult).toInt().coerceAtLeast(1)

        val first = when (sect.id) {
            "chixiao" -> Bounty(
                "b_${cycle}_1", "丹房急征灵草", "赤霄丹堂火候紧，急需灵草×2 应急。",
                kind = "deliver", reqItemId = "lingcao", reqItemCount = 2,
                rewardContribution = sc(8), rewardStones = sc(32),
            )
            "tianzhu", "qingming" -> Bounty(
                "b_${cycle}_1", "缴获荒山妖骨", "上交妖兽骨×1 证实战功。",
                kind = "deliver", reqItemId = "shougu", reqItemCount = 1,
                rewardContribution = sc(10), rewardStones = sc(38),
            )
            else -> Bounty(
                "b_${cycle}_1", "库房补铸玄铁", "山门护阵修缮，征调玄铁×1。",
                kind = "deliver", reqItemId = "xuantie", reqItemCount = 1,
                rewardContribution = sc(9), rewardStones = sc(35),
            )
        }
        val second = Bounty(
            "b_${cycle}_2", "巡查外围灵脉", "清剿骚扰灵矿的同阶妖修，可带回战利。",
            kind = "hunt", dangerDelta = 0,
            rewardContribution = sc(14), rewardStones = sc(45 + state.tier * 15),
        )
        val third = Bounty(
            "b_${cycle}_3", "截杀悬赏强敌", "缉拿高半筹的叛逃散修，凶险但赏格极厚。",
            kind = "hunt", dangerDelta = 1,
            rewardContribution = sc(24), rewardStones = sc(85 + state.tier * 25),
        )
        return listOf(first, second, third)
    }

    /** 半年周期自动刷新悬赏榜（纯函数，不覆盖当期已完成状态）。 */
    fun sync(state: RunState): RunState {
        if (state.sect == null || state.dead) return state
        val cycle = state.elapsedDays / REFRESH_DAYS
        if (state.bounties.isNotEmpty() && state.bountyCycle == cycle) return state
        return state.copy(bounties = generateFor(state), bountyCycle = cycle)
    }
}
