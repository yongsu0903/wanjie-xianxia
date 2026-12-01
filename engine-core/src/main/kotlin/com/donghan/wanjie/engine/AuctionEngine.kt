package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 拍卖会「三轮举牌 / 暗标竞价 + 散场截杀」纯引擎。
 *
 * - 每期可开启一场 3 轮压轴珍宝竞拍，系统模拟宗门托儿抬价；
 * - 拍下重宝离场时按宝物价值触发「散场截杀」抉择（雇护卫 / 乔装绕道 / 正面反杀）。
 */
object AuctionEngine {

    @Serializable
    data class AuctionState(
        val lotId: String,
        val lotName: String,
        val lotDesc: String,
        val rewardItemId: String,
        val rewardCount: Int,
        val basePrice: Int,
        val currentBid: Int,
        val round: Int = 1,
        val maxRounds: Int = 3,
        val highestIsPlayer: Boolean = false,
        val wonPendingAmbush: Boolean = false,
        val ambushRisk: Int = 0,
        val log: List<String> = emptyList(),
    )

    private data class LotSpec(
        val id: String,
        val name: String,
        val desc: String,
        val rewardItemId: String,
        val rewardCount: Int,
        val basePrice: Int,
        val ambushRisk: Int,
    )

    private val LOTS = listOf(
        LotSpec("ancient_scrolls", "古修残经匣", "内藏三卷上古功法残卷，字迹犹带剑意。", "canjuan", 3, 180, 45),
        LotSpec("longevity_box", "玄玉续命盒", "封存延寿灵丹一枚，最惹寿元将尽的老怪眼红。", "xuming_dan", 1, 260, 70),
        LotSpec("breakthrough_elixirs", "紫霄破障双丹", "两枚上阶破障丹，冲关筑基/金丹之利器。", "pozhang_dan", 2, 220, 55),
        LotSpec("celestial_iron", "星陨玄铁母胚", "五块星陨玄铁，炼制高阶本命法宝的上等坯料。", "xuantie", 5, 160, 40),
    )

    data class StepOutcome(
        val state: RunState,
        val message: String,
    )

    fun start(state: RunState): StepOutcome {
        if (state.dead) return StepOutcome(state, "斯人已逝，无法入场竞拍。")
        if (state.activeAuction != null) return StepOutcome(state, "你正在拍卖场中，请先完成当前竞拍或散场处置。")
        val rng = Rng(state.rngState)
        val lot = LOTS[rng.nextInt(LOTS.size)]
        val tidePrice = CelestialTide.currentOf(state).tradeMult
        val tierScale = 1.0 + state.tier * 0.25
        val price = (lot.basePrice * tidePrice * tierScale).toInt().coerceAtLeast(80)
        val auction = AuctionState(
            lotId = lot.id,
            lotName = lot.name,
            lotDesc = lot.desc,
            rewardItemId = lot.rewardItemId,
            rewardCount = lot.rewardCount,
            basePrice = price,
            currentBid = price,
            round = 1,
            maxRounds = 3,
            highestIsPlayer = false,
            wonPendingAmbush = false,
            ambushRisk = lot.ambushRisk,
            log = listOf("压轴珍宝「${lot.name}」登台，起拍价 $price 灵石。"),
        )
        return StepOutcome(
            state.copy(activeAuction = auction, rngState = rng.state),
            "步入万宝拍卖场：今日压轴「${lot.name}」，起拍价 $price 灵石（共 3 轮）。",
        )
    }

    /**
     * 竞价操作：[mode] = `raise`（加价 +15%）、`sealed`（暗标镇场 +35%）、`withdraw`（退出离场）。
     */
    fun bid(state: RunState, mode: String): StepOutcome {
        val cur = state.activeAuction ?: return StepOutcome(state, "当前未参与拍卖。")
        if (cur.wonPendingAmbush) return StepOutcome(state, "珍宝已落槌，请先处理散场截杀。")
        if (mode == "withdraw") {
            return StepOutcome(
                state.copy(activeAuction = null),
                "你放下号牌，从容退出「${cur.lotName}」竞拍。",
            )
        }
        val rng = Rng(state.rngState)
        val mult = if (mode == "sealed") 1.35 else 1.15
        val nextBid = (cur.currentBid * mult).toInt().coerceAtLeast(cur.currentBid + 15)
        if (state.spiritStones < nextBid) {
            return StepOutcome(state, "灵石不足：本次出价需 $nextBid 灵石，现有 ${state.spiritStones}。")
        }

        val logs = cur.log.toMutableList()
        logs += if (mode == "sealed") {
            "第 ${cur.round} 轮：你递出暗标 $nextBid 灵石，全场一时寂静。"
        } else {
            "第 ${cur.round} 轮：你举牌加价至 $nextBid 灵石。"
        }

        // 宗门托儿是否继续抬价（暗标威慑力更高）
        val shillChance = if (mode == "sealed") 0.28 else 0.62
        val isFinalRound = cur.round >= cur.maxRounds
        val shillRaises = !isFinalRound && rng.nextDouble() < shillChance

        return if (shillRaises) {
            val counterBid = (nextBid * 1.12).toInt().coerceAtLeast(nextBid + 10)
            logs += "二楼雅间宗门执事冷笑抬价：$counterBid 灵石！"
            val updated = cur.copy(
                currentBid = counterBid,
                round = cur.round + 1,
                highestIsPlayer = false,
                log = logs.takeLast(6),
            )
            StepOutcome(
                state.copy(activeAuction = updated, rngState = rng.state),
                "雅间执事抬价至 $counterBid 灵石（进入第 ${updated.round}/${updated.maxRounds} 轮）。",
            )
        } else {
            // 落槌成交，先扣灵石并给宝物；若高风险则进入散场截杀阶段
            var next = state.copy(
                spiritStones = state.spiritStones - nextBid,
                rngState = rng.state,
            ).withItemDelta(cur.rewardItemId, cur.rewardCount)
            val triggerAmbush = cur.ambushRisk >= 45 || rng.nextInt(100) < cur.ambushRisk
            if (triggerAmbush) {
                logs += "三声槌落！你以 $nextBid 灵石拍得「${cur.lotName}」，散场时暗处已有数道神识锁定。"
                val pending = cur.copy(
                    currentBid = nextBid,
                    highestIsPlayer = true,
                    wonPendingAmbush = true,
                    log = logs.takeLast(6),
                )
                StepOutcome(
                    next.copy(activeAuction = pending),
                    "拍得「${cur.lotName}」（耗 $nextBid 灵石）！刚出拍卖场便觉杀机四伏，请抉择脱身之法。",
                )
            } else {
                next = next.copy(activeAuction = null)
                StepOutcome(
                    next,
                    "三声槌落！你以 $nextBid 灵石拍得「${cur.lotName}」，平安返回洞府。",
                )
            }
        }
    }

    /**
     * 散场截杀抉择：`escort`（雇佣坊市护卫，耗 20% 成交价）、`disguise`（乔装绕道）、`fight`（正面迎敌反杀）。
     */
    fun resolveAmbush(state: RunState, choice: String): StepOutcome {
        val cur = state.activeAuction?.takeIf { it.wonPendingAmbush }
            ?: return StepOutcome(state, "当前并无散场截杀。")
        val rng = Rng(state.rngState)
        return when (choice) {
            "escort" -> {
                val fee = (cur.currentBid * 0.20).toInt().coerceAtLeast(25)
                if (state.spiritStones < fee) {
                    return StepOutcome(state, "灵石不足：雇佣护卫需 $fee 灵石，现有 ${state.spiritStones}。")
                }
                val next = state.copy(
                    spiritStones = state.spiritStones - fee,
                    activeAuction = null,
                    rngState = rng.state,
                )
                StepOutcome(next, "你花 $fee 灵石雇来坊市执法护送，暗中尾随者见势不妙自行退去。")
            }
            "disguise" -> {
                val okRate = (0.55 + state.tier * 0.05).coerceIn(0.55, 0.85)
                val ok = rng.nextDouble() < okRate
                if (ok) {
                    val next = state.copy(activeAuction = null, rngState = rng.state)
                    StepOutcome(next, "你易容改换气息，绕行黑市暗巷，成功甩开所有尾随者！")
                } else {
                    val lostStones = (state.spiritStones * 0.15).toInt().coerceAtMost(80)
                    val next = state.copy(
                        spiritStones = (state.spiritStones - lostStones).coerceAtLeast(0),
                        injured = true,
                        activeAuction = null,
                        rngState = rng.state,
                    )
                    StepOutcome(next, "绕道时仍被截住，你拼着负伤突围（损灵石 $lostStones），所幸保住了拍得的珍宝。")
                }
            }
            "fight" -> {
                val stance = BuildSynergy.stanceOf(state.combatStance)
                val build = BuildSynergy.evaluate(state)
                val winRate = (0.52 + state.tier * 0.04 + stance.winBonus + build.winBonus).coerceIn(0.20, 0.90)
                val win = rng.nextDouble() < winRate
                if (win) {
                    val bonusStones = (cur.currentBid * 0.25).toInt().coerceAtLeast(40)
                    val next = state.copy(
                        spiritStones = state.spiritStones + bonusStones,
                        activeAuction = null,
                        rngState = rng.state,
                    ).withItemDelta("xuantie", 1)
                    StepOutcome(next, "你以「${stance.label}」反杀截道劫修，反缴获灵石 +$bonusStones、玄铁×1！")
                } else {
                    val lostStones = (state.spiritStones * 0.25).toInt().coerceAtMost(140)
                    val next = state.copy(
                        spiritStones = (state.spiritStones - lostStones).coerceAtLeast(0),
                        injured = true,
                        activeAuction = null,
                        rngState = rng.state,
                    )
                    StepOutcome(next, "截道劫修早有埋伏，你负伤破阵脱身（损灵石 $lostStones），重宝险些易手。")
                }
            }
            else -> StepOutcome(state, "未知的脱身策略：$choice")
        }
    }
}
