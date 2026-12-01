package com.donghan.wanjie.engine

/**
 * 分境渐进引导（Phase 6 体验打磨）：
 * 根据当前境界为玩家提供一条清晰的当下道途指引，避免开局系统过载。
 */
object RealmGuidance {

    fun hintFor(state: RunState): String = when {
        state.dead -> "寿元已尽，可点右下「重入轮回」携宿缘开启下一世。"
        state.activeExpedition != null -> "秘境探险进行中（第 ${state.activeExpedition.step + 1}/${state.activeExpedition.nodes.size} 步），可择机携宝撤离。"
        state.activeAuction != null -> "万宝拍卖会进行中，请前往「九州 → 天下」继续竞价或脱身。"
        state.worldCrisis != null && state.worldCrisis.stage == WorldCrisis.STAGE_CLIMAX && !state.worldCrisis.resolved ->
            "【${state.worldCrisis.name}】决战已启！前往「九州 → 天下」做出抉择。"
        state.tier >= RealmCatalog.maxTier && state.ending.isEmpty() ->
            "你已证仙人果位，前往「修行 → 道体」择定飞升终局！"
        state.qi >= state.breakthroughCost && state.tier < RealmCatalog.maxTier ->
            "修为已满，可前往「修行 → 洞府」主动冲关破境。"
        state.tier == 0 ->
            "练气指引：先以打坐/闭关筑牢根基，善用「百宝 → 储物」坊市与丹房。"
        state.tier == 1 ->
            "筑基指引：可入宗门接半年悬赏，并在「百宝 → 法宝」祭炼本命法宝。"
        state.tier in 2..4 ->
            "金丹至化神指引：可前往「九州 → 天下」闯五步秘境、赴拍卖会，本命五纹可觉醒器灵。"
        state.tier >= 5 && !state.hasAvatar ->
            "炼虚指引：可在「修行 → 洞府」凝练身外化身，挂机采药并替挡死劫。"
        else ->
            "天象：${CelestialTide.currentOf(state).label} · 顺势而修，步步登仙。"
    }
}
