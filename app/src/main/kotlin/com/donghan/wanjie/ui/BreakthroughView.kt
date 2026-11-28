package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.FrameLayout
import com.donghan.wanjie.engine.RealmCatalog

/**
 * 突破过场。
 *
 * ## 为什么值得单独做一屏
 *
 * 突破是这个游戏里唯一「一次行动改变命运」的时刻：境界上一个台阶、
 * 寿元上限抬一截。如果它只体现为叙事流里多一行黄字，玩家感受不到分量。
 *
 * ## 时间轴（总长约 2.4 秒）
 *
 *   0.00–0.60  暗场 + 插图淡入、缓慢放大（吸气）
 *   0.35–1.60  三重光环从中心扩散（冲击）
 *   0.35–2.00  粒子向外迸射并淡出（余波）
 *   0.70–1.60  境界名淡入（定格）
 *   1.60–2.40  整屏淡出，交还主界面
 *
 * 点一下可跳过 —— 第一次突破值得看，第十次不值得。
 */
class BreakthroughView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
    private val newTier: Int,
    private val tribulationStrikes: Int = 0,
) : FrameLayout(context) {

    var onFinished: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private var startNanos = 0L
    private var finished = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** 粒子：角度 + 速度 + 大小，一次性生成，之后只按时间推算位置。 */
    private class Spark(val angle: Float, val speed: Float, val size: Float, val delay: Float)

    private val sparks = Array(SPARK_COUNT) {
        Spark(
            angle = (Math.random() * Math.PI * 2).toFloat(),
            speed = (0.35f + Math.random() * 0.9f).toFloat(),
            size = (0.8f + Math.random() * 2.2f).toFloat(),
            delay = (Math.random() * 0.25).toFloat(),
        )
    }

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        requestFocus()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            skip()
            return true
        }
        return super.onTouchEvent(e)
    }

    private fun skip() {
        if (finished) return
        finished = true
        onFinished?.invoke()
        onFinished = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        val now = System.nanoTime()
        if (startNanos == 0L) startNanos = now
        val t = (now - startNanos) / 1_000_000_000f
        if (t >= TOTAL_SECONDS) {
            skip()
            return
        }

        val cx = W / 2f
        val cy = H * 0.44f

        // ── 1) 暗场：0→1 快速压黑，末尾整体淡出 ──
        val dimIn = ease(t, 0f, 0.35f)
        val dimOut = 1f - ease(t, 1.7f, 2.4f)
        val dim = Math.min(dimIn, dimOut)
        canvas.drawColor(XianMaterial.withAlpha(0xFF04070E.toInt(), 0.92f * dim))

        // ── 2) 插图：淡入 + 缓慢放大 ──
        art.eventArt("breakthrough")?.let { bmp ->
            val appear = ease(t, 0.10f, 0.75f) * dimOut
            if (appear > 0f) {
                val scale = 1.0f + 0.10f * ease(t, 0.1f, 2.2f)
                val w = W * 1.15f * scale
                val h = w * bmp.height / bmp.width
                val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                paint.alpha = (150 * appear).toInt().coerceIn(0, 255)
                canvas.drawBitmap(bmp, null, rect, paint)
                // 中间压暗，让境界名压得住
                val veil = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        cx, cy, W * 0.7f,
                        XianMaterial.withAlpha(0xFF060A12.toInt(), 0.95f * appear),
                        XianMaterial.withAlpha(0xFF060A12.toInt(), 0.0f),
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, W, H, veil)
            }
        }

        // ── 2.5) 天劫雷光（筑基以上破境）──
        if (tribulationStrikes > 0 && t in 0.12f..0.95f) {
            val boltP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.2f * density
                color = XianMaterial.withAlpha(XianPalette.jade, 0.78f * dimOut)
            }
            val flashAlpha = (Math.sin((t * 28.0)) * 0.5 + 0.5).toFloat() * 0.16f * dimOut
            canvas.drawColor(XianMaterial.withAlpha(XianPalette.jade, flashAlpha))
            for (b in 0 until tribulationStrikes.coerceAtMost(5)) {
                val bx = W * (0.18f + 0.16f * b)
                val jitter = (Math.sin((t * 40.0 + b * 2.1)) * 18f * density).toFloat()
                canvas.drawLine(bx, 0f, bx + jitter, cy * 0.65f, boltP)
                canvas.drawLine(bx + jitter, cy * 0.65f, cx, cy, boltP)
            }
        }

        // ── 3) 三重光环扩散 ──
        for (i in 0 until 3) {
            val start = 0.35f + i * 0.12f
            val p = ease(t, start, start + 0.85f)
            if (p <= 0f || p >= 1f) continue
            val radius = W * (0.10f + 0.85f * p)
            val alpha = (1f - p) * 0.55f * dimOut
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (3.5f - i) * density * (1f - p * 0.6f)
                color = XianMaterial.withAlpha(XianPalette.accentHi, alpha)
            }
            canvas.drawCircle(cx, cy, radius, ring)
        }

        // ── 4) 粒子迸射 ──
        val burst = ease(t, 0.35f, 2.0f)
        if (burst > 0f && burst < 1f) {
            for (s in sparks) {
                val p = ((burst - s.delay) / (1f - s.delay)).coerceIn(0f, 1f)
                if (p <= 0f) continue
                val dist = W * 0.55f * s.speed * p
                val x = cx + Math.cos(s.angle.toDouble()).toFloat() * dist
                val y = cy + Math.sin(s.angle.toDouble()).toFloat() * dist * 0.85f
                XianMaterial.glow(
                    canvas, x, y, s.size * 6f * density,
                    XianPalette.accentHi, (1f - p) * 0.55f * dimOut,
                )
            }
        }

        // ── 5) 境界名 ──
        val nameIn = ease(t, 0.70f, 1.35f) * dimOut
        if (nameIn > 0f) {
            // 文字底衬：插图的中心恰好是最亮的地方，不垫一层压暗就读不清
            val bandH = H * 0.20f
            val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.RadialGradient(
                    cx, cy + titleBand, W * 0.55f,
                    XianMaterial.withAlpha(0xFF04070E.toInt(), 0.90f * nameIn), 0x00000000,
                    android.graphics.Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, cy - bandH, W, cy + bandH, band)

            val titleP = text.paint(XianDims.FS_TITLE, XianPalette.accentHi)
            titleP.letterSpacing = 0.22f
            titleP.alpha = (255 * nameIn).toInt().coerceIn(0, 255)
            // 先画一层暗影，再画字 —— 亮底上的细字需要描边才立得住
            val shadow = text.paint(XianDims.FS_TITLE, 0xCC000000.toInt())
            shadow.letterSpacing = 0.22f
            shadow.alpha = (200 * nameIn).toInt().coerceIn(0, 255)
            text.drawTextCentered(canvas, "突 破", cx + 1.5f, cy - titleP.textSize * 0.2f + 2f, shadow)
            text.drawTextCentered(canvas, "突 破", cx, cy - titleP.textSize * 0.2f, titleP)

            val realmP = text.paint(XianDims.FS_H1, XianPalette.text1)
            realmP.letterSpacing = 0.14f
            realmP.alpha = (255 * nameIn).toInt().coerceIn(0, 255)
            text.drawTextCentered(
                canvas, RealmCatalog.nameOf(newTier), cx,
                cy + titleP.textSize * 1.1f, realmP,
            )

            // 一道横向金线，从中间展开
            val lineP = ease(t, 0.85f, 1.45f) * dimOut
            if (lineP > 0f) {
                val half = W * 0.28f * lineP
                val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.LinearGradient(
                        cx - half, 0f, cx + half, 0f,
                        0x00E8C97A, XianMaterial.withAlpha(XianPalette.accentHi, 0.9f * lineP),
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                    strokeWidth = 1.5f * density
                }
                val ly = cy + titleP.textSize * 0.55f
                canvas.drawLine(cx - half, ly, cx, ly, lp)
                val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.LinearGradient(
                        cx, 0f, cx + half, 0f,
                        XianMaterial.withAlpha(XianPalette.accentHi, 0.9f * lineP), 0x00E8C97A,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                    strokeWidth = 1.5f * density
                }
                canvas.drawLine(cx, ly, cx + half, ly, rp)
            }
        }

        invalidate()
    }

    /** 把 [t] 映射到 [from, to] 区间的 0→1 平滑值。 */
    private fun ease(t: Float, from: Float, to: Float): Float {
        if (to <= from) return if (t >= to) 1f else 0f
        val x = ((t - from) / (to - from)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x) // smoothstep
    }

    private companion object {
        const val SPARK_COUNT = 26
        /** 文字底衬相对中心的下移量。 */
        const val titleBand = 60f
        const val TOTAL_SECONDS = 2.4f
    }
}
