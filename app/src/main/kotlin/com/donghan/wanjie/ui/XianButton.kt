package com.donghan.wanjie.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/**
 * 鎏金铜牌按钮。
 *
 * ## 这块按钮是怎么来的
 *
 * 用户最初的反馈是「按钮样式 美工太一般了」。原型 CSS 因此改过一版：
 * 从「网上的渐变 + 描边」改成**有材质感的铜牌**——
 *
 *   ① 竖向渐变底（上亮下暗，模拟受光的金属面）
 *   ② 拉丝扫描线纹理
 *   ③ 左右金色端柱（牌子的包边）
 *   ④ 顶面亮线 + 底面暗线（厚度）
 *   ⑤ 中缝一道细金线（牌面接缝）
 *   ⑥ 一道斜向高光扫过（光泽）
 *   ⑦ 按下时整体下沉、高光收窄、字跟着一起沉（物理反馈）
 *   ⑧ 禁用态换成 45° 斜纹（明确的「不可用」，不是只调低透明度）
 *
 * 这八条在 Canvas 里逐条复刻。**不是拷贝代码**（CSS → Canvas 是两套 API），
 * 而是照着同一份材质配方重新实现。
 */
class XianButton(
    val label: String,
    var onClick: (() -> Unit)? = null,
) {
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) pressed = false
        }
    var pressed: Boolean = false

    /** 按下进程 0–1，供动画插值。0 = 抬起，1 = 完全按下。 */
    var pressProgress: Float = 0f

    /** 命中测试。@return 是否落在按钮内 */
    fun hitTest(rect: RectF, x: Float, y: Float, slopDp: Float = 0f, density: Float = 1f): Boolean {
        val s = slopDp * density
        return x >= rect.left - s && x <= rect.right + s && y >= rect.top - s && y <= rect.bottom + s
    }

    fun draw(
        canvas: Canvas,
        rect: RectF,
        density: Float,
        xianText: XianText,
        labelOverride: String? = null,
    ) {
        val shown = labelOverride ?: label
        val r = XianDims.R_SM * density

        if (!enabled) {
            drawDisabled(canvas, rect, r, density)
        } else {
            drawEnabled(canvas, rect, r, density)
        }

        val sink = if (enabled) pressProgress * 1.5f * density else 0f
        val p = xianText.paint(
            XianDims.FS_BUTTON,
            if (enabled) XianPalette.accentHi else XianPalette.textDisabled,
        )
        p.letterSpacing = XianDims.LS_BUTTON
        val baseline = xianText.baselineFor(p, rect.top + sink, rect.bottom + sink)
        xianText.drawTextCentered(canvas, shown, rect.centerX(), baseline, p)
    }

    private fun drawEnabled(canvas: Canvas, rect: RectF, r: Float, density: Float) {
        val sink = pressProgress * 1.5f * density
        val body = RectF(rect.left, rect.top + sink, rect.right, rect.bottom + sink)

        // ① 竖向渐变底：三档，上亮下暗
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                body.left, body.top, body.left, body.bottom,
                intArrayOf(COLOR_BODY_TOP, COLOR_BODY_MID, COLOR_BODY_BOT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(body, r, r, bg)

        // ② 拉丝扫描线
        val save = canvas.save()
        canvas.clipRect(body)
        canvas.drawRect(body, XianSurface.scanlinePaint(density, if (pressed) 0.14f else 0.10f))
        canvas.restoreToCount(save)

        // ③ 中缝金线（牌面接缝）—— 这一条是「铜牌」而不是「色块」的关键
        val seam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.accent, if (pressed) 0.08f else 0.14f)
            strokeWidth = XianDims.HAIRLINE * density
        }
        val cy = body.centerY()
        canvas.drawLine(body.left + r * 2f, cy, body.right - r * 2f, cy, seam)

        // ④ 顶部亮线 + 底部暗线（厚度）
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.accentHi, if (pressed) 0.16f else 0.24f)
        }
        canvas.drawRect(
            body.left + r, body.top,
            body.right - r, body.top + XianDims.HAIRLINE * density, sheen,
        )
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(0xFF000000.toInt(), 0.78f)
        }
        canvas.drawRect(
            body.left + r, body.bottom - XianDims.HAIRLINE * density,
            body.right - r, body.bottom, shade,
        )

        // ⑤ 边框
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = XianSurface.withAlpha(XianPalette.accent, 0.46f)
        }
        canvas.drawRoundRect(body, r, r, border)

        // ⑥ 左右端柱
        XianSurface.drawEndPosts(canvas, body, density, r)

        // ⑦ 斜向高光扫过
        val shineSave = canvas.save()
        canvas.clipRect(body)
        val shineW = body.width() * (if (pressed) 0.10f else 0.16f)
        val sx = body.left + body.width() * (if (pressed) 0.72f else 0.62f)
        val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                sx - shineW, body.top, sx + shineW, body.bottom,
                intArrayOf(
                    XianSurface.withAlpha(0xFFFFFFFF.toInt(), 0f),
                    XianSurface.withAlpha(0xFFFFFFFF.toInt(), if (pressed) 0.03f else 0.055f),
                    XianSurface.withAlpha(0xFFFFFFFF.toInt(), 0f),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(body, shine)
        canvas.restoreToCount(shineSave)
    }

    /** 禁用态：45° 斜纹 + 冷灰字。 */
    private fun drawDisabled(canvas: Canvas, rect: RectF, r: Float, density: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(COLOR_DISABLED_TOP, COLOR_DISABLED_BOT),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, r, r, bg)

        val save = canvas.save()
        canvas.clipRect(rect)
        canvas.rotate(45f, rect.centerX(), rect.centerY())
        val big = RectF(rect)
        val d = rect.width() + rect.height()
        big.inset(-d, -d)
        canvas.drawRect(big, XianSurface.scanlinePaint(density, 0.022f))
        canvas.restoreToCount(save)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = XianSurface.withAlpha(XianPalette.borderSub, 0.6f)
        }
        canvas.drawRoundRect(rect, r, r, border)
    }

    private companion object {
        // 铜牌底色：深蓝黑，上亮下暗（原型里是三层 oklch(15%/9%/6% 0.026 250)）
        const val COLOR_BODY_TOP = 0xFF16213C.toInt()
        const val COLOR_BODY_MID = 0xFF0B1120.toInt()
        const val COLOR_BODY_BOT = 0xFF05080F.toInt()
        const val COLOR_DISABLED_TOP = 0xFF0A0D16.toInt()
        const val COLOR_DISABLED_BOT = 0xFF05070C.toInt()
    }
}
