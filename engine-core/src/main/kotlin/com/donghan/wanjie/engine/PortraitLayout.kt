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
    private const val NO_LINE_START_PUNCT = "，。！？；：、」』”）》】…—,.!?;:)"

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
                if (ch in NO_LINE_START_PUNCT) {
                    // 避头标点：允许尾随标点留在当前行末，避免「，」「。」孤悬行首
                    lines += cur.toString()
                    cur.setLength(0)
                } else {
                    // 退掉刚加的这个字，另起一行 —— 保证每行都不超宽
                    cur.setLength(cur.length - 1)
                    lines += cur.toString()
                    cur.setLength(0)
                    cur.append(ch)
                }
            }
        }
        if (cur.isNotEmpty()) lines += cur.toString()
        return lines
    }

    // ── 玄曜星穹 · 四大入口 + 主舞台 + 星轨舆图 + 双列器物卡 ─────────

    data class Category(
        val id: String,
        val label: String,
        val panels: List<Int>,
    )

    /** 10 个子面板收拢为 4 大主入口（0=修行 / 1=百宝 / 2=红尘 / 3=九州）。 */
    val CATEGORIES: List<Category> = listOf(
        Category("cultivate", "修行", listOf(PanelContent.PANEL_BODY, PanelContent.PANEL_TECHNIQUE, PanelContent.PANEL_CAVE)),
        Category("treasure", "百宝", listOf(PanelContent.PANEL_ARTIFACT, PanelContent.PANEL_ALCHEMY, PanelContent.PANEL_STORAGE)),
        Category("mortal", "红尘", listOf(PanelContent.PANEL_SOCIAL, PanelContent.PANEL_SECT)),
        Category("realm", "九州", listOf(PanelContent.PANEL_WORLD, PanelContent.PANEL_CHRONICLE)),
    )

    /** 底栏 5 格标签：星台（主舞台）+ 四大入口。 */
    val NAV_LABELS: List<String> = listOf("星台", "修行", "百宝", "红尘", "九州")

    fun categoryIndexOfPanel(panel: Int): Int =
        CATEGORIES.indexOfFirst { panel in it.panels }

    data class CelestialRects(
        val topBar: Box,
        val subTabBar: Box,
        /** 主舞台区域（仅在星台主屏非空，占内容区上半部分）。 */
        val stageBox: Box,
        /** 滚动内容区（星台模式为下方书卷叙事；面板模式为全宽内容区）。 */
        val content: Box,
        /** 自由输入 + 4 快捷行动条（仅星台主屏显示，位于底栏正上方）。 */
        val actionBar: Box,
        /** 底部 5 格常驻导航栏。 */
        val bottomNav: Box,
        val navCells: List<Box>,
        val subTabCells: List<Box>,
        val lifespanBar: Box,
        val qiBar: Box,
        /** 顶栏右上角存档/设置快捷按钮。 */
        val saveBtn: Box,
        val settingsBtn: Box,
    )

    /**
     * 玄曜星穹主屏纯几何计算（全宽内容区，彻底移除拥挤的 46dp 10 格左导轨）。
     */
    fun computeCelestial(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        safeTop: Float = 0f,
        safeBottom: Float = 0f,
        selectedPanel: Int = -1,
    ): CelestialRects {
        val topH = 60f * density
        val navH = 50f * density
        val actH = 88f * density
        val subH = 36f * density

        val usableTop = safeTop
        val usableBottom = heightPx - safeBottom

        val topBar = Box(0f, usableTop, widthPx, usableTop + topH)
        val bottomNav = Box(0f, usableBottom - navH, widthPx, usableBottom)

        val navW = widthPx / NAV_LABELS.size
        val navCells = NAV_LABELS.indices.map { i ->
            Box(i * navW, bottomNav.top, (i + 1) * navW, bottomNav.bottom)
        }

        // 顶栏右侧：存档 / 设置两枚紧凑方印 + 左侧寿元/修为双条
        val pad = 10f * density
        val btnW = 30f * density
        val btnH = 26f * density
        val btnGap = 5f * density
        val btnTop = topBar.top + 8f * density
        val settingsBtn = Box(widthPx - pad - btnW, btnTop, widthPx - pad, btnTop + btnH)
        val saveBtn = Box(settingsBtn.left - btnGap - btnW, btnTop, settingsBtn.left - btnGap, btnTop + btnH)

        val barH = 4f * density
        val barW = (widthPx * 0.30f).coerceAtMost((saveBtn.left - widthPx * 0.42f).coerceAtLeast(64f * density))
        val barRight = widthPx - pad
        val lifespanBar = Box(barRight - barW, topBar.bottom - 9f * density - barH, barRight, topBar.bottom - 9f * density)
        val qiBar = Box(barRight - barW, lifespanBar.top - barH - 4f * density, barRight, lifespanBar.top - 4f * density)

        val isStage = selectedPanel < 0
        if (isStage) {
            val actionBar = Box(0f, bottomNav.top - actH, widthPx, bottomNav.top)
            val bodyTop = topBar.bottom
            val bodyBottom = actionBar.top
            val stageH = ((bodyBottom - bodyTop) * 0.36f).coerceIn(136f * density, 224f * density)
            val stageBox = Box(0f, bodyTop, widthPx, (bodyTop + stageH).coerceAtMost(bodyBottom))
            val content = Box(0f, stageBox.bottom, widthPx, bodyBottom)
            return CelestialRects(
                topBar = topBar,
                subTabBar = Box(0f, bodyTop, widthPx, bodyTop),
                stageBox = stageBox,
                content = content,
                actionBar = actionBar,
                bottomNav = bottomNav,
                navCells = navCells,
                subTabCells = emptyList(),
                lifespanBar = lifespanBar,
                qiBar = qiBar,
                saveBtn = saveBtn,
                settingsBtn = settingsBtn,
            )
        } else {
            val catIdx = categoryIndexOfPanel(selectedPanel).coerceAtLeast(0)
            val panels = CATEGORIES[catIdx].panels
            val subTabBar = Box(0f, topBar.bottom, widthPx, topBar.bottom + subH)
            val tabPad = 12f * density
            val tabGap = 8f * density
            val tabAvail = (widthPx - tabPad * 2f - tabGap * (panels.size - 1).coerceAtLeast(0)).coerceAtLeast(1f)
            val tabW = tabAvail / panels.size.coerceAtLeast(1)
            val subTabCells = panels.indices.map { i ->
                val l = tabPad + i * (tabW + tabGap)
                Box(l, subTabBar.top + 4f * density, l + tabW, subTabBar.bottom - 4f * density)
            }
            val content = Box(0f, subTabBar.bottom, widthPx, bottomNav.top)
            return CelestialRects(
                topBar = topBar,
                subTabBar = subTabBar,
                stageBox = Box(0f, subTabBar.bottom, widthPx, subTabBar.bottom),
                content = content,
                actionBar = Box(0f, bottomNav.top, widthPx, bottomNav.top),
                bottomNav = bottomNav,
                navCells = navCells,
                subTabCells = subTabCells,
                lifespanBar = lifespanBar,
                qiBar = qiBar,
                saveBtn = saveBtn,
                settingsBtn = settingsBtn,
            )
        }
    }

    /** 面板按钮双列网格单元（主动作全宽，常规短操作双列）。 */
    data class PanelButtonCell(val index: Int, val box: Box, val fullWidth: Boolean)

    fun isPrimaryPanelAction(id: String): Boolean =
        id == "cultivate:breakthrough" ||
            id == "cultivate:avatar" ||
            id == "nemesis:duel" ||
            id == "system:reincarnate" ||
            id.startsWith("ending:") ||
            id.startsWith("world:event:")

    fun layoutPanelButtons(
        actions: List<PanelContent.Action>,
        left: Float,
        right: Float,
        startY: Float,
        density: Float,
    ): Pair<List<PanelButtonCell>, Float> {
        val cells = mutableListOf<PanelButtonCell>()
        val gap = 8f * density
        val fullH = 44f * density
        val halfH = 42f * density
        val availW = (right - left).coerceAtLeast(1f)
        val halfW = (availW - gap) / 2f

        var y = startY
        var col = 0
        for (i in actions.indices) {
            val a = actions[i]
            val full = isPrimaryPanelAction(a.id)
            if (full) {
                if (col == 1) {
                    y += halfH + gap
                    col = 0
                }
                cells += PanelButtonCell(i, Box(left, y, right, y + fullH), fullWidth = true)
                y += fullH + gap
            } else {
                val nextIsFullOrLast = (i == actions.lastIndex) || isPrimaryPanelAction(actions[i + 1].id)
                if (col == 0 && nextIsFullOrLast) {
                    cells += PanelButtonCell(i, Box(left, y, right, y + halfH), fullWidth = true)
                    y += halfH + gap
                } else {
                    val l = if (col == 0) left else left + halfW + gap
                    cells += PanelButtonCell(i, Box(l, y, l + halfW, y + halfH), fullWidth = false)
                    if (col == 0) {
                        col = 1
                    } else {
                        col = 0
                        y += halfH + gap
                    }
                }
            }
        }
        if (col == 1) y += halfH + gap
        return cells to y
    }

    /** 九州星轨舆图节点坐标（纯几何，供 Canvas 绘制与点击命中同源使用）。 */
    data class MapNode(
        val regionId: String,
        val name: String,
        val cx: Float,
        val cy: Float,
        val radius: Float,
    )

    val MAP_EDGES: List<Pair<String, String>> = listOf(
        "qingniu" to "yunlu",
        "yunlu" to "luoshui",
        "yunlu" to "luoxia",
        "luoshui" to "wuyai",
        "luoxia" to "xuanbing",
        "luoshui" to "luoxia",
        "xuanbing" to "wuyai",
    )

    fun worldMapNodes(mapBox: Box, density: Float): List<MapNode> {
        val norm = mapOf(
            "qingniu" to (0.20f to 0.76f),
            "yunlu" to (0.36f to 0.50f),
            "luoshui" to (0.62f to 0.64f),
            "luoxia" to (0.50f to 0.28f),
            "xuanbing" to (0.80f to 0.22f),
            "wuyai" to (0.84f to 0.76f),
        )
        val r = 20f * density
        return ContentCatalog.REGIONS.map { reg ->
            val (nx, ny) = norm[reg.id] ?: (0.5f to 0.5f)
            MapNode(
                regionId = reg.id,
                name = reg.name,
                cx = mapBox.left + mapBox.width * nx,
                cy = mapBox.top + mapBox.height * ny,
                radius = r,
            )
        }
    }
}
