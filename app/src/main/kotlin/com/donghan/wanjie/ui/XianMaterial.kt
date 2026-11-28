package com.donghan.wanjie.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/**
 * 材质层 —— 「灵玉琉璃」观感的实现。
 *
 * ## 为什么单独一层
 *
 * 扁平 UI 与 3A 观感的差别不在配色，在于**每个元素是否被当成有厚度的物体**：
 *
 *   扁平：一个色块 + 一圈描边
 *   有厚度：底色渐变 + 表面纹理 + 内阴影（下缘）+ 边缘高光（上缘）+ 外投影
 *
 * 这五层叠起来，眼睛会读成「一块玉」，而不是「一个矩形」。
 * 所有面板、卡片、按钮都走这里，才不会各画各的、厚薄不一。
 *
 * ## 性能
 *
 * Paint 全部复用（[p] / [sp]），`onDraw` 里不 new。渐变 shader 每次重建是必要的
 * （矩形不同），但只在绘制的几十个矩形上发生，不是逐个像素的东西。
 */
object XianMaterial {

    /** 复用的实心画笔。 */
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 复用的 shader 画笔。 */
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 复用的路径（角饰裁切）。 */
    private val clipPath = Path()

    // ── 玉简面板 ────────────────────────────────────────────────────

    /**
     * 画一块玉简。
     *
     * @param selected 选中态：底色略亮、边缘金线更实
     * @param art 玉石纹理；为 null 时退化为纯渐变（观感掉档但不崩）
     * @param glow 内发光强度 0–1（选中/强调时给一点，像玉里有光）
     */
    fun jadePanel(
        canvas: Canvas,
        rect: RectF,
        density: Float,
        art: XianArt?,
        selected: Boolean = false,
        glow: Float = 0f,
        alpha: Int = 255,
    ) {
        val r = XianDims.R_SM * density

        // 1) 底色：竖向渐变（上亮下暗）—— 光从上方来
        val top = if (selected) GLASS_TOP_SEL else GLASS_TOP
        val bottom = if (selected) GLASS_BOT_SEL else GLASS_BOT
        sp.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            top, bottom, Shader.TileMode.CLAMP,
        )
        sp.alpha = alpha
        canvas.drawRoundRect(rect, r, r, sp)

        // 2) 玉石纹理：极低透明度叠上去。这一层决定了「是石头不是塑料」
        art?.jadeShader(1f)?.let { sh ->
            sp.shader = sh
            sp.alpha = (18 * alpha / 255)
            canvas.drawRoundRect(rect, r, r, sp)
        }

        // 3) 内阴影：下缘一条暗带 —— 让面看起来是凹进去/有厚度
        sp.shader = LinearGradient(
            rect.left, rect.bottom - rect.height() * 0.45f,
            rect.left, rect.bottom,
            0x00000000, 0x66000000, Shader.TileMode.CLAMP,
        )
        sp.alpha = alpha
        canvas.drawRoundRect(rect, r, r, sp)

        // 4) 内发光：玉里有光
        if (glow > 0f) {
            sp.shader = RadialGradient(
                rect.centerX(), rect.top + rect.height() * 0.25f,
                rect.width() * 0.75f,
                withAlpha(XianPalette.jade, glow * 0.16f), 0x00000000,
                Shader.TileMode.CLAMP,
            )
            sp.alpha = alpha
            canvas.drawRoundRect(rect, r, r, sp)
        }

        // 5) 边缘高光：上缘一条亮线，下缘一条暗线
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f * density
        p.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.top,
            0x00000000, if (selected) HILITE_GOLD else HILITE_COLD, Shader.TileMode.CLAMP,
        )
        p.alpha = alpha
        canvas.drawLine(rect.left + r, rect.top, rect.right - r, rect.top, p)
        p.shader = null

        // 6) 描边
        p.strokeWidth = XianDims.HAIRLINE * density
        p.color = if (selected) withAlpha(XianPalette.accent, 0.55f) else XianPalette.borderSub
        p.style = Paint.Style.STROKE
        p.alpha = alpha
        canvas.drawRoundRect(rect, r, r, p)

        p.alpha = 255
        p.style = Paint.Style.FILL
        sp.alpha = 255
        sp.shader = null
    }

    // ── 阴刻文字 ────────────────────────────────────────────────────

    /**
     * 阴刻：字下方一道亮线、上方一道暗影。
     *
     * 这是让文字「嵌进玉石里」而不是「浮在上面」的关键。
     * 只有 0.6dp 的偏移，肉眼说不出为什么，但去掉就会立刻变回普通文字。
     */
    fun engravedText(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        paint: Paint,
        density: Float,
        depth: Float = 0.7f,
    ) {
        val savedColor = paint.color
        val d = depth * density

        paint.color = DARK_ENGRAVE
        canvas.drawText(text, x, baselineY + d, paint)

        paint.color = LIGHT_ENGRAVE
        canvas.drawText(text, x, baselineY - d * 0.55f, paint)

        paint.color = savedColor
        canvas.drawText(text, x, baselineY, paint)
    }

    // ── 祥云角饰 ────────────────────────────────────────────────────

    /**
     * 四角祥云。
     *
     * 一张图旋转四次复用 —— 而不是生成四张，避免四角花纹不一致。
     * 用 `alpha` 压到很低（默认 ~26%）：它是「有没有那口气」的区别，不是主体。
     */
    fun ornamentCorners(
        canvas: Canvas,
        rect: RectF,
        art: XianArt?,
        sizeDp: Float,
        density: Float,
        alpha: Int = 66,
    ) {
        val bmp = art?.ornament ?: return
        val s = sizeDp * density
        // 原图是左上角朝内的 L 形；左上角直接用，其余三个旋转 90/180/270
        val corners = arrayOf(
            floatArrayOf(rect.left, rect.top, 0f),
            floatArrayOf(rect.right, rect.top, 90f),
            floatArrayOf(rect.right, rect.bottom, 180f),
            floatArrayOf(rect.left, rect.bottom, 270f),
        )
        p.alpha = alpha
        for ((i, c) in corners.withIndex()) {
            val save = canvas.save()
            canvas.rotate(c[2], c[0], c[1])
            val dst = if (i < 2) {
                RectF(c[0], c[1], c[0] + s, c[1] + s)
            } else {
                RectF(c[0] - s, c[1] - s, c[0], c[1])
            }
            // 旋转后坐标系变了，统一按「左上角」画
            canvas.drawBitmap(bmp, null, dst, p)
            canvas.restoreToCount(save)
        }
        p.alpha = 255
    }

    /**
     * 四边雕花外框，铺在最上层。
     *
     * 用一张整图拉伸到全屏 —— 它自带四角与中边纹样，不需要切。
     * alpha 很低（约 45%）：这是「这扇窗有框」的暗示，不是装饰主体。
     */
    fun drawFrame(
        canvas: Canvas,
        art: XianArt?,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        alpha: Int = 96,
    ) {
        val bmp = art?.frame ?: return
        p.alpha = alpha
        canvas.drawBitmap(bmp, null, RectF(left, top, left + width, top + height), p)
        p.alpha = 255
    }

    /**
     * 按目标矩形的比例**裁切**源图，而不是拉伸。
     *
     * 直接把方图 draw 进宽框会把人像压扁（真机上一眼就看出来）。
     * 这里取源图正中、与目标同比例的一块，再铺满目标框。
     */
    fun drawBitmapCover(
        canvas: Canvas,
        bmp: Bitmap,
        dst: RectF,
        paint: Paint,
        anchorTop: Boolean = false,
        /**
         * 裁切窗口在源图上的垂直中心（0=顶，1=底）。
         *
         * 人像的脸通常在画面上部 30–40%：按 0.35 定位，
         * 横条就不会从额头切到下巴。默认 0.5 居中。
         */
        focusY: Float = 0.5f,
    ) {
        if (bmp.width <= 0 || bmp.height <= 0 || dst.width() <= 0f || dst.height() <= 0f) return
        val dstRatio = dst.width() / dst.height()
        val srcRatio = bmp.width.toFloat() / bmp.height
        val sw: Int
        val sh: Int
        if (srcRatio > dstRatio) {
            sh = bmp.height
            sw = (bmp.height * dstRatio).toInt().coerceAtLeast(1)
        } else {
            sw = bmp.width
            sh = (bmp.width / dstRatio).toInt().coerceAtLeast(1)
        }
        val sx = (bmp.width - sw) / 2
        val maxSy = (bmp.height - sh).coerceAtLeast(0)
        val sy = when {
            anchorTop -> 0
            else -> (focusY * bmp.height - sh / 2f).toInt().coerceIn(0, maxSy)
        }
        canvas.drawBitmap(
            bmp,
            android.graphics.Rect(sx, sy, sx + sw, sy + sh),
            dst,
            paint,
        )
    }

    // ── 氛围 ────────────────────────────────────────────────────────

    /** 四周压暗（vignette）。让中间的内容自然成为焦点。 */
    fun vignette(canvas: Canvas, rect: RectF, color: Int, strength: Float) {
        sp.shader = RadialGradient(
            rect.centerX(), rect.centerY(),
            Math.max(rect.width(), rect.height()) * 0.72f,
            0x00000000, withAlpha(color, strength),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect, sp)
        sp.shader = null
    }

    /** 柔和光晕（灵光点、光源）。 */
    fun glow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, alpha: Float) {
        if (radius <= 0f || alpha <= 0f) return
        sp.shader = RadialGradient(
            cx, cy, radius,
            withAlpha(color, alpha), 0x00000000,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, sp)
        sp.shader = null
    }

    /** 一条从上方斜射下来的体积光。 */
    fun lightShaft(
        canvas: Canvas,
        x: Float, top: Float, width: Float, height: Float,
        color: Int, alpha: Float,
    ) {
        if (width <= 0f || alpha <= 0f) return
        sp.shader = LinearGradient(
            x, top, x, top + height,
            withAlpha(color, alpha), 0x00000000,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(x, top, x + width, top + height, sp)
        sp.shader = null
    }

    // ── 工具 ────────────────────────────────────────────────────────

    /** 把颜色按比例混入透明度。 */
    fun withAlpha(color: Int, a: Float): Int {
        val alpha = (a.coerceIn(0f, 1f) * 255).toInt()
        return (alpha shl 24) or (color and 0x00FFFFFF)
    }

    /** 在 canvas 上裁出圆角矩形区域（画角饰/纹理时不让它溢出面板）。 */
    fun clipRoundRect(canvas: Canvas, rect: RectF, radius: Float) {
        clipPath.reset()
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)
    }

    // ── 星宿道阵与器物控件（A+C 视觉语言）──────────────────────────

    /**
     * 星宿阵眼环：外细环 + 八方星宿刻度点 + 四向短芒。
     * 用于顶栏境界徽标、设置页阵眼灯、本命法宝光晕。
     */
    fun drawConstellationRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        density: Float,
        active: Boolean = true,
    ) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = XianDims.HAIRLINE * density
        p.color = withAlpha(color, if (active) 0.55f else 0.25f)
        canvas.drawCircle(cx, cy, radius, p)

        p.color = withAlpha(color, if (active) 0.28f else 0.14f)
        canvas.drawCircle(cx, cy, radius * 0.78f, p)

        // 八方星宿刻度点
        p.style = Paint.Style.FILL
        val dotR = (if (active) 1.4f else 1.0f) * density
        for (i in 0 until 8) {
            val ang = i * Math.PI / 4.0
            val px = cx + (radius * Math.cos(ang)).toFloat()
            val py = cy + (radius * Math.sin(ang)).toFloat()
            p.color = withAlpha(color, if (i % 2 == 0 && active) 0.85f else 0.42f)
            canvas.drawCircle(px, py, if (i % 2 == 0) dotR else dotR * 0.7f, p)
        }
        p.alpha = 255
    }

    /**
     * 印章小标（黄阶 / 玄阶 / 主修 / 本命 / 内损）。返回绘制总宽。
     */
    fun drawSealBadge(
        canvas: Canvas,
        text: XianText,
        label: String,
        left: Float,
        centerY: Float,
        color: Int,
        density: Float,
        filled: Boolean = false,
    ): Float {
        val tp = text.paint(XianDims.FS_TINY, color)
        tp.letterSpacing = 0.06f
        val padX = 6f * density
        val h = 17f * density
        val w = text.visibleWidth(tp, label) + padX * 2f
        val rect = RectF(left, centerY - h / 2f, left + w, centerY + h / 2f)
        val r = XianDims.R_SM * density

        p.style = Paint.Style.FILL
        p.color = withAlpha(color, if (filled) 0.22f else 0.10f)
        canvas.drawRoundRect(rect, r, r, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = XianDims.HAIRLINE * density
        p.color = withAlpha(color, if (filled) 0.78f else 0.48f)
        canvas.drawRoundRect(rect, r, r, p)

        p.style = Paint.Style.FILL
        p.alpha = 255
        canvas.drawText(label, rect.left + padX, text.baselineFor(tp, rect.top, rect.bottom), tp)
        return w
    }

    /**
     * 五行灵根彩柱（金木水火土五色分格能量条）。
     */
    fun drawFivePhaseBars(
        canvas: Canvas,
        text: XianText,
        bars: List<Int>,
        left: Float,
        top: Float,
        width: Float,
        density: Float,
    ): Float {
        val keys = com.donghan.wanjie.engine.CharacterGen.ELEMENT_KEYS
        val colors = XianPalette.fivePhases
        val colGap = 8f * density
        val colW = ((width - colGap * (keys.size - 1)) / keys.size).coerceAtLeast(20f * density)
        val segH = 6f * density
        val labelP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        labelP.letterSpacing = 0f

        for (i in keys.indices) {
            val x = left + i * (colW + colGap)
            val v = bars.getOrElse(i) { 0 }.coerceIn(0, 4)
            val colColor = colors.getOrElse(i) { XianPalette.accent }

            // 4 个灵根刻度格（横向排列于标签下方）
            val segGap = 2f * density
            val segW = (colW - segGap * 3f) / 4f
            val barTop = top + labelP.textSize + 5f * density

            // 元素字
            labelP.color = if (v > 0) colColor else XianPalette.text3
            canvas.drawText("${keys[i]} $v", x, top + labelP.textSize, labelP)

            for (s in 0 until 4) {
                val sr = RectF(x + s * (segW + segGap), barTop, x + s * (segW + segGap) + segW, barTop + segH)
                p.style = Paint.Style.FILL
                p.color = if (s < v) withAlpha(colColor, 0.88f) else withAlpha(XianPalette.text3, 0.18f)
                canvas.drawRoundRect(sr, 1f * density, 1f * density, p)
            }
        }
        p.alpha = 255
        return top + labelP.textSize + 5f * density + segH + 6f * density
    }

    /**
     * 法宝七道灵纹刻度槽（1–6 纹亮金/青玉，第 7 纹亮赤金，半截断纹标红）。
     */
    fun drawRuneTrack(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        runes: Int,
        maxRunes: Int,
        flawed: Boolean,
        density: Float,
    ): Float {
        val gap = 4f * density
        val segW = (width - gap * (maxRunes - 1)) / maxRunes
        val h = 6f * density
        for (i in 0 until maxRunes) {
            val sr = RectF(left + i * (segW + gap), top, left + i * (segW + gap) + segW, top + h)
            val lit = i < runes
            val isSeventh = i == maxRunes - 1
            val isBrokenEdge = flawed && i == runes
            p.style = Paint.Style.FILL
            p.color = when {
                isBrokenEdge -> withAlpha(XianPalette.danger, 0.80f)
                lit && isSeventh -> withAlpha(XianPalette.jade, 0.95f)
                lit -> withAlpha(XianPalette.accentHi, 0.85f)
                else -> withAlpha(XianPalette.text3, 0.18f)
            }
            canvas.drawRoundRect(sr, 1.5f * density, 1.5f * density, p)
        }
        p.alpha = 255
        return top + h
    }

    /**
     * 渐变刻度进度槽（用于丹毒、成丹率等）。
     */
    fun drawProgressTrack(
        canvas: Canvas,
        rect: RectF,
        ratio: Float,
        fgStart: Int,
        fgEnd: Int,
        density: Float,
    ) {
        val r = rect.height() / 2f
        p.style = Paint.Style.FILL
        p.color = withAlpha(XianPalette.bgBase, 0.85f)
        canvas.drawRoundRect(rect, r, r, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = XianDims.HAIRLINE * density
        p.color = withAlpha(XianPalette.borderSub, 0.65f)
        canvas.drawRoundRect(rect, r, r, p)
        p.style = Paint.Style.FILL

        val clamped = ratio.coerceIn(0f, 1f)
        if (clamped > 0f) {
            val fill = RectF(rect.left, rect.top, rect.left + rect.width() * clamped, rect.bottom)
            sp.shader = LinearGradient(fill.left, fill.top, fill.right, fill.top, fgStart, fgEnd, Shader.TileMode.CLAMP)
            sp.alpha = 235
            canvas.drawRoundRect(fill, r, r, sp)
            sp.shader = null
            sp.alpha = 255
        }
    }

    // ── 色 ──────────────────────────────────────────────────────────
    // 这几只是「材质」用的中间色，不属于语义色板（语义色在 XianTokens）。
    // 它们描述的是光：高光是什么温度、阴影是什么强度。

    private const val GLASS_TOP = 0xFF16233A.toInt()
    private const val GLASS_BOT = 0xFF080D16.toInt()
    private const val GLASS_TOP_SEL = 0xFF1D2E4A.toInt()
    private const val GLASS_BOT_SEL = 0xFF0A1220.toInt()

    private const val HILITE_COLD = 0x66AFC8E0.toInt()
    private const val HILITE_GOLD = 0x99E8C97A.toInt()

    private const val DARK_ENGRAVE = 0xCC000000.toInt()
    private const val LIGHT_ENGRAVE = 0x33B8CCE0.toInt()

    /** 供 [XianArt] 判空时用。 */
    fun bitmapOrNull(b: Bitmap?): Bitmap? = b
}
