package com.donghan.wanjie.ui

import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.SaveDeleteGuard
import com.donghan.wanjie.engine.SaveStore

/**
 * 存档界面的**纯排版与状态机** —— 不碰 Canvas。
 *
 * 抽出来的理由和主界面一样：槽位排布、按钮命中矩形、「删档要点两次」
 * 这些都能无设备断言。绘制手感仍然只能真机看，那部分我不假称验证过。
 *
 * ## 二次确认为什么放在这里
 *
 * 「第一次点变成确认，第二次才真删」是个**状态机**，不是绘制细节。
 * 它最容易出的错是：点了确认却没删、或者第一次点就删了。
 * 两者都不会让编译失败，只有真机上误触一次才发现 —— 而那时档已经没了。
 */
class SavePanel(val slotCount: Int = 3) {

    /** 一个槽位的排版结果。 */
    data class SlotBox(
        val slot: Int,
        val info: SaveStore.SlotInfo,
        val rect: PortraitLayout.Box,
        val saveRect: PortraitLayout.Box,
        val loadRect: PortraitLayout.Box,
        /** 自动存档槽不提供删除（它是兜底，删了等于自断后路）。 */
        val deleteRect: PortraitLayout.Box?,
        /** 该槽是否正处于「再点一次就删」的待确认态。 */
        val armed: Boolean,
    )

    var pad = 0f
        private set
    var titleBaseline = 0f
        private set
    var introBaseline = 0f
        private set
    var intro = "同一个槽位：左边存、右边读。删档要点两次。"
        private set
    var toastBaseline = 0f
        private set
    var closeBox = PortraitLayout.Box(0f, 0f, 0f, 0f)
        private set
    var slotBoxes: List<SlotBox> = emptyList()
        private set

    /** 待确认删除的槽位（null = 没有）。 */
    var armedSlot: Int? = null
        private set

    /** 各槽的元信息缓存，由 [reload] 从 store 取。 */
    private var infos: List<SaveStore.SlotInfo> = emptyList()

    fun reload(store: SaveStore) {
        // ⚠ 必须**单独**把自动存档槽查出来。
        // `listSlots(slotCount)` 只枚举 0..slotCount-1，从来不含自动槽（9）——
        // 只查它的话，自动存档那一栏永远显示「空档位」，
        // 哪怕应用刚刚就是从自动存档读档进来的（真机实测踩到的）。
        infos = store.listSlots(slotCount) + store.slotInfo(SaveStore.AUTO_SLOT)

        // 槽位没了/变空了，待确认态也要跟着清 —— 否则会对着一个空槽「确认删除」
        if (armedSlot != null && infos.none { it.slot == armedSlot && it.exists }) {
            armedSlot = null
        }
    }

    /**
     * 点了一次删除按钮。**纯状态转移**，不碰文件系统。
     *
     * 真正的状态机在 engine-core 的 [SaveDeleteGuard]（可无设备断言），
     * 这里只保存当前待确认槽并转调 —— 不另写一份规则。
     */
    fun confirmDelete(slot: Int): SaveDeleteGuard.Result {
        val exists = infos.any { it.slot == slot && it.exists }
        val (nextArmed, result) = SaveDeleteGuard.tap(slot, exists, armedSlot)
        armedSlot = nextArmed
        return result
    }

    fun clearArmed() {
        armedSlot = null
    }

    // ── 排版 ────────────────────────────────────────────────────────────

    /**
     * 算出版式。**每帧都可调用**（内部不缓存），调用方按需决定何时重算。
     */
    fun relayout(W: Float, H: Float, density: Float, text: XianText) {
        pad = 18f * density

        val titleP = text.paint(XianDims.FS_H1, XianPalette.text1)
        titleP.letterSpacing = 0.10f
        titleBaseline = 34f * density + titleP.textSize

        val introP = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text2)
        introBaseline = titleBaseline + introP.textSize * 1.9f

        toastBaseline = H - 18f * density

        // 关闭按钮：右上角
        val btnW = 72f * density
        val btnH = 36f * density
        val btnTop = 26f * density
        closeBox = PortraitLayout.Box(W - pad - btnW, btnTop, W - pad, btnTop + btnH)

        // 槽位：从标题下方到底部提示之上等分
        val top = introBaseline + 18f * density
        val bottom = H - pad - 28f * density
        val n = slotCount + 1 // 三个手动档 + 一个自动档
        val gap = 10f * density
        val eachH = ((bottom - top) - gap * (n - 1)) / n

        val out = mutableListOf<SlotBox>()
        // 自动存档放最上面：它是玩家最常读的那一个
        val order = listOf(SaveStore.AUTO_SLOT) + (0 until slotCount).toList()

        order.forEachIndexed { i, slot ->
            val boxTop = top + (eachH + gap) * i
            val rect = PortraitLayout.Box(pad, boxTop, W - pad, boxTop + eachH)

            // 按钮靠右，从右往左排：删 / 读 / 存
            val bH = 30f * density
            val bTop = rect.bottom - 8f * density - bH
            val bGap = 6f * density

            // 「确认删除」比「删」长得多，待确认时必须把按钮加宽 ——
            // 不加宽的话这四个字会撑出框外（真机实测：文字溢出到按钮右侧）。
            val armedDel = armedSlot == slot
            val delW = (if (armedDel) 78f else 34f) * density
            val loadW = 34f * density
            val saveW = 34f * density

            var right = rect.right - 10f * density

            val delRect: PortraitLayout.Box?
            if (slot == SaveStore.AUTO_SLOT) {
                delRect = null
            } else {
                delRect = PortraitLayout.Box(right - delW, bTop, right, bTop + bH)
                right -= delW + bGap
            }

            val loadRect = PortraitLayout.Box(right - loadW, bTop, right, bTop + bH)
            right -= loadW + bGap
            val saveRect = PortraitLayout.Box(right - saveW, bTop, right, bTop + bH)

            val info = infos.firstOrNull { it.slot == slot }
                ?: SaveStore.SlotInfo(slot = slot, exists = false)

            out += SlotBox(
                slot = slot,
                info = info,
                rect = rect,
                saveRect = saveRect,
                loadRect = loadRect,
                deleteRect = delRect,
                armed = armedSlot == slot,
            )
        }
        slotBoxes = out
    }
}
