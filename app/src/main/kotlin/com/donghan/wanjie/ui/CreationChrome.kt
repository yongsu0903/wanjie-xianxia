package com.donghan.wanjie.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.donghan.wanjie.engine.PortraitLayout

/**
 * 创角流程的通用绘制部件。
 *
 * 五屏（出身/灵根/悟性/道途/定名）里反复出现的就三样：
 * **步骤指示条**、**可选卡片列表**、**底部按钮**。抽出来共用，
 * 保证五屏的间距、选中态、按下态完全一致 —— 一致性靠共用代码，不靠手抄。
 */
object CreationChrome {

    /** 一张可选卡片。 */
    data class Card(
        val title: String,
        val subtitle: String = "",
        /** 右上角的角标（如「稳」「准」「险」）。 */
        val badge: String = "",
        val badgeColor: Int = XianPalette.accentDim,
        /** 额外的警示行（如逆天强引的代价）。 */
        val warn: String = "",
        val warnColor: Int = XianPalette.danger,
        /** 卡片内嵌的属性选择条（专精一属用）。 */
        val chips: List<String> = emptyList(),
        val chipSelected: String? = null,
        /** 卡片内的额外说明（如灵根结果）。 */
        val extra: String = "",
        val extraColor: Int = XianPalette.text2,
        /** 左侧立绘（道途选择卡用）。为 null 时按纯文字排版。 */
        val portrait: android.graphics.Bitmap? = null,
    )

    /** 一张卡片的排版结果（供命中测试用）。 */
    data class CardBox(val rect: RectF, val chipRects: Map<String, RectF>)

    /**
     * 卡片里**文字部分的**底边（相对卡片顶部）。
     *
     * 这是 [measureCard]、[drawCard]、[layoutChips] 三者的唯一几何来源：
     * 先量到文字底边，再往上加 chip 行。第一版把 chip 的 y 在
     * measure 和 draw 里各算了一次，两边一旦不一致，
     * 就会出现「看得见的 chip 点不中、点得中的 chip 看不见」。
     */
    /** 有立绘时文字要往右让开一块。 */
    private fun textInset(card: Card, density: Float): Float =
        if (card.portrait != null) PORTRAIT_DP * density + 12f * density else 0f

    private fun contentEndY(card: Card, width: Float, density: Float, text: XianText): Float {
        val pad = 14f * density
        var h = pad

        // 标题行
        h += text.sp(XianDims.FS_BODY) * 1.5f

        if (card.subtitle.isNotEmpty()) {
            val p = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text3)
            val lines = PortraitLayout.wrapLines(
                card.subtitle, width - pad * 2f - textInset(card, density),
            ) { text.visibleWidth(p, it) }
            h += lines.size * p.textSize * 1.65f
            h += 4f * density
        }

        if (card.extra.isNotEmpty()) {
            val p = text.paint(XianDims.FS_LABEL, card.extraColor)
            val lines = PortraitLayout.wrapLines(
                card.extra, width - pad * 2f - textInset(card, density),
            ) { text.visibleWidth(p, it) }
            h += 8f * density + lines.size * p.textSize * 1.8f
        }

        if (card.warn.isNotEmpty()) {
            val p = text.paint(XianDims.FS_LABEL, card.warnColor)
            val lines = PortraitLayout.wrapLines(card.warn, width - pad * 2f) { text.visibleWidth(p, it) }
            h += 6f * density + lines.size * p.textSize * 1.8f
        }

        return h
    }

    /** chip 行高（含上方留白）。 */
    private fun chipRowH(density: Float) = 12f * density + CHIP_H_DP * density

    /**
     * 量一张卡片需要多高 —— **必须在绘制前量**，
     * 因为要先把总高度算出来才知道能不能放下、要不要滚动。
     */
    fun measureCard(card: Card, width: Float, density: Float, text: XianText): Float {
        val pad = 14f * density
        var h = contentEndY(card, width, density, text)
        if (card.chips.isNotEmpty()) h += chipRowH(density)
        val total = h + pad
        // 立绘比文字高时以立绘为准，否则脸会被压扁/裁掉
        val minForPortrait = if (card.portrait != null) PORTRAIT_DP * density + pad * 2f else 0f
        return maxOf(total, minForPortrait)
    }

    /**
     * 算出卡片内属性选择条的矩形（屏幕坐标）。
     *
     * 命中测试与绘制都调这一个 —— 不各算一份。
     * 必须传真实的 [text]：chip 的 y 取决于上方文字折了几行，
     * 而折行要真字体来量。用一支默认 Paint 估出来的行数会偏差，
     * 结果就是「看得见的 chip 点不中」。
     */
    fun layoutChips(card: Card, rect: RectF, density: Float, text: XianText): Map<String, RectF> {
        if (card.chips.isEmpty()) return emptyMap()
        val pad = 14f * density
        val y = rect.top + contentEndY(card, rect.width(), density, text) + 12f * density

        val out = LinkedHashMap<String, RectF>()
        val chipW = CHIP_W_DP * density
        val gap = CHIP_GAP_DP * density
        var x = rect.left + pad
        for (c in card.chips) {
            out[c] = RectF(x, y, x + chipW, y + CHIP_H_DP * density)
            x += chipW + gap
        }
        return out
    }


    /** 画一张卡片。 */
    fun drawCard(
        canvas: Canvas,
        rect: RectF,
        card: Card,
        selected: Boolean,
        density: Float,
        text: XianText,
        pressed: Boolean = false,
    ): CardBox {
        val pad = 14f * density
        val r = XianDims.R_SM * density

        // 底：玉简材质（与主界面同一套）
        XianMaterial.jadePanel(
            canvas, rect, density, null,
            selected = selected,
            glow = if (selected) 0.5f else 0f,
            alpha = if (pressed) 220 else 244,
        )

        // 选中：左侧金色短柱（比整圈描边更克制）
        if (selected) {
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = XianPalette.accent }
            canvas.drawRect(
                rect.left, rect.top + r, rect.left + 2.5f * density, rect.bottom - r, bar,
            )
        }

        var y = rect.top + pad

        // 左侧立绘（按 cover 裁切，不拉伸）
        card.portrait?.let { bmp ->
            val size = PORTRAIT_DP * density
            val pr = RectF(
                rect.left + pad, rect.top + pad,
                rect.left + pad + size, rect.top + pad + size,
            )
            val save = canvas.save()
            XianMaterial.clipRoundRect(canvas, pr, XianDims.R_SM * density)
            val bp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            bp.alpha = if (pressed) 200 else 240
            XianMaterial.drawBitmapCover(canvas, bmp, pr, bp, focusY = 0.35f)
            // 底部压暗，与卡片底色衔接
            val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.LinearGradient(
                    pr.left, pr.bottom - size * 0.35f, pr.left, pr.bottom,
                    0x00000000, 0x990A101C.toInt(), android.graphics.Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(pr, fade)
            canvas.restoreToCount(save)
        }

        // 文字整体右移，让开立绘
        val shift = textInset(card, density)

        // 标题 + 角标
        val titleP = text.paint(XianDims.FS_BODY, if (selected) XianPalette.accentHi else XianPalette.text1)
        titleP.letterSpacing = 0.06f
        // 标题加粗：只带一个 Regular 字重，用合成粗体（不值得为 8 处多带一份 Bold 子集）
        titleP.isFakeBoldText = true

        val titleBaseline = y + titleP.textSize * 1.1f
        canvas.drawText(card.title, rect.left + pad + shift, titleBaseline, titleP)

        if (card.badge.isNotEmpty()) {
            val bp = text.paint(XianDims.FS_LABEL, card.badgeColor)
            bp.letterSpacing = 0.16f
            bp.textAlign = Paint.Align.RIGHT
            canvas.drawText(card.badge, rect.right - pad, titleBaseline, bp)
            bp.textAlign = Paint.Align.LEFT
        }
        y += titleP.textSize * 1.5f

        // 副标题
        if (card.subtitle.isNotEmpty()) {
            val p = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text3)
            p.letterSpacing = 0.02f
            val lines = PortraitLayout.wrapLines(
                card.subtitle, rect.width() - pad * 2f - textInset(card, density),
            ) { text.visibleWidth(p, it) }
            for (l in lines) {
                y += p.textSize * 1.65f
                canvas.drawText(l, rect.left + pad + shift, y, p)
            }
            y += 4f * density
        }

        // 额外说明（灵根结果）
        if (card.extra.isNotEmpty()) {
            y += 8f * density
            val p = text.paint(XianDims.FS_LABEL, card.extraColor)
            val lines = PortraitLayout.wrapLines(
                card.extra, rect.width() - pad * 2f - textInset(card, density),
            ) { text.visibleWidth(p, it) }
            for (l in lines) {
                y += p.textSize * 1.8f
                canvas.drawText(l, rect.left + pad + shift, y, p)
            }
        }

        // 警示行
        if (card.warn.isNotEmpty()) {
            y += 6f * density
            val p = text.paint(XianDims.FS_LABEL, card.warnColor)
            val lines = PortraitLayout.wrapLines(card.warn, rect.width() - pad * 2f) { text.visibleWidth(p, it) }
            for (l in lines) {
                y += p.textSize * 1.8f
                canvas.drawText(l, rect.left + pad, y, p)
            }
        }

        // 属性选择条 —— 位置取自 layoutChips，与命中测试同源
        val chipRects = layoutChips(card, rect, density, text)
        for ((c, cr) in chipRects) {
            val on = c == card.chipSelected
            val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (on) XianSurface.withAlpha(XianPalette.accent, 0.22f)
                else XianSurface.withAlpha(XianPalette.bgBase, 0.9f)
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(cr, XianDims.R_SM * density, XianDims.R_SM * density, cp)
            val cb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = XianDims.HAIRLINE * density
                color = if (on) XianPalette.accent else XianPalette.borderSub
            }
            canvas.drawRoundRect(cr, XianDims.R_SM * density, XianDims.R_SM * density, cb)

            val tp = text.paint(XianDims.FS_LABEL + 1f, if (on) XianPalette.accentHi else XianPalette.text2)
            tp.letterSpacing = 0f
            text.drawTextCentered(canvas, c, cr.centerX(), text.baselineFor(tp, cr.top, cr.bottom), tp)
        }

        return CardBox(rect, chipRects)
    }

    /**
     * 画顶部步骤指示条（壹貳叁肆伍）。
     *
     * @param current 当前步骤下标
     */
    fun drawSteps(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        current: Int,
        density: Float,
        text: XianText,
    ) {
        val numerals = listOf("壹", "贰", "叁", "肆", "伍")
        val w = right - left
        val stepW = w / numerals.size

        numerals.forEachIndexed { i, n ->
            val cx = left + stepW * i + stepW / 2f
            val done = i < current
            val active = i == current

            val p = text.paint(XianDims.FS_LABEL, when {
                active -> XianPalette.accentHi
                done -> XianPalette.accentDim
                else -> XianPalette.text3
            })
            p.letterSpacing = 0f
            canvas.drawText(n, cx, top + XianDims.FS_LABEL * density * 1.2f, p)

            // 已完成的打个小点
            if (done) {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = XianPalette.accentDim }
                canvas.drawCircle(cx, top + XianDims.FS_LABEL * density * 1.2f + 5f * density, 1.5f * density, dot)
            }
            // 当前步骤下方一道金线
            if (active) {
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = XianPalette.accent
                    strokeWidth = XianDims.HAIRLINE * density
                }
                canvas.drawLine(
                    cx - 8f * density, top + XianDims.FS_LABEL * density * 1.2f + 5f * density,
                    cx + 8f * density, top + XianDims.FS_LABEL * density * 1.2f + 5f * density,
                    line,
                )
            }
        }
    }

    /**
     * 页眉的排版结果。
     *
     * 单独量出来是必须的：第五步要把两个 EditText 摆在页眉**正下方**，
     * 而 EditText 的定位发生在 `onLayout`（早于 `onDraw`）。
     * 若在 onLayout 里拿不到页眉高度，就只能像第一版那样硬写一个
     * `120f * density` 去猜 —— 一旦说明文字多折一行，输入框就会压在文字上。
     * 量、画必须走同一份计算。
     */
    data class HeaderMetrics(
        val eyebrowBaseline: Float,
        val headingBaseline: Float,
        val ruleY: Float,
        val bodyBaselines: List<Float>,
        /** 页眉占用的总高度（含底部留白）。 */
        val height: Float,
    )

    /** 量页眉。与 [drawHeader] 共用同一份计算，不会各自漂移。 */
    fun measureHeader(
        left: Float,
        top: Float,
        right: Float,
        eyebrow: String,
        heading: String,
        body: String,
        density: Float,
        text: XianText,
    ): HeaderMetrics {
        var y = top
        val pad = 18f * density

        val eyebrowSize = text.sp(XianDims.FS_EYEBROW)
        y += eyebrowSize * 1.4f
        val eyebrowBaseline = y

        val headingSize = text.sp(XianDims.FS_H1)
        y += 10f * density + headingSize * 1.25f
        val headingBaseline = y

        y += 10f * density
        val ruleY = y

        val bodyBaselines = mutableListOf<Float>()
        if (body.isNotEmpty()) {
            val bp = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text2)
            bp.letterSpacing = 0.02f
            y += 12f * density
            val lines = PortraitLayout.wrapLines(body, right - left - pad * 2f) { text.visibleWidth(bp, it) }
            for (l in lines) {
                y += bp.textSize * 1.75f
                bodyBaselines += y
            }
        }

        return HeaderMetrics(eyebrowBaseline, headingBaseline, ruleY, bodyBaselines, y - top + 18f * density)
    }

    /** 页眉：小标 + 主标 + 分隔线 + 说明。返回占用高度。 */
    fun drawHeader(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        eyebrow: String,
        heading: String,
        body: String,
        density: Float,
        text: XianText,
    ): Float {
        val pad = 18f * density
        val m = measureHeader(left, top, right, eyebrow, heading, body, density, text)

        val ep = text.paint(XianDims.FS_EYEBROW, XianPalette.accentDim)
        ep.letterSpacing = XianDims.LS_EYEBROW
        canvas.drawText(eyebrow, left + pad, m.eyebrowBaseline, ep)

        val hp = text.paint(XianDims.FS_H1, XianPalette.text1)
        hp.letterSpacing = 0.10f
        canvas.drawText(heading, left + pad, m.headingBaseline, hp)

        // 分隔线（原型 .rule：一长一短两条）
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(left + pad, m.ruleY, right - pad, m.ruleY, lineP)
        val shortP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.accent, 0.5f)
            strokeWidth = XianDims.HAIRLINE * density * 2f
        }
        canvas.drawLine(left + pad, m.ruleY, left + pad + 34f * density, m.ruleY, shortP)

        if (m.bodyBaselines.isNotEmpty()) {
            val bp = text.paint(XianDims.FS_LABEL + 1f, XianPalette.text2)
            bp.letterSpacing = 0.02f
            val bodyLines = PortraitLayout.wrapLines(body, right - left - pad * 2f) { text.visibleWidth(bp, it) }
            bodyLines.forEachIndexed { i, l ->
                canvas.drawText(l, left + pad, m.bodyBaselines[i], bp)
            }
        }

        return m.height
    }

    private const val COLOR_CARD_SEL_TOP = 0xFF141C2E.toInt()
    private const val COLOR_CARD_SEL_BOT = 0xFF0A0E18.toInt()

    /** chip 的尺寸。draw / measure / hit-test 三处共用，不各写一份。 */
    /** 道途卡上的立绘边长。 */
    private const val PORTRAIT_DP = 76f

    private const val CHIP_W_DP = 34f
    private const val CHIP_H_DP = 30f
    private const val CHIP_GAP_DP = 8f
}
