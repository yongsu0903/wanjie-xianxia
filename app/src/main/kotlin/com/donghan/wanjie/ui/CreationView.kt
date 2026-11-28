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
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.donghan.wanjie.engine.CharacterGen
import com.donghan.wanjie.engine.CreationFlow
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.ReincarnationLegacy
import com.donghan.wanjie.engine.RunState

/**
 * 创角界面（五步）。
 *
 * ## 结构
 *
 * 五屏共用一个 View，内部按 [CreationFlow.step] 切换内容。
 * 共用步骤条、页眉、卡片列表、底部按钮 —— 一致性靠共用代码而不是手抄五遍。
 *
 * ## 输入框
 *
 * 姓名/道号用**真正的 EditText**（叠在自绘层上），而不是自绘一个假输入框：
 * 自绘输入框要自己实现光标、选区、输入法、长按粘贴、删除键……
 * 那是无底洞，且几乎必然做不全。只用 EditText 的**排版**是自绘的，
 * 输入行为交给系统。
 *
 * ## 一处必须守住的纪律：量、画、命中用同一份几何
 *
 * 第一版把 [CreationChrome.measureCard] 写在 `onDraw` 里，于是命中测试用的是
 * **上一帧**的矩形；而第五步的 EditText 又用硬写的 `120f * density` 去猜页眉高度，
 * 说明文字多折一行输入框就压到字上了。两者都是同一类错：
 * **同一个量算了两次，然后各自漂移**。
 *
 * 现在统一由 [relayout] 算一次，[onDraw] 只负责画，命中测试读的是同一批矩形。
 */
class CreationView(
    context: Context,
    private val xianText: XianText,
    private val art: XianArt,
    legacy: ReincarnationLegacy? = null,
) : FrameLayout(context) {

    var onFinished: ((RunState) -> Unit)? = null

    private val flow = CreationFlow("run-${System.currentTimeMillis()}", legacy = legacy)

    private val density = resources.displayMetrics.density

    private var scrollY = 0f
    private var contentHeight = 0f

    /**
     * 当前这一步的卡片。
     *
     * ⚠ 这个声明**必须放在 init 块之前**。Kotlin 按源码顺序执行属性初始化器与
     * init 块：init 里的 rebuildCards() 先把卡片填进来，如果声明写在后面，
     * 初始化器会在之后把它重新赋成空列表 —— 结果就是**卡片一张都不显示**，
     * 而编译、所有离线测试全都正常。这是真机上才看得见的那类错。
     */
    private var currentCards = listOf<CreationChrome.Card>()

    /** 命中测试与绘制共用的卡片矩形。 */
    private val cardRects = mutableListOf<Pair<CreationChrome.Card, RectF>>()

    /** chip 矩形缓存（卡片下标 → 元素名 → 矩形），由 [relayout] 一次算好。 */
    private val chipRects = mutableListOf<Map<String, RectF>>()

    /** [cardRects] 是按哪个宽度算出来的；宽度变了要重算。 */
    private var geomWidth = -1

    /** 页眉底线（= 第五步输入框的顶边）在内容坐标里的 y。 */
    private var inputsTop = 0f

    /** 姓名/道号输入框（只在第五步可见）。 */
    private val nameInput: EditText = makeInput("姓名（至少两字）")
    private val titleInput: EditText = makeInput("道号（可不填）")

    private val actionButton = XianButton("踏 上 修 行 路")

    init {
        // ⚠ ViewGroup 默认 willNotDraw = true，不关掉的话 onDraw **一次都不会被调用** ——
        // 整个创角界面会是一片空白。编译通过、测试全绿，只有真机才看得见。
        // （2026-11-22 在 MuMu 上实测到的第一个真机问题，就是这一条。）
        setWillNotDraw(false)

        nameInput.addTextChangedListener(simpleWatcher { flow.setName(it) })
        titleInput.addTextChangedListener(simpleWatcher { flow.setTitle(it) })
        addView(nameInput)
        addView(titleInput)
        rebuildCards()
        updateInputVisibility()
    }

    private fun simpleWatcher(onChange: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) =
            onChange(s?.toString() ?: "")

        override fun afterTextChanged(s: Editable?) {
            // 名字长度决定「开启修行」可用与否 —— 每次键入都要重画按钮
            invalidate()
        }
    }

    /**
     * 造一个自绘风格的输入框。
     *
     * ⚠ 参数取名 `hintText` 而不是 `hint`：在 `EditText(...).apply { }` 里，
     * 裸写 `hint` 解析到的是 **EditText 自己的 `getHint()`**，
     * 于是 `hint = hint` 变成给 val 赋值 —— 编译报的是
     * "val cannot be reassigned"，而真正的原因是名字被遮蔽了。
     * 同一个坑还有 `text`：它解析到 `EditText.getText()`，不是本类的 [xianText]。
     */
    private fun makeInput(hintText: String): EditText = EditText(context).apply {
        background = null
        setSingleLine(true)
        setTextColor(XianPalette.text1)
        setHintTextColor(XianPalette.text3)
        setHint(hintText)
        typeface = this@CreationView.xianText.serif
        textSize = XianDims.FS_BODY
        letterSpacing = 0.06f
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            Math.round(INPUT_H_DP * density),
        )
    }

    private fun updateInputVisibility() {
        val show = flow.step == CreationFlow.Step.NAME
        val vis = if (show) VISIBLE else GONE
        nameInput.visibility = vis
        titleInput.visibility = vis
    }

    // ── 手势 ────────────────────────────────────────────────────────────
    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val max = (contentHeight - usableBottom()).coerceAtLeast(0f)
            val next = (scrollY + dy).coerceIn(0f, max)
            if (next != scrollY) {
                scrollY = next
                positionInputs()
                invalidate()
            }
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            handleTap(e.x, e.y)
            return true
        }
    })

    /** 内容区可视底部（行动条上沿）。 */
    private fun usableBottom(): Float = height - actionBarH()

    private fun actionBarH() = 70f * density

    private fun actionRect(): RectF {
        val pad = 18f * density
        val h = actionBarH()
        val right = width - pad
        return RectF(right - MAIN_BTN_W_DP * density, height - h + 10f * density, right, height - 10f * density)
    }

    /** 次要按钮（「再引一次」「重答一问」）。不可用时返回 null。 */
    private fun secondaryRect(): RectF? {
        if (!hasSecondaryAction()) return null
        val pad = 18f * density
        val h = actionBarH()
        val left = pad
        return RectF(left, height - h + 10f * density, left + SECOND_BTN_W_DP * density, height - 10f * density)
    }

    private fun hasSecondaryAction(): Boolean = when (flow.step) {
        CreationFlow.Step.ROOT -> flow.canRetryRoot()
        CreationFlow.Step.WISDOM -> flow.canRetryQuestion()
        else -> false
    }

    private fun secondaryLabel(): String = when (flow.step) {
        CreationFlow.Step.ROOT -> "再 引 一 次"
        CreationFlow.Step.WISDOM -> "重 答 一 问"
        else -> ""
    }

    /** 主按钮能否按下。**绘制与命中测试共用**，避免「画着亮、点不动」。 */
    private fun canPressAction(): Boolean = when (flow.step) {
        CreationFlow.Step.ORIGIN, CreationFlow.Step.PATH -> flow.canAdvance()
        CreationFlow.Step.ROOT ->
            if (flow.root == null) flow.canStartRitual() else true
        // 还没结算悟性时不能走 —— 否则会带着 wisdomTier=null 进入下一步
        CreationFlow.Step.WISDOM -> flow.wisdomTier != null
        CreationFlow.Step.NAME -> flow.canAdvance()
    }

    private fun handleTap(x: Float, y: Float) {
        // 内容区（要减去滚动量）
        if (y < usableBottom()) {
            val contentY = y + scrollY

            // 属性 chip 优先 —— 它们叠在卡片上
            chipAt(x, contentY)?.let { (_, chip) ->
                flow.pickElement(chip)
                rebuildCards()
                relayout()
                invalidate()
                return
            }

            cardRects.forEachIndexed { i, (_, rect) ->
                if (rect.contains(x, contentY)) {
                    onCardTapped(i)
                    return
                }
            }
            return
        }

        // 行动条
        secondaryRect()?.let { sr ->
            if (sr.contains(x, y)) {
                onSecondaryTapped()
                return
            }
        }
        if (actionRect().contains(x, y) && canPressAction()) onActionTapped()
    }

    /**
     * 点到了哪张卡片的哪个 chip。
     *
     * chip 矩形由 [relayout] 预先算好（与绘制同源），这里只做查表。
     * 第一版在命中测试里拿卡片矩形反查卡片对象，靠 `===` 比较 RectF ——
     * 逻辑上能跑，但只要有人复制一次矩形就静默失效。
     */
    private fun chipAt(x: Float, contentY: Float): Pair<Int, String>? {
        chipRects.forEachIndexed { i, map ->
            for ((chip, r) in map) {
                if (r.contains(x, contentY)) return i to chip
            }
        }
        return null
    }

    private fun onSecondaryTapped() {
        when (flow.step) {
            CreationFlow.Step.ROOT -> flow.retryRoot()
            CreationFlow.Step.WISDOM -> flow.retryQuestion(flow.currentQuestion)
            else -> Unit
        }
        rebuildCards()
        relayout()
        invalidate()
    }

    private fun onCardTapped(index: Int) {
        when (flow.step) {
            CreationFlow.Step.ORIGIN ->
                CharacterGen.Origin.entries.getOrNull(index)?.let { flow.pickOrigin(it) }

            CreationFlow.Step.ROOT -> {
                val mode = when (index) {
                    0 -> CharacterGen.RootMode.FATE
                    1 -> CharacterGen.RootMode.ATTUNE
                    2 -> CharacterGen.RootMode.DEFY
                    else -> null
                }
                mode?.let { flow.pickRootMode(it) }
            }

            CreationFlow.Step.WISDOM -> {
                // 「作答 → 跳到下一个未答 → 全答完则结算」是纯逻辑，在 CreationFlow 里，可断言
                flow.answerAndAdvance(index)
            }

            CreationFlow.Step.PATH ->
                CharacterGen.Path.entries.getOrNull(index)?.let { flow.pickPath(it) }

            CreationFlow.Step.NAME -> Unit
        }
        rebuildCards()
        relayout()
        invalidate()
    }

    private fun onActionTapped() {
        when (flow.step) {
            CreationFlow.Step.ROOT -> {
                // 第一次按 = 引气；已测出灵根后再按 = 进入下一步
                if (flow.root == null) {
                    flow.startRitual()
                    rebuildCards()
                    relayout()
                    invalidate()
                    return
                }
            }

            CreationFlow.Step.NAME -> {
                val st = flow.finish()
                if (st != null) onFinished?.invoke(st)
                return
            }

            else -> Unit
        }

        if (flow.advance()) {
            scrollY = 0f
            updateInputVisibility()
            rebuildCards()
            relayout()
            invalidate()
        }
    }

    // ── 卡片内容 ────────────────────────────────────────────────────────
    private fun rebuildCards() {
        currentCards = when (flow.step) {
            CreationFlow.Step.ORIGIN -> CharacterGen.Origin.entries.map { o ->
                CreationChrome.Card(title = o.label, subtitle = ORIGIN_DESCS[o] ?: "")
            }

            CreationFlow.Step.ROOT -> {
                val sel = flow.rootMode
                listOf(
                    CreationChrome.Card(
                        title = "顺天应命",
                        subtitle = "以本心引气，听凭天定。绝不会测出废灵根，但也难有惊人命格。",
                        badge = "稳",
                        extra = if (sel == CharacterGen.RootMode.FATE) rootExtra() else "",
                    ),
                    CreationChrome.Card(
                        title = "专精一属",
                        subtitle = "强引单一属灵气入体，必得该属灵根。但天品封顶，神品不可强求。",
                        badge = "准",
                        chips = CharacterGen.ELEMENT_KEYS.toList(),
                        chipSelected = flow.forcedElement,
                        extra = if (sel == CharacterGen.RootMode.ATTUNE) rootExtra() else "",
                    ),
                    CreationChrome.Card(
                        title = "逆天强引",
                        subtitle = "以寿元为引，强行撼动命格。天品以上机会大增。",
                        badge = "险",
                        badgeColor = XianPalette.danger,
                        warn = "代价：寿元 −15 年 · 有一成可能反噬成废灵根" +
                            if (flow.lifespanCostYears > 0) "（已付 ${flow.lifespanCostYears} 年）" else "",
                        extra = if (sel == CharacterGen.RootMode.DEFY) rootExtra() else "",
                    ),
                )
            }

            CreationFlow.Step.WISDOM -> {
                val qi = flow.currentQuestion
                val q = CharacterGen.QUESTIONS.getOrNull(qi)
                q?.options?.mapIndexed { i, opt ->
                    CreationChrome.Card(
                        title = opt.text,
                        badge = if (flow.answers.getOrNull(qi) == i) "已选" else "",
                        badgeColor = XianPalette.accent,
                    )
                } ?: emptyList()
            }

            CreationFlow.Step.PATH -> CharacterGen.Path.entries.map { p ->
                CreationChrome.Card(
                    title = p.label,
                    subtitle = PATH_DESCS[p] ?: "",
                    portrait = art.pathPortrait(p.token),
                )
            }

            CreationFlow.Step.NAME -> emptyList()
        }
    }

    private fun rootExtra(): String {
        val r = flow.root ?: return ""
        val name = CharacterGen.GRADE_NAMES.getOrElse(r.grade) { "—" }
        val bars = CharacterGen.ELEMENT_KEYS
            .mapIndexed { i, k -> "$k${r.bars.getOrElse(i) { 0 }}" }
            .joinToString(" ")
        return "$name · ${r.attribute}　$bars\n${r.description}"
    }

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** 背景：与主界面同一片远山云海 + 压暗 + 暗角。 */
    private fun drawScene(canvas: Canvas, W: Float, H: Float) {
        val bmp = art.mountains
        if (bmp != null && bmp.width > 0) {
            val scale = Math.max(W / bmp.width, H / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val dx = (W - dw) / 2f
            val dy = (H - dh) / 2f
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), bgPaint)
            canvas.drawColor(0xC4070C14.toInt())
        } else {
            canvas.drawColor(XianPalette.bgBase)
        }
        XianMaterial.vignette(canvas, RectF(0f, 0f, W, H), 0xFF02040A.toInt(), 0.55f)
    }

    private fun eyebrowText(): String =
        "第${"一二三四五"[flow.step.index]}步 · ${flow.step.label}"

    /**
     * 排版：**唯一的几何来源**。
     *
     * 页面几何与内容滚动无关（只依赖宽度与密度），所以只在宽度变化、
     * 步骤切换、单选结果变化时调一次 —— 不在 `onDraw` 里算。
     */
    private fun relayout() {
        val W = width.toFloat()
        if (W <= 0f) return
        geomWidth = width

        val pad = CONTENT_PAD_DP * density
        val stepsTop = 20f * density
        val headerTop = stepsTop + HEADER_GAP_DP * density

        val hm = CreationChrome.measureHeader(
            left = 0f, top = headerTop, right = W,
            eyebrow = eyebrowText(),
            heading = HEADINGS[flow.step.index],
            body = BODIES[flow.step.index],
            density = density,
            text = xianText,
        )

        var y = headerTop + hm.height

        // 悟性屏：题目在卡片之上，必须先量出来才能知道卡片从哪儿开始
        if (flow.step == CreationFlow.Step.WISDOM) y += questionBlockHeight(W, pad)

        // 定名屏：两个输入框占位（真实控件由 positionInputs 摆上去）
        inputsTop = y
        if (flow.step == CreationFlow.Step.NAME) {
            y += INPUT_H_DP * density * 2 + INPUT_GAP_DP * density + 20f * density
        }

        // 卡片
        cardRects.clear()
        chipRects.clear()
        for (card in currentCards) {
            val h = CreationChrome.measureCard(card, W - pad * 2f, density, xianText)
            val rect = RectF(pad, y, W - pad, y + h)
            cardRects += card to rect
            chipRects += CreationChrome.layoutChips(card, rect, density, xianText)
            y += h + 12f * density
        }

        // 内容在**内容坐标**里一直画到这里为止。
        // 屏幕上内容底边 = contentHeight - scrollY，所以可滚范围就是这个差值。
        contentHeight = y + 40f * density

        val max = (contentHeight - usableBottom()).coerceAtLeast(0f)
        if (scrollY > max) scrollY = max

        positionInputs()

        // 真机自检探针：把「第几步、卡片在哪、按钮能不能按」报出去。
        // 矩形与绘制同源（就是 cardRects 本身），所以脚本点的位置
        // 与玩家点的位置一定一致 —— 不会再出现「脚本点得中、手指点不中」。
        val ar = actionRect()
        XianProbe.log(
            "creation",
            "step=${flow.step.name} canpress=${canPressAction()} " +
                "cards=" + cardRects.joinToString("|") { (_, r) ->
                    "${r.left.toInt()},${r.top.toInt()},${r.right.toInt()},${r.bottom.toInt()}"
                } +
                " action=${ar.left.toInt()},${ar.top.toInt()},${ar.right.toInt()},${ar.bottom.toInt()}" +
                // 定名屏的两个输入框（其余步骤是上一个布局留下的旧值，脚本只在 NAME 步用）
                " input1=${nameInput.left},${nameInput.top},${nameInput.right},${nameInput.bottom}",
        )
    }

    /**
     * 悟性屏的题目 + 结果占多高。
     *
     * @param reserveExtra 再往后多留一段（供调用方接着排内容）
     */
    private fun questionBlockHeight(W: Float, pad: Float, reserveExtra: Float = 0f): Float {
        var h = 0f
        val q = CharacterGen.QUESTIONS.getOrNull(flow.currentQuestion)
        if (q != null) {
            val p = xianText.paint(XianDims.FS_BODY, XianPalette.text1)
            p.letterSpacing = 0.04f
            val lines = PortraitLayout.wrapLines(q.text, W - pad * 2f) { xianText.visibleWidth(p, it) }
            h += lines.size * p.textSize * 1.75f + 12f * density
        }
        val tier = flow.wisdomTier
        if (tier != null) {
            val gp = xianText.paint(XianDims.FS_H2, XianPalette.accentHi)
            h += gp.textSize * 1.8f
            val dp = xianText.paint(XianDims.FS_LABEL, XianPalette.text2)
            val dl = PortraitLayout.wrapLines(CharacterGen.wisdomDesc(tier), W - pad * 2f) {
                xianText.visibleWidth(dp, it)
            }
            h += dl.size * dp.textSize * 1.75f
        }
        return h + 8f * density + reserveExtra
    }

    // ── 绘制 ────────────────────────────────────────────────────────────
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        // 宽度变了（首次布局 / 旋转 / 分屏）就重排一次 —— 几何只在这里更新
        if (geomWidth != width) relayout()

        drawScene(canvas, W, H)

        val pad = CONTENT_PAD_DP * density
        val stepsTop = 20f * density
        val headerTop = stepsTop + HEADER_GAP_DP * density

        // 步骤条固定在顶部（不随内容滚动）
        CreationChrome.drawSteps(canvas, pad, stepsTop, W - pad, flow.step.index, density, xianText)

        val save = canvas.save()
        canvas.translate(0f, -scrollY)

        CreationChrome.drawHeader(
            canvas, 0f, headerTop, W,
            eyebrow = eyebrowText(),
            heading = HEADINGS[flow.step.index],
            body = BODIES[flow.step.index],
            density = density,
            text = xianText,
        )

        // 悟性屏：题目 + 结果。起点与 relayout 用同一份量法
        if (flow.step == CreationFlow.Step.WISDOM) {
            val hm = CreationChrome.measureHeader(
                left = 0f, top = headerTop, right = W,
                eyebrow = eyebrowText(),
                heading = HEADINGS[flow.step.index],
                body = BODIES[flow.step.index],
                density = density,
                text = xianText,
            )
            drawWisdomBlock(canvas, W, pad, headerTop + hm.height)
        }

        // 卡片（矩形来自 relayout，这里不再量）
        for ((card, rect) in cardRects) {
            CreationChrome.drawCard(
                canvas, rect, card,
                selected = isCardSelected(card),
                density = density,
                text = xianText,
            )
        }

        canvas.restoreToCount(save)

        drawActionBar(canvas, W, H)
    }

    /** 画悟性屏的题目与结果，从 [top] 开始。 */
    private fun drawWisdomBlock(canvas: Canvas, W: Float, pad: Float, top: Float) {
        var y = top

        val q = CharacterGen.QUESTIONS.getOrNull(flow.currentQuestion)
        if (q != null) {
            val p = xianText.paint(XianDims.FS_BODY, XianPalette.text1)
            p.letterSpacing = 0.04f
            val lines = PortraitLayout.wrapLines(q.text, W - pad * 2f) { xianText.visibleWidth(p, it) }
            for (l in lines) {
                y += p.textSize * 1.75f
                canvas.drawText(l, pad, y, p)
            }
            y += 12f * density
        }

        val tier = flow.wisdomTier
        if (tier != null) {
            val gp = xianText.paint(XianDims.FS_H2, XianPalette.accentHi)
            gp.letterSpacing = 0.08f
            y += gp.textSize * 1.8f
            canvas.drawText("悟性 · ${CharacterGen.wisdomGrade(tier)}", pad, y, gp)

            val dp = xianText.paint(XianDims.FS_LABEL, XianPalette.text2)
            val dl = PortraitLayout.wrapLines(CharacterGen.wisdomDesc(tier), W - pad * 2f) {
                xianText.visibleWidth(dp, it)
            }
            for (l in dl) {
                y += dp.textSize * 1.75f
                canvas.drawText(l, pad, y, dp)
            }
        }
    }

    private fun isCardSelected(card: CreationChrome.Card): Boolean = when (flow.step) {
        CreationFlow.Step.ORIGIN -> card.title == flow.origin?.label

        CreationFlow.Step.ROOT -> when (card.title) {
            "顺天应命" -> flow.rootMode == CharacterGen.RootMode.FATE
            "专精一属" -> flow.rootMode == CharacterGen.RootMode.ATTUNE
            "逆天强引" -> flow.rootMode == CharacterGen.RootMode.DEFY
            else -> false
        }

        CreationFlow.Step.WISDOM -> {
            val qi = flow.currentQuestion
            val picked = flow.answers.getOrNull(qi)
            CharacterGen.QUESTIONS.getOrNull(qi)?.options?.getOrNull(picked ?: -1)?.text == card.title
        }

        CreationFlow.Step.PATH -> card.title == flow.path?.label
        CreationFlow.Step.NAME -> false
    }

    private fun drawActionBar(canvas: Canvas, W: Float, H: Float) {
        val h = actionBarH()
        val top = H - h

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, top, 0f, H,
                intArrayOf(XianPalette.bgBase, XianPalette.bgSurface),
                null,
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, top, W, H, bg)

        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(0f, top, W, top, line)

        // 次要按钮（再引一次 / 重答一问）
        secondaryRect()?.let { sr ->
            val sec = XianButton(secondaryLabel())
            sec.draw(canvas, sr, density, xianText)
        }

        val label = when (flow.step) {
            CreationFlow.Step.ROOT -> flow.ritualButtonLabel()
            CreationFlow.Step.NAME -> "开 启 修 行"
            CreationFlow.Step.WISDOM ->
                if (flow.wisdomTier == null) "答 完 五 问" else "继 续"
            else -> "继 续"
        }
        actionButton.enabled = canPressAction()
        actionButton.draw(canvas, actionRect(), density, xianText, label)
    }

    // ── 输入框定位 ──────────────────────────────────────────────────────
    override fun onTouchEvent(e: MotionEvent): Boolean {
        // EditText 是子 View，正常分发下它们先拿到事件；
        // 只有落在别处时才会走到这里。所以不需要在这里再判一次输入框区域。
        return gesture.onTouchEvent(e) || super.onTouchEvent(e)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // FrameLayout 每次布局都会重排子 View，所以自定义位置必须在这里重新摆
        positionInputs()
    }

    /** 把两个 EditText 摆到第五步留出的位置上（坐标来自 [relayout]）。 */
    private fun positionInputs() {
        if (flow.step != CreationFlow.Step.NAME) return
        val pad = CONTENT_PAD_DP * density
        val w = (width - pad * 2f).toInt()
        val h = Math.round(INPUT_H_DP * density)
        val gap = Math.round(INPUT_GAP_DP * density)
        val top = (inputsTop - scrollY).toInt()

        nameInput.layout(pad.toInt(), top, pad.toInt() + w, top + h)
        titleInput.layout(pad.toInt(), top + h + gap, pad.toInt() + w, top + h + gap + h)
    }

    private companion object {
        const val CONTENT_PAD_DP = 18f
        const val HEADER_GAP_DP = 34f
        const val INPUT_H_DP = 48f
        const val INPUT_GAP_DP = 12f
        const val MAIN_BTN_W_DP = 150f
        const val SECOND_BTN_W_DP = 118f

        val HEADINGS = listOf("你从哪里来？", "测灵台前", "观心五问", "择一道途", "留名于世")

        val BODIES = listOf(
            "出身决定你踏上修行路的起点，以及最初的资源与际遇。",
            "仙门长老令你以手触石。引气之法不同，测出的命格亦不同。",
            "答完五问可知悟性。若觉答得失了本心，可重答一问 —— 仅一次。",
            "道途决定你日后修行的偏向。此择不可更改。",
            "自此之后，尘世的名字只是旁人称谓。",
        )

        val ORIGIN_DESCS = mapOf(
            CharacterGen.Origin.PEASANT to "起步艰难，灵石匮乏，但无门派束缚，逆袭专属事件最多",
            CharacterGen.Origin.MERCHANT to "初始灵石充裕，丹道材料易得，但江湖声望积累较慢",
            CharacterGen.Origin.NOBLE to "体魄底子厚，武学资源好，与各大势力有前世恩怨",
            CharacterGen.Origin.ORPHAN to "身世成谜，隐藏机缘触发率最高，可能开启特殊灵根路线",
        )

        val PATH_DESCS = mapOf(
            CharacterGen.Path.SPIRIT to "以气御法，进境平稳，最正统的一条路。",
            CharacterGen.Path.BODY to "淬炼肉身，皮糙肉厚，近身搏杀不落下风。",
            CharacterGen.Path.PILL to "以丹入道，擅疗伤续命，也擅用毒。",
            CharacterGen.Path.SWORD to "一剑破万法，攻击最利，防御最薄。",
            CharacterGen.Path.DEMON to "以魔意炼心，进境极快，易生心魔。",
            CharacterGen.Path.EVIL to "百无禁忌，手段狠辣，正道所不容。",
        )
    }
}
