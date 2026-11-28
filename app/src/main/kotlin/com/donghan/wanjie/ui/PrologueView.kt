package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.FrameLayout
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.RunState

/**
 * 序章。
 *
 * ## 为什么需要它
 *
 * 创角结束直接进主界面，玩家手里只有一个「练气一层」和一句身份 ——
 * 不知道自己是谁、为什么修行、这个世界是什么规矩。叙事就从这里开始空转。
 *
 * 序章做三件事：把这个世界的规矩说清楚（灵气、寿元、境界）、
 * 把这一局的角色具体化（用他自己的出身与道途）、给出第一个动机。
 *
 * ## 打字机
 *
 * 逐字浮现，点一下可以立即全部显示（不给玩家等待的负担），
 * 全部显示后再点才继续。这条规则写在 [tapText] 里，是纯逻辑，可断言。
 */
class PrologueView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
) : FrameLayout(context) {

    var onFinished: (() -> Unit)? = null

    private val density = resources.displayMetrics.density

    private var paragraphs: List<String> = emptyList()
    private var scrollY = 0f
    private var contentHeight = 0f

    /** 已浮现的字符数（按全文计，跨段落连续）。 */
    private var revealed = 0f
    private var totalChars = 0
    private var lastNanos = 0L
    private var done = false

    /** 每秒浮现多少字。中文阅读速度约 6–8 字/秒。 */
    private val charsPerSecond = 9f

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        requestFocus()
    }

    /** 用这一局的角色填充序章 —— 序章要具体到「你」，不能是通用文案。 */
    fun bind(state: RunState) {
        paragraphs = buildParagraphs(state)
        totalChars = paragraphs.sumOf { it.length }
        revealed = 0f
        done = false
        lastNanos = 0L
        scrollY = 0f
        invalidate()
    }

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val max = (contentHeight - usableBottom()).coerceAtLeast(0f)
            scrollY = (scrollY + dy).coerceIn(0f, max)
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            tapText()
            return true
        }
    })

    /**
     * 点一下：没打完就先打完，打完了才继续。
     *
     * 这是纯状态转移，单独抽出来是为了能说清楚规则 ——
     * 「第一次点跳过动画、第二次点才离开」是很多游戏的做法，
     * 但如果实现成「一点就走」，玩家就永远读不完。
     */
    private fun tapText() {
        if (!done) {
            revealed = totalChars.toFloat()
            done = true
        } else {
            onFinished?.invoke()
        }
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    private fun usableBottom(): Float = height - 96f * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return
        if (paragraphs.isEmpty()) return

        drawBackdrop(canvas, W, H)
        advanceTyping()

        val pad = 26f * density
        val availW = W - pad * 2f

        val save = canvas.save()
        canvas.clipRect(0f, 0f, W, usableBottom())
        canvas.translate(0f, -scrollY)

        var y = 120f * density

        // 标题「序」
        val titleP = text.paint(XianDims.FS_TITLE, XianPalette.accentHi)
        titleP.letterSpacing = 0.3f
        canvas.drawText("序", pad, y, titleP)
        y += titleP.textSize * 0.5f

        // 标题下一道金线
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                pad, y, pad + 120f * density, y,
                XianPalette.accent, XianMaterial.withAlpha(XianPalette.accent, 0f),
                Shader.TileMode.CLAMP,
            )
            strokeWidth = 1.5f * density
        }
        canvas.drawLine(pad, y, pad + 120f * density, y, rule)
        y += 34f * density

        // 正文（按已浮现的字符数逐段裁切）
        val bodyP = text.paint(XianDims.FS_BODY + 1f, XianPalette.text1)
        bodyP.letterSpacing = 0.05f

        var budget = revealed
        for (para in paragraphs) {
            if (budget <= 0f) break
            val shown = if (budget >= para.length) para else para.substring(0, budget.toInt())
            budget -= para.length

            val lines = PortraitLayout.wrapLines(shown, availW) { text.visibleWidth(bodyP, it) }
            for (l in lines) {
                y += bodyP.textSize * 2.0f
                // 阴刻：正文也刻进玉里
                XianMaterial.engravedText(canvas, l, pad, y, bodyP, density, depth = 0.45f)
            }
            y += 22f * density
        }

        contentHeight = y + 40f * density
        canvas.restoreToCount(save)

        drawBottomHint(canvas, W, H)
    }

    /** 背景：序章插图 + 压暗 + 暗角。 */
    private fun drawBackdrop(canvas: Canvas, W: Float, H: Float) {
        val bmp = art.prologue
        if (bmp != null && bmp.width > 0) {
            val scale = Math.max(W / bmp.width, H / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val dx = (W - dw) / 2f
            val dy = (H - dh) / 2f
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), bgPaint)
            canvas.drawColor(0xA00A1018.toInt())
        } else {
            canvas.drawColor(XianPalette.bgBase)
        }
        XianMaterial.vignette(canvas, RectF(0f, 0f, W, H), 0xFF04070E.toInt(), 0.66f)
    }

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private fun advanceTyping() {
        val now = System.nanoTime()
        if (done) return
        if (lastNanos == 0L) {
            lastNanos = now
            return
        }
        val dt = (now - lastNanos) / 1_000_000_000f
        lastNanos = now
        revealed = (revealed + charsPerSecond * dt).coerceAtMost(totalChars.toFloat())
        if (revealed >= totalChars) done = true
        invalidate()
    }

    private fun drawBottomHint(canvas: Canvas, W: Float, H: Float) {
        val label = if (done) "轻点任意处，开始修行" else "轻点可跳过"
        val p = text.paint(XianDims.FS_LABEL, XianPalette.text2)
        p.letterSpacing = 0.18f
        p.textAlign = Paint.Align.CENTER
        val baseline = H - 54f * density
        canvas.drawText(label, W / 2f, baseline, p)
        p.textAlign = Paint.Align.LEFT

        // 一道呼吸感的下划线
        val pulse = (0.35f + 0.35f * Math.sin(System.currentTimeMillis() / 700.0)).toFloat()
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianMaterial.withAlpha(XianPalette.accentHi, pulse)
            strokeWidth = 1f * density
        }
        val w = text.visibleWidth(p, label)
        canvas.drawLine(W / 2f - w / 2f, baseline + 10f * density, W / 2f + w / 2f, baseline + 10f * density, lineP)
        invalidate()
    }

    private companion object {
        /**
         * 序章正文。**与角色绑定** —— 出身、灵根、道途都要出现在里面，
         * 否则玩家读到的是一段谁的都不属于的开场。
         */
        fun buildParagraphs(s: RunState): List<String> {
            val origin = s.origin?.label ?: "无名"
            val path = s.path?.label ?: "散修"
            val rootName = com.donghan.wanjie.engine.CharacterGen.GRADE_NAMES
                .getOrElse(s.rootGrade) { "凡体" }

            val base = mutableListOf(
                "天地间有一口气，可养人，可杀人，可延寿，可断命。凡人叫它风水，修士叫它灵气。",
                "你是${s.name}，${origin}出身。十六岁那年，仙门在山上测灵根，测出你是${rootName}——" +
                    "这一测，把你从凡人的世道里挑了出来。",
                "修行有用，也有代价。每走一步都要花时间：打坐一夜，闭关一年，游历一月。" +
                    "时间从寿元里扣，扣完了，人就坐化了。",
                "境界是一道道门槛：练气、筑基、金丹、元婴……每过一道，寿元上限就抬一截。" +
                    "所以修士都在抢时间——不是抢别人的，是抢自己的。",
                "你选了${path}。这条路往后怎么走，取决于你在哪里落脚、跟谁结缘、" +
                    "把洞府建在什么地方。",
                "山下有座石门。门后是云，也是路。",
            )
            if (s.pastLives > 0 && s.legacyNote.isNotBlank()) {
                base.add(1, "这是你重入轮回的第 ${s.pastLives + 1} 世。${s.legacyNote}")
            }
            return base
        }
    }
}
