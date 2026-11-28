package com.donghan.wanjie.engine

/**
 * 主界面布局计算 —— **纯数学，不碰 Canvas**。
 *
 * ## 为什么抽出来
 *
 * 「窄屏不溢出、底栏不遮挡内容」是计划里的验收项。但布局如果写在 `onDraw` 里，
 * 就只能靠眼睛在设备上看 —— 而设备上「差 8 个像素」几乎看不出来。
 *
 * 把矩形计算抽成纯函数后，无设备也能断言：
 *   - 各区块两两不重叠
 *   - 内容区高度为正（不会被顶栏+行动条挤成负）
 *   - 左导轨的八格等分且都在屏内
 *
 * 这是「拿不到设备也能真验证」的部分。绘制的**手感**仍然只能真机看 ——
 * 那部分我不会假称验证过。
 */
object PortraitLayout {

    /** 一次布局算出的全部矩形。坐标单位是 px。 */
    data class Rects(
        val topBar: Box,
        val rail: Box,
        val content: Box,
        val actionBar: Box,
        /** 左侧八个小格。 */
        val railCells: List<Box>,
        /** 顶栏里的寿元条。 */
        val lifespanBar: Box,
        /** 顶栏里的修为条。 */
        val qiBar: Box,
        /**
         * 导轨最下方那一个系统格（存档）。
         *
         * 与八个内容面板**分开**：那八个是「看这个世界」，这个是「管这局游戏」。
         * 混在一起会让玩家以为存档也是一个世界观面板。
         */
        val systemCell: Box,
    )

    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f

        /** 是否与另一矩形有重叠面积（相切不算）。 */
        fun overlaps(o: Box): Boolean =
            left < o.right - EPS && o.left < right - EPS &&
                top < o.bottom - EPS && o.top < bottom - EPS

        /**
         * 点是否落在本矩形内。
         *
         * 命中测试到处都要用，而 [Box] 是纯数值类型（不依赖 android.graphics），
         * 所以不做成 `RectF.contains` 的转调 —— 让引擎层继续无 Android 依赖。
         */
        fun contains(x: Float, y: Float): Boolean =
            x >= left && x <= right && y >= top && y <= bottom

        fun inset(dx: Float, dy: Float = dx): Box =
            Box(left + dx, top + dy, right - dx, bottom - dy)
    }

    private const val EPS = 0.5f

    /** 左侧功能栏的十项。 */
    val PANELS = listOf("道体", "功法", "法宝", "储物", "丹房", "洞府", "人际", "宗门", "天下", "纪事")

    /**
     * 行动条的内容排版：四个行动格 + 右侧执行按钮。
     *
     * ## 为什么放进纯逻辑
     *
     * 「窄屏不溢出不重叠」是验收项，但行动条是横向排的 ——
     * 四个 42dp 的格子加一个 96dp 按钮要 304dp，**320dp 的窄屏只剩 16dp 余量**。
     * 这种「差一点点」的溢出，在真机上肉眼几乎看不出来，只有在日志里量才确凿。
     *
     * 所以格子宽度不写死：按可用宽度算，上限 42dp、下限 30dp。
     * 真的挤不下时（极端窄屏）宁可变窄，也不让按钮被推出屏幕。
     */
    /**
     * 行动条的排布：上排是自由输入框 + 执行按钮，下排是四个快捷行动格。
     *
     * ## 为什么要变成两排
     *
     * 自由文本输入需要一个真的输入框；四个快捷格仍然要保留 ——
     * 它们是「不知道该怎么说」时的兜底，去掉就等于逼玩家记口令。
     * 两排是唯一能同时放下两者的排法。
     *
     * ## 硬契约
     *
     * 输入框、执行按钮、四个格子**全部在屏内且互不重叠**。
     * 执行按钮被挤出屏幕等于这一整条行动条不可用 —— 比格子窄要命得多。
     * 挤的时候先压格子宽度，绝不把按钮挤出去。
     */
    data class ActionBarLayout(
        /** 自由输入框（EditText 就摆在这里）。 */
        val input: Box,
        /** 「执行」按钮。 */
        val execute: Box,
        /** 四个快捷行动格（下排）。 */
        val cells: List<Box>,
        /** 格子实际采用的宽度（px），供报告与断言用。 */
        val cellWidthPx: Float,
    )

    /**
     * 排行动条。
     *
     * @param bar 行动条矩形（整条，含两排）
     * @param density 像素密度
     * @param actionCount 快捷行动个数
     */
    fun actionBarLayout(
        bar: Box,
        density: Float,
        actionCount: Int = 4,
        padDp: Float = 14f,
        inputDp: Float = 40f,
        execDp: Float = 78f,
        cellMaxDp: Float = 42f,
        gapDp: Float = 4f,
    ): ActionBarLayout {
        val pad = padDp * density
        val gap = gapDp * density
        val topPad = 7f * density
        val inputH = inputDp * density
        val execW = execDp * density
        val rowGap = 6f * density
        val btnGap = 8f * density

        val rowTop = bar.top + topPad
        val rowBottom = rowTop + inputH

        val execute = Box(
            left = bar.right - pad - execW,
            top = rowTop,
            right = bar.right - pad,
            bottom = rowBottom,
        )
        val input = Box(
            left = bar.left + pad,
            top = rowTop,
            right = execute.left - btnGap,
            bottom = rowBottom,
        )

        // 下排：快捷格
        val cellsTop = rowBottom + rowGap
        val cellsBottom = (bar.bottom - 7f * density).coerceAtLeast(cellsTop + 1f)

        val availRight = bar.right - pad
        val availLeft = bar.left + pad
        val wantW = cellMaxDp * density
        val totalGaps = gap * (actionCount - 1).coerceAtLeast(0)
        val fitW = if (actionCount <= 0) {
            0f
        } else {
            ((availRight - availLeft) - totalGaps) / actionCount
        }
        // 宽裕时用满 42dp，挤不下就压 —— **绝不溢出**
        val cellW = if (fitW >= wantW) wantW else fitW.coerceAtLeast(0f)

        val cells = (0 until actionCount.coerceAtLeast(0)).map { i ->
            val l = availLeft + (cellW + gap) * i
            Box(l, cellsTop, l + cellW, cellsBottom)
        }

        return ActionBarLayout(input, execute, cells, cellW)
    }

    /**
     * 计算布局。
     *
     * @param widthPx 屏幕宽
     * @param heightPx 屏幕高
     * @param density 像素密度（dp → px）
     * @param safeTop 刘海/状态栏安全区（px）
     * @param safeBottom 手势条/导航栏安全区（px）
     */
    fun compute(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        safeTop: Float = 0f,
        safeBottom: Float = 0f,
        topBarDp: Float = 62f,
        railDp: Float = 46f,
        // 62dp → 96dp：行动条从一排变成两排（自由输入框 + 快捷行动格）
        actionBarDp: Float = 96f,
        systemCellDp: Float = 40f,
    ): Rects {
        val topH = topBarDp * density
        val railW = railDp * density
        val actH = actionBarDp * density

        val usableTop = safeTop
        val usableBottom = heightPx - safeBottom

        val topBar = Box(0f, usableTop, widthPx, usableTop + topH)
        val actionBar = Box(0f, usableBottom - actH, widthPx, usableBottom)
        val midTop = topBar.bottom
        val midBottom = actionBar.top

        val rail = Box(0f, midTop, railW, midBottom)
        val content = Box(railW, midTop, widthPx, midBottom)

        // 系统格占用导轨底部一段，八个内容格在**剩余**高度里等分
        //
        // 固定高度而不是等分：存档是个开关，不该随屏幕长高而变得又高又空。
        val systemH = systemCellDp * density
        val panelsBottom = midBottom - systemH
        val cellH = (panelsBottom - midTop) / PANELS.size
        val railCells = PANELS.indices.map { i ->
            Box(0f, midTop + i * cellH, railW, midTop + (i + 1) * cellH)
        }
        val systemCell = Box(0f, panelsBottom, railW, midBottom)

        // 顶栏内部：左边身份、右边两条细条
        val pad = 12f * density
        val barH = 4f * density
        val barW = widthPx * 0.30f
        val lifespanBar = Box(
            widthPx - pad - barW,
            topBar.bottom - pad - barH,
            widthPx - pad,
            topBar.bottom - pad,
        )
        val qiBar = Box(
            widthPx - pad - barW,
            lifespanBar.top - barH - 4f * density,
            widthPx - pad,
            lifespanBar.top - 4f * density,
        )

        return Rects(topBar, rail, content, actionBar, railCells, lifespanBar, qiBar, systemCell)
    }

    /**
     * 叙事流的文本排版 —— 按可用宽度折行。
     *
     * 折行规则：汉字可任意断行；拉丁单词尽量不断（但不强行，避免长串溢出）。
     *
     * @param measure 测量一段文本宽度的函数（由界面层传入 Paint 的实现）
     * @return 每行的文本
     */
    fun wrapLines(
        text: String,
        maxWidth: Float,
        measure: (String) -> Float,
    ): List<String> {
        if (text.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        val cur = StringBuilder()

        for (ch in text) {
            if (ch == '\n') {
                lines += cur.toString()
                cur.setLength(0)
                continue
            }
            cur.append(ch)
            if (measure(cur.toString()) > maxWidth && cur.length > 1) {
                // 退掉刚加的这个字，另起一行 —— 保证每行都不超宽
                cur.setLength(cur.length - 1)
                lines += cur.toString()
                cur.setLength(0)
                cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) lines += cur.toString()
        return lines
    }
}
