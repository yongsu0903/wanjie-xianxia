package com.donghan.wanjie.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/**
 * 面板绘制基元。
 *
 * ## 从 CSS 到 Canvas 的对应关系
 *
 * | 原型 CSS | 这里的做法 |
 * |---|---|
 * | `linear-gradient(180deg, a, b, c)` 多段背景 | [drawVerticalGradient]，可给多档 |
 * | `repeating-linear-gradient(... 3px ... 4px)` 扫描线 | [ScanlineShader]：4px 高的贴片平铺 |
 * | `inset 1.5px 0 0` 左右金色端柱 | [drawEndPosts] |
 * | `inset 0 1px 0` 顶部亮线 | [drawTopSheen] |
 * | `box-shadow: 0 12px 28px` 外投影 | [drawDropShadow]（不依赖 setShadowLayer，见下） |
 * | `border-radius: 2px` | drawRoundRect 的 r=2dp |
 *
 * ## 为什么不直接用 `Paint.setShadowLayer`
 *
 * `setShadowLayer` 会把整个 View 拉到**软件渲染层**。主界面的叙事流是要滚动的，
 * 一旦落到软件层，滑动会明显掉帧。这里改成「先画一个弥散矩形当投影」，
 * 全程走硬件层。
 */
object XianSurface {

    private var scanlineShader: BitmapShaderCache? = null

    /** 扫描线贴片缓存。1×4dp 的小图平铺，比每帧画几十条线便宜得多。 */
    private class BitmapShaderCache(val period: Int, val line: Int, val color: Int) {
        val bitmap: Bitmap by lazy {
            val bmp = Bitmap.createBitmap(1, period, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp)
            val p = Paint().apply { this.color = this@BitmapShaderCache.color }
            cv.drawRect(0f, 0f, 1f, line.toFloat(), p)
            bmp
        }
    }

    /**
     * 扫描线纹理画笔（交给 [drawWithScanlines] 使用）。
     *
     * @param alpha 纹理不透明度（原型里是 `oklch(0% 0 0 / .10)`，即 10% 黑）
     */
    fun scanlinePaint(density: Float, alpha: Float = 0.10f): Paint {
        val period = (XianDims.SCANLINE_PERIOD * density).toInt().coerceAtLeast(2)
        val line = (XianDims.SCANLINE_LINE * density).toInt().coerceAtLeast(1)
        val color = ((alpha * 255).toInt() shl 24) // 纯黑，只变 alpha
        val cache = scanlineShader?.takeIf {
            it.period == period && it.line == line && it.color == color
        } ?: BitmapShaderCache(period, line, color).also { scanlineShader = it }

        return Paint().apply {
            isAntiAlias = false
            shader = android.graphics.BitmapShader(
                cache.bitmap,
                Shader.TileMode.REPEAT,
                Shader.TileMode.REPEAT,
            )
        }
    }

    /**
     * 画一块「黑曜石板」面板：竖向渐变底 + 扫描线 + 边框 + 端柱 + 顶部亮线。
     *
     * 这是整个界面里最常用的一块 —— 卡片、面板、对话框都走它，
     * 保证质感统一（这也是原型里一整套 box-shadow 的共同公式）。
     */
    fun drawPanel(
        canvas: Canvas,
        rect: RectF,
        density: Float,
        topColor: Int = XianPalette.bgSurface,
        bottomColor: Int = XianPalette.bgBase,
        borderColor: Int = XianPalette.borderSub,
        radiusDp: Float = XianDims.R_SM,
        withScanlines: Boolean = true,
        withEndPosts: Boolean = true,
        alpha: Int = 255,
    ) {
        val r = radiusDp * density
        val alphaF = alpha / 255f

        // 1) 底：竖向渐变
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(withAlpha(topColor, alphaF), withAlpha(bottomColor, alphaF)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, r, r, bg)

        // 2) 扫描线（裁剪在面板范围内，免得溢到外面）
        if (withScanlines) {
            val save = canvas.save()
            canvas.clipRect(rect.left, rect.top, rect.right, rect.bottom)
            canvas.drawRect(rect, scanlinePaint(density))
            canvas.restoreToCount(save)
        }

        // 3) 边框
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = borderColor
        }
        canvas.drawRoundRect(rect, r, r, border)

        // 4) 左右金色端柱（inset 1.5px 0 0）
        if (withEndPosts) {
            drawEndPosts(canvas, rect, density, r)
        }

        // 5) 顶部亮线（inset 0 1px 0）
        drawTopSheen(canvas, rect, density, r)
    }

    /**
     * 左右金色端柱。
     *
     * 原型：`inset 1.5px 0 0 <金>` 与 `inset -1.5px 0 0 <金>` ——
     * 两侧各一条细金线，是「鎏金铜牌」的识别特征。去掉它面板会立刻变成普通灰盒子。
     */
    fun drawEndPosts(canvas: Canvas, rect: RectF, density: Float, radius: Float) {
        val w = XianDims.END_POST * density
        val inset = radius * 0.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(XianPalette.accentDim, 0.85f) }

        // 左
        canvas.drawRect(
            rect.left,
            rect.top + inset,
            rect.left + w,
            rect.bottom - inset,
            p,
        )
        // 右
        canvas.drawRect(
            rect.right - w,
            rect.top + inset,
            rect.right,
            rect.bottom - inset,
            p,
        )
    }

    /** 顶部一道亮线（inset 0 1px 0），让面板有「受光边」。 */
    fun drawTopSheen(canvas: Canvas, rect: RectF, density: Float, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(0xFFFFFFFF.toInt(), 0.10f)
        }
        val inset = radius
        canvas.drawRect(rect.left + inset, rect.top, rect.right - inset, rect.top + XianDims.HAIRLINE * density, p)
    }

    /**
     * 外投影。
     *
     * 不调 setShadowLayer（会强制软件层），而是画几层半透明矩形模拟弥散。
     * 层数少（3 层）足够在手机屏上看不出台阶，且开销恒定。
     */
    fun drawDropShadow(canvas: Canvas, rect: RectF, density: Float, radius: Float, strength: Float = 1f) {
        val layers = 3
        val maxSpread = 10f * density
        for (i in layers downTo 1) {
            val t = i.toFloat() / layers
            val spread = maxSpread * t
            val a = (0.20f * strength / layers) * (layers - i + 1) / layers
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(0xFF000000.toInt(), a)
            }
            val r = RectF(rect)
            r.inset(-spread, -spread)
            r.offset(0f, 3f * density * t)
            canvas.drawRoundRect(r, radius + spread, radius + spread, p)
        }
    }

    /**
     * 金色渐变文字。
     *
     * 原型里标题用 `linear-gradient` 挂到背景再 `background-clip:text`；
     * Canvas 里等价做法是把 LinearGradient 挂到 Paint.shader 上直接画字。
     */
    fun gradientTextPaint(
        textSize: Float,
        left: Float,
        right: Float,
        colors: IntArray = intArrayOf(XianPalette.accentDim, XianPalette.text1, XianPalette.accentHi),
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSize
        shader = LinearGradient(left, 0f, right, 0f, colors, null, Shader.TileMode.CLAMP)
    }

    /** 把颜色按 alpha 乘算（保留原 alpha 通道的比例）。 */
    fun withAlpha(color: Int, alpha: Float): Int {
        val a = ((color ushr 24 and 0xFF) * alpha).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }
}
