package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.FrameLayout
import com.donghan.wanjie.engine.PortraitLayout

/**
 * 新手引导 —— 只在第一次进主界面时出现一次。
 *
 * ## 为什么要有
 *
 * 主界面有九块面板、一个输入框、四个快捷格、两条状态条。
 * 序章讲完了世界，但没讲**怎么玩**。玩家进来第一眼是懵的：
 * 手该放哪、能做什么、这一屏哪个是可以点的。
 *
 * ## 做法
 *
 * 不是做一个长长的教学关，而是**把界面指一遍**：
 * 压暗全屏，只亮出当前要说的那一块，底下配一句人话。
 * 四步，每步一两句，读完就完。
 *
 * ## 一步一条规矩
 *
 * 每步只讲一件事。讲两件，玩家两件都记不住。
 */
class TutorialView(
    context: Context,
    private val text: XianText,
    private val layout: PortraitLayout.Rects,
) : FrameLayout(context) {

    var onFinished: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private var step = 0
    private var cardRect = RectF()
    private var btnRect = RectF()

    /** 四步：高亮哪一块、说什么。 */
    private data class Step(
        val highlight: (PortraitLayout.Rects) -> RectF,
        val title: String,
        val body: String,
    )

    private val steps = listOf(
        Step(
            highlight = { r -> RectF(r.topBar.left, r.topBar.top, r.topBar.right, r.topBar.bottom) },
            title = "顶上这一条：你还有多少日子",
            body = "左边是名字与境界，右边那条金的是寿元——它只会少，不会多。\n" +
                "突破能把它拉长一截，但每次突破都要拿命去赌。",
        ),
        Step(
            highlight = { r -> RectF(r.rail.left, r.rail.top, r.rail.right, r.rail.bottom) },
            title = "左边这一竖：九块牌子",
            body = "道体看自己，功法看所学，宗门看门路。\n" +
                "点一下切开，再点一下退回叙事。想知道什么，都在这。",
        ),
        Step(
            highlight = { r -> RectF(r.actionBar.left, r.actionBar.top, r.actionBar.right, r.actionBar.bottom) },
            title = "下边这一条：你怎么活",
            body = "上面那行字是你说话的地方——写什么都行，写「往西走看看那片塌山」也行。\n" +
                "下面四个格子是常用的快捷：打坐、闭关、游历、坊市。",
        ),
        Step(
            highlight = { r ->
                // 最后一步把输入框本身圈出来
                val L = PortraitLayout.actionBarLayout(
                    PortraitLayout.Box(r.actionBar.left, r.actionBar.top, r.actionBar.right, r.actionBar.bottom),
                    context.resources.displayMetrics.density,
                    ActionResolverKindCount,
                )
                RectF(L.input.left, L.input.top, L.input.right, L.input.bottom)
            },
            title = "先写一句试试",
            body = "打坐闭关由系统结算，不花钱。\n" +
                "其余的事——探路、动手、结交——由那位「说书人」接着往下编。",
        ),
    )

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            // 点按钮或点空白都往下走一步
            advance()
            return true
        }
    })

    private fun advance() {
        if (step >= steps.lastIndex) {
            onFinished?.invoke()
            onFinished = null
        } else {
            step++
            invalidate()
        }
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        val s = steps[step]
        val hole = s.highlight(layout).apply { inset(-6f * density, -6f * density) }
        val r = XianDims.R_MD * density

        // 压暗全屏，只留一个洞
        val path = Path().apply {
            addRect(0f, 0f, W, H, Path.Direction.CW)
            addRoundRect(hole, r, r, Path.Direction.CCW)
        }
        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD90A0F18.toInt()
        }
        canvas.drawPath(path, scrim)

        // 高亮框：一道金边
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = XianMaterial.withAlpha(XianPalette.accentHi, 0.85f)
        }
        canvas.drawRoundRect(hole, r, r, edge)

        // 说明卡片：放在洞的下面（洞在底部时放上面）
        drawCard(canvas, W, H, hole, s)
    }

    private fun drawCard(canvas: Canvas, W: Float, H: Float, hole: RectF, s: Step) {
        val pad = 22f * density
        val titleP = text.paint(XianDims.FS_H2 - 2f, XianPalette.accentHi)
        titleP.letterSpacing = 0.08f
        val bodyP = text.paint(XianDims.FS_BODY - 1f, XianPalette.text1)
        bodyP.letterSpacing = 0.03f

        // ── 先定「卡片多宽、放哪边」，再拿这个宽度折行，最后才算高度 ──
        // 顺序反了的话，窄卡片会按宽卡片的宽度折行，正文直接溢出。
        //
        // 三种摆法，按洞的形状选：
        //   洞很高（整条导轨）→ 放**右边**，否则卡片会盖住要高亮的东西
        //   洞在下半屏     → 放上面
        //   其余          → 放下面
        val isTall = hole.height() > H * 0.55f
        val rightX = hole.right + 14f * density
        val beside = isTall && rightX + 200f * density < W
        val cardLeft = if (beside) rightX else pad
        val cardRight = if (beside) W - pad else W - pad
        val w = cardRight - cardLeft

        val wrapped = s.body.split("\n").map { l ->
            PortraitLayout.wrapLines(l, w - 28f * density) { text.visibleWidth(bodyP, it) }
        }
        var bodyH = 0f
        wrapped.forEach { bodyH += it.size * bodyP.textSize * 1.7f }
        val cardH = 28f * density + titleP.textSize * 1.5f + bodyH + 56f * density

        val cardTop = if (beside) {
            (hole.top + 40f * density).coerceAtMost(H - cardH - 20f * density)
        } else {
            val below = hole.bottom + 20f * density
            if (below + cardH < H - 20f * density) {
                below
            } else {
                (hole.top - 20f * density - cardH).coerceAtLeast(20f * density)
            }
        }
        cardRect = RectF(cardLeft, cardTop, cardRight, cardTop + cardH)
        XianMaterial.jadePanel(canvas, cardRect, density, null, alpha = 250)
        XianMaterial.ornamentCorners(canvas, cardRect, null, 40f, density, alpha = 40)

        var y = cardRect.top + 26f * density
        canvas.drawText(s.title, cardRect.left + 14f * density, y, titleP)
        y += titleP.textSize * 0.7f

        for (para in wrapped) {
            for (l in para) {
                y += bodyP.textSize * 1.7f
                canvas.drawText(l, cardRect.left + 14f * density, y, bodyP)
            }
        }

        // 下一步按钮
        val bw = 108f * density
        val bh = 38f * density
        btnRect = RectF(
            cardRect.right - 14f * density - bw,
            cardRect.bottom - 12f * density - bh,
            cardRect.right - 14f * density,
            cardRect.bottom - 12f * density,
        )
        XianMaterial.jadePanel(canvas, btnRect, density, null, selected = true)
        val bp = text.paint(XianDims.FS_BUTTON - 1f, XianPalette.accentHi)
        bp.letterSpacing = 0.16f
        val label = if (step == steps.lastIndex) "开 始" else "下 一 步"
        text.drawTextCentered(
            canvas, label, btnRect.centerX(),
            text.baselineFor(bp, btnRect.top, btnRect.bottom), bp,
        )

        // 步数
        val sp = text.paint(XianDims.FS_TINY, XianPalette.text3)
        canvas.drawText(
            "${step + 1} / ${steps.size}",
            cardRect.left + 14f * density, cardRect.bottom - 18f * density, sp,
        )
    }

    private companion object {
        /** 与行动条格数一致；这里只需要个数，取 4。 */
        const val ActionResolverKindCount = 4
    }
}
