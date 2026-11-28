package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.SaveDeleteGuard
import com.donghan.wanjie.engine.SaveStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 存档界面。
 *
 * ## 一个槽位两个动作
 *
 * 「存」与「读」是**同一个槽位上的两个不同动作**，这不是自明的，
 * 所以每个槽位右侧并排两个按钮，各自写清楚 —— 不用「点一下循环切换」那种
 * 需要玩家试才知道的设计。存档是玩家最怕出错的地方，宁可啰嗦。
 *
 * 「删」不放在主行里：误触删档是不可逆的。放在第二行、且**要点两次**才真删
 * （第一次变成「确认删除」）。这个二次确认是纯逻辑，在 [SavePanel] 里，
 * 可以无设备断言。
 */
class SavePanelView(
    context: Context,
    private val xianText: XianText,
    private val store: SaveStore,
    private val art: XianArt,
    slots: Int = 3,
) : View(context) {

    /** 关闭面板（返回主界面）。 */
    var onClose: (() -> Unit)? = null

    /** 打开模型设置。 */
    var onSettings: (() -> Unit)? = null

    /** 读档成功。宿主负责把状态换进主界面。 */
    var onLoaded: ((com.donghan.wanjie.engine.RunState) -> Unit)? = null

    /** 当前局的状态 —— 存新档时写的是它。 */
    var current: com.donghan.wanjie.engine.RunState? = null

    private val density = resources.displayMetrics.density
    private val panel = SavePanel(slots)

    /** 一次性提示（「已存档」等），带剩余帧数。 */
    private var toast = ""
    private var toastFrames = 0

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** 与主界面同一片远山云海。 */
    private fun drawScene(canvas: Canvas, W: Float, H: Float) {
        val bmp = art.mountains
        if (bmp != null && bmp.width > 0) {
            val scale = Math.max(W / bmp.width, H / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val dx = (W - dw) / 2f
            val dy = (H - dh) / 2f
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), bgPaint)
            canvas.drawColor(0xC8070C14.toInt())
        } else {
            canvas.drawColor(XianPalette.bgBase)
        }
        XianMaterial.vignette(canvas, RectF(0f, 0f, W, H), 0xFF02040A.toInt(), 0.55f)
    }

    private var boxes = emptyList<SavePanel.SlotBox>()
    private var closeRect = RectF()
    private var settingsRect = RectF()
    private var geomWidth = -1

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            handleTap(e.x, e.y)
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    private fun handleTap(x: Float, y: Float) {
        if (settingsRect.contains(x, y)) {
            onSettings?.invoke()
            return
        }
        if (closeRect.contains(x, y)) {
            onClose?.invoke()
            return
        }

        for (b in boxes) {
            when {
                b.saveRect.contains(x, y) -> {
                    doSave(b.slot)
                    return
                }
                b.loadRect.contains(x, y) -> {
                    doLoad(b.slot)
                    return
                }
                b.deleteRect != null && b.deleteRect.contains(x, y) -> {
                    doDelete(b.slot)
                    return
                }
            }
        }
    }

    private fun slotIndex(slot: Int) = if (slot == SaveStore.AUTO_SLOT) -1 else slot

    private fun doSave(slot: Int) {
        val st = current
        if (st == null) {
            flash("当前没有进行中的局，无法存档")
            return
        }
        val r = store.save(slot, st)
        flash(r.fold(onSuccess = { "已存档到第 ${slot + 1} 档" }, onFailure = { "存档失败：${it.message}" }))
        refresh()
    }

    private fun doLoad(slot: Int) {
        val r = store.load(slot)
        r.fold(
            onSuccess = { st ->
                flash("已读取第 ${slot + 1} 档")
                onLoaded?.invoke(st)
            },
            onFailure = { flash("读档失败：${it.message}") },
        )
        refresh()
    }

    private fun doDelete(slot: Int) {
        // 第一次点只进入「待确认」，第二次才真删 —— 不可逆动作不做二次确认是耍流氓
        val idx = slotIndex(slot)
        if (idx >= 0 && panel.confirmDelete(slot) == SaveDeleteGuard.Result.ARMED) {
            flash("再点一次确认删除第 ${slot + 1} 档")
            refresh()
            return
        }
        panel.clearArmed()
        val ok = store.delete(slot)
        flash(if (ok) "已删除第 ${slot + 1} 档" else "删除失败")
        refresh()
    }

    private fun flash(msg: String) {
        toast = msg
        toastFrames = 180
        invalidate()
    }

    private fun refresh() {
        panel.reload(store)
        geomWidth = -1
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        if (geomWidth != width) {
            panel.relayout(W, H, density, xianText)
            geomWidth = width
        }
        boxes = panel.slotBoxes
        closeRect = RectF(
            panel.closeBox.left, panel.closeBox.top,
            panel.closeBox.right, panel.closeBox.bottom,
        )

        drawScene(canvas, W, H)

        // 标题
        val titleP = xianText.paint(XianDims.FS_H1, XianPalette.text1)
        titleP.letterSpacing = 0.10f
        canvas.drawText(
            "存 档",
            panel.pad, panel.titleBaseline,
            titleP,
        )

        val introP = xianText.paint(XianDims.FS_LABEL + 1f, XianPalette.text2)
        introP.letterSpacing = 0.02f
        canvas.drawText(panel.intro, panel.pad, panel.introBaseline, introP)

        // 关闭按钮
        val close = XianButton("返 回")
        close.draw(canvas, closeRect, density, xianText)

        // 设置按钮：排在「返回」左侧。
        // 之前设置只能长按「档」格进入，没有任何视觉提示 —— 等于没有。
        val btnGap = 10f * density
        settingsRect = RectF(
            closeRect.left - closeRect.width() - btnGap, closeRect.top,
            closeRect.left - btnGap, closeRect.bottom,
        )
        val settings = XianButton("设 置")
        settings.draw(canvas, settingsRect, density, xianText)

        // 槽位
        for (b in boxes) {
            drawSlot(canvas, b)
        }

        // 提示
        if (toastFrames > 0) {
            toastFrames--
            val tp = xianText.paint(XianDims.FS_LABEL + 1f, XianPalette.accentHi)
            canvas.drawText(toast, panel.pad, panel.toastBaseline, tp)
            invalidate()
        }
    }

    private fun drawSlot(canvas: Canvas, b: SavePanel.SlotBox) {
        val rect = RectF(b.rect.left, b.rect.top, b.rect.right, b.rect.bottom)

        XianMaterial.jadePanel(
            canvas, rect, density, art,
            selected = b.info.exists,
            glow = if (b.info.exists) 0.35f else 0f,
        )

        val pad = 12f * density
        val nameP = xianText.paint(XianDims.FS_BODY, XianPalette.text1)
        nameP.letterSpacing = 0.06f

        val automatic = b.slot == SaveStore.AUTO_SLOT
        val head = if (automatic) "自动存档" else "第 ${b.slot + 1} 档"
        canvas.drawText(head, rect.left + pad, rect.top + pad + nameP.textSize, nameP)

        val subP = xianText.paint(XianDims.FS_LABEL, XianPalette.text3)
        val sub = if (b.info.exists) {
            val who = if (b.info.name.isBlank()) "无名" else b.info.name
            val title = if (b.info.title.isBlank()) "" else " · ${b.info.title}"
            val when_ = if (b.info.savedAtMillis > 0) {
                " · " + timeFmt.format(Date(b.info.savedAtMillis))
            } else {
                ""
            }
            "$who$title · ${b.info.realm} · ${b.info.ageYears} 岁$when_"
        } else {
            "空档位"
        }
        canvas.drawText(sub, rect.left + pad, rect.top + pad + nameP.textSize + subP.textSize * 1.7f, subP)

        // 按钮
        if (b.saveRect.right > b.saveRect.left) {
            drawMini(canvas, b.saveRect, "存", XianPalette.accent, XianPalette.accentHi)
        }
        if (b.loadRect.right > b.loadRect.left) {
            val enabled = b.info.exists
            drawMini(
                canvas, b.loadRect, "读",
                if (enabled) XianPalette.text2 else XianPalette.textDisabled,
                if (enabled) XianPalette.text1 else XianPalette.textDisabled,
            )
        }
        b.deleteRect?.let { d ->
            val armed = b.armed
            drawMini(
                canvas, d,
                if (armed) "确认删除" else "删",
                if (armed) XianPalette.danger else XianPalette.text3,
                if (armed) XianPalette.danger else XianPalette.text3,
            )
        }
    }

    private fun drawMini(
        canvas: Canvas,
        r: PortraitLayout.Box,
        label: String,
        border: Int,
        fg: Int,
    ) {
        val rect = RectF(r.left, r.top, r.right, r.bottom)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.bgBase, 0.85f)
        }
        canvas.drawRoundRect(rect, XianDims.R_SM * density, XianDims.R_SM * density, bg)
        val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = XianSurface.withAlpha(border, 0.7f)
        }
        canvas.drawRoundRect(rect, XianDims.R_SM * density, XianDims.R_SM * density, bd)

        val p = xianText.paint(XianDims.FS_LABEL, fg)
        p.letterSpacing = 0f
        xianText.drawTextCentered(
            canvas, label, rect.centerX(),
            xianText.baselineFor(p, rect.top, rect.bottom), p,
        )
    }
}
