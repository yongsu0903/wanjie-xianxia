package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 炼丹控火 / 七纹落刀微交互过场（纯原生 Canvas，零外部依赖）。
 *
 * 1.6 秒星环控火仪式：光针沿玄紫星环游走，在流金区轻触即可落火/落刀，
 * 也可点击下方「一键跳过」直接结算。实际成败概率仍 100% 归 `engine-core` 权威把关。
 */
class RitualOverlayView(
    context: Context,
    private val text: XianText,
    private val title: String,
    private val subtitle: String,
) : View(context) {

    var onCompleted: ((hitSweetSpot: Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var startNanos = 0L
    private var done = false
    private var skipRect = RectF()
    private var currentAngleDeg = 0f

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN || done) return true
        done = true
        val skipped = skipRect.contains(e.x, e.y)
        val hitSweet = !skipped && abs(normalizeDeg(currentAngleDeg - 270f)) <= 28f
        performHapticFeedback(
            if (hitSweet) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.VIRTUAL_KEY,
        )
        onCompleted?.invoke(hitSweet)
        onCompleted = null
        return true
    }

    private fun normalizeDeg(d: Float): Float {
        var v = d % 360f
        if (v > 180f) v -= 360f
        if (v < -180f) v += 360f
        return v
    }

    override fun onDraw(canvas: Canvas) {
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        val now = System.nanoTime()
        if (startNanos == 0L) startNanos = now
        val t = (now - startNanos) / 1_000_000_000f

        // 暗幕
        canvas.drawColor(0xD8050412.toInt())

        val cx = W / 2f
        val cy = H * 0.45f
        val radius = (W * 0.28f).coerceIn(72f * density, 118f * density)

        // 玄紫星盘底环
        CelestialDraw.drawAstrolabe(canvas, cx, cy, radius * 1.18f, density, t, 0.85f)

        val ringBox = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f * density
        p.color = XianMaterial.withAlpha(XianPalette.astralDim, 0.7f)
        canvas.drawCircle(cx, cy, radius, p)

        // 顶部流金最佳火候区（242°..298°）
        p.color = XianPalette.accentHi
        canvas.drawArc(ringBox, 242f, 56f, false, p)

        // 游走灵光针
        currentAngleDeg = (t * 240f) % 360f
        val rad = Math.toRadians(currentAngleDeg.toDouble())
        val nx = cx + (cos(rad) * radius).toFloat()
        val ny = cy + (sin(rad) * radius).toFloat()
        p.style = Paint.Style.FILL
        p.color = XianPalette.jade
        canvas.drawCircle(nx, ny, 7.5f * density, p)
        p.color = XianPalette.text1
        canvas.drawCircle(nx, ny, 3.5f * density, p)

        // 中央标题与提示
        val tp = text.paint(XianDims.FS_H2, XianPalette.accentHi)
        text.drawTextCentered(canvas, title, cx, cy - 4f * density, tp)
        val sp = text.paint(XianDims.FS_LABEL, XianPalette.text2)
        text.drawTextCentered(canvas, subtitle, cx, cy + 22f * density, sp)

        val guideP = text.paint(XianDims.FS_TINY, XianPalette.astralHi)
        text.drawTextCentered(canvas, "光点掠过顶部流金区时轻触屏幕落定", cx, cy + radius + 34f * density, guideP)

        // 跳过按钮
        val sw = 96f * density
        val sh = 32f * density
        skipRect = RectF(cx - sw / 2f, cy + radius + 54f * density, cx + sw / 2f, cy + radius + 54f * density + sh)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = XianPalette.borderSub
        canvas.drawRoundRect(skipRect, 3f * density, 3f * density, p)
        val skipP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        text.drawTextCentered(canvas, "直接落成", skipRect.centerX(), text.baselineFor(skipP, skipRect.top, skipRect.bottom), skipP)

        if (!done) {
            postInvalidateOnAnimation()
        }
    }
}
