package com.donghan.wanjie.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.donghan.wanjie.engine.ActionResolver
import com.donghan.wanjie.engine.ArtifactInstance
import com.donghan.wanjie.engine.ChronicleEntry
import com.donghan.wanjie.engine.ContentCatalog
import com.donghan.wanjie.engine.IntentParser
import com.donghan.wanjie.engine.Lifespan
import com.donghan.wanjie.engine.PanelActions
import com.donghan.wanjie.engine.PanelContent
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.RealmCatalog
import com.donghan.wanjie.engine.RunState
import com.donghan.wanjie.engine.CharacterGen

/**
 * 主界面。
 *
 * ## 视觉方向：创角是仪式，主界面是日常
 *
 * - **保留**墨黑底 + 宋体 + 近直角 + 扫描线 —— 这些是身份
 * - **金密度大幅降低**：金只留给**寿元**和**突破**，其余 chrome 用冷灰
 * - **叙事区独立**：水墨宣纸质感，与两侧 chrome 区分
 *
 * ## 布局
 *
 * 全部几何由 [PortraitLayout] 算出（纯函数，无设备也能断言不重叠/不溢出）。
 * 这个类只负责「把矩形画出来」和「处理触摸」。
 *
 * ## 为什么是 FrameLayout 而不是 View
 *
 * 行动条里有一个**真的 EditText**（自由文本输入）。自绘输入框要自己实现
 * 光标、选区、输入法、长按粘贴 —— 那是无底洞且必然做不全。
 * 所以本类继承 FrameLayout，把 EditText 作为子 View 叠在自绘层上，
 * 位置由 [PortraitLayout.actionBarLayout] 算出的矩形决定。
 *
 * ⚠ ViewGroup 默认 `willNotDraw = true`，不关掉的话 `onDraw` 根本不会被调用。
 */
class PortraitView(
    context: Context,
    private val text: XianText,
    private val art: XianArt,
) : FrameLayout(context) {

    var state: RunState? = null
        set(value) {
            val prevTurn = field?.turn ?: -1
            val prevTurnsSize = field?.memory?.turns?.size ?: 0
            val prevLastLen = field?.memory?.turns?.lastOrNull()?.narration?.length ?: 0
            val nextTurn = value?.turn ?: -1
            val nextTurnsSize = value?.memory?.turns?.size ?: 0
            val nextLastLen = value?.memory?.turns?.lastOrNull()?.narration?.length ?: 0
            field = value
            if (nextTurn != prevTurn || nextTurnsSize != prevTurnsSize || nextLastLen != prevLastLen) {
                pendingScrollToLatestScene = true
                if (!scroller.isFinished) scroller.forceFinished(true)
            }
            rebuildNarrative()
            if (nextTurnsSize > prevTurnsSize || nextLastLen > prevLastLen) {
                revealChars = revealTotal.toFloat()
            }
            invalidate()
        }

    /** 滚动到最新一幕开头（关闭行止录或切换回星台时确保新剧情首段置顶）。 */
    fun scrollToLatestScene(instantReveal: Boolean = false) {
        if (instantReveal) revealChars = revealTotal.toFloat()
        pendingScrollToLatestScene = true
        if (!scroller.isFinished) scroller.forceFinished(true)
        lastInteractionNanos = System.nanoTime()
        invalidate()
    }

    /** 跨存档万界图鉴摘要（用于道体星盘展示）。 */
    var metaArchive: com.donghan.wanjie.engine.MetaArchive.Archive = com.donghan.wanjie.engine.MetaArchive.Archive()
        set(value) {
            field = value
            invalidate()
        }

    /** 原生声画音效层。 */
    var audio: XianAudio? = null

    private var lastInteractionNanos: Long = System.nanoTime()
    private var windowVisible: Boolean = true

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowVisible = (visibility == View.VISIBLE)
        if (windowVisible) {
            lastInteractionNanos = System.nanoTime()
            postInvalidateOnAnimation()
        }
    }

    /** 是否已配置模型密钥（用于底部「档」格亮灯提示）。 */
    var aiConfigured: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /**
     * 叙事流的一条（**未折行**）。
     *
     * 折行必须等到绘制时才知道可用宽度 —— 在 setState 阶段宽度可能还是 0
     * （View 尚未测得尺寸）。第一版在设置状态时就折了行，
     * 结果拿到的是 width=0，全部折成单字一行。
     */
    private data class Entry(val text: String, val color: Int, val sizeSp: Float, val gapBefore: Float)

    private val entries = mutableListOf<Entry>()

    /**
     * 一幕 = 一个回合。
     *
     * 早先所有纪事拍平成一条条文字，读起来像日志。按回合分幕、
     * 每幕顶上一个时间锚点，才有「事情在发生」的节奏。
     */
    private data class Scene(
        val timeLabel: String,
        val lines: List<Entry>,
        val kind: String,
        val replayTurn: Int = 0,
    )

    private var scenes: List<Scene> = emptyList()

    private data class LaidOutEntry(
        val lines: List<String>,
        val charLen: Int,
        val color: Int,
        val sizeSp: Float,
        val lineH: Float,
        val gapBefore: Float,
    )

    private data class LaidOutScene(
        val scene: Scene,
        val topY: Float,
        val hasBanner: Boolean,
        val bannerTop: Float,
        val headerTop: Float,
        val linesTop: Float,
        val entries: List<LaidOutEntry>,
        val bottomY: Float,
    )

    private data class NarrativeCache(
        val keyAvailW: Int,
        val keyFontScale: Float,
        val keyGuidanceTier: Int,
        val keyScenesSize: Int,
        val keyRevealTotal: Int,
        val headerEntries: List<LaidOutEntry>,
        val scenes: List<LaidOutScene>,
        val bottomY: Float,
        val latestSceneOffset: Float,
    )

    private var narrativeCache: NarrativeCache? = null
    private val scroller = android.widget.OverScroller(context)

    /** 最新一幕的浮现进度（字符数）。 */
    private var revealChars = 0f
    private var revealTotal = 0
    private var revealNanos = 0L
    private var scrollY = 0f
    private var contentHeight = 0f

    /**
     * 当前选中的面板下标。
     *
     * **[PANEL_NARRATIVE] = -1 表示叙事流**（默认）。导轨上八项是「另一视角」，
     * 不是「唯一内容」—— 叙事流是这个游戏的主线，不能被面板挤掉。
     * 再点一次已选中的面板就退回叙事流（导轨上没有「叙事」这一格，
     * 所以需要一个退回去的动作）。
     */
    var selectedPanel: Int = PANEL_NARRATIVE
        set(value) {
            val next = value.coerceIn(PANEL_NARRATIVE, PortraitLayout.PANELS.lastIndex)
            if (field != next) {
                field = next
                scrollY = 0f
                panelSwitchNanos = System.nanoTime()
                updateInputVisibility()
                requestLayout()
                invalidate()
            }
        }

    private var celestialRects: PortraitLayout.CelestialRects? = null
    private var worldMapHitRects: List<Pair<String, RectF>> = emptyList()
    private var animStartNanos: Long = System.nanoTime()
    private var panelSwitchNanos: Long = 0L
    private var animQiRatio: Float = 0f
    private var animLifespanRatio: Float = 1f
    private var animBarInit: Boolean = false
    private var pendingScrollToLatestScene: Boolean = false
    private var latestSceneOffset: Float = 0f

    private fun updateInputVisibility() {
        val want = if (selectedPanel == PANEL_NARRATIVE) View.VISIBLE else View.GONE
        if (input.visibility != want) input.visibility = want
    }

    /** 玩家按下行动按钮时回调，带上当前选中的行动。 */
    var onAction: ((ActionResolver.Kind) -> Unit)? = null
    /** 玩家点导轨面板时回调。 */
    var onPanelSelected: ((Int) -> Unit)? = null

    /** 玩家点导轨底部的系统格（存档）时回调。 */
    var onSystemTapped: (() -> Unit)? = null

    /** 长按「档」格打开模型设置。 */
    var onSettingsTapped: (() -> Unit)? = null

    private var lastDownX = 0f
    private var lastDownY = 0f

    /** 首次算出布局时回调一次（新手引导要用它圈出各块的位置）。 */
    var onFirstLayout: ((PortraitLayout.Rects) -> Unit)? = null

    /** 玩家点面板里的按钮时回调（id 形如 `cave:upgrade` / `pill:juqi_dan` / `move:yunlu`）。 */
    var onPanelAction: ((String) -> Unit)? = null

    /** 一次性提示（「已扩建」「灵石不足」），画在内容区底部。 */
    private var toastText = ""
    private var toastFrames = 0

    /**
     * 把面板操作的结果显示出来。
     *
     * **被拒绝也要显示原因** —— 玩家点了「扩建」却什么都没发生，
     * 会以为是按钮坏了，而不是灵石不够。
     */
    fun showToast(result: PanelActions.Result) {
        showMessage(
            when (result) {
                is PanelActions.Result.Ok -> result.message
                is PanelActions.Result.Rejected -> result.reason
            },
        )
    }

    /** 直接显示一条提示（自由文本的「理解为：…」与「没听懂」也走这里）。 */
    fun showMessage(message: String) {
        toastText = message
        toastFrames = TOAST_FRAMES
        invalidate()
    }

    /** 行动条几何（由 [PortraitLayout.actionBarLayout] 算出，绘、点、摆输入框共用一份）。 */
    private var actionLayout: PortraitLayout.ActionBarLayout? = null

    /** 面板按钮的命中矩形（绘制时记下，点击时查表）。 */
    private val panelActionRects = mutableListOf<Pair<String, RectF>>()

    /** 上次探针报过的面板号 —— 只在切换时打一行，避免每帧刷屏。 */
    private var probePanel = Int.MIN_VALUE

    /** 自由文本输入框。摆位由 [applyInputLayout] 在测量阶段完成。 */
    private val input: EditText

    /** 玩家提交自由文本时回调（原文，未解析）。 */
    var onFreeText: ((String) -> Unit)? = null

    /** 坐化后点击「重入轮回」回调。 */
    var onReincarnate: (() -> Unit)? = null

    /** 点击叙事流里的 AI 回合或纪事里的重温按钮时回调（传入回合号）。 */
    var onReplayTurn: ((Int) -> Unit)? = null

    private var chronicleFilter: Int = PanelContent.CHRONICLE_ALL
    private val chronicleFilterRects = mutableListOf<Pair<Int, RectF>>()
    private val narrativeReplayRects = mutableListOf<Pair<Int, RectF>>()

    init {
        // ViewGroup 默认不调 onDraw，必须显式打开
        setWillNotDraw(false)

        // ⚠ 在 `EditText(...).apply { }` 里裸写 `text` 会解析到 **EditText.getText()**，
        // 不是本类的构造参数 —— 与 CreationView 里踩过的是同一个坑。
        // `textSize = x` 走的是 setTextSize(float)，单位是 sp（尽管 getTextSize() 返回 px）。
        input = EditText(context).apply {
            background = null
            setSingleLine(true)
            setTextColor(XianPalette.text1)
            setHintTextColor(XianPalette.text3)
            setHint(IntentParser.HINT)
            typeface = this@PortraitView.text.serif
            textSize = XianDims.FS_BODY - 2f
            letterSpacing = 0.02f
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_DONE
            // 回车即执行 —— 手机上多按一次按钮是多余的
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submitText()
                    true
                } else {
                    false
                }
            }
            // 初值是 0×0，真实尺寸由 applyInputLayout 在 onMeasure 里写进去。
            // 直接给 0×0 是**故意**的：在测量之前还不知道行动条有多高。
            layoutParams = FrameLayout.LayoutParams(0, 0)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                // 「执行」按钮的亮/暗取决于有没有字，得跟着重画
                invalidate()
            }
        })
        addView(input)

        // 启动时不弹键盘：让根容器自己拿焦点，输入框要玩家点了才聚焦。
        // 不加这一句，一进游戏输入法就会盖住半个屏幕。
        isFocusableInTouchMode = true
        requestFocus()
    }

    /** 把推荐选项文字填入输入框，方便玩家直接发送或微调。 */
    fun setFreeTextDraft(draft: String) {
        input.setText(draft)
        input.setSelection(draft.length)
        invalidate()
    }

    /** 取走输入框里的文字并执行。 */
    private fun submitText() {
        val raw = input.text?.toString().orEmpty()
        if (raw.isBlank()) {
            toastText = "先写点什么。${IntentParser.HELP}"
            toastFrames = TOAST_FRAMES
            invalidate()
            return
        }
        input.setText("")
        onFreeText?.invoke(raw)
    }

    private var layoutRects: PortraitLayout.Rects? = null

    /** 刘海/手势条安全区（px）。 */
    private var safeTop = 0f
    private var safeBottom = 0f

    fun setSafeInsets(topPx: Int, bottomPx: Int) {
        if (safeTop == topPx.toFloat() && safeBottom == bottomPx.toFloat()) return
        safeTop = topPx.toFloat()
        safeBottom = bottomPx.toFloat()
        // 行动条的位置依赖 safeBottom，而输入框的尺寸是在 onMeasure 里按行动条算的
        // —— 只 invalidate() 不重新测量的话，输入框会停在旧位置上。
        requestLayout()
        invalidate()
    }

    private val density = resources.displayMetrics.density

    // ── 手势 ────────────────────────────────────────────────────────────
    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(
            e1: MotionEvent?, e2: MotionEvent,
            distanceX: Float, distanceY: Float,
        ): Boolean {
            if (!scroller.isFinished) scroller.forceFinished(true)
            pendingScrollToLatestScene = false
            val cr = celestialRects ?: return false
            val maxScroll = (contentHeight - cr.content.height).coerceAtLeast(0f)
            val next = (scrollY + distanceY).coerceIn(0f, maxScroll)
            if (next != scrollY) {
                scrollY = next
                invalidate()
            }
            return true
        }

        override fun onFling(
            e1: MotionEvent?, e2: MotionEvent,
            velocityX: Float, velocityY: Float,
        ): Boolean {
            val cr = celestialRects ?: return false
            val maxScroll = (contentHeight - cr.content.height).coerceAtLeast(0f).toInt()
            if (maxScroll <= 0) return false
            pendingScrollToLatestScene = false
            scroller.forceFinished(true)
            scroller.fling(0, scrollY.toInt(), 0, (-velocityY).toInt(), 0, 0, 0, maxScroll)
            postInvalidateOnAnimation()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            handleTap(e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            // 长按导轨底部的「档」格 = 打开模型设置。
            // 设置不是高频操作，不值得占一个常驻入口；但也不能藏到玩家找不到。
            val cr = celestialRects ?: return
            if (cr.saveBtn.contains(e.x, e.y) || cr.settingsBtn.contains(e.x, e.y)) {
                onSettingsTapped?.invoke()
            }
        }

        override fun onDown(e: MotionEvent): Boolean {
            if (!scroller.isFinished) scroller.forceFinished(true)
            lastDownX = e.x
            lastDownY = e.y
            return true
        }
    })

    /**
     * 点到了哪个行动格。
     *
     * 几何来自 [PortraitLayout.actionBarSlots] —— 与绘制同源，
     * 不在 View 里各算一份（那样窄屏上「画得下、点不中」）。
     */
    private fun handleTap(x: Float, y: Float) {
        val cr = celestialRects ?: return

        // 1. 顶栏右上角：存档 / 设置两枚方印
        if (cr.saveBtn.contains(x, y)) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            audio?.play(XianAudio.Cue.JADE_TAP)
            onSystemTapped?.invoke()
            return
        }
        if (cr.settingsBtn.contains(x, y)) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            audio?.play(XianAudio.Cue.JADE_TAP)
            onSettingsTapped?.invoke()
            return
        }

        // 2. 底部 5 格常驻导航栏（0=星台 / 1=修行 / 2=百宝 / 3=红尘 / 4=九州）
        if (cr.bottomNav.contains(x, y)) {
            cr.navCells.forEachIndexed { idx, cell ->
                if (cell.contains(x, y)) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (idx == 0) {
                        onPanelSelected?.invoke(PANEL_NARRATIVE)
                    } else {
                        val cat = PortraitLayout.CATEGORIES[idx - 1]
                        val curCat = PortraitLayout.categoryIndexOfPanel(selectedPanel)
                        if (curCat == idx - 1) {
                            onPanelSelected?.invoke(PANEL_NARRATIVE)
                        } else {
                            onPanelSelected?.invoke(cat.panels.first())
                        }
                    }
                    return
                }
            }
            return
        }

        // 3. 二级子页签（四大入口内切换子面板）
        if (selectedPanel != PANEL_NARRATIVE && cr.subTabBar.height > 1f && cr.subTabBar.contains(x, y)) {
            val catIdx = PortraitLayout.categoryIndexOfPanel(selectedPanel).coerceAtLeast(0)
            val panels = PortraitLayout.CATEGORIES[catIdx].panels
            cr.subTabCells.forEachIndexed { idx, cell ->
                if (cell.contains(x, y) && idx < panels.size) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onPanelSelected?.invoke(panels[idx])
                    return
                }
            }
            return
        }

        // 4. 内容区：九州星轨舆图节点 / 面板按钮 / 纪事筛选 / 叙事流点击重温
        if (cr.content.contains(x, y)) {
            val contentY = y + scrollY
            if (selectedPanel == PanelContent.PANEL_WORLD) {
                for ((regionId, rect) in worldMapHitRects) {
                    if (rect.contains(x, contentY)) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onPanelAction?.invoke("move:$regionId")
                        return
                    }
                }
            }
            if (selectedPanel == PanelContent.PANEL_CHRONICLE) {
                for ((f, rect) in chronicleFilterRects) {
                    if (rect.contains(x, contentY)) {
                        chronicleFilter = f
                        scrollY = 0f
                        invalidate()
                        return
                    }
                }
            }
            if (selectedPanel == PANEL_NARRATIVE) {
                for ((turnStep, rect) in narrativeReplayRects) {
                    if (rect.contains(x, contentY)) {
                        onReplayTurn?.invoke(turnStep)
                        return
                    }
                }
            }
            for ((id, rect) in panelActionRects) {
                if (rect.contains(x, contentY)) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (id.startsWith("chronicle:turn:")) {
                        id.removePrefix("chronicle:turn:").toIntOrNull()?.let { onReplayTurn?.invoke(it) }
                    } else {
                        onPanelAction?.invoke(id)
                    }
                    return
                }
            }
            return
        }

        if (selectedPanel == PANEL_NARRATIVE && y >= cr.actionBar.top && y <= cr.actionBar.bottom) {
            val L = actionLayout ?: return
            if (state?.dead == true) {
                val b = L.execute
                if (x >= b.left && x <= b.right && y >= b.top && y <= b.bottom) {
                    onReincarnate?.invoke()
                }
                return
            }

            // 下排：四个快捷格，**点一下就执行**。
            // 上排的「执行」按钮是给自由输入用的，两者互不干扰。
            L.cells.forEachIndexed { i, c ->
                if (x >= c.left && x <= c.right && y >= c.top && y <= c.bottom) {
                    ActionResolver.Kind.entries.getOrNull(i)?.let { onAction?.invoke(it) }
                    return
                }
            }

            // 上排的「执行」按钮：提交自由文本
            val b = L.execute
            if (x >= b.left && x <= b.right && y >= b.top && y <= b.bottom) {
                submitText()
                return
            }
            return
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        lastInteractionNanos = System.nanoTime()
        if (gesture.onTouchEvent(e)) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return true
        return super.onTouchEvent(e)
    }

    /**
     * 量之前先把输入框的尺寸与边距设好。
     *
     * ⚠ 这一条踩过坑：第一版给 EditText 设的是 `LayoutParams(0, 0)` 再手动
     * `layout()` 摆位。结果 TextView 在 `onMeasure` 时拿到的是 0 宽，
     * 它内部的 StaticLayout 就按 0 宽折行 —— 一行只放得下一个字。
     * 手动 layout 只是把框画对了，里面的文字早就是错的。
     *
     * 正确做法：在 `super.onMeasure` **之前**把真实宽高写进 LayoutParams，
     * 让 FrameLayout 自己去量、自己去摆。
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val W = MeasureSpec.getSize(widthMeasureSpec).toFloat()
        val H = MeasureSpec.getSize(heightMeasureSpec).toFloat()
        if (W > 0f && H > 0f) {
            val L = computeActionLayout(W, H)
            actionLayout = L
            applyInputLayout(L)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** 按算好的矩形设置输入框的尺寸与边距（不触发 requestLayout）。 */
    private fun applyInputLayout(L: PortraitLayout.ActionBarLayout) {
        val padX = INPUT_PAD_X_DP * density
        val lp = input.layoutParams as? FrameLayout.LayoutParams ?: return
        val w = (L.input.right - L.input.left - padX * 2f).toInt()
        val h = (L.input.bottom - L.input.top).toInt()
        val left = (L.input.left + padX).toInt()
        val top = L.input.top.toInt()
        if (lp.width == w && lp.height == h && lp.leftMargin == left && lp.topMargin == top) {
            return
        }
        lp.width = w
        lp.height = h
        lp.leftMargin = left
        lp.topMargin = top
        lp.gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT
    }

    /** 纯几何：行动条矩形 → 两排的排布。 */
    private fun computeActionLayout(W: Float, H: Float): PortraitLayout.ActionBarLayout {
        val cr = PortraitLayout.computeCelestial(
            W, H, density, safeTop = safeTop, safeBottom = safeBottom, selectedPanel = PANEL_NARRATIVE,
        )
        return PortraitLayout.actionBarLayout(
            cr.actionBar,
            density,
            ActionResolver.Kind.entries.size,
            inputDp = 36f,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val W = width.toFloat()
        val H = height.toFloat()
        if (W <= 0f || H <= 0f) return

        val phaseSec = (System.nanoTime() - animStartNanos) / 1_000_000_000f
        val panelBgBmp = when (selectedPanel) {
            PanelContent.PANEL_CAVE -> art.panelScene("cave")
            PanelContent.PANEL_ARTIFACT -> art.panelScene("artifact")
            PanelContent.PANEL_ALCHEMY -> art.panelScene("alchemy")
            PanelContent.PANEL_SECT -> art.panelScene("sect")
            PanelContent.PANEL_STORAGE -> art.panelScene("trade")
            else -> art.mountains
        }
        val curTide = state?.let { com.donghan.wanjie.engine.CelestialTide.currentOf(it) }
        CelestialDraw.drawBackdrop(canvas, W, H, art, panelBgBmp, phaseSec, curTide)

        val r = PortraitLayout.compute(W, H, density, safeTop = safeTop, safeBottom = safeBottom)
        val cr = PortraitLayout.computeCelestial(
            W, H, density, safeTop = safeTop, safeBottom = safeBottom, selectedPanel = selectedPanel,
        )
        val first = layoutRects == null
        layoutRects = r
        celestialRects = cr
        updateInputVisibility()
        if (first) onFirstLayout?.let { cb -> onFirstLayout = null; post { cb(r) } }

        if (probePanel != selectedPanel) {
            probePanel = selectedPanel
            val L = actionLayout ?: computeActionLayout(W, H)
            fun box(b: PortraitLayout.Box) =
                "${b.left.toInt()},${b.top.toInt()},${b.right.toInt()},${b.bottom.toInt()}"
            XianProbe.log(
                "main",
                "panel=$selectedPanel" +
                    " nav=" + cr.navCells.joinToString("|") { box(it) } +
                    " input=" + box(L.input) +
                    " exec=" + box(L.execute) +
                    " quicks=" + L.cells.joinToString("|") { box(it) },
            )
        }

        drawCelestialTopBar(canvas, cr)
        if (selectedPanel == PANEL_NARRATIVE) {
            state?.let { s ->
                CelestialDraw.drawMainStage(canvas, cr.stageBox, s, text, art, density, phaseSec)
            }
        } else {
            drawSubTabBar(canvas, cr)
        }
        drawCelestialContent(canvas, cr, phaseSec)
        if (selectedPanel == PANEL_NARRATIVE) {
            drawActionBar(canvas, r.copy(actionBar = cr.actionBar))
        }
        drawBottomNav(canvas, cr)
        drawToast(canvas, r.copy(content = cr.content, actionBar = if (selectedPanel == PANEL_NARRATIVE) cr.actionBar else cr.bottomNav))

        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat()
        }

        if (windowVisible) {
            val idleSec = (System.nanoTime() - lastInteractionNanos) / 1_000_000_000f
            val needsFast = !scroller.isFinished || revealChars < revealTotal || toastFrames > 0 || idleSec < 3.0f
            if (needsFast) {
                postInvalidateOnAnimation()
            } else {
                // 静止 3 秒后自动降频至 12fps 呼吸帧省电
                postInvalidateDelayed(83L)
            }
        }
    }

    /** 内容区底部的短暂提示。 */
    private fun drawToast(canvas: Canvas, r: PortraitLayout.Rects) {
        if (toastFrames <= 0) return
        toastFrames--
        if (toastText.isEmpty()) {
            toastFrames = 0
            return
        }

        val ab = r.actionBar
        val padX = 12f * density
        val padY = 9f * density
        val left = r.content.left + 12f * density
        val right = r.content.right - 12f * density

        val p = text.paint(XianDims.FS_LABEL, XianPalette.text1)
        p.letterSpacing = 0.02f

        // 先折行，再按行数定高度 —— 否则长提示会被截断，
        // 而「被拒绝的原因」恰恰是玩家最需要看全的那句话
        val lines = PortraitLayout.wrapLines(
            toastText, right - left - padX * 2f,
        ) { text.visibleWidth(p, it) }
        val shown = lines.take(3)
        val lh = p.textSize * 1.5f
        val h = shown.size * lh + padY * 2f

        val rect = RectF(left, ab.top - h - 8f * density, right, ab.top - 8f * density)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF5120E24.toInt()
        }
        canvas.drawRoundRect(rect, XianDims.R_SM * density, XianDims.R_SM * density, bg)
        val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = XianPalette.borderMid
        }
        canvas.drawRoundRect(rect, XianDims.R_SM * density, XianDims.R_SM * density, bd)

        var ty = rect.top + padY
        for (line in shown) {
            ty += lh
            canvas.drawText(line, left + padX, ty, p)
        }

        invalidate()
    }

    // ── 场景 ────────────────────────────────────────────────────────────

    /** 浮尘：每颗有位置、速度、半径、亮度。只做上浮，不做物理。 */
    private class Mote(var x: Float, var y: Float, var vy: Float, var r: Float, var a: Float)

    private var motes: Array<Mote>? = null
    private var lastFrameNanos = 0L

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /**
     * 画整个场景（在 chrome 之下）。
     *
     * 四层：
     *   1. 远山云海图（cover 铺满）
     *   2. 压暗（否则白字读不出来）
     *   3. 两道体积光 + 上浮的灵光点
     *   4. 四周暗角
     *
     * 读不到背景图时退回纯色 —— 观感掉档，但不崩。
     */
    private fun drawScene(canvas: Canvas, W: Float, H: Float) {
        val bmp = art.mountains
        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
            // cover：按较大的缩放比铺满，多余部分居中裁掉
            val scale = Math.max(W / bmp.width, H / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val dx = (W - dw) / 2f
            val dy = (H - dh) / 2f
            bgPaint.alpha = 255
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), bgPaint)
            // 压暗：图的美在远景，前景要压下去给字让位
            canvas.drawColor(SCENE_SCRIM)
        } else {
            canvas.drawColor(XianPalette.bgBase)
        }

        // 体积光：两道，很淡。没有它整屏会「平」
        XianMaterial.lightShaft(
            canvas, W * 0.18f, 0f, W * 0.30f, H * 0.62f,
            XianPalette.jade, 0.05f,
        )
        XianMaterial.lightShaft(
            canvas, W * 0.62f, 0f, W * 0.16f, H * 0.48f,
            XianPalette.accent, 0.035f,
        )

        drawMotes(canvas, W, H)

        XianMaterial.vignette(canvas, RectF(0f, 0f, W, H), 0xFF02040A.toInt(), 0.62f)
    }

    /** 灵光浮尘：让静止的画面有呼吸。数量少、速度慢，不能抢注意力。 */
    private fun drawMotes(canvas: Canvas, W: Float, H: Float) {
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0f else ((now - lastFrameNanos) / 1_000_000_000f)
        lastFrameNanos = now

        val list = motes ?: Array(MOTE_COUNT) {
            Mote(
                x = RNG.nextFloat() * W,
                y = RNG.nextFloat() * H,
                vy = 6f + RNG.nextFloat() * 14f, // dp/s
                r = (0.8f + RNG.nextFloat() * 1.6f) * density,
                a = 0.10f + RNG.nextFloat() * 0.22f,
            )
        }.also { motes = it }

        for (m in list) {
            m.y -= m.vy * density * dt
            if (m.y < -8f * density) {
                m.y = H + 8f * density
                m.x = RNG.nextFloat() * W
            }
            XianMaterial.glow(canvas, m.x, m.y, m.r * 6f, XianPalette.jade, m.a)
        }

        invalidate() // 浮尘要动，必须持续重绘
    }

    // ── 顶栏 ────────────────────────────────────────────────────────────
    private fun drawTopBar(canvas: Canvas, r: PortraitLayout.Rects, W: Float) {
        val tb = r.topBar

        // 底：玉简（与内容区同一套材质，只是更收）
        val plate = RectF(tb.left, tb.top, tb.right, tb.bottom + 2f * density)
        XianMaterial.jadePanel(canvas, plate, density, art, alpha = 246)

        // 底线
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(tb.left, tb.bottom, tb.right, tb.bottom, line)

        val s = state
        val pad = 14f * density

        if (s == null) {
            val p = text.paint(XianDims.FS_LABEL, XianPalette.text3)
            p.letterSpacing = XianDims.LS_LABEL
            canvas.drawText("未开局", tb.left + pad, text.baselineFor(p, tb.top, tb.bottom), p)
            return
        }

        // 左：星宿环 + 境界图标 + 姓名/境界 + 州域/灵石/状态印
        var cursor = tb.left + pad
        val iconSize = 32f * density
        val iconTop = tb.centerY - iconSize / 2f
        val iconCx = cursor + iconSize / 2f
        val iconCy = iconTop + iconSize / 2f
        XianMaterial.drawConstellationRing(
            canvas, iconCx, iconCy, iconSize * 0.60f,
            if (s.dead) XianPalette.danger else XianPalette.accent,
            density, active = !s.dead,
        )
        art.realmIcon(s.tier)?.let { bmp ->
            val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            iconPaint.alpha = if (s.dead) 90 else 225
            canvas.drawBitmap(
                bmp, null,
                RectF(cursor, iconTop, cursor + iconSize, iconTop + iconSize),
                iconPaint,
            )
        }
        cursor += iconSize + 10f * density

        val nameP = text.paint(XianDims.FS_BODY, XianPalette.text1)
        nameP.letterSpacing = 0.08f
        val row1Base = text.baselineFor(nameP, tb.top + 4f * density, tb.top + tb.height * 0.56f)
        canvas.drawText(s.name, cursor, row1Base, nameP)

        val realmP = text.paint(
            XianDims.FS_LABEL,
            if (s.dead) XianPalette.danger else XianPalette.accentHi,
        )
        realmP.letterSpacing = 0.10f
        val nameW = text.visibleWidth(nameP, s.name)
        canvas.drawText(
            if (s.dead) "已坐化" else s.realmName,
            cursor + nameW + 8f * density, row1Base, realmP,
        )

        // 第二行：所在州域 · 灵石 · 状态印（内损 / 丹毒 / 破障）
        val subP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        subP.letterSpacing = 0.04f
        val row2Base = text.baselineFor(subP, tb.top + tb.height * 0.52f, tb.bottom - 2f * density)
        val locStone = "${s.region.name} · 灵石 ${s.spiritStones}"
        canvas.drawText(locStone, cursor, row2Base, subP)
        var badgeX = cursor + text.visibleWidth(subP, locStone) + 8f * density
        val badgeCy = row2Base - subP.textSize * 0.34f
        val maxBadgeX = r.lifespanBar.left - 74f * density
        if (s.injured && badgeX < maxBadgeX) {
            badgeX += XianMaterial.drawSealBadge(canvas, text, "内损", badgeX, badgeCy, XianPalette.danger, density, filled = true) + 4f * density
        }
        if (s.pillToxicity >= 40 && badgeX < maxBadgeX) {
            val tc = if (s.pillToxicity >= 80) XianPalette.danger else XianPalette.accent
            badgeX += XianMaterial.drawSealBadge(canvas, text, "丹毒", badgeX, badgeCy, tc, density, filled = true) + 4f * density
        }
        if (s.breakthroughBoost > 0.0 && badgeX < maxBadgeX) {
            XianMaterial.drawSealBadge(canvas, text, "破障", badgeX, badgeCy, XianPalette.jade, density, filled = true)
        }

        // 右：寿元条（金） + 修为条（修为满时亮青玉提示待冲关）
        val qiFull = !s.dead && s.qi >= s.breakthroughCost
        drawBar(
            canvas, r.qiBar, s.qiRatio,
            if (qiFull) XianPalette.jade else XianPalette.text2,
            XianPalette.text3,
        )
        drawBar(canvas, r.lifespanBar, s.lifespanRatio, XianPalette.accent, XianPalette.accentDim)

        // 寿元与修为数字贴在条子左侧
        val lp = text.paint(XianDims.FS_TINY, XianPalette.text2)
        lp.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            s.lifespanLabel(),
            r.lifespanBar.left - 6f * density,
            r.lifespanBar.centerY + lp.textSize * 0.36f,
            lp,
        )
        if (qiFull) {
            val qp = text.paint(XianDims.FS_TINY, XianPalette.jade)
            qp.textAlign = Paint.Align.RIGHT
            canvas.drawText(
                "可冲关",
                r.qiBar.left - 6f * density,
                r.qiBar.centerY + qp.textSize * 0.36f,
                qp,
            )
        }
    }

    private fun drawBar(canvas: Canvas, box: PortraitLayout.Box, ratio: Float, fg: Int, bg: Int) {
        val rect = RectF(box.left, box.top, box.right, box.bottom)

        // 槽
        val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = XianSurface.withAlpha(bg, 0.30f) }
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, slot)

        // 填充
        if (ratio > 0f) {
            val fill = RectF(rect.left, rect.top, rect.left + rect.width() * ratio.coerceIn(0f, 1f), rect.bottom)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg }
            canvas.drawRoundRect(fill, fill.height() / 2f, fill.height() / 2f, p)
        }
    }

    // ── 左导轨 ──────────────────────────────────────────────────────────
    private fun drawRail(canvas: Canvas, r: PortraitLayout.Rects) {
        val rail = r.rail

        XianMaterial.jadePanel(
            canvas,
            RectF(rail.left, rail.top, rail.right, rail.bottom),
            density, art, alpha = 210,
        )

        // 右侧竖线
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(rail.right, rail.top, rail.right, rail.bottom, line)

        val s = state
        val tickP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.borderSub, 0.55f)
            strokeWidth = XianDims.HAIRLINE * density
        }

        r.railCells.forEachIndexed { i, cell ->
            val label = PortraitLayout.PANELS[i]
            val selected = i == selectedPanel
            if (i > 0) {
                canvas.drawLine(cell.left + 10f * density, cell.top, cell.right - 10f * density, cell.top, tickP)
            }
            if (selected) {
                // 选中：左侧金色短柱 + 玉光微晕 + 淡金底
                val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = XianSurface.withAlpha(XianPalette.accent, 0.10f)
                }
                canvas.drawRect(cell.left, cell.top, cell.right, cell.bottom, hl)
                XianMaterial.glow(canvas, cell.centerX, cell.centerY, cell.width * 0.62f, XianPalette.jade, 0.24f)
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = XianPalette.accentHi
                    strokeWidth = 2f * density
                }
                canvas.drawLine(
                    cell.left + 1f * density, cell.top + cell.height * 0.18f,
                    cell.left + 1f * density, cell.bottom - cell.height * 0.18f, bar,
                )
            }

            // 竖排单字
            val p = text.paint(
                if (selected) XianDims.FS_LABEL + 1f else XianDims.FS_LABEL,
                if (selected) XianPalette.accentHi else XianPalette.text3,
            )
            p.letterSpacing = 0f
            val baseline = text.baselineFor(p, cell.top, cell.bottom)
            text.drawTextCentered(canvas, label, cell.centerX, baseline, p)

            // 灵光微点提醒（危态/可参悟/有丹药）
            if (s != null) {
                railHintColor(i, s)?.let { hintCol ->
                    val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hintCol }
                    canvas.drawCircle(cell.right - 7f * density, cell.top + 8f * density, 2f * density, dp)
                }
            }
        }

        // 底部系统格：存档 + 阵眼已配置微灯
        val sc = r.systemCell
        val sepLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.borderMid, 0.6f)
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(rail.left + 6f * density, sc.top, rail.right - 6f * density, sc.top, sepLine)

        val sp = text.paint(XianDims.FS_LABEL, XianPalette.text3)
        sp.letterSpacing = 0f
        text.drawTextCentered(
            canvas, "档", sc.centerX,
            text.baselineFor(sp, sc.top, sc.bottom), sp,
        )
        val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (aiConfigured) XianPalette.jade else XianPalette.text3
        }
        canvas.drawCircle(sc.right - 7f * density, sc.top + 9f * density, 2f * density, dotP)
    }

    private fun railHintColor(panelIdx: Int, s: RunState): Int? {
        if (s.dead) return null
        return when (panelIdx) {
            PanelContent.PANEL_BODY -> when {
                s.injured || s.pillToxicity >= 80 -> XianPalette.danger
                s.pillToxicity >= 40 -> XianPalette.accent
                else -> null
            }
            PanelContent.PANEL_TECHNIQUE ->
                if (s.countOf("canjuan") > 0) XianPalette.jade else null
            PanelContent.PANEL_ARTIFACT ->
                if (s.artifacts.isEmpty() && s.countOf("xuantie") >= 2 && s.spiritStones >= 30) XianPalette.jade else null
            PanelContent.PANEL_ALCHEMY ->
                if (s.items.any { ContentCatalog.itemOf(it.id)?.kind == ContentCatalog.ItemKind.PILL }) XianPalette.accent else null
            PanelContent.PANEL_WORLD ->
                if (s.activeWorldEvent.isNotEmpty() && !s.worldEventDone) XianPalette.accentHi else null
            else -> null
        }
    }

    // ── 内容区 ──────────────────────────────────────────────────────────
    /**
     * 内容区显示什么。
     *
     * 叙事流是默认视图；导轨八项各自是一个**独立的、由真实状态驱动**的面板。
     * 面板内容全部来自 [PanelContent]（纯逻辑），这里只负责画和接按钮。
     */
    private fun drawContent(canvas: Canvas, r: PortraitLayout.Rects) {
        val content = r.content
        // 26dp：外框的内线大约在这个位置，正文再往里挤就会被框压住
        val pad = CONTENT_PAD_DP * density
        val availW = content.width - pad * 2f
        if (availW <= 0f) return

        // 内容底板：一块玉简。不铺的话正文直接压在远山图上，
        // 远景的云雾会把字吃掉（真机第一次跑就发现了）。
        val plate = RectF(
            content.left + 6f * density, content.top + 4f * density,
            content.right - 6f * density, content.bottom - 4f * density,
        )
        XianMaterial.jadePanel(canvas, plate, density, art, alpha = 236)
        XianMaterial.ornamentCorners(canvas, plate, art, 54f, density, alpha = 44)

        val save = canvas.save()
        canvas.clipRect(plate.left, plate.top, plate.right, plate.bottom)
        canvas.translate(0f, -scrollY)

        // 每帧先清空按钮矩形。
        //
        // 不清的话：从「洞府」切回叙事流后，那个「扩建」按钮的矩形还留着，
        // 点叙事流里那一块空白就会扩建洞府 —— 而屏幕上什么按钮也没有。
        // 这类「看不见却能点」的幽灵按钮，比按钮点不动更糟。
        panelActionRects.clear()

        var y = content.top + pad

        y = if (selectedPanel == PANEL_NARRATIVE) {
            drawNarrative(canvas, content, pad, availW, y)
        } else {
            drawPanel(canvas, content, pad, availW, y)
        }

        contentHeight = y - content.top + pad

        canvas.restoreToCount(save)

        // 底部渐隐：避免文字被行动条硬切
        val fadeH = 44f * density
        val fadeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                content.left, content.bottom - fadeH,
                content.left, content.bottom,
                intArrayOf(0x00000000, 0xE6080D16.toInt()),
                null,
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(content.left, content.bottom - fadeH, content.right - 6f * density, content.bottom, fadeP)
    }

    /**
     * 画叙事流（默认视图）。返回内容底部 y。
     *
     * 结构：身份头 → 一幕一幕（时间锚点 + 正文）。
     * 只有**最新一幕**走打字机浮现，历史各幕直接完整显示 ——
     * 否则每次重绘都会把整段历史重新打一遍。
     */
    private fun ensureNarrativeLayout(
        content: PortraitLayout.Box,
        pad: Float,
        availW: Float,
        startY: Float,
    ): NarrativeCache {
        val tierKey = state?.tier ?: -1
        val cur = narrativeCache
        if (cur != null &&
            cur.keyAvailW == availW.toInt() &&
            cur.keyFontScale == text.fontScale &&
            cur.keyGuidanceTier == tierKey &&
            cur.keyScenesSize == scenes.size &&
            cur.keyRevealTotal == revealTotal
        ) {
            return cur
        }

        var y = startY
        if (state != null) {
            y += 28f * density + 10f * density
        }

        val headerEntries = entries.map { e ->
            val p = text.paint(e.sizeSp, e.color)
            p.letterSpacing = XianDims.LS_BODY
            val wrapped = PortraitLayout.wrapLines(e.text, availW) { w -> text.visibleWidth(p, w) }
            val lh = e.sizeSp * density * 1.75f
            y += e.gapBefore + wrapped.size * lh
            LaidOutEntry(wrapped, e.text.length, e.color, e.sizeSp, lh, e.gapBefore)
        }

        val headerPaint = text.paint(XianDims.FS_EYEBROW + 1f, XianPalette.accentDim)
        val sceneHeaderAdvance = headerPaint.textSize + 8f * density
        val bannerAdvance = (availW / 2.2f).coerceAtMost(96f * density) + 10f * density

        val laidScenes = ArrayList<LaidOutScene>(scenes.size)
        var lastOffset = 0f
        scenes.forEachIndexed { idx, scene ->
            y += 18f * density
            val sceneTop = y
            if (idx == scenes.lastIndex) {
                lastOffset = (sceneTop - content.top - 10f * density).coerceAtLeast(0f)
            }
            val hasBanner = art.eventArt(scene.kind) != null
            val bannerTop = y
            if (hasBanner) y += bannerAdvance
            val headerTop = y
            y += sceneHeaderAdvance
            val linesTop = y

            val laidLines = ArrayList<LaidOutEntry>(scene.lines.size)
            for (e in scene.lines) {
                y += e.gapBefore
                val p = text.paint(e.sizeSp, e.color)
                p.letterSpacing = XianDims.LS_BODY
                val wrapped = PortraitLayout.wrapLines(e.text, availW) { w -> text.visibleWidth(p, w) }
                val lh = e.sizeSp * density * 1.75f
                y += wrapped.size * lh
                laidLines += LaidOutEntry(wrapped, e.text.length, e.color, e.sizeSp, lh, e.gapBefore)
            }
            laidScenes += LaidOutScene(scene, sceneTop, hasBanner, bannerTop, headerTop, linesTop, laidLines, y)
        }

        return NarrativeCache(
            keyAvailW = availW.toInt(),
            keyFontScale = text.fontScale,
            keyGuidanceTier = tierKey,
            keyScenesSize = scenes.size,
            keyRevealTotal = revealTotal,
            headerEntries = headerEntries,
            scenes = laidScenes,
            bottomY = y,
            latestSceneOffset = lastOffset,
        ).also { narrativeCache = it }
    }

    private fun drawNarrative(
        canvas: Canvas,
        content: PortraitLayout.Box,
        pad: Float,
        availW: Float,
        startY: Float,
    ): Float {
        advanceReveal()

        val cache = ensureNarrativeLayout(content, pad, availW, startY)
        latestSceneOffset = cache.latestSceneOffset
        val visTop = scrollY + content.top - 60f * density
        val visBottom = scrollY + content.bottom + 60f * density

        var y = startY
        state?.let { st ->
            val ribH = 28f * density
            if (y + ribH >= visTop && y <= visBottom) {
                val ribR = RectF(content.left + pad, y, content.right - pad, y + ribH)
                CelestialViews.drawGuidanceRibbon(canvas, ribR, st, text, density)
            }
            y += ribH + 10f * density
        }

        // 身份头
        for (e in cache.headerEntries) {
            y += e.gapBefore
            if (y + e.lines.size * e.lineH >= visTop && y - e.lineH <= visBottom) {
                val p = text.paint(e.sizeSp, e.color)
                p.letterSpacing = XianDims.LS_BODY
                var ly = y
                for (w in e.lines) {
                    if (ly >= visTop && ly - e.lineH <= visBottom) {
                        canvas.drawText(w, content.left + pad, ly, p)
                    }
                    ly += e.lineH
                }
            }
            y += e.lines.size * e.lineH
        }

        // 一幕一幕（仅绘制视口内的幕与行，零每帧折行开销）
        narrativeReplayRects.clear()
        cache.scenes.forEachIndexed { i, ls ->
            if (ls.scene.replayTurn > 0) {
                narrativeReplayRects += ls.scene.replayTurn to RectF(
                    content.left + pad, ls.topY, content.right - pad, ls.bottomY + 4f * density,
                )
            }
            if (ls.bottomY < visTop || ls.topY > visBottom) return@forEachIndexed

            if (ls.hasBanner) {
                drawSceneBanner(canvas, ls.scene, content, pad, availW, ls.bannerTop)
            }
            val headerEnd = drawSceneHeader(canvas, ls.scene, content, pad, availW, ls.headerTop)
            if (ls.scene.replayTurn > 0) {
                val rp = text.paint(XianDims.FS_TINY, XianPalette.accentDim)
                rp.textAlign = Paint.Align.RIGHT
                canvas.drawText("重温 ›", content.right - pad, headerEnd - 4f * density, rp)
                rp.textAlign = Paint.Align.LEFT
            }

            var ly = ls.linesTop
            var budget = if (i == cache.scenes.lastIndex) revealChars.toInt() else Int.MAX_VALUE
            for (e in ls.entries) {
                if (budget <= 0) break
                ly += e.gapBefore
                val p = text.paint(e.sizeSp, e.color)
                p.letterSpacing = XianDims.LS_BODY
                if (budget >= e.charLen) {
                    budget -= e.charLen
                    for (w in e.lines) {
                        if (ly >= visTop && ly - e.lineH <= visBottom) {
                            canvas.drawText(w, content.left + pad, ly, p)
                        }
                        ly += e.lineH
                    }
                } else {
                    for (w in e.lines) {
                        if (budget <= 0) break
                        val part = if (budget >= w.length) w else w.take(budget)
                        budget -= w.length
                        if (ly >= visTop && ly - e.lineH <= visBottom) {
                            canvas.drawText(part, content.left + pad, ly, p)
                        }
                        ly += e.lineH
                    }
                }
            }
        }
        return cache.bottomY
    }

    /**
     * 场景插图横幅。
     *
     * 只给**有代表性**的事件配图（突破 / 坐化 / 奇遇 / 修炼），
     * 每个场景块顶部一条 2.2:1 的图，上下用渐变融进玉简底色，
     * 避免出现「一张方图硬贴在文字里」的破绽。
     */
    private fun drawSceneBanner(
        canvas: Canvas,
        scene: Scene,
        content: PortraitLayout.Box,
        pad: Float,
        availW: Float,
        top: Float,
    ): Float {
        val bmp = art.eventArt(scene.kind) ?: return top
        val h = (availW / 2.2f).coerceAtMost(96f * density)
        val left = content.left + pad
        val right = left + availW
        val rect = RectF(left, top, right, top + h)

        val save = canvas.save()
        canvas.clipRect(rect)
        bannerPaint.alpha = 210

        // 用 drawBitmapCover 裁切，**不要自己算 src**。
        //
        // 早先这里手写「源宽 = 源高 × 目标比例」，再用 coerceAtMost(bmp.width) 钳住。
        // 目标比源图更宽时（2.2:1 的横幅 vs 方形插图），这个钳位让源区域退化成整张方图，
        // 再映射进 2.2:1 的框 —— 那就是横向拉伸。图看着「平」，其实是被拉平了。
        XianMaterial.drawBitmapCover(
            canvas, bmp, rect, bannerPaint, focusY = SCENE_FOCUS_Y,
        )
        // 上下边缘融进底色
        val fadeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                left, top, left, top + h,
                intArrayOf(0x990A101C.toInt(), 0x000A101C, 0x990A101C.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, fadeP)
        canvas.restoreToCount(save)

        return top + h + 10f * density
    }

    private val bannerPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** 一幕的时间锚点：小字 + 一道渐隐金线。 */
    private fun drawSceneHeader(
        canvas: Canvas,
        scene: Scene,
        content: PortraitLayout.Box,
        pad: Float,
        availW: Float,
        top: Float,
    ): Float {
        val p = text.paint(XianDims.FS_EYEBROW + 1f, XianPalette.accentDim)
        p.letterSpacing = 0.26f
        val baseline = top + p.textSize
        canvas.drawText(scene.timeLabel, content.left + pad, baseline, p)

        val labelW = text.visibleWidth(p, scene.timeLabel)
        val lineStart = content.left + pad + labelW + 10f * density
        val lineEnd = content.left + pad + availW
        if (lineEnd > lineStart) {
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.LinearGradient(
                    lineStart, baseline - p.textSize * 0.3f,
                    lineEnd, baseline - p.textSize * 0.3f,
                    XianMaterial.withAlpha(XianPalette.accent, 0.30f), 0x00000000,
                    android.graphics.Shader.TileMode.CLAMP,
                )
                strokeWidth = 1f * density
            }
            canvas.drawLine(
                lineStart, baseline - p.textSize * 0.3f,
                lineEnd, baseline - p.textSize * 0.3f, lp,
            )
        }
        return baseline + 8f * density
    }

    /** 推进最新一幕的浮现进度。 */
    private fun advanceReveal() {
        if (revealChars >= revealTotal) return
        val now = System.nanoTime()
        if (revealNanos == 0L) {
            revealNanos = now
            invalidate()
            return
        }
        val dt = (now - revealNanos) / 1_000_000_000f
        revealNanos = now
        revealChars = (revealChars + TYPE_CHARS_PER_SEC * dt).coerceAtMost(revealTotal.toFloat())
        invalidate()
    }

    /**
     * 画面板（八个面板共用这一套排版）。返回内容底部 y。
     *
     * ## 三件容易错的事
     *
     * 1. **值要折行**。面板里的值有长有短（「×1.20」vs 一整句说明），
     *    早先只画一行，长值会直接画出屏幕右边 —— 而它不会报错。
     * 2. **按钮矩形要在这里记下来**，命中测试才点得中（与行动条同一套路）。
     * 3. **纪事行是整段正文**，label 只是年月，不能挤进两列排版。
     */
    private fun drawPanel(
        canvas: Canvas,
        content: PortraitLayout.Box,
        pad: Float,
        availW: Float,
        startY: Float,
    ): Float {
        val s = state ?: run {
            val p = text.paint(XianDims.FS_BODY, XianPalette.text3)
            canvas.drawText("尚无记录。", content.left + pad, startY + p.textSize, p)
            return startY + p.textSize * 1.8f
        }

        val panel = PanelContent.of(selectedPanel, s)
        var y = startY

        // 「道体」是角色本体的面板 —— 顶上放一张本人道途的立绘。
        // 只在这一页放：别的面板放立绘会喧宾夺主。
        val panelScene: android.graphics.Bitmap? = when (selectedPanel) {
            PanelContent.PANEL_BODY -> art.pathPortrait(s.pathToken)
            PanelContent.PANEL_CAVE -> art.panelScene("cave")
            PanelContent.PANEL_ARTIFACT -> art.panelScene("artifact")
            PanelContent.PANEL_ALCHEMY -> art.panelScene("alchemy")
            PanelContent.PANEL_SECT -> art.panelScene("sect")
            PanelContent.PANEL_STORAGE -> art.panelScene("trade")
            else -> null
        }
        if (panelScene != null) {
            panelScene.let { bmp ->
                // 4:3 左右 —— 之前 1.6:1 的横条太扁，从额头切到下巴，只剩半张脸
                val h = (availW * 0.78f).coerceAtMost(280f * density)
                val rect = RectF(content.left + pad, y, content.left + pad + availW, y + h)
                val save = canvas.save()
                XianMaterial.clipRoundRect(canvas, rect, XianDims.R_SM * density)
                bannerPaint.alpha = 225
                // 人像的脸在上部 35%，景物（洞府/交易台）该居中
                val focus = if (selectedPanel == PanelContent.PANEL_BODY) 0.35f else 0.5f
                XianMaterial.drawBitmapCover(canvas, bmp, rect, bannerPaint, focusY = focus)
                // 底部渐隐，让立绘与下面的文字自然衔接
                val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.LinearGradient(
                        rect.left, rect.bottom - h * 0.4f, rect.left, rect.bottom,
                        0x00000000, 0xE60A101C.toInt(), android.graphics.Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(rect, fade)
                canvas.restoreToCount(save)
                y += h + 12f * density
            }
        }

        // 面板标题
        val titleP = text.paint(XianDims.FS_H2, XianPalette.text1)
        titleP.letterSpacing = 0.12f
        y += titleP.textSize
        canvas.drawText(panel.title, content.left + pad, y, titleP)
        y += titleP.textSize * 0.6f

        // 标题下的规则线
        val ruleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(content.left + pad, y, content.right - pad, y, ruleP)
        y += 12f * density

        val phaseNow = (System.nanoTime() - animStartNanos) / 1_000_000_000f
        if (selectedPanel == PanelContent.PANEL_BODY) {
            val astroH = (availW * 0.72f).coerceIn(220f * density, 276f * density)
            val astroRect = RectF(content.left + pad, y, content.right - pad, y + astroH)
            CelestialViews.drawDaoBodyAstrolabe(canvas, astroRect, s, metaArchive, text, art, density, phaseNow)
            y = astroRect.bottom + 14f * density
        }
        if (selectedPanel == PanelContent.PANEL_ALCHEMY) {
            val fH = (availW * 0.54f).coerceIn(170f * density, 220f * density)
            val fRect = RectF(content.left + pad, y, content.right - pad, y + fH)
            CelestialViews.drawAlchemyFurnace(canvas, fRect, s, text, density, phaseNow)
            y = fRect.bottom + 14f * density
        }
        if (selectedPanel == PanelContent.PANEL_SECT) {
            val sH = 104f * density
            val sRect = RectF(content.left + pad, y, content.right - pad, y + sH)
            CelestialViews.drawSectLadderAndBounties(canvas, sRect, s, text, density)
            y = sRect.bottom + 12f * density
        }
        if (selectedPanel == PanelContent.PANEL_WORLD) {
            s.activeExpedition?.let { exp ->
                val expH = 128f * density
                val expRect = RectF(content.left + pad, y, content.right - pad, y + expH)
                CelestialViews.drawExpeditionMap(canvas, expRect, exp, text, density, phaseNow)
                y = expRect.bottom + 12f * density
            }
            val mapH = (availW * 0.68f).coerceIn(180f * density, 250f * density)
            val mapRect = RectF(content.left + pad, y, content.right - pad, y + mapH)
            worldMapHitRects = CelestialDraw.drawWorldMap(canvas, mapRect, s, text, density, phaseNow)
            y = mapRect.bottom + 14f * density
        } else {
            worldMapHitRects = emptyList()
        }
        if (selectedPanel == PanelContent.PANEL_SOCIAL) {
            s.nemesis?.let { nem ->
                val cardH = 68f * density
                val cardRect = RectF(content.left + pad, y, content.right - pad, y + cardH)
                CelestialDraw.drawNemesisCard(canvas, cardRect, s, nem, text, density)
                y = cardRect.bottom + 12f * density
            }
            if (s.relations.isNotEmpty()) {
                y += CelestialViews.drawSocialCardWall(canvas, content.left + pad, y, availW, s, text, density)
            }
        }
        if (selectedPanel == PanelContent.PANEL_ARTIFACT && s.artifacts.isNotEmpty()) {
            for (artInst in s.artifacts) {
                val cardH = 54f * density
                val cardRect = RectF(content.left + pad, y, content.right - pad, y + cardH)
                CelestialDraw.drawArtifactCard(
                    canvas, cardRect, artInst, artInst.uid == s.equippedArtifactId, text, density,
                )
                y = cardRect.bottom + 8f * density
            }
            y += 6f * density
        }

        val chronicle = selectedPanel == PanelContent.PANEL_CHRONICLE
        val rowsToRender = if (chronicle) {
            chronicleFilterRects.clear()
            val filters = listOf(
                PanelContent.CHRONICLE_ALL to "全部",
                PanelContent.CHRONICLE_STORY to "仅剧情",
                PanelContent.CHRONICLE_MAJOR to "大事记",
            )
            val chipH = 26f * density
            val chipGap = 8f * density
            var cx = content.left + pad
            val cp = text.paint(XianDims.FS_TINY, XianPalette.text2)
            for ((fId, fLabel) in filters) {
                val cw = text.visibleWidth(cp, fLabel) + 20f * density
                val cr = RectF(cx, y, cx + cw, y + chipH)
                val on = chronicleFilter == fId
                XianMaterial.jadePanel(canvas, cr, density, art, selected = on, alpha = if (on) 245 else 210)
                val tp = text.paint(XianDims.FS_TINY, if (on) XianPalette.accentHi else XianPalette.text2)
                text.drawTextCentered(canvas, fLabel, cr.centerX(), text.baselineFor(tp, cr.top, cr.bottom), tp)
                chronicleFilterRects += fId to cr
                cx += cw + chipGap
            }
            y += chipH + 10f * density
            PanelContent.chronicleRowsFiltered(s, chronicleFilter)
        } else {
            panel.rows
        }
        val labelCol = LABEL_W_DP * density
        var skipUntilNextSection = false
        var inRecipeSection = false

        for (row in rowsToRender) {
            when (row.kind) {
                PanelContent.Kind.SECTION -> {
                    skipUntilNextSection = false
                    inRecipeSection = selectedPanel == PanelContent.PANEL_ALCHEMY && row.label == "丹方"
                    y += 12f * density
                    val p = text.paint(XianDims.FS_EYEBROW, XianPalette.accentDim)
                    p.letterSpacing = XianDims.LS_EYEBROW
                    y += p.textSize
                    canvas.drawText(row.label, content.left + pad, y, p)
                    y += p.textSize * 1.1f

                    // 功法「所习」与法宝「佩带/囊中」升级为器物玉简卡片，跳过纯文字重复行
                    if (selectedPanel == PanelContent.PANEL_TECHNIQUE && row.label == "所习") {
                        y = drawLearnedTechniqueCards(canvas, s, content.left + pad, y, availW)
                        skipUntilNextSection = true
                    } else if (selectedPanel == PanelContent.PANEL_ARTIFACT && (row.label == "佩带" || row.label == "囊中")) {
                        if (row.label == "佩带") {
                            y = drawArtifactCards(canvas, s, content.left + pad, y, availW)
                        }
                        skipUntilNextSection = true
                    }
                }

                else -> {
                    if (skipUntilNextSection) continue
                    val (color, size) = when (row.kind) {
                        PanelContent.Kind.EMPHASIS ->
                            XianPalette.accentHi to XianDims.FS_BODY + 1f
                        PanelContent.Kind.WARN -> XianPalette.danger to XianDims.FS_BODY
                        else -> XianPalette.text2 to XianDims.FS_BODY
                    }

                    if (chronicle) {
                        // 纪事：年月一行小字，正文整段折行
                        val lp = text.paint(XianDims.FS_LABEL, XianPalette.text3)
                        lp.letterSpacing = 0.10f
                        y += lp.textSize
                        canvas.drawText(row.label, content.left + pad, y, lp)

                        val vp = text.paint(size, color)
                        vp.letterSpacing = XianDims.LS_BODY
                        val lines = PortraitLayout.wrapLines(row.value, availW) {
                            text.visibleWidth(vp, it)
                        }
                        for (l in lines) {
                            y += vp.textSize * 1.6f
                            canvas.drawText(l, content.left + pad, y, vp)
                        }
                        y += 6f * density
                    } else {
                        val lp = text.paint(XianDims.FS_LABEL, XianPalette.text3)
                        lp.letterSpacing = XianDims.LS_LABEL
                        val vp = text.paint(size, color)
                        vp.letterSpacing = 0.04f

                        // 没有键名的行（说明文字）缩进到值列，跟着上一行走
                        val valueX = content.left + pad + labelCol
                        val valueAvail = availW - labelCol

                        y += vp.textSize * 1.5f

                        val labelFits = row.label.isEmpty() ||
                            text.visibleWidth(lp, row.label) <= labelCol - 12f * density

                        if (row.label.isNotEmpty()) {
                            canvas.drawText(row.label, content.left + pad, y, lp)
                        }
                        if (!labelFits) y += vp.textSize * 1.5f

                        if (text.visibleWidth(vp, row.value) <= valueAvail) {
                            canvas.drawText(row.value, valueX, y, vp)
                        } else {
                            val lines = PortraitLayout.wrapLines(row.value, valueAvail) {
                                text.visibleWidth(vp, it)
                            }
                            lines.forEachIndexed { i, l ->
                                if (i > 0) y += vp.textSize * 1.5f
                                canvas.drawText(l, valueX, y, vp)
                            }
                        }

                        // 道体面板：在「五行」下画五色能量条；在「丹毒」下画渐变经脉槽
                        if (selectedPanel == PanelContent.PANEL_BODY && row.label == "五行" && s.rootBars.size >= 5) {
                            y = XianMaterial.drawFivePhaseBars(
                                canvas, text, s.rootBars,
                                content.left + pad, y + 8f * density, availW, density,
                            )
                        }
                        if ((selectedPanel == PanelContent.PANEL_BODY || selectedPanel == PanelContent.PANEL_ALCHEMY) &&
                            row.label == "丹毒"
                        ) {
                            val barTop = y + 6f * density
                            val barRect = RectF(valueX, barTop, content.left + pad + availW, barTop + 5f * density)
                            XianMaterial.drawProgressTrack(
                                canvas, barRect, s.pillToxicity / 100f,
                                XianPalette.jade, XianPalette.danger, density,
                            )
                            y = barRect.bottom + 4f * density
                        }
                        if (inRecipeSection && row.label.isNotEmpty()) {
                            val recipe = ContentCatalog.RECIPES.firstOrNull {
                                it.name.removeSuffix("方") == row.label
                            }
                            if (recipe != null) {
                                val rate = ActionResolver.alchemySuccessRate(s, recipe).toFloat()
                                val barTop = y + 5f * density
                                val barRect = RectF(valueX, barTop, content.left + pad + availW, barTop + 3.5f * density)
                                XianMaterial.drawProgressTrack(
                                    canvas, barRect, rate,
                                    XianPalette.accentDim, XianPalette.jade, density,
                                )
                                y = barRect.bottom + 4f * density
                            }
                        }
                    }
                }
            }
        }

        // ── 面板按钮（双列墨玉格 + 主动作全宽流金强调）──
        if (panel.actions.isNotEmpty()) {
            y += 14f * density
            val (cells, endY) = PortraitLayout.layoutPanelButtons(
                panel.actions, content.left + pad, content.right - pad, y, density,
            )
            for (cell in cells) {
                val action = panel.actions[cell.index]
                val rect = RectF(cell.box.left, cell.box.top, cell.box.right, cell.box.bottom)
                drawPanelButton(canvas, rect, action)
                panelActionRects += action.id to rect
            }
            y = endY
        }

        return y + 8f * density
    }

    /** 功法面板「所习」：每部功法画成带品阶印章、三重火候珠点与灵根契合标的玉简卡。 */
    private fun drawLearnedTechniqueCards(
        canvas: Canvas,
        s: RunState,
        left: Float,
        startY: Float,
        availW: Float,
    ): Float {
        var y = startY
        val cardPad = 12f * density
        val learned = s.techniques.mapNotNull { ContentCatalog.techniqueOf(it) }
        if (learned.isEmpty()) return y

        for (t in learned) {
            val lvl = s.techLevel(t.id)
            val isMain = s.mainTechnique == t.id
            val eff = ActionResolver.techniqueEffectiveBonus(s, t.id)
            val elemMult = ActionResolver.techniqueElementMultiplier(s, t)
            val descP = text.paint(XianDims.FS_LABEL, XianPalette.text3)
            val descLines = PortraitLayout.wrapLines(t.desc, availW - cardPad * 2f) { text.visibleWidth(descP, it) }
            val cardH = cardPad * 2f + 46f * density + descLines.size * descP.textSize * 1.5f

            val rect = RectF(left, y, left + availW, y + cardH)
            XianMaterial.jadePanel(canvas, rect, density, art, selected = isMain, glow = if (isMain) 0.35f else 0f)
            if (isMain) XianSurface.drawEndPosts(canvas, rect, density, XianDims.R_SM * density)

            // 标题 + 右侧三重火候珠点（● ● ○）
            val nameP = text.paint(XianDims.FS_BODY, if (isMain) XianPalette.accentHi else XianPalette.text1)
            val titleY = rect.top + cardPad + nameP.textSize
            canvas.drawText(t.name, rect.left + cardPad, titleY, nameP)

            val beadR = 3.2f * density
            val beadGap = 9f * density
            val beadStartX = rect.right - cardPad - beadGap * 2f
            val beadCy = titleY - nameP.textSize * 0.35f
            val beadP = Paint(Paint.ANTI_ALIAS_FLAG)
            for (b in 1..3) {
                val lit = b <= lvl
                beadP.style = if (lit) Paint.Style.FILL else Paint.Style.STROKE
                beadP.strokeWidth = XianDims.HAIRLINE * density
                beadP.color = if (lit) XianPalette.accentHi else XianPalette.text3
                canvas.drawCircle(beadStartX + (b - 1) * beadGap, beadCy, beadR, beadP)
            }

            // 第二行：品阶印章 + 主修印 + 灵根契合 + 效用数字
            var bx = rect.left + cardPad
            val badgeCy = titleY + 18f * density
            val rankCol = when (t.rank) {
                "地阶" -> XianPalette.jade
                "玄阶" -> XianPalette.accent
                else -> XianPalette.text2
            }
            bx += XianMaterial.drawSealBadge(canvas, text, t.rank, bx, badgeCy, rankCol, density) + 5f * density
            if (isMain) {
                bx += XianMaterial.drawSealBadge(canvas, text, "主修", bx, badgeCy, XianPalette.accentHi, density, filled = true) + 5f * density
            }
            if (t.element.isNotEmpty()) {
                val eTag = when {
                    elemMult > 1.0 -> "${t.element}相合"
                    elemMult < 1.0 -> "${t.element}稍滞"
                    else -> "${t.element}属"
                }
                val eCol = if (elemMult > 1.0) XianPalette.jade else if (elemMult < 1.0) XianPalette.danger else XianPalette.text2
                bx += XianMaterial.drawSealBadge(canvas, text, eTag, bx, badgeCy, eCol, density) + 5f * density
            }
            val effP = text.paint(XianDims.FS_LABEL, XianPalette.text2)
            effP.textAlign = Paint.Align.RIGHT
            val effStr = "${ContentCatalog.techLevelName(lvl)} · +${Math.round(eff * 100)}%"
            canvas.drawText(effStr, rect.right - cardPad, badgeCy + effP.textSize * 0.35f, effP)
            effP.textAlign = Paint.Align.LEFT

            var dy = badgeCy + 16f * density
            for (dl in descLines) {
                dy += descP.textSize * 1.45f
                canvas.drawText(dl, rect.left + cardPad, dy, descP)
            }
            y = rect.bottom + 8f * density
        }
        return y
    }

    /** 法宝面板「佩带 / 囊中」：每件法宝画成带七道灵纹刻槽与本命朱印的器物卡。 */
    private fun drawArtifactCards(
        canvas: Canvas,
        s: RunState,
        left: Float,
        startY: Float,
        availW: Float,
    ): Float {
        var y = startY
        if (s.artifacts.isEmpty()) {
            val p = text.paint(XianDims.FS_BODY, XianPalette.text2)
            y += p.textSize * 1.5f
            canvas.drawText("尚未铸宝。备齐玄铁与灵石可于下方开炉。", left, y, p)
            return y + 8f * density
        }

        val cardPad = 12f * density
        for (artInst in s.artifacts) {
            val pat = ContentCatalog.artifactOf(artInst.catalogId) ?: continue
            val isEq = s.equippedArtifactId == artInst.uid
            val cardH = cardPad * 2f + 56f * density
            val rect = RectF(left, y, left + availW, y + cardH)
            XianMaterial.jadePanel(canvas, rect, density, art, selected = isEq, glow = if (artInst.natal) 0.45f else 0f)
            if (isEq) XianSurface.drawEndPosts(canvas, rect, density, XianDims.R_SM * density)

            val nameP = text.paint(XianDims.FS_BODY, if (isEq) XianPalette.accentHi else XianPalette.text1)
            val titleY = rect.top + cardPad + nameP.textSize
            canvas.drawText(pat.name, rect.left + cardPad, titleY, nameP)

            // 右上角状态印章（佩带中 / 本命 / 半截纹）
            var rx = rect.right - cardPad
            val bCy = titleY - nameP.textSize * 0.35f
            if (artInst.flawed) {
                val w = 44f * density
                rx -= w
                XianMaterial.drawSealBadge(canvas, text, "断纹", rx, bCy, XianPalette.danger, density, filled = true)
                rx -= 4f * density
            }
            if (artInst.natal) {
                val w = 44f * density
                rx -= w
                XianMaterial.drawSealBadge(canvas, text, "本命", rx, bCy, XianPalette.accentHi, density, filled = true)
                rx -= 4f * density
            }
            if (isEq) {
                val w = 44f * density
                rx -= w
                XianMaterial.drawSealBadge(canvas, text, "佩带", rx, bCy, XianPalette.jade, density, filled = true)
            }

            // 七道灵纹刻槽
            val trackTop = titleY + 10f * density
            val trackBottom = XianMaterial.drawRuneTrack(
                canvas, rect.left + cardPad, trackTop, availW - cardPad * 2f,
                artInst.runes, ContentCatalog.MAX_RUNES, artInst.flawed, density,
            )

            // 纹数与效用摘要
            val subP = text.paint(XianDims.FS_TINY, XianPalette.text2)
            val subY = trackBottom + 14f * density
            canvas.drawText(
                "${artInst.runes}/${ContentCatalog.MAX_RUNES} 灵纹${if (artInst.flawed) "（半截断纹 · 效减三成）" else ""}",
                rect.left + cardPad, subY, subP,
            )
            y = rect.bottom + 8f * density
        }
        return y
    }

    /** 面板里的一个按钮（左侧动作名、右侧代价说明）。 */
    private fun drawPanelButton(canvas: Canvas, rect: RectF, action: PanelContent.Action) {
        val r = XianDims.R_SM * density

        XianMaterial.jadePanel(canvas, rect, density, art, selected = action.enabled)
        if (action.enabled) {
            XianSurface.drawEndPosts(canvas, rect, density, r)
        }

        val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = if (action.enabled) {
                XianMaterial.withAlpha(XianPalette.accent, 0.75f)
            } else {
                XianPalette.borderSub
            }
        }
        canvas.drawRoundRect(rect, r, r, bd)

        val pad = 12f * density
        val base = text.baselineFor(
            text.paint(XianDims.FS_LABEL, 0), rect.top, rect.bottom,
        )

        val lp = text.paint(
            XianDims.FS_LABEL + 1f,
            if (action.enabled) XianPalette.accentHi else XianPalette.textDisabled,
        )
        lp.letterSpacing = 0.06f
        canvas.drawText(action.label, rect.left + pad, base, lp)

        if (action.detail.isNotEmpty()) {
            val dp = text.paint(XianDims.FS_LABEL, XianPalette.text3)
            dp.letterSpacing = 0f
            val labelW = text.visibleWidth(lp, action.label)
            val availW = (rect.width() - pad * 2f - labelW - 8f * density).coerceAtLeast(0f)
            val rawW = text.visibleWidth(dp, action.detail)
            if (rawW > availW && rawW > 0f && availW > 0f) {
                dp.textSize = (dp.textSize * (availW / rawW)).coerceAtLeast(8f * density)
            }
            val clip = canvas.save()
            canvas.clipRect(rect.left + pad + labelW + 6f * density, rect.top, rect.right - pad, rect.bottom)
            dp.textAlign = Paint.Align.RIGHT
            canvas.drawText(action.detail, rect.right - pad, base, dp)
            dp.textAlign = Paint.Align.LEFT
            canvas.restoreToCount(clip)
        }
    }

    // ── 行动条 ──────────────────────────────────────────────────────────
    private val actionButton = XianButton("执  行")

    private fun drawActionBar(canvas: Canvas, r: PortraitLayout.Rects) {
        val ab = r.actionBar

        XianMaterial.jadePanel(
            canvas,
            RectF(ab.left, ab.top - 2f * density, ab.right, ab.bottom),
            density, art, alpha = 246,
        )

        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(ab.left, ab.top, ab.right, ab.top, line)

        // 几何来自纯逻辑：绘、点、摆输入框共用同一份。
        // 正常路径下 onMeasure 已经算好并存下来了；这里只兜底。
        val L = actionLayout ?: computeActionLayout(width.toFloat(), height.toFloat()).also {
            actionLayout = it
        }

        // 坐化之后不再有行动可做 —— 格子与按钮全部禁用，
        // 而不是让它们看起来还能点（点了引擎也只会回一句「斯人已逝」）
        val alive = state?.dead != true

        // 上排：输入框的底（EditText 自身透明，底由这里画）
        val inputRect = RectF(L.input.left, L.input.top, L.input.right, L.input.bottom)
        val inputBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianSurface.withAlpha(XianPalette.bgBase, 0.9f)
        }
        canvas.drawRoundRect(inputRect, XianDims.R_SM * density, XianDims.R_SM * density, inputBg)
        val inputBd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = XianDims.HAIRLINE * density
            color = XianPalette.borderSub
        }
        canvas.drawRoundRect(inputRect, XianDims.R_SM * density, XianDims.R_SM * density, inputBd)

        // 上排：执行按钮（坐化后化为「重入轮回」入口）
        val btn = RectF(L.execute.left, L.execute.top, L.execute.right, L.execute.bottom)
        actionButton.enabled = true
        actionButton.draw(canvas, btn, density, text, if (alive) null else "重入轮回")

        // 下排：四个快捷格
        //
        // 这里不用 XianButton —— 那是「鎏金铜牌」，四个并排会太吵。
        // 点一下直接执行（不再有「先选中再按按钮」的两步）：
        // 上排的按钮已经交给自由输入了，两步会让人分不清按钮管哪个。
        ActionResolver.Kind.entries.forEachIndexed { i, kind ->
            val c = L.cells.getOrNull(i) ?: return@forEachIndexed
            val cell = RectF(c.left, c.top, c.right, c.bottom)

            XianSurface.drawPanel(
                canvas, cell, density,
                topColor = if (alive) XianPalette.bgSurface else XianPalette.bgBase,
                bottomColor = XianPalette.bgBase,
                borderColor = if (alive) XianPalette.borderMid else XianPalette.borderSub,
                withScanlines = true,
                withEndPosts = alive,
                alpha = if (alive) 235 else 155,
            )

            val p = text.paint(
                XianDims.FS_BODY - 1f,
                if (alive) XianPalette.text1 else XianPalette.textDisabled,
            )
            p.letterSpacing = 0f
            text.drawTextCentered(
                canvas, kind.label, cell.centerX(),
                text.baselineFor(p, cell.top, cell.bottom), p,
            )
        }
    }

    /** 把 RunState 的纪事重新排成分幕叙事（不折行，折行在绘制时做）。 */
    private fun rebuildNarrative() {
        entries.clear()
        scenes = emptyList()
        narrativeCache = null
        revealChars = 0f
        revealTotal = 0
        revealNanos = 0L

        val s = state ?: run {
            entries += Entry("尚无记录。", XianPalette.text3, XianDims.FS_BODY, 0f)
            contentHeight = 0f
            return
        }

        // 开场：把角色身份说出来，玩家一眼知道自己是谁
        entries += Entry(
            "${s.name}${if (s.title.isNotBlank()) " · ${s.title}" else ""}",
            XianPalette.accentHi, XianDims.FS_H2, 0f,
        )
        entries += Entry(
            "${s.currentPlace.ifBlank { s.region.name }} · " +
                "${s.origin?.label ?: "—"} · ${CharacterGen.GRADE_NAMES.getOrElse(s.rootGrade) { "—" }}" +
                "${s.rootAttribute} · 悟性${CharacterGen.wisdomGrade(s.wisdomTier)} · ${s.path?.label ?: "—"}",
            XianPalette.text2, XianDims.FS_LABEL, 8f * density,
        )

        // 合并系统纪事与 AI 剧情回合，按回合序号正序排布
        val historyScenes = s.history
            .takeLast(HISTORY_IN_VIEW)
            .groupBy { it.turn }
            .mapValues { (_, list) ->
                val first = list.first()
                Scene(
                    timeLabel = "第 ${first.year + 1} 年 · ${Lifespan.monthName(first.month)}",
                    kind = run {
                        val meaningful = list.filterNot { it.text.startsWith("⏳") }
                        meaningful.firstOrNull { it.kind == ChronicleEntry.KIND_DEATH }?.kind
                            ?: meaningful.firstOrNull { it.kind == ChronicleEntry.KIND_BREAKTHROUGH }?.kind
                            ?: meaningful.firstOrNull()?.kind
                            ?: ChronicleEntry.KIND_EVENT
                    },
                    lines = list.map { e ->
                        val color = when (e.kind) {
                            ChronicleEntry.KIND_BREAKTHROUGH -> XianPalette.accentHi
                            ChronicleEntry.KIND_DEATH -> XianPalette.danger
                            ChronicleEntry.KIND_CULTIVATE -> XianPalette.text2
                            else -> XianPalette.text1
                        }
                        val size = if (e.kind == ChronicleEntry.KIND_BREAKTHROUGH) {
                            XianDims.FS_BODY + 1f
                        } else {
                            XianDims.FS_BODY
                        }
                        Entry(e.text, color, size, 8f * density)
                    },
                )
            }

        val merged = sortedMapOf<Int, Scene>()
        merged.putAll(historyScenes)
        for (t in s.memory.turns.takeLast(40)) {
            val body = t.narration.ifBlank { "（往事摘要）${t.event}" }
            val lines = buildList {
                if (t.input.isNotBlank()) {
                    add(Entry("〔你〕${t.input}", XianPalette.accentDim, XianDims.FS_LABEL, 6f * density))
                }
                add(Entry(body, XianPalette.text1, XianDims.FS_BODY, 8f * density))
                if (t.battleSummary.isNotBlank()) {
                    add(Entry("⚔ ${t.battleSummary}", XianPalette.jade, XianDims.FS_LABEL, 6f * density))
                }
            }
            val timeLabel = buildString {
                append("第 ${t.step} 回")
                if (t.year > 0) append(" · 第 ${t.year + 1} 年 · ${Lifespan.monthName(t.month)}")
                if (t.place.isNotBlank()) append(" · ${t.place}")
            }
            merged[t.step] = Scene(
                timeLabel = timeLabel,
                kind = if (t.battleSummary.isNotBlank()) ChronicleEntry.KIND_EVENT else ChronicleEntry.KIND_ENCOUNTER,
                lines = lines,
                replayTurn = if (t.narration.isNotBlank()) t.step else 0,
            )
        }
        scenes = merged.values.toList()

        revealTotal = scenes.lastOrNull()?.lines?.sumOf { it.text.length } ?: 0
    }

    companion object {
        /** -1 = 叙事流（默认视图）。 */
        const val PANEL_NARRATIVE = -1

        /** 道体面板里键名列的宽度。 */
        private const val LABEL_W_DP = 74f

        /** 面板内按钮的高度。 */
        private const val PANEL_BTN_H_DP = 40f

        /** 提示显示多少帧（约 3 秒）。 */
        private const val TOAST_FRAMES = 180

        /** 输入框在自绘底框里的左右内缩。 */
        private const val INPUT_PAD_X_DP = 10f

        /** 内容区左右内边距。要让开外框的内线。 */
        private const val CONTENT_PAD_DP = 26f

        /** 叙事流最多显示多少条纪事（按条，不是按幕）。 */
        private const val HISTORY_IN_VIEW = 120

        /** 场景横幅的裁切焦点：插图的关键内容大致在画面中部偏上。 */
        private const val SCENE_FOCUS_Y = 0.42f

        /** 打字机速度：每秒浮现多少字。 */
        private const val TYPE_CHARS_PER_SEC = 38f

        /** 浮尘数量。多了像雪花，少了没感觉。 */
        private const val MOTE_COUNT = 16

        /** 背景压暗色。图本身偏亮，不压字就读不出来。 */
        private const val SCENE_SCRIM = 0xB4070C14.toInt()

        /** 单纯给浮尘用的随机源（不参与游戏逻辑，不需要可复现）。 */
        private val RNG = java.util.Random()
    }

    // ── 玄曜星穹 · 顶栏 / 子页签 / 内容区 / 底栏 ─────────────────────

    private fun drawCelestialTopBar(canvas: Canvas, cr: PortraitLayout.CelestialRects) {
        val tb = cr.topBar
        val plate = RectF(tb.left, tb.top, tb.right, tb.bottom + 2f * density)
        XianMaterial.jadePanel(canvas, plate, density, art, alpha = 242)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(tb.left, tb.bottom, tb.right, tb.bottom, line)

        drawTopChip(canvas, cr.saveBtn, "档", highlight = false)
        drawTopChip(canvas, cr.settingsBtn, "设", highlight = aiConfigured)

        val s = state ?: return
        if (!animBarInit) {
            animQiRatio = s.qiRatio
            animLifespanRatio = s.lifespanRatio
            animBarInit = true
        } else {
            animQiRatio += (s.qiRatio - animQiRatio) * 0.18f
            animLifespanRatio += (s.lifespanRatio - animLifespanRatio) * 0.18f
        }

        val pad = 12f * density
        val nameP = text.paint(XianDims.FS_BODY, XianPalette.text1)
        val row1Y = tb.top + 24f * density
        canvas.drawText(s.name, tb.left + pad, row1Y, nameP)
        val realmP = text.paint(XianDims.FS_LABEL, if (s.dead) XianPalette.danger else XianPalette.accentHi)
        canvas.drawText(
            if (s.dead) "已坐化" else s.realmName,
            tb.left + pad + text.visibleWidth(nameP, s.name) + 8f * density,
            row1Y,
            realmP,
        )
        val subP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        canvas.drawText("${s.dateLabel()} · 灵石 ${s.spiritStones}", tb.left + pad, tb.bottom - 10f * density, subP)

        val qiFull = !s.dead && s.qi >= s.breakthroughCost
        drawBar(canvas, cr.qiBar, animQiRatio, if (qiFull) XianPalette.jade else XianPalette.astralHi, XianPalette.astralDim)
        drawBar(canvas, cr.lifespanBar, animLifespanRatio, XianPalette.accentHi, XianPalette.accentDim)
        val lp = text.paint(11f, XianPalette.text2)
        lp.textAlign = Paint.Align.RIGHT
        canvas.drawText(s.lifespanLabel(), cr.lifespanBar.left - 5f * density, cr.lifespanBar.centerY + lp.textSize * 0.36f, lp)
    }

    private fun drawTopChip(canvas: Canvas, box: PortraitLayout.Box, label: String, highlight: Boolean) {
        val r = RectF(box.left, box.top, box.right, box.bottom)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (highlight) XianMaterial.withAlpha(XianPalette.astral, 0.28f) else 0x88141028.toInt()
        }
        canvas.drawRoundRect(r, 3f * density, 3f * density, bg)
        val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
            color = if (highlight) XianPalette.accent else XianPalette.borderSub
        }
        canvas.drawRoundRect(r, 3f * density, 3f * density, bd)
        val tp = text.paint(XianDims.FS_TINY, if (highlight) XianPalette.accentHi else XianPalette.text2)
        text.drawTextCentered(canvas, label, r.centerX(), text.baselineFor(tp, r.top, r.bottom), tp)
    }

    private fun drawSubTabBar(canvas: Canvas, cr: PortraitLayout.CelestialRects) {
        val bar = cr.subTabBar
        if (bar.height <= 1f) return
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0C091C.toInt() }
        canvas.drawRect(bar.left, bar.top, bar.right, bar.bottom, bg)
        val catIdx = PortraitLayout.categoryIndexOfPanel(selectedPanel).coerceAtLeast(0)
        val panels = PortraitLayout.CATEGORIES[catIdx].panels
        val s = state
        cr.subTabCells.forEachIndexed { idx, cell ->
            val pId = panels.getOrNull(idx) ?: return@forEachIndexed
            val on = pId == selectedPanel
            val rect = RectF(cell.left, cell.top, cell.right, cell.bottom)
            XianMaterial.jadePanel(canvas, rect, density, art, selected = on, glow = if (on) 0.28f else 0f, alpha = if (on) 245 else 190)
            val tp = text.paint(XianDims.FS_LABEL, if (on) XianPalette.accentHi else XianPalette.text2)
            text.drawTextCentered(canvas, PortraitLayout.PANELS[pId], rect.centerX(), text.baselineFor(tp, rect.top, rect.bottom), tp)
            if (s != null) {
                val badge = PanelContent.panelBadge(pId, s)
                if (badge != PanelContent.BadgeTone.NONE) {
                    drawBadgeDot(canvas, rect.right - 7f * density, rect.top + 7f * density, badge)
                }
            }
        }
    }

    private fun drawCelestialContent(canvas: Canvas, cr: PortraitLayout.CelestialRects, phaseSec: Float) {
        val content = cr.content
        val pad = 16f * density
        val availW = content.width - pad * 2f
        if (availW <= 0f) return

        val plate = RectF(
            content.left + 8f * density, content.top + 4f * density,
            content.right - 8f * density, content.bottom - 4f * density,
        )
        XianMaterial.jadePanel(canvas, plate, density, art, alpha = 228)

        val fadeProgress = if (panelSwitchNanos == 0L) 1f else {
            ((System.nanoTime() - panelSwitchNanos) / 160_000_000f).coerceIn(0f, 1f)
        }
        val offsetY = (1f - fadeProgress) * 8f * density

        val save = canvas.save()
        canvas.clipRect(plate.left, plate.top, plate.right, plate.bottom)
        canvas.translate(0f, -scrollY + offsetY)
        panelActionRects.clear()

        var y = content.top + pad
        y = if (selectedPanel == PANEL_NARRATIVE) {
            drawNarrative(canvas, content, pad, availW, y)
        } else {
            drawPanel(canvas, content, pad, availW, y)
        }
        contentHeight = y - content.top + pad
        canvas.restoreToCount(save)
        if (selectedPanel == PANEL_NARRATIVE && pendingScrollToLatestScene && scenes.isNotEmpty()) {
            val maxScroll = (contentHeight - content.height).coerceAtLeast(0f)
            scrollY = latestSceneOffset.coerceIn(0f, maxScroll)
            pendingScrollToLatestScene = false
            invalidate()
        }
    }

    private fun drawBottomNav(canvas: Canvas, cr: PortraitLayout.CelestialRects) {
        val nav = cr.bottomNav
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF0070615.toInt() }
        canvas.drawRect(nav.left, nav.top, nav.right, nav.bottom, bg)
        val topLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = XianPalette.borderSub
            strokeWidth = XianDims.HAIRLINE * density
        }
        canvas.drawLine(nav.left, nav.top, nav.right, nav.top, topLine)

        val activeCat = if (selectedPanel == PANEL_NARRATIVE) -1 else PortraitLayout.categoryIndexOfPanel(selectedPanel)
        val s = state
        cr.navCells.forEachIndexed { idx, cell ->
            val on = (idx == 0 && selectedPanel == PANEL_NARRATIVE) || (idx > 0 && activeCat == idx - 1)
            if (on) {
                val barP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = XianPalette.accentHi }
                canvas.drawRect(cell.left + 14f * density, nav.top, cell.right - 14f * density, nav.top + 2.2f * density, barP)
                val glowP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = XianMaterial.withAlpha(XianPalette.astral, 0.16f)
                }
                canvas.drawRect(cell.left + 4f * density, nav.top + 2f * density, cell.right - 4f * density, nav.bottom - 2f * density, glowP)
            }
            val tp = text.paint(
                XianDims.FS_LABEL,
                if (on) XianPalette.accentHi else XianPalette.text2,
            )
            tp.letterSpacing = 0.08f
            text.drawTextCentered(canvas, PortraitLayout.NAV_LABELS[idx], cell.centerX, text.baselineFor(tp, cell.top, cell.bottom), tp)

            if (idx > 0 && s != null) {
                val badge = PanelContent.categoryBadge(idx - 1, s)
                if (badge != PanelContent.BadgeTone.NONE) {
                    drawBadgeDot(canvas, cell.right - 12f * density, cell.top + 10f * density, badge)
                }
            }
        }
    }

    private fun drawBadgeDot(canvas: Canvas, cx: Float, cy: Float, tone: PanelContent.BadgeTone) {
        val col = when (tone) {
            PanelContent.BadgeTone.GOLD -> XianPalette.accentHi
            PanelContent.BadgeTone.JADE -> XianPalette.jade
            PanelContent.BadgeTone.DANGER -> XianPalette.danger
            PanelContent.BadgeTone.NONE -> return
        }
        val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
        canvas.drawCircle(cx, cy, 2.8f * density, dotP)
    }
}
