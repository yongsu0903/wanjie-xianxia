package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.FrameLayout
import com.donghan.wanjie.engine.XianAi

/**
 * 服务商选择。
 *
 * ## 为什么给一张清单，而不是让玩家自己填地址
 *
 * 「任意 OpenAI 兼容接口」这句话对知道内情的人够了，对普通玩家等于没说 ——
 * 他不知道自己手上那家该填什么地址、什么模型名。
 * 三国那边直接摆了十几家：点了就填好，认得出名字就能用。
 *
 * ⚠ 端点与模型名**有保质期**。这张表是起点不是权威，
 * 选完仍然可以在设置页里改地址和模型名。
 */
class ProviderPickerView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
    private val current: XianAi.Config,
) : FrameLayout(context) {

    var onPick: ((XianAi.Provider) -> Unit)? = null
    var onBack: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private var scrollY = 0f
    private var contentHeight = 0f
    private val rowRects = mutableListOf<Pair<XianAi.Provider, RectF>>()
    private var backRect = RectF()

    private val rowH = ROW_H_DP * density
    private val gap = 8f * density
    private val listTop = 150f * density

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        requestFocus()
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
            if (backRect.contains(e.x, e.y)) {
                onBack?.invoke()
                return true
            }
            val cy = e.y + scrollY
            for ((p, r) in rowRects) {
                if (r.contains(e.x, cy)) {
                    onPick?.invoke(p)
                    return true
                }
            }
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    private fun usableBottom(): Float = height - 20f * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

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
        canvas.drawColor(0xE6060B14.toInt())

        val pad = 20f * density

        // 标题（固定，不随列表滚动）
        val titleP = text.paint(XianDims.FS_H1, XianPalette.text1)
        titleP.letterSpacing = 0.14f
        canvas.drawText("选择服务商", pad, 84f * density, titleP)

        val subP = text.paint(XianDims.FS_LABEL, XianPalette.text3)
        canvas.drawText("选一家即可，地址与模型名之后还能改", pad, 116f * density, subP)

        backRect = RectF(W - pad - 84f * density, 56f * density, W - pad, 56f * density + 40f * density)
        val btn = XianButton("返 回")
        btn.draw(canvas, backRect, density, text)

        // 列表
        val save = canvas.save()
        canvas.clipRect(0f, listTop - 8f * density, W, usableBottom())
        canvas.translate(0f, -scrollY)

        rowRects.clear()
        var y = listTop
        val here = XianAi.providerOf(current.baseUrl)
        for (p in XianAi.PROVIDERS) {
            val r = RectF(pad, y, W - pad, y + rowH)
            rowRects += p to r
            drawRow(canvas, r, p, p.id == here.id)
            y += rowH + gap
        }
        contentHeight = y - listTop
        canvas.restoreToCount(save)

        invalidate()
    }

    private fun drawRow(canvas: Canvas, r: RectF, p: XianAi.Provider, on: Boolean) {
        XianMaterial.jadePanel(canvas, r, density, art, selected = on, alpha = if (on) 250 else 228)

        val pad = 14f * density
        val nameP = text.paint(XianDims.FS_BODY, if (on) XianPalette.accentHi else XianPalette.text1)
        nameP.letterSpacing = 0.06f
        canvas.drawText(p.name, r.left + pad, r.top + 24f * density, nameP)

        val noteP = text.paint(XianDims.FS_TINY, XianPalette.text3)
        canvas.drawText(
            if (p.baseUrl.isBlank()) p.note else "${p.baseUrl}　${p.note}",
            r.left + pad, r.top + 46f * density, noteP,
        )

        if (p.needsVpn) {
            val vp = text.paint(XianDims.FS_TINY, XianPalette.danger)
            vp.textAlign = Paint.Align.RIGHT
            canvas.drawText("需外网", r.right - pad, r.top + 24f * density, vp)
            vp.textAlign = Paint.Align.LEFT
        } else if (on) {
            val tp = text.paint(XianDims.FS_TINY, XianPalette.accent)
            tp.textAlign = Paint.Align.RIGHT
            canvas.drawText("当前", r.right - pad, r.top + 24f * density, tp)
            tp.textAlign = Paint.Align.LEFT
        }

        // 右侧箭头
        val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.text3
            strokeWidth = 1.4f * density
            style = Paint.Style.STROKE
        }
        val ax = r.right - pad - 2f * density
        val ay = r.centerY()
        canvas.drawLine(ax - 6f * density, ay - 6f * density, ax, ay, ap)
        canvas.drawLine(ax, ay, ax - 6f * density, ay + 6f * density, ap)
    }

    private companion object {
        const val ROW_H_DP = 62f
    }
}
