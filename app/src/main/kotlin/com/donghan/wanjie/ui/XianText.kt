package com.donghan.wanjie.ui

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.content.res.Resources

/**
 * 字体与文字绘制。
 *
 * ## 三件容易出错的事，都在这里一次性处理掉
 *
 * 1. **letterSpacing 让居中偏左**
 *    Android 在每个字**之后**都加间距（最后一个字之后也加），
 *    于是 measureText 比看得见的墨迹宽一个字距，按它居中会偏左半字距。
 *    原型用 `text-indent` 等于 `letter-spacing` 补偿；这里等价地补 ls/2。
 *
 * 2. **字体只加载一次**
 *    Typeface.createFromAsset 每次调用都会解析字体文件，在 onDraw 里调用会卡成幻灯片。
 *
 * 3. **读不到字体不能崩**
 *    退回系统字体，并且调用方能通过 [loaded] 知道「用的是不是随包字体」，
 *    把这个事实画到屏幕上（而不是让界面静悄悄地变得不对劲）。
 */
class XianText(assets: AssetManager, private val res: Resources) {

    /** 是否成功加载了随包宋体。false 表示退回系统衬线，界面会显得不对，但不会崩。 */
    val loaded: Boolean

    val serif: Typeface

    /** 全局三档字号缩放（1.0=标准 / 1.12=偏大 / 1.25=大字）。 */
    @Volatile
    var fontScale: Float = 1.0f

    init {
        var ok = false
        val face: Typeface = try {
            val f = Typeface.createFromAsset(assets, FONT_ASSET)
            ok = true
            f
        } catch (e: Exception) {
            Typeface.SERIF
        }
        loaded = ok
        serif = face
    }

    /** 新建一支带本工程字体的画笔。 */
    fun paint(sizeSp: Float = XianDims.FS_BODY, color: Int = XianPalette.text1): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = serif
            textSize = sp(sizeSp)
            this.color = color
            letterSpacing = 0f
        }

    fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v * fontScale, res.displayMetrics)

    fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, res.displayMetrics)

    /**
     * 居中绘制，并补偿 letterSpacing。
     *
     * 必须用这个方法而不是直接 `canvas.drawText(..., cx, ...)` 配 `textAlign=CENTER` ——
     * 后者会稳定地偏左半个字距，而偏一点点正是最难被发现的那类错。
     */
    fun drawTextCentered(
        canvas: android.graphics.Canvas,
        text: String,
        cx: Float,
        baselineY: Float,
        paint: Paint,
    ) {
        val align = paint.textAlign
        paint.textAlign = Paint.Align.CENTER
        val shift = paint.letterSpacing * paint.textSize / 2f
        canvas.drawText(text, cx + shift, baselineY, paint)
        paint.textAlign = align
    }

    /** 量一行字在居中时的**可见**宽度（已扣除末字之后的尾巴间距）。 */
    fun visibleWidth(paint: Paint, text: String): Float {
        val w = paint.measureText(text)
        val tail = paint.letterSpacing * paint.textSize
        return (w - tail).coerceAtLeast(0f)
    }

    /** 单行文字的墨迹高度（用于垂直居中）。 */
    fun lineHeight(paint: Paint): Float {
        val fm = paint.fontMetrics
        return fm.descent - fm.ascent
    }

    /**
     * 让文字在给定矩形里**垂直居中**所需的 baseline。
     *
     * 直接用 rect.centerY() 会把字排得偏高 —— 汉字的重心不在 fontMetrics 中点，
     * 这里按 ascent/descent 的实测值算。
     */
    fun baselineFor(paint: Paint, top: Float, bottom: Float): Float {
        val fm = paint.fontMetrics
        val centerY = (top + bottom) / 2f
        return centerY - (fm.ascent + fm.descent) / 2f
    }

    companion object {
        const val FONT_ASSET = "fonts/XianSerifSC-Regular.otf"
    }
}
