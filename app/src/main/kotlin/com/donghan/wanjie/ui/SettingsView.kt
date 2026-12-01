package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.EditText
import android.widget.FrameLayout
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.WritingStyles
import com.donghan.wanjie.engine.XianAi

/**
 * 模型设置 —— 「传音玉牒 · 阵眼配置」。
 *
 * ## 设计要点
 *
 * 1. **单一几何源**：[computeMetrics] 同时服务于 `onMeasure`、`onDraw` 与触摸命中，
 *    输入框与卡片永不打架。
 * 2. **安全区 + 滚动**：接入系统刘海与输入法高度（[setSafeInsets]），
 *    小屏或键盘弹出时可上下滑动，并在滚动时同步偏移三个原生 `EditText`。
 * 3. **阵眼灵灯 + 密钥显隐 + 推演火候**：直观看到连通状态，不再只能盲输密码。
 */
class SettingsView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
    initial: XianAi.Config,
) : FrameLayout(context) {

    var onSaved: ((XianAi.Config) -> Unit)? = null
    var onOpenProviders: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null
    var onUiPrefsChanged: ((Float, Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private val baseInput: EditText
    private val keyInput: EditText
    private val modelInput: EditText

    private var selectedTemp: Double = initial.temperature
    private var selectedLength: String = WritingStyles.lengthById(initial.narrativeLength).id
    private var selectedStyle: String = WritingStyles.byId(initial.writingStyle).id
    private var enableCacheControl: Boolean = initial.enableCacheControl
    private var selectedFontScale: Float = text.fontScale
    private var audioMuted: Boolean = com.donghan.wanjie.AiPrefs.loadMuted(context)
    private var keyVisible: Boolean = false
    private val fontScalePresets = listOf("标准 1.0x" to 1.0f, "偏大 1.12x" to 1.12f, "大字 1.25x" to 1.25f)

    private var safeTop = 0f
    private var safeBottom = 0f
    private var scrollY = 0f

    private var testResult: String? = null
    private var testStatus: TestStatus = TestStatus.IDLE

    private enum class TestStatus { IDLE, TESTING, OK, ERROR }

    private data class TempPreset(val label: String, val value: Double)

    private val tempPresets = listOf(
        TempPreset("沉稳 0.65", 0.65),
        TempPreset("均衡 0.85", 0.85),
        TempPreset("瑰奇 1.05", 1.05),
    )

    private val lengthPresets = WritingStyles.LENGTH_PRESETS

    private data class Metrics(
        val pad: Float,
        val headerTop: Float,
        val titleBaseline: Float,
        val ruleY: Float,
        val descLines: List<String>,
        val descStartY: Float,
        val descLineH: Float,
        val lampCx: Float,
        val lampCy: Float,
        val providerCard: RectF,
        val baseLabelY: Float,
        val baseBox: RectF,
        val keyLabelY: Float,
        val keyBox: RectF,
        val keyToggle: RectF,
        val modelLabelY: Float,
        val modelChips: List<Pair<String, RectF>>,
        val modelBox: RectF,
        val tempLabelY: Float,
        val tempChips: List<Pair<TempPreset, RectF>>,
        val lengthLabelY: Float,
        val lengthChips: List<Pair<WritingStyles.LengthPreset, RectF>>,
        val styleLabelY: Float,
        val styleChips: List<Pair<WritingStyles.Style, RectF>>,
        val styleDescY: Float,
        val uiPrefsLabelY: Float,
        val fontChips: List<Pair<Pair<String, Float>, RectF>>,
        val muteChip: RectF,
        val cacheChip: RectF,
        val cacheStatsY: Float,
        val backBtn: RectF,
        val testBtn: RectF,
        val saveBtn: RectF,
        val testMsgY: Float,
        val contentBottom: Float,
    )

    private var metrics: Metrics? = null
    private val saveButton = XianButton("保 存")

    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        requestFocus()

        baseInput = buildInput(initial.baseUrl, hintStr = "https://api.deepseek.com", secret = false)
        keyInput = buildInput(initial.apiKey, hintStr = "填入服务商 API Key（仅存本机）", secret = true)
        modelInput = buildInput(initial.model, hintStr = "如 deepseek-flash", secret = false)
        addView(baseInput)
        addView(keyInput)
        addView(modelInput)
    }

    private fun buildInput(value: String, hintStr: String, secret: Boolean): EditText = EditText(context).apply {
        background = null
        setSingleLine(true)
        setTextColor(XianPalette.text1)
        setHintTextColor(XianPalette.text3)
        hint = hintStr
        typeface = this@SettingsView.text.serif
        textSize = XianDims.FS_LABEL + 2f
        letterSpacing = 0f
        setText(value)
        inputType = if (secret) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                invalidate()
            }
        })
        layoutParams = LayoutParams(0, 0)
    }

    fun currentConfig(): XianAi.Config = XianAi.Config(
        baseUrl = baseInput.text.toString().trim(),
        apiKey = keyInput.text.toString().trim(),
        model = modelInput.text.toString().trim(),
        temperature = selectedTemp,
        narrativeLength = selectedLength,
        writingStyle = selectedStyle,
        enableCacheControl = enableCacheControl,
    )

    fun setSafeInsets(topPx: Int, bottomPx: Int) {
        if (safeTop == topPx.toFloat() && safeBottom == bottomPx.toFloat()) return
        safeTop = topPx.toFloat()
        safeBottom = bottomPx.toFloat()
        metrics = null
        requestLayout()
        invalidate()
    }

    private fun toggleKeyVisibility() {
        keyVisible = !keyVisible
        val sel = keyInput.selectionStart.coerceAtLeast(0)
        keyInput.inputType = if (keyVisible) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        keyInput.typeface = text.serif
        keyInput.setSelection(sel.coerceAtMost(keyInput.text?.length ?: 0))
        invalidate()
    }

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(
            e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float,
        ): Boolean {
            val m = metrics ?: return false
            val usableH = (height - safeTop - safeBottom).coerceAtLeast(1f)
            val totalH = m.contentBottom - safeTop
            val maxScroll = (totalH - usableH).coerceAtLeast(0f)
            val nextScroll = (scrollY + distanceY).coerceIn(0f, maxScroll)
            if (nextScroll != scrollY) {
                scrollY = nextScroll
                applyInputLayout(m)
                invalidate()
            }
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val m = metrics ?: return false
            val y = e.y + scrollY
            val x = e.x

            if (m.providerCard.contains(x, y)) {
                onOpenProviders?.invoke()
                return true
            }
            if (m.keyToggle.contains(x, y)) {
                toggleKeyVisibility()
                return true
            }
            for ((id, r) in m.modelChips) {
                if (r.contains(x, y)) {
                    modelInput.setText(id)
                    testResult = null
                    testStatus = TestStatus.IDLE
                    invalidate()
                    return true
                }
            }
            for ((preset, r) in m.tempChips) {
                if (r.contains(x, y)) {
                    selectedTemp = preset.value
                    invalidate()
                    return true
                }
            }
            for ((lp, r) in m.lengthChips) {
                if (r.contains(x, y)) {
                    selectedLength = lp.id
                    invalidate()
                    return true
                }
            }
            for ((st, r) in m.styleChips) {
                if (r.contains(x, y)) {
                    selectedStyle = st.id
                    metrics = null
                    requestLayout()
                    invalidate()
                    return true
                }
            }
            for ((fp, r) in m.fontChips) {
                if (r.contains(x, y)) {
                    selectedFontScale = fp.second
                    text.fontScale = selectedFontScale
                    onUiPrefsChanged?.invoke(selectedFontScale, audioMuted)
                    metrics = null
                    requestLayout()
                    invalidate()
                    return true
                }
            }
            if (m.muteChip.contains(x, y)) {
                audioMuted = !audioMuted
                onUiPrefsChanged?.invoke(selectedFontScale, audioMuted)
                invalidate()
                return true
            }
            if (m.cacheChip.contains(x, y)) {
                enableCacheControl = !enableCacheControl
                invalidate()
                return true
            }
            if (m.testBtn.contains(x, y)) {
                runTest()
                return true
            }
            if (m.saveBtn.contains(x, y)) {
                onSaved?.invoke(currentConfig())
                return true
            }
            if (m.backBtn.contains(x, y)) {
                onBack?.invoke()
                return true
            }
            return true
        }
    })

    private fun runTest() {
        val cfg = currentConfig()
        testStatus = TestStatus.TESTING
        testResult = "正在催动阵眼试探连通…"
        metrics = null
        requestLayout()
        invalidate()
        Thread {
            val (ok, msg) = XianAi.verify(cfg)
            post {
                testStatus = if (ok) TestStatus.OK else TestStatus.ERROR
                testResult = msg
                metrics = null
                requestLayout()
                invalidate()
            }
        }.start()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    private fun computeMetrics(W: Float): Metrics {
        val pad = 20f * density
        val availW = (W - pad * 2f).coerceAtLeast(120f)
        var y = safeTop + 26f * density
        val headerTop = y

        val titleP = text.paint(XianDims.FS_H1, XianPalette.text1)
        val titleBaseline = y + titleP.textSize
        val lampCx = W - pad - 20f * density
        val lampCy = titleBaseline - titleP.textSize * 0.35f
        y = titleBaseline + 12f * density
        val ruleY = y

        val descP = text.paint(XianDims.FS_LABEL, XianPalette.text2)
        val descStr = "传音玉牒直连 OpenAI 兼容接口（默认 DeepSeek）。密钥仅存本机，不进包、不上传。"
        val descLines = PortraitLayout.wrapLines(descStr, availW) { text.visibleWidth(descP, it) }
        val descLineH = descP.textSize * 1.6f
        y += 14f * density
        val descStartY = y
        y += descLines.size * descLineH + 14f * density

        // 渠道卡片
        val provH = 54f * density
        val providerCard = RectF(pad, y, W - pad, y + provH)
        y += provH + 18f * density

        val labelP = text.paint(XianDims.FS_LABEL, XianPalette.accentDim)
        val boxH = 42f * density

        // 接口地址
        val baseLabelY = y + labelP.textSize
        y = baseLabelY + 8f * density
        val baseBox = RectF(pad, y, W - pad, y + boxH)
        y += boxH + 16f * density

        // 灵契密钥 + 右侧显隐小印
        val keyLabelY = y + labelP.textSize
        y = keyLabelY + 8f * density
        val keyBox = RectF(pad, y, W - pad, y + boxH)
        val toggleW = 46f * density
        val keyToggle = RectF(keyBox.right - toggleW - 6f * density, keyBox.top + 6f * density, keyBox.right - 6f * density, keyBox.bottom - 6f * density)
        y += boxH + 16f * density

        // 推演法相（模型预设 chip + 输入框）
        val modelLabelY = y + labelP.textSize
        y = modelLabelY + 8f * density
        val chipH = 24f * density
        val chipGap = 8f * density
        var cx = pad
        var cy = y
        val modelChips = mutableListOf<Pair<String, RectF>>()
        val chipP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        for (preset in XianAi.MODEL_PRESETS) {
            val short = preset.id.removePrefix("deepseek-")
            val cw = text.visibleWidth(chipP, short) + 20f * density
            if (cx + cw > W - pad && cx > pad) {
                cx = pad
                cy += chipH + 6f * density
            }
            modelChips += preset.id to RectF(cx, cy, cx + cw, cy + chipH)
            cx += cw + chipGap
        }
        y = cy + chipH + 8f * density
        val modelBox = RectF(pad, y, W - pad, y + boxH)
        y += boxH + 16f * density

        // 推演火候（temperature chip）
        val tempLabelY = y + labelP.textSize
        y = tempLabelY + 8f * density
        cx = pad
        cy = y
        val tempChips = mutableListOf<Pair<TempPreset, RectF>>()
        for (tp in tempPresets) {
            val cw = text.visibleWidth(chipP, tp.label) + 20f * density
            if (cx + cw > W - pad && cx > pad) {
                cx = pad
                cy += chipH + 6f * density
            }
            tempChips += tp to RectF(cx, cy, cx + cw, cy + chipH)
            cx += cw + chipGap
        }
        y = cy + chipH + 16f * density

        // 叙事篇幅（length chip）
        val lengthLabelY = y + labelP.textSize
        y = lengthLabelY + 8f * density
        cx = pad
        cy = y
        val lengthChips = mutableListOf<Pair<WritingStyles.LengthPreset, RectF>>()
        for (lpItem in lengthPresets) {
            val cw = text.visibleWidth(chipP, lpItem.label) + 20f * density
            if (cx + cw > W - pad && cx > pad) {
                cx = pad
                cy += chipH + 6f * density
            }
            lengthChips += lpItem to RectF(cx, cy, cx + cw, cy + chipH)
            cx += cw + chipGap
        }
        y = cy + chipH + 16f * density

        // 叙事文风（8 种修仙文风 chip + 一行说明）
        val styleLabelY = y + labelP.textSize
        y = styleLabelY + 8f * density
        cx = pad
        cy = y
        val styleChips = mutableListOf<Pair<WritingStyles.Style, RectF>>()
        for (st in WritingStyles.LIST) {
            val cw = text.visibleWidth(chipP, st.label) + 20f * density
            if (cx + cw > W - pad && cx > pad) {
                cx = pad
                cy += chipH + 6f * density
            }
            styleChips += st to RectF(cx, cy, cx + cw, cy + chipH)
            cx += cw + chipGap
        }
        val styleDescY = cy + chipH + 14f * density
        val styleDescText = WritingStyles.byId(selectedStyle).desc
        val styleDescP = text.paint(XianDims.FS_TINY, XianPalette.text3)
        val styleDescLines = PortraitLayout.wrapLines(styleDescText, availW) { text.visibleWidth(styleDescP, it) }
        y = styleDescY + styleDescLines.size * 18f * density + 12f * density

        // 界面字号缩放与音效静音开关
        val uiPrefsLabelY = y + labelP.textSize
        y = uiPrefsLabelY + 8f * density
        cx = pad
        cy = y
        val fontChips = mutableListOf<Pair<Pair<String, Float>, RectF>>()
        for (fp in fontScalePresets) {
            val cw = text.visibleWidth(chipP, fp.first) + 20f * density
            if (cx + cw > W - pad && cx > pad) {
                cx = pad
                cy += chipH + 6f * density
            }
            fontChips += fp to RectF(cx, cy, cx + cw, cy + chipH)
            cx += cw + chipGap
        }
        y = cy + chipH + 8f * density
        val muteChip = RectF(pad, y, pad + availW, y + 32f * density)
        y = muteChip.bottom + 12f * density

        // 上下文缓存开关与命中率诊断
        val cacheChip = RectF(pad, y, pad + availW, y + 32f * density)
        val cacheStatsY = cacheChip.bottom + 18f * density
        y = cacheStatsY + 14f * density

        // 底部三钮：返回 / 验契 / 保存
        val btnGap = 10f * density
        val btnW = (availW - btnGap * 2f) / 3f
        val btnH = 42f * density
        val backBtn = RectF(pad, y, pad + btnW, y + btnH)
        val testBtn = RectF(backBtn.right + btnGap, y, backBtn.right + btnGap + btnW, y + btnH)
        val saveBtn = RectF(testBtn.right + btnGap, y, testBtn.right + btnGap + btnW, y + btnH)
        y += btnH + 16f * density

        val testMsgY = y
        val testLinesCount = testResult?.let { msg ->
            val rp = text.paint(XianDims.FS_LABEL, XianPalette.text2)
            PortraitLayout.wrapLines(msg, availW) { text.visibleWidth(rp, it) }.size
        } ?: 0
        val extraTestH = if (testLinesCount > 0) testLinesCount * 20f * density + 16f * density else 0f

        return Metrics(
            pad = pad,
            headerTop = headerTop,
            titleBaseline = titleBaseline,
            ruleY = ruleY,
            descLines = descLines,
            descStartY = descStartY,
            descLineH = descLineH,
            lampCx = lampCx,
            lampCy = lampCy,
            providerCard = providerCard,
            baseLabelY = baseLabelY,
            baseBox = baseBox,
            keyLabelY = keyLabelY,
            keyBox = keyBox,
            keyToggle = keyToggle,
            modelLabelY = modelLabelY,
            modelChips = modelChips,
            modelBox = modelBox,
            tempLabelY = tempLabelY,
            tempChips = tempChips,
            lengthLabelY = lengthLabelY,
            lengthChips = lengthChips,
            styleLabelY = styleLabelY,
            styleChips = styleChips,
            styleDescY = styleDescY,
            uiPrefsLabelY = uiPrefsLabelY,
            fontChips = fontChips,
            muteChip = muteChip,
            cacheChip = cacheChip,
            cacheStatsY = cacheStatsY,
            backBtn = backBtn,
            testBtn = testBtn,
            saveBtn = saveBtn,
            testMsgY = testMsgY,
            contentBottom = y + extraTestH + 24f * density,
        )
    }

    override fun onMeasure(w: Int, h: Int) {
        val W = MeasureSpec.getSize(w).toFloat()
        val H = MeasureSpec.getSize(h)
        if (W > 0f && H > 0) {
            val m = computeMetrics(W)
            metrics = m
            applyInputLayout(m)
        }
        super.onMeasure(w, h)
    }

    private fun applyInputLayout(m: Metrics) {
        val padX = 12f * density
        setBoxLayout(baseInput, m.baseBox, padX, padX)
        setBoxLayout(keyInput, m.keyBox, padX, m.keyToggle.width() + 14f * density)
        setBoxLayout(modelInput, m.modelBox, padX, padX)
    }

    private fun setBoxLayout(edit: EditText, box: RectF, padLeft: Float, padRight: Float) {
        val lp = edit.layoutParams as? LayoutParams ?: return
        val w = (box.width() - padLeft - padRight).toInt().coerceAtLeast(1)
        val h = box.height().toInt().coerceAtLeast(1)
        val left = (box.left + padLeft).toInt()
        val top = (box.top - scrollY).toInt()
        if (lp.width == w && lp.height == h && lp.leftMargin == left && lp.topMargin == top) return
        lp.width = w
        lp.height = h
        lp.leftMargin = left
        lp.topMargin = top
        lp.gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT
        edit.layoutParams = lp
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        // 背景：远山压暗 + 两道灵光 + 暗角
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
        canvas.drawColor(0xDE060B14.toInt())
        XianMaterial.lightShaft(canvas, W * 0.22f, 0f, W * 0.28f, H * 0.52f, XianPalette.jade, 0.045f)
        XianMaterial.vignette(canvas, RectF(0f, 0f, W, H), 0xFF02040A.toInt(), 0.60f)

        val m = metrics ?: computeMetrics(W).also { metrics = it }
        val save = canvas.save()
        canvas.translate(0f, -scrollY)

        // 页眉：星宿眼标 + 标题 + 阵眼灵灯
        val eyebrowP = text.paint(XianDims.FS_EYEBROW, XianPalette.accentDim)
        eyebrowP.letterSpacing = XianDims.LS_EYEBROW
        canvas.drawText("天 机 阵 眼", m.pad, m.headerTop - 4f * density, eyebrowP)

        val titleP = text.paint(XianDims.FS_H1, XianPalette.text1)
        titleP.letterSpacing = 0.14f
        canvas.drawText("传 音 玉 牒", m.pad, m.titleBaseline, titleP)

        // 阵眼连通灵灯
        val hasKey = keyInput.text?.toString()?.isNotBlank() == true
        val (lampColor, lampLabel) = when (testStatus) {
            TestStatus.OK -> XianPalette.jade to "已通"
            TestStatus.ERROR -> XianPalette.danger to "受阻"
            TestStatus.TESTING -> XianPalette.accentHi to "试探"
            TestStatus.IDLE -> if (hasKey) XianPalette.accent to "待验" else XianPalette.text3 to "未契"
        }
        XianMaterial.drawConstellationRing(canvas, m.lampCx, m.lampCy, 14f * density, lampColor, density, active = hasKey)
        XianMaterial.glow(canvas, m.lampCx, m.lampCy, 11f * density, lampColor, if (hasKey) 0.45f else 0.18f)
        val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lampColor }
        canvas.drawCircle(m.lampCx, m.lampCy, 3.2f * density, dotP)
        val lpLamp = text.paint(XianDims.FS_TINY, lampColor)
        lpLamp.textAlign = Paint.Align.RIGHT
        canvas.drawText(lampLabel, m.lampCx - 19f * density, m.lampCy + lpLamp.textSize * 0.35f, lpLamp)
        lpLamp.textAlign = Paint.Align.LEFT

        // 双线分隔
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(m.pad, m.ruleY, W - m.pad, m.ruleY, lineP)
        val accentRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.accent, 0.55f)
            strokeWidth = 2f * density
        }
        canvas.drawLine(m.pad, m.ruleY, m.pad + 40f * density, m.ruleY, accentRule)

        // 说明文字
        val descP = text.paint(XianDims.FS_LABEL, XianPalette.text2)
        var dy = m.descStartY + descP.textSize
        for (l in m.descLines) {
            canvas.drawText(l, m.pad, dy, descP)
            dy += m.descLineH
        }

        // 服务商卡片
        val curProvider = XianAi.providerOf(baseInput.text.toString())
        XianMaterial.jadePanel(canvas, m.providerCard, density, art, selected = true, glow = 0.25f)
        XianMaterial.ornamentCorners(canvas, m.providerCard, art, 24f, density, alpha = 34)
        val pName = text.paint(XianDims.FS_BODY, XianPalette.text1)
        canvas.drawText(curProvider.name, m.providerCard.left + 14f * density, m.providerCard.top + 24f * density, pName)
        val pNote = text.paint(XianDims.FS_TINY, XianPalette.text3)
        canvas.drawText(curProvider.note, m.providerCard.left + 14f * density, m.providerCard.top + 42f * density, pNote)
        val pSwitch = text.paint(XianDims.FS_LABEL, XianPalette.accentHi)
        pSwitch.textAlign = Paint.Align.RIGHT
        canvas.drawText("更换渠道 ›", m.providerCard.right - 14f * density, text.baselineFor(pSwitch, m.providerCard.top, m.providerCard.bottom), pSwitch)
        pSwitch.textAlign = Paint.Align.LEFT

        // 三组输入标签与玉简底框
        val labelP = text.paint(XianDims.FS_LABEL, XianPalette.accentDim)
        labelP.letterSpacing = 0.16f
        canvas.drawText("接口地址", m.pad, m.baseLabelY, labelP)
        XianMaterial.jadePanel(canvas, m.baseBox, density, art, alpha = 235)

        canvas.drawText("灵契密钥", m.pad, m.keyLabelY, labelP)
        XianMaterial.jadePanel(canvas, m.keyBox, density, art, alpha = 235)
        // 密钥显隐小印
        XianMaterial.drawSealBadge(
            canvas, text,
            if (keyVisible) "隐" else "明",
            m.keyToggle.left, m.keyToggle.centerY(),
            if (keyVisible) XianPalette.accentHi else XianPalette.text2,
            density,
            filled = keyVisible,
        )

        canvas.drawText("推演法相（模型名）", m.pad, m.modelLabelY, labelP)
        val curModel = modelInput.text.toString().trim()
        for ((id, cr) in m.modelChips) {
            drawChip(canvas, cr, id.removePrefix("deepseek-"), curModel == id)
        }
        XianMaterial.jadePanel(canvas, m.modelBox, density, art, alpha = 235)

        canvas.drawText("推演火候（灵机变化度）", m.pad, m.tempLabelY, labelP)
        for ((tp, cr) in m.tempChips) {
            drawChip(canvas, cr, tp.label, Math.abs(selectedTemp - tp.value) < 0.05)
        }

        canvas.drawText("叙事篇幅（流式浮现）", m.pad, m.lengthLabelY, labelP)
        for ((lpItem, cr) in m.lengthChips) {
            drawChip(canvas, cr, lpItem.label, selectedLength == lpItem.id)
        }

        canvas.drawText("叙事文风（对齐三国 · 8 路笔法）", m.pad, m.styleLabelY, labelP)
        for ((st, cr) in m.styleChips) {
            drawChip(canvas, cr, st.label, selectedStyle == st.id)
        }
        val sdP = text.paint(XianDims.FS_TINY, XianPalette.text3)
        var sdy = m.styleDescY
        for (l in PortraitLayout.wrapLines(WritingStyles.byId(selectedStyle).desc, W - m.pad * 2f) { text.visibleWidth(sdP, it) }) {
            canvas.drawText(l, m.pad, sdy, sdP)
            sdy += 18f * density
        }

        // 界面字号档位 + 声效静音开关
        canvas.drawText("界面字号与玉磬声效", m.pad, m.uiPrefsLabelY, labelP)
        for ((fp, cr) in m.fontChips) {
            drawChip(canvas, cr, fp.first, Math.abs(selectedFontScale - fp.second) < 0.03f)
        }
        drawChip(canvas, m.muteChip, if (audioMuted) "玉磬声效：已静音" else "✦ 玉磬声效：已开启（含触感震动）", !audioMuted)

        // 上下文缓存标记开关 + 上次推演命中率诊断条
        val cacheLabel = if (enableCacheControl) {
            "✦ 显式缓存标记已开（适配 Claude / OpenRouter 中转）"
        } else {
            "显式缓存标记未开（DeepSeek / OpenAI 自动前缀缓存）"
        }
        drawChip(canvas, m.cacheChip, cacheLabel, enableCacheControl)
        val stats = XianAi.lastCacheStats
        val statsText = if (stats != null) {
            "上次推演缓存命中：${stats.cachedTokens} / ${stats.promptTokens} token（${stats.hitRatePct}%）"
        } else {
            "尚无本次会话缓存统计（完成一次 AI 推演后实时显示）"
        }
        val stColor = if ((stats?.hitRatePct ?: 0) >= 50) XianPalette.jade else XianPalette.text3
        val stP = text.paint(XianDims.FS_TINY, stColor)
        canvas.drawText(statsText, m.pad, m.cacheStatsY, stP)

        // 底部三按钮
        drawSecondaryButton(canvas, m.backBtn, "返 回", XianPalette.text2)
        drawSecondaryButton(canvas, m.testBtn, "验 契", XianPalette.jade)
        saveButton.enabled = true
        saveButton.draw(canvas, m.saveBtn, density, text)

        // 验契结果
        testResult?.let { msg ->
            val color = when (testStatus) {
                TestStatus.OK -> XianPalette.jade
                TestStatus.ERROR -> XianPalette.danger
                else -> XianPalette.accentHi
            }
            val rp = text.paint(XianDims.FS_LABEL, color)
            var ry = m.testMsgY + rp.textSize
            for (l in PortraitLayout.wrapLines(msg, W - m.pad * 2f) { text.visibleWidth(rp, it) }) {
                canvas.drawText(l, m.pad, ry, rp)
                ry += 20f * density
            }
        }

        canvas.restoreToCount(save)
    }

    private fun drawChip(canvas: Canvas, rect: RectF, label: String, on: Boolean) {
        val r = XianDims.R_SM * density
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianMaterial.withAlpha(
                if (on) XianPalette.accent else XianPalette.bgBase,
                if (on) 0.22f else 0.82f,
            )
        }
        canvas.drawRoundRect(rect, r, r, bg)
        val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = if (on) XianPalette.accent else XianPalette.borderSub
        }
        canvas.drawRoundRect(rect, r, r, bd)
        val tp = text.paint(XianDims.FS_TINY, if (on) XianPalette.accentHi else XianPalette.text2)
        tp.letterSpacing = 0f
        text.drawTextCentered(canvas, label, rect.centerX(), text.baselineFor(tp, rect.top, rect.bottom), tp)
    }

    private fun drawSecondaryButton(canvas: Canvas, rect: RectF, label: String, fg: Int) {
        XianMaterial.jadePanel(canvas, rect, density, art, alpha = 228)
        val p = text.paint(XianDims.FS_BUTTON, fg)
        p.letterSpacing = 0.20f
        text.drawTextCentered(canvas, label, rect.centerX(), text.baselineFor(p, rect.top, rect.bottom), p)
    }
}
