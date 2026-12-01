package com.donghan.wanjie.engine

/**
 * 十年天象灵潮（契合 world/01_灵气从何而来.md & 04_四时与天象.md）。
 *
 * 每过 10 年（3650 天）按局号与十年序号确定性轮换一次全九州天象，
 * 联动修炼效率、坊市物价、渡劫烈度与战斗/悬赏收益。
 */
object CelestialTide {

    const val DAYS_PER_TIDE = 10 * Lifespan.DAYS_PER_YEAR

    enum class Tide(
        val id: String,
        val label: String,
        val desc: String,
        val qiMult: Double,
        val tradeMult: Double,
        val tribulationDelta: Double,
        val lootMult: Double,
        val bountyMult: Double,
    ) {
        SPIRIT_SURGE(
            id = "surge",
            label = "灵潮盛世",
            desc = "天外灵气倾泻，闭关修得大增，坊市灵材充盈略廉。",
            qiMult = 1.25,
            tradeMult = 0.90,
            tribulationDelta = 0.0,
            lootMult = 1.00,
            bountyMult = 1.00,
        ),
        SPIRIT_DROUGHT(
            id = "drought",
            label = "末法灵枯",
            desc = "地脉干涸，吐纳迟滞，然灵材丹药奇货可居。",
            qiMult = 0.80,
            tradeMult = 1.35,
            tribulationDelta = 0.0,
            lootMult = 1.05,
            bountyMult = 1.15,
        ),
        THUNDER_SEASON(
            id = "thunder",
            label = "秋末劫季",
            desc = "天威垂压，渡劫更险，破境成功则道基更稳、缴获丰厚。",
            qiMult = 1.05,
            tradeMult = 1.00,
            tribulationDelta = -0.08,
            lootMult = 1.30,
            bountyMult = 1.10,
        ),
        RIFT_OMEN(
            id = "rift",
            label = "天外裂缝",
            desc = "北渊魔气外泄，宗门悬赏暴涨，妖魔横行、机缘凶险并存。",
            qiMult = 1.00,
            tradeMult = 1.15,
            tribulationDelta = -0.04,
            lootMult = 1.45,
            bountyMult = 1.50,
        ),
    }

    /** 根据局号与当前已流逝天数确定性算出当前天象（零存档迁移成本）。 */
    fun currentOf(state: RunState): Tide = currentOf(state.gameId, state.elapsedDays)

    fun currentOf(gameId: String, elapsedDays: Int): Tide {
        val decade = (elapsedDays / DAYS_PER_TIDE).coerceAtLeast(0)
        if (decade == 0) return Tide.SPIRIT_SURGE
        val rng = Rng(Rng.derive(gameId, "celestial_tide", decade))
        val entries = Tide.entries
        return entries[rng.nextInt(entries.size)]
    }

    /** 距下次天象轮换还剩多少年（至少 1 年显示）。 */
    fun yearsUntilNext(elapsedDays: Int): Int {
        val remDays = DAYS_PER_TIDE - (elapsedDays % DAYS_PER_TIDE)
        return ((remDays + Lifespan.DAYS_PER_YEAR - 1) / Lifespan.DAYS_PER_YEAR).coerceAtLeast(1)
    }
}
