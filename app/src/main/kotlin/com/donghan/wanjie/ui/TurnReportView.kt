package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.FrameLayout
import com.donghan.wanjie.engine.AiTurn
import com.donghan.wanjie.engine.ChronicleEntry
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.RealmCatalog
import com.donghan.wanjie.engine.RunState

/**
 * 回合推演卡。
 *
 * ## 为什么要单独一张卡，而不是把字写进列表
 *
 * 主界面的叙事流是**历史**：一直往下滚，读起来像日志。
 * 但一次行动的结果是**这一刻发生的事**，它需要一个「停下来读」的界面 ——
 * 三国那边是「军报」，这里是「行止录」。
 *
 * 结构对齐三国那张卡：
 *
 *   ┌ 行止录 · 第 N 回 ───────────── 第 3 年 · 三月 ┐
 *   │ ★ 闭关 · 一日之功                              │
 *   │ 寿元 296→295   修为 220→256   灵石 29→29       │
 *   ├────────────────────────────────────────────────┤
 *   │ 其一  时日        累计 1 年                        │
 *   │ 洞府石门落下……                                    │
 *   │ 其二  所得        修为 +36                         │
 *   │ 真气行满周天……                                    │
 *   └ 推演完毕 · 共 2 段            关闭 ┘
 *
 * 点「关闭」或卡外区域收起；**不自动消失** —— 玩家要读完才走。
 */
class TurnReportView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
    private val before: RunState,
    private val after: RunState,
    private val lines: List<ChronicleEntry>,
) : FrameLayout(context) {

    var onClosed: (() -> Unit)? = null
    var onChoiceSelected: ((String) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private var cardRect = RectF()
    private var closeRect = RectF()
    private var battleToggleRect = RectF()
    private var choiceRects: List<Pair<String, RectF>> = emptyList()
    private var contentHeight = 0f
    private var scrollY = 0f

    /** 模型给的剧情；null = 还在等。 */
    private var aiText: String? = null
    private var aiHint: String = ""
    private var aiChoices: List<String> = emptyList()
    private var battleDetail: AiTurn.BattleDetail? = null
    private var battleExpanded: Boolean = true

    /** 是否回退到了本地模板（要在界面上标出来）。 */
    private var aiFallback = false

    /** 回退原因（超时 / 密钥无效 / 未配置），直接显示给玩家。 */
    private var aiReason: String? = null

    private var reveal = 0f
    private var revealNanos = 0L

    /** 一条分段：小标 + 右上角数据 + 正文。 */
    private data class Section(val label: String, val tag: String, val body: String, val color: Int)

    private val sections: List<Section> = buildSections()

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val viewH = cardRect.height() - (HEADER_DP + CARD_FOOTER_DP) * density
            val max = (contentHeight - viewH).coerceAtLeast(0f)
            scrollY = (scrollY + dy).coerceIn(0f, max)
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (closeRect.contains(e.x, e.y)) {
                close()
                return true
            }
            if (!cardRect.contains(e.x, e.y)) {
                close()
                return true
            }
            val sy = e.y + scrollY
            if (!battleToggleRect.isEmpty && battleToggleRect.contains(e.x, sy)) {
                battleExpanded = !battleExpanded
                invalidate()
                return true
            }
            for ((choice, rect) in choiceRects) {
                if (rect.contains(e.x, sy)) {
                    onChoiceSelected?.invoke(choice)
                    close()
                    return true
                }
            }
            return true
        }
    })

    fun setReportExtras(hint: String, choices: List<String>, battle: AiTurn.BattleDetail?) {
        aiHint = hint
        aiChoices = choices
        battleDetail = battle
        invalidate()
    }

    /**
     * 模型回来了（或退回模板）。
     *
     * @param fallback true 表示模型没接上，这段是引擎的固定文案 ——
     *   界面上会标一行小字，玩家不会以为模型一直在生效。
     */
    fun setNarrative(text: String, fallback: Boolean, reason: String? = null) {
        aiText = text
        aiFallback = fallback
        aiReason = reason
        reveal = 0f
        revealNanos = 0L
        scrollY = 0f
        invalidate()
    }

    /** 流式叙事增量更新 —— 不重置打字进度，让后续字接着往前浮现。 */
    fun updateStreamingText(partial: String) {
        aiText = partial
        aiFallback = false
        aiReason = null
        if (reveal > partial.length) reveal = partial.length.toFloat()
        invalidate()
    }

    private fun close() {
        onClosed?.invoke()
        onClosed = null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        requestFocus()
    }

    // ── 分段 ────────────────────────────────────────────────────────

    private fun buildSections(): List<Section> {
        val numerals = listOf("其一", "其二", "其三", "其四", "其五", "其六")

        // ⏳ 那一行不单独成段，它换算成右上角的时间标签
        val body = lines.filterNot { it.text.startsWith("⏳") }
        val elapsed = lines.firstOrNull { it.text.startsWith("⏳") }
            ?.text?.removePrefix("⏳")?.trim() ?: ""

        val out = mutableListOf<Section>()
        elapsed.takeIf { it.isNotEmpty() }?.let {
            out += Section(
                label = "时日",
                tag = "本次 $it",
                body = "",
                color = XianPalette.text2,
            )
        }
        for ((i, e) in body.withIndex()) {
            out += Section(
                label = if (i < numerals.size) numerals[i] else "其${i + 1}",
                tag = kindTag(e.kind),
                body = e.text,
                color = when (e.kind) {
                    ChronicleEntry.KIND_BREAKTHROUGH -> XianPalette.accentHi
                    ChronicleEntry.KIND_DEATH -> XianPalette.danger
                    else -> XianPalette.text1
                },
            )
        }
        if (out.isEmpty()) {
            out += Section("其一", "", "这一回无事发生。", XianPalette.text2)
        }
        return out
    }

    private fun kindTag(kind: String): String = when (kind) {
        ChronicleEntry.KIND_BREAKTHROUGH -> "境界"
        ChronicleEntry.KIND_DEATH -> "坐化"
        ChronicleEntry.KIND_RETREAT -> "闭关"
        ChronicleEntry.KIND_MARKET -> "坊市"
        ChronicleEntry.KIND_CULTIVATE -> "修炼"
        ChronicleEntry.KIND_ENCOUNTER -> "行旅"
        else -> "见闻"
    }

    /** 卡片标题：把这一回合最要紧的那件事说出来。 */
    private fun headline(): String {
        val kinds = lines.map { it.kind }.toSet()
        return when {
            ChronicleEntry.KIND_DEATH in kinds -> "坐化"
            ChronicleEntry.KIND_BREAKTHROUGH in kinds -> "破境"
            ChronicleEntry.KIND_RETREAT in kinds -> "闭关"
            ChronicleEntry.KIND_MARKET in kinds -> "坊市交易"
            ChronicleEntry.KIND_ENCOUNTER in kinds -> "出行"
            ChronicleEntry.KIND_CULTIVATE in kinds -> "打坐"
            else -> "行止"
        }
    }

    // ── 绘制 ────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        // 背景：场景压暗（卡是浮在战场上的）
        art.mountains?.let { bmp ->
            val scale = Math.max(W / bmp.width, H / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            canvas.drawBitmap(
                bmp, null,
                RectF((W - dw) / 2f, (H - dh) / 2f, (W + dw) / 2f, (H + dh) / 2f),
                bgPaint,
            )
        }
        canvas.drawColor(0xD8060B14.toInt())

        val pad = 16f * density
        cardRect = RectF(pad, H * 0.07f, W - pad, H * 0.93f)
        XianMaterial.jadePanel(canvas, cardRect, density, art, alpha = 250)
        XianMaterial.ornamentCorners(canvas, cardRect, art, 52f, density, alpha = 50)

        val innerPad = 20f * density
        val left = cardRect.left + innerPad
        val right = cardRect.right - innerPad
        val availW = right - left

        drawHeader(canvas, left, right, availW)

        // 正文区（可滚动）
        val bodyTop = cardRect.top + HEADER_DP * density
        val bodyBottom = cardRect.bottom - CARD_FOOTER_DP * density
        val save = canvas.save()
        canvas.clipRect(cardRect.left, bodyTop, cardRect.right, bodyBottom)
        canvas.translate(0f, -scrollY)

        var y = bodyTop + 8f * density

        val narrative = aiText
        if (narrative == null) {
            battleToggleRect = RectF()
            choiceRects = emptyList()
            y = drawSkeleton(canvas, left, availW, y)
        } else {
            y = drawAiNarrative(canvas, narrative, left, right, availW, y)
            y = drawBattlePanel(canvas, left, right, availW, y)
            y = drawHintAndChoices(canvas, left, right, availW, y)
        }

        contentHeight = y - bodyTop
        canvas.restoreToCount(save)

        drawFooter(canvas, W, left, right)
    }

    private fun drawHeader(canvas: Canvas, left: Float, right: Float, availW: Float) {
        val top = cardRect.top + 18f * density

        // 标题：行止录 · 第 N 回
        val titleP = text.paint(XianDims.FS_H2, XianPalette.text1)
        titleP.letterSpacing = 0.14f
        canvas.drawText("行止录", left, top + titleP.textSize, titleP)

        val idxP = text.paint(XianDims.FS_LABEL, XianPalette.accentDim)
        idxP.letterSpacing = 0.2f
        val tw = text.visibleWidth(titleP, "行止录")
        canvas.drawText(
            "· 第 ${after.turn} 回",
            left + tw + 10f * density, top + titleP.textSize, idxP,
        )

        // 右：局内时间
        val timeP = text.paint(XianDims.FS_LABEL, XianPalette.text3)
        timeP.textAlign = Paint.Align.RIGHT
        canvas.drawText(after.dateLabel(), right, top + titleP.textSize, timeP)
        timeP.textAlign = Paint.Align.LEFT

        // 结论行：★ 事件 · 地点
        var y = top + titleP.textSize + 20f * density
        val starP = text.paint(XianDims.FS_BODY, XianPalette.accentHi)
        starP.letterSpacing = 0.1f
        canvas.drawText("★ ${headline()} · ${after.region.name}", left, y, starP)

        // 三栏数据：寿元 / 修为 / 灵石
        y += 26f * density
        val cols = listOf(
            "寿元" to "${before.lifespanLabel().removePrefix("寿元 ")} → " +
                after.lifespanLabel().removePrefix("寿元 "),
            "修为" to "${before.qi} → ${after.qi}",
            "灵石" to "${before.spiritStones} → ${after.spiritStones}",
        )
        val colW = availW / 3f
        cols.forEachIndexed { i, (label, value) ->
            val lx = left + colW * i
            val lp = text.paint(XianDims.FS_EYEBROW, XianPalette.text3)
            lp.letterSpacing = 0.2f
            canvas.drawText(label, lx, y, lp)
            val vp = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text1)
            canvas.drawText(value, lx, y + vp.textSize * 1.5f, vp)
        }

        // 分隔线
        y += 34f * density
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderMid
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(left, y, right, y, lineP)
    }

    /** 等模型时的骨架：几行短横条 + 一行「推演中」。 */
    private fun drawSkeleton(canvas: Canvas, left: Float, availW: Float, top: Float): Float {
        var y = top + 18f * density
        val p = text.paint(XianDims.FS_LABEL, XianPalette.text3)
        p.letterSpacing = 0.2f
        canvas.drawText("推演中…", left, y, p)

        y += 20f * density
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianMaterial.withAlpha(XianPalette.text3, 0.14f)
        }
        val widths = floatArrayOf(1f, 0.94f, 0.88f, 0.97f, 0.72f)
        for (w in widths) {
            y += 18f * density
            canvas.drawRect(left, y - 10f * density, left + availW * w, y, bar)
        }
        invalidate()
        return y + 20f * density
    }

    /** 模型给的剧情：打字机浮现。 */
    private fun drawAiNarrative(
        canvas: Canvas,
        full: String,
        left: Float,
        right: Float,
        availW: Float,
        top: Float,
    ): Float {
        val now = System.nanoTime()
        val dt = if (revealNanos == 0L) 0f else (now - revealNanos) / 1_000_000_000f
        revealNanos = now
        if (reveal < full.length) {
            reveal = (reveal + TYPE_CHARS_PER_SEC * dt).coerceAtMost(full.length.toFloat())
            invalidate()
        }
        val shown = full.substring(0, reveal.toInt().coerceIn(0, full.length))

        var y = top
        val bodyP = text.paint(XianDims.FS_BODY, XianPalette.text2)
        bodyP.letterSpacing = 0.05f
        var inQuote = false
        var lastLineEndX = left
        var lastLineY = top
        for (para in shown.split('\n')) {
            if (para.isBlank()) continue
            val wrapped = PortraitLayout.wrapLines(para, availW) { text.visibleWidth(bodyP, it) }
            for (l in wrapped) {
                y += bodyP.textSize * 1.95f
                inQuote = CelestialDraw.drawDialogueLine(canvas, l, left, y, bodyP, inQuote)
                lastLineEndX = left + text.visibleWidth(bodyP, l)
                lastLineY = y
            }
            y += 10f * density
        }
        // 流式出字呼吸竖标
        if (reveal < full.length) {
            val pulse = (0.25 + 0.65 * ((kotlin.math.sin(now / 180_000_000.0) + 1.0) * 0.5)).toFloat()
            val curP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = XianMaterial.withAlpha(XianPalette.accentHi, pulse)
            }
            canvas.drawRect(
                lastLineEndX + 3f * density,
                lastLineY - bodyP.textSize * 0.85f,
                lastLineEndX + 5f * density,
                lastLineY + 2f * density,
                curP,
            )
        }

        if (aiFallback) {
            y += 14f * density
            val fp = text.paint(XianDims.FS_TINY, XianPalette.text3)
            fp.letterSpacing = 0.06f
            val note = "本节为默认叙述 · " + (aiReason ?: "模型未接入")
            for (l in PortraitLayout.wrapLines(note, right - left) { text.visibleWidth(fp, it) }) {
                canvas.drawText(l, left, y, fp)
                y += fp.textSize * 1.6f
            }
            y += fp.textSize * 1.6f
        }
        return y
    }

    /** 战报分区面板（修仙版）：双方境界/功法/法宝对比 + 朱砂胜负印章 + 分段交锋。 */
    private fun drawBattlePanel(
        canvas: Canvas,
        left: Float,
        right: Float,
        availW: Float,
        top: Float,
    ): Float {
        val b = battleDetail
        if (b == null) {
            battleToggleRect = RectF()
            return top
        }
        var y = top + 12f * density
        val headerH = 38f * density
        val headerRect = RectF(left, y, right, y + headerH)
        battleToggleRect = headerRect
        XianMaterial.jadePanel(canvas, headerRect, density, art, selected = true, glow = 0.25f)

        val win = b.outcome == "胜出"
        val sealColor = if (win) XianPalette.jade else XianPalette.danger
        XianMaterial.drawSealBadge(
            canvas, text, b.outcome.take(1).ifEmpty { "战" },
            headerRect.left + 12f * density, headerRect.centerY(),
            sealColor, density, filled = true,
        )

        val enemyRealm = RealmCatalog.nameOf(b.enemyRealm)
        val hp = text.paint(XianDims.FS_LABEL, XianPalette.text1)
        canvas.drawText(
            "斗法战报 · 对手 ${b.enemy}（$enemyRealm）",
            headerRect.left + 38f * density,
            text.baselineFor(hp, headerRect.top, headerRect.bottom),
            hp,
        )
        val tp = text.paint(XianDims.FS_TINY, XianPalette.accentHi)
        tp.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            if (battleExpanded) "收起 ▴" else "展开 ▾",
            headerRect.right - 12f * density,
            text.baselineFor(tp, headerRect.top, headerRect.bottom),
            tp,
        )
        tp.textAlign = Paint.Align.LEFT

        y = headerRect.bottom + 8f * density
        if (!battleExpanded) return y

        val subP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        val vsLine = "我方：${b.ourRealmName} · ${b.ourTechnique} · 法宝「${b.ourArtifact}」"
        for (l in PortraitLayout.wrapLines(vsLine, availW - 12f * density) { text.visibleWidth(subP, it) }) {
            y += subP.textSize * 1.55f
            canvas.drawText(l, left + 8f * density, y, subP)
        }
        if (b.tactics.isNotBlank()) {
            y += subP.textSize * 1.55f
            canvas.drawText("战法：${b.tactics}", left + 8f * density, y, subP)
        }
        val resP = text.paint(XianDims.FS_LABEL, sealColor)
        for (l in PortraitLayout.wrapLines("结算：${b.summary}", availW - 12f * density) { text.visibleWidth(resP, it) }) {
            y += resP.textSize * 1.6f
            canvas.drawText(l, left + 8f * density, y, resP)
        }
        for (ph in b.phases) {
            y += 8f * density
            val cardTop = y
            val pnP = text.paint(XianDims.FS_TINY, XianPalette.accentHi)
            val pbP = text.paint(XianDims.FS_LABEL, XianPalette.text1)
            val wrapped = PortraitLayout.wrapLines(ph.text, availW - 26f * density) { text.visibleWidth(pbP, it) }
            val cardH = 12f * density + pnP.textSize * 1.4f + wrapped.size * pbP.textSize * 1.6f + 8f * density
            val cardRect = RectF(left + 4f * density, cardTop, right - 4f * density, cardTop + cardH)
            XianMaterial.jadePanel(canvas, cardRect, density, art, selected = false, alpha = 225)
            val barP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = XianPalette.astralHi }
            canvas.drawRect(cardRect.left, cardRect.top + 3f * density, cardRect.left + 2.5f * density, cardRect.bottom - 3f * density, barP)
            y = cardTop + 8f * density + pnP.textSize * 1.2f
            canvas.drawText("✦ ${ph.name}", cardRect.left + 12f * density, y, pnP)
            for (l in wrapped) {
                y += pbP.textSize * 1.6f
                canvas.drawText(l, cardRect.left + 12f * density, y, pbP)
            }
            y = cardRect.bottom
        }
        return y + 8f * density
    }

    /** 旁白提示（hint）与三条去路（choices）。 */
    private fun drawHintAndChoices(
        canvas: Canvas,
        left: Float,
        right: Float,
        availW: Float,
        top: Float,
    ): Float {
        if (aiHint.isBlank() && aiChoices.isEmpty()) {
            choiceRects = emptyList()
            return top
        }
        var y = top + 10f * density
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(left, y, right, y, lineP)
        y += 14f * density

        if (aiHint.isNotBlank()) {
            val hp = text.paint(XianDims.FS_LABEL, XianPalette.text2)
            for (l in PortraitLayout.wrapLines(aiHint, availW) { text.visibleWidth(hp, it) }) {
                y += hp.textSize * 1.65f
                canvas.drawText(l, left, y, hp)
            }
            y += 10f * density
        }

        val rects = mutableListOf<Pair<String, RectF>>()
        val cp = text.paint(XianDims.FS_LABEL, XianPalette.accentHi)
        for ((i, ch) in aiChoices.withIndex()) {
            val label = "${i + 1}. $ch"
            val lines = PortraitLayout.wrapLines(label, availW - 24f * density) { text.visibleWidth(cp, it) }
            val boxH = (lines.size * cp.textSize * 1.6f + 16f * density).coerceAtLeast(36f * density)
            val box = RectF(left, y, right, y + boxH)
            XianMaterial.jadePanel(canvas, box, density, art, alpha = 225)
            var ty = box.top + 11f * density + cp.textSize
            for (l in lines) {
                canvas.drawText(l, box.left + 12f * density, ty, cp)
                ty += cp.textSize * 1.6f
            }
            rects += ch to box
            y = box.bottom + 8f * density
        }
        choiceRects = rects
        return y
    }

    private fun drawSection(
        canvas: Canvas,
        s: Section,
        left: Float,
        availW: Float,
        top: Float,
    ): Float {
        var y = top + 18f * density

        // 小标：其一
        val labelP = text.paint(XianDims.FS_LABEL + 1f, XianPalette.accent)
        labelP.letterSpacing = 0.22f
        canvas.drawText(s.label, left, y, labelP)
        val lw = text.visibleWidth(labelP, s.label)

        // 段名
        val nameP = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text2)
        nameP.letterSpacing = 0.1f
        canvas.drawText("  ${s.tag}", left + lw, y, nameP)

        // 正文（没有正文的段只占一行小标）
        if (s.body.isEmpty()) return y + 4f * density
        y += 14f * density
        val bodyP = text.paint(XianDims.FS_BODY, s.color)
        bodyP.letterSpacing = 0.04f
        val wrapped = PortraitLayout.wrapLines(s.body, availW) { text.visibleWidth(bodyP, it) }
        for (l in wrapped) {
            y += bodyP.textSize * 1.85f
            canvas.drawText(l, left, y, bodyP)
        }
        return y + 10f * density
    }

    private fun drawFooter(canvas: Canvas, W: Float, left: Float, right: Float) {
        val footerTop = cardRect.bottom - CARD_FOOTER_DP * density
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderMid
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(left, footerTop, right, footerTop, lineP)

        val p = text.paint(XianDims.FS_LABEL, XianPalette.text3)
        canvas.drawText(
            "推演完毕 · 共 ${sections.size} 段",
            left, footerTop + 24f * density, p,
        )

        // 关闭按钮
        val bw = 92f * density
        val bh = 36f * density
        closeRect = RectF(
            right - bw, footerTop + (CARD_FOOTER_DP * density - bh) / 2f,
            right, footerTop + (CARD_FOOTER_DP * density + bh) / 2f,
        )
        XianMaterial.jadePanel(canvas, closeRect, density, art, selected = true)
        val cp = text.paint(XianDims.FS_BUTTON, XianPalette.accentHi)
        cp.letterSpacing = 0.24f
        text.drawTextCentered(
            canvas, "关 闭", closeRect.centerX(),
            text.baselineFor(cp, closeRect.top, closeRect.bottom), cp,
        )
    }

    private companion object {
        const val HEADER_DP = 168f
        const val CARD_FOOTER_DP = 60f
        const val TYPE_CHARS_PER_SEC = 42f
    }
}
