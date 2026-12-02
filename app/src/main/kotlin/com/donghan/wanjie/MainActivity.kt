package com.donghan.wanjie

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.donghan.wanjie.engine.ActionResolver
import com.donghan.wanjie.engine.AiTurn
import com.donghan.wanjie.engine.ChronicleEntry
import com.donghan.wanjie.engine.IntentParser
import com.donghan.wanjie.engine.Lore
import com.donghan.wanjie.engine.NarrativeMemory
import com.donghan.wanjie.engine.PanelActions
import com.donghan.wanjie.engine.RunState
import com.donghan.wanjie.engine.SaveStore
import com.donghan.wanjie.engine.Timeline
import com.donghan.wanjie.engine.XianAi
import com.donghan.wanjie.ui.CreationView
import com.donghan.wanjie.ui.PortraitView
import com.donghan.wanjie.ui.BreakthroughView
import com.donghan.wanjie.ui.RitualOverlayView
import com.donghan.wanjie.ui.ProviderPickerView
import com.donghan.wanjie.ui.PrologueView
import com.donghan.wanjie.ui.SavePanelView
import com.donghan.wanjie.ui.SettingsView
import com.donghan.wanjie.ui.TutorialView
import com.donghan.wanjie.ui.TurnReportView
import com.donghan.wanjie.ui.XianArt
import com.donghan.wanjie.ui.XianProbe
import com.donghan.wanjie.engine.MetaArchive
import com.donghan.wanjie.engine.MetaStore
import com.donghan.wanjie.ui.XianAudio
import com.donghan.wanjie.ui.XianText
import java.io.File
/**
 * 万界模拟器宿主 Activity。
 *
 * 全自绘 View：不使用 XML 布局、不使用 Compose、不引入 androidx
 * （构建机离线，本工程保持零外部依赖）。
 *
 * ## 三个界面，两条入口
 *
 *   - 有自动存档 → 直接进 [PortraitView]（主界面）
 *   - 没有存档   → 进 [CreationView]（创角五步），跑完才进主界面
 *
 * 两者都挂在一个 [FrameLayout] 容器里，切换只换子 View。
 */
class MainActivity : Activity() {

    private lateinit var xianText: XianText
    private lateinit var art: XianArt
    private var loreSections: List<Lore.Section> = emptyList()
    private lateinit var saves: SaveStore
    private lateinit var metaStore: MetaStore
    private lateinit var xianAudio: XianAudio
    private var metaArchive: MetaArchive.Archive = MetaArchive.Archive()
    private lateinit var container: FrameLayout

    private var portrait: PortraitView? = null
    private var settingsView: SettingsView? = null
    private var state: RunState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 沉浸式：状态栏/导航栏透明，内容延伸到全屏
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        hideSystemBars()

        xianText = XianText(assets, resources).apply {
            fontScale = AiPrefs.loadFontScale(this@MainActivity)
        }
        xianAudio = XianAudio(this).apply {
            muted = AiPrefs.loadMuted(this@MainActivity)
        }
        art = XianArt(assets)
        // 世界观 26 万字：启动时解析一次，之后按需检索
        loreSections = try {
            assets.open("lore/lore.txt").use { Lore.parse(it.bufferedReader().readText()) }
        } catch (e: Exception) {
            emptyList()
        }
        val saveDir = File(filesDir, "saves")
        saves = SaveStore(saveDir)
        metaStore = MetaStore(saveDir)
        metaArchive = metaStore.load()

        container = FrameLayout(this)
        setContentView(container)

        // 真机自检探针：自绘界面在 uiautomator 里是空壳，靠 logcat 报「当前是哪一屏」。
        // 只在 debuggable 包输出，release 静默。见 XianProbe 的注释。
        XianProbe.init(this)
        container.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
            // 注意：接口里 parent 的类型是 View，不是 ViewGroup（Java SDK 就是这么写的）
            override fun onChildViewAdded(parent: View, child: View) {
                XianProbe.log("screen", "view=${child.javaClass.simpleName}")
            }
            // 移除也要报：引导层是「盖上去再撤掉」，不报移除就分不清
            // 玩家还在引导里，还是已经回到主界面
            override fun onChildViewRemoved(parent: View, child: View) {
                XianProbe.log("screen", "removed=${child.javaClass.simpleName}")
            }
        })

        // 刘海安全区：内容按安全区排布，背景铺满
        //
        // 底部同时要把**输入法**算进去：自由输入框在行动条上排，
        // 键盘弹出来会正好把它盖住。把 IME 高度并进 safeBottom，
        // 整个界面就会被顶上去，输入框留在键盘上方。
        container.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val sysBottom = insets.systemWindowInsetBottom
            val imeBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            } else {
                0
            }
            portrait?.setSafeInsets(top, maxOf(sysBottom, imeBottom))
            settingsView?.setSafeInsets(top, maxOf(sysBottom, imeBottom))
            insets
        }

        restoreOrCreate()
    }

    /**
     * 有存档就读，没有就创角。
     *
     * 存档读不出来时**不要**退回「造一个新角色」——
     * 那会让玩家在毫不知情的情况下丢掉进度，还以为是自己记错了。
     * 这里退回创角界面，且不覆盖那份读不出来的存档。
     */
    private fun restoreOrCreate() {
        val loaded = saves.loadAutosave().getOrNull()
        if (loaded != null) {
            showPortrait(loaded)
        } else {
            showCreation()
        }
    }

    private fun showCreation(legacy: com.donghan.wanjie.engine.ReincarnationLegacy? = null) {
        val creation = CreationView(this, xianText, art, legacy = legacy)
        creation.onFinished = { rawSt ->
            val st = MetaArchive.applyUnlockedFates(rawSt, metaArchive)
            state = st
            saves.autosave(st)
            recordMeta(st)
            showPrologue(st)
        }
        container.removeAllViews()
        container.addView(
            creation,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun showPortrait(initial: RunState) {
        settingsView = null
        state = initial
        val pv = portrait ?: PortraitView(this, xianText, art).also {
            it.onAction = { kind -> performAction(kind) }
            it.onPanelSelected = { idx -> it.selectedPanel = idx }
            it.onSystemTapped = { showSaves() }
            it.onSettingsTapped = { showSettings() }
            it.onPanelAction = { id -> performPanelAction(id) }
            it.onFreeText = { raw -> performFreeText(raw) }
            it.onReincarnate = { state?.let { cur -> if (cur.dead) showCreation(Timeline.buildReincarnationLegacy(cur)) } }
            it.onReplayTurn = { step -> showReplayTurn(step) }
        }
        portrait = pv
        pv.aiConfigured = AiPrefs.load(this).ready
        pv.audio = xianAudio
        pv.metaArchive = metaArchive
        pv.state = initial

        container.removeAllViews()
        container.addView(
            pv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        // 换进来之后再请求一次 insets —— 新子 View 不会自动收到已分发过的那次
        pv.requestApplyInsets()

        // 新手引导：只在第一次进主界面时出现（布局算好之后再弹，否则圈不出位置）
        if (!tutorialDone()) {
            pv.onFirstLayout = { rects -> showTutorial(pv, rects) }
        }
    }

    /** 模型设置：长按导轨底部「档」格进入。 */
    private fun showSettings(initial: XianAi.Config? = null) {
        val startCfg = initial ?: AiPrefs.load(this)
        val view = SettingsView(this, xianText, art, startCfg)
        settingsView = view
        view.onOpenProviders = { showProviderPicker(view.currentConfig()) }
        view.onUiPrefsChanged = { scale, muted ->
            AiPrefs.saveFontScale(this, scale)
            AiPrefs.saveMuted(this, muted)
            xianText.fontScale = scale
            xianAudio.muted = muted
            if (!muted) xianAudio.play(XianAudio.Cue.JADE_TAP)
        }
        view.onSaved = { cfg ->
            AiPrefs.save(this, cfg)
            settingsView = null
            container.removeAllViews()
            val cur = state
            if (cur != null) showPortrait(cur) else showCreation()
            portrait?.showMessage("传音阵眼已保存")
        }
        view.onBack = {
            settingsView = null
            container.removeAllViews()
            val cur = state
            if (cur != null) showPortrait(cur) else showCreation()
        }
        container.removeAllViews()
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        view.requestApplyInsets()
    }

    /** 服务商清单：选一家，就把地址与默认模型带回设置页。 */
    private fun showProviderPicker(current: XianAi.Config) {
        val view = ProviderPickerView(this, xianText, art, current)
        view.onPick = { p ->
            // 「自定义」不覆盖已有地址，只切模型默认值
            val cfg = current.copy(
                baseUrl = if (p.baseUrl.isBlank()) current.baseUrl else p.baseUrl,
                model = p.defaultModel,
            )
            showSettings(cfg)
        }
        view.onBack = { showSettings(current) }
        container.removeAllViews()
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /** 序章：只在新开局出现一次。 */
    private fun showPrologue(st: RunState) {
        val prologue = PrologueView(this, xianText, art)
        prologue.bind(st)
        prologue.onFinished = {
            // 置空防二次触发（连点两下不该跳过两次）
            prologue.onFinished = null
            showPortrait(st)
        }
        container.removeAllViews()
        container.addView(
            prologue,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun tutorialDone(): Boolean =
        getSharedPreferences("xian_ui", MODE_PRIVATE).getBoolean("tutorial_done", false)

    /** 新手引导：盖在主界面上，四步走完就记下来，以后不再弹。 */
    private fun showTutorial(pv: PortraitView, rects: com.donghan.wanjie.engine.PortraitLayout.Rects) {
        val view = TutorialView(this, xianText, rects)
        view.onFinished = {
            view.onFinished = null
            container.removeView(view)
            getSharedPreferences("xian_ui", MODE_PRIVATE).edit()
                .putBoolean("tutorial_done", true).apply()
        }
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /** 打开存档界面。 */
    private fun showSaves() {
        val panel = SavePanelView(this, xianText, saves, art)
        panel.current = state
        panel.onSettings = {
            container.removeAllViews()
            showSettings()
        }
        panel.onClose = {
            val cur = state
            if (cur != null) showPortrait(cur)
        }
        panel.onLoaded = { st ->
            state = st
            showPortrait(st)
        }
        container.removeAllViews()
        container.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /**
     * 面板按钮（扩建洞府 / 服丹 / 迁居）。
     *
     * 真正的判断全在 [PanelActions] 里，这里只做「解析 id → 调用 → 落状态」。
     * 失败时**不改状态**，只把原因回显给玩家 —— 不能让一次失败的点击
     * 悄悄留下半截状态。
     */
    private fun performPanelAction(id: String) {
        val cur = state ?: return
        if (id == "system:reincarnate" && cur.dead) {
            showCreation(Timeline.buildReincarnationLegacy(cur))
            return
        }

        // 炼丹开炉与第七纹险刻弹出 1.6 秒星环控火/落刀微交互（可一键跳过，成败仍归引擎权威）
        val ritualMeta: Pair<String, String>? = when {
            id.startsWith("alchemy:brew:") -> {
                val r = com.donghan.wanjie.engine.ContentCatalog.recipeOf(id.removePrefix("alchemy:brew:"))
                if (r != null) "开炉控火" to "炼制「${r.name.removeSuffix("方")}」" else null
            }
            id.startsWith("artifact:engrave:") -> {
                val uid = id.removePrefix("artifact:engrave:")
                val artInst = cur.artifacts.firstOrNull { it.uid == uid }
                if (artInst != null && artInst.runes == 6 && !artInst.flawed) "七纹险刻" to "气刀一落 · 成败在此一举" else null
            }
            else -> null
        }
        if (ritualMeta != null) {
            val overlay = RitualOverlayView(this, xianText, ritualMeta.first, ritualMeta.second)
            overlay.onCompleted = {
                container.removeView(overlay)
                executePanelDispatch(id)
            }
            container.addView(
                overlay,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            return
        }
        executePanelDispatch(id)
    }

    private fun executePanelDispatch(id: String) {
        val cur = state ?: return
        val result = PanelActions.dispatch(cur, id)

        when (result) {
            is PanelActions.Result.Ok -> {
                state = result.state
                portrait?.state = result.state
                saves.autosave(result.state)
                recordMeta(result.state, result.state.secretRealmsCleared > cur.secretRealmsCleared)
                val cue = when {
                    result.state.tier > cur.tier -> XianAudio.Cue.BREAKTHROUGH_BELL
                    id.startsWith("alchemy:") -> XianAudio.Cue.ALCHEMY_FIRE
                    id.startsWith("artifact:") || id.startsWith("spirit:") || id.startsWith("nemesis:") -> XianAudio.Cue.SWORD_CHIME
                    id.startsWith("auction:") || id.startsWith("crisis:") -> XianAudio.Cue.SEAL_STAMP
                    else -> XianAudio.Cue.JADE_TAP
                }
                xianAudio.play(cue)
                if (result.state.tier > cur.tier) {
                    val strikes = if (cur.tier >= 1) (cur.tier + 1).coerceIn(2, 5) else 0
                    showBreakthrough(result.state.tier, strikes)
                }
            }
            is PanelActions.Result.Rejected -> xianAudio.play(XianAudio.Cue.WARN_GONG)
        }
        portrait?.showToast(result)
    }

    /**
     * 自由文本行动：解析 → 执行。
     *
     * 解析器是**关键词匹配**，不是语言模型。所以听懂之后要把
     * 「理解成了什么」回显给玩家 —— 否则玩家永远不知道自己那句话
     * 到底被理解成了什么，也就学不会该怎么说。
     */
    private fun performFreeText(raw: String) {
        val cur = state ?: return

        // ① 修炼：引擎裁定，不花 API，数值确定。
        //    打坐/闭关的收益、耗时、突破判定都是设计好的，不该由模型给。
        IntentParser.cultivationKindOf(raw)?.let { kind ->
            performAction(kind)
            portrait?.showMessage("修炼由系统结算：${kind.label}")
            return
        }

        // ② 其余（探索 / 战斗 / 遭遇 / 访友…）：交给模型。
        //    **不做离线兜底** —— 没密钥就用不了，不给「假装能跑」的关键词路径。
        val cfg = AiPrefs.load(this)
        if (!cfg.ready) {
            portrait?.showMessage("探索与战斗需要模型。点「档 → 设置」填上密钥后再试。")
            return
        }
        aiTurn(cur, raw, cfg)
    }

    /**
     * 让模型裁决这一回合。
     *
     * 请求在后台跑，期间只给一行「推演中…」；
     * 回来后按模型给的 changes 落账，再弹推演卡。
     *
     * ⚠ 引擎仍是权威：修为/寿元/物品全部过 [AiTurn.apply] 的夹逼，
     *   模型说「突破」也只是标个意向，成功与否由数值决定。
     */
    private fun aiTurn(cur: RunState, raw: String, cfg: XianAi.Config) {
        portrait?.showMessage("推演中…")

        Thread {
            // 按「所在地 + 境界 + 这一回合的行动」检索相关设定，只取 2500 字以内
            val lore = Lore.retrieveForState(loreSections, cur, raw)
            var streamedChars = 0
            var lastUiMs = 0L
            val call = XianAi.replyStream(
                cfg.copy(sessionUser = cur.gameId),
                AiTurn.systemPrompt(cfg.narrativeLength, cfg.writingStyle),
                AiTurn.turnPrompt(cur, raw, lore, cfg.writingStyle),
            ) { delta ->
                streamedChars += delta.length
                val now = System.currentTimeMillis()
                if (now - lastUiMs >= 250L) {
                    lastUiMs = now
                    val count = streamedChars
                    runOnUiThread { portrait?.showMessage("推演中…（已生文 $count 字）") }
                }
            }
            val parsed = call.getOrNull()?.let { AiTurn.parse(it) }

            runOnUiThread {
                if (parsed == null) {
                    // 不做离线兜底：直接说明这一回合没成，让玩家重试
                    val why = call.exceptionOrNull()?.message ?: "模型返回的不是可解析的 JSON"
                    portrait?.showMessage("这一回合没有推进：$why")
                    return@runOnUiThread
                }

                val applied = AiTurn.applyTurn(cur, parsed, raw)
                val next = applied.state
                state = next
                portrait?.state = next
                saves.autosave(next)
                if (next.tier > cur.tier) {
                    val strikes = if (cur.tier >= 1) (cur.tier + 1).coerceIn(2, 5) else 0
                    showBreakthrough(next.tier, strikes)
                }

                val view = TurnReportView(this, xianText, art, cur, next, emptyList())
                view.onClosed = {
                    view.onClosed = null
                    container.removeView(view)
                    portrait?.scrollToLatestScene(instantReveal = true)
                }
                view.onChoiceSelected = { choice ->
                    portrait?.setFreeTextDraft(choice)
                }
                container.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                view.setReportExtras(parsed.hint, parsed.choices, applied.battleDetail)
                view.setNarrative(parsed.narrative, fallback = false)
            }
        }.start()
    }

    /**
     * 记忆压缩：把最旧的几条原文交给模型压成一条摘要。
     *
     * **单独一次调用**，不混在剧情生成里 —— 两件事塞进一次调用，
     * 模型会把摘要也写成小说。压缩在后台跑，完成后静默更新存档，
     * 不打扰玩家。
     */
    private fun compressMemoryAsync(from: RunState, cfg: XianAi.Config): RunState {
        val batch = from.memory.batchToCompress()
        if (batch.isEmpty()) return from
        val turn = from.turn
        Thread {
            val r = XianAi.reply(
                cfg,
                "你是叙事记忆的整理者，只做摘要，不创作。",
                NarrativeMemory.compressPrompt(batch, ""),
            )
            val parsedPair = r.getOrNull()?.let { NarrativeMemory.parseCompression(it) }
            if (parsedPair != null) {
                runOnUiThread {
                    val cur = state ?: return@runOnUiThread
                    val updated = cur.copy(
                        memory = cur.memory.afterCompress(turn, parsedPair.first, parsedPair.second),
                    )
                    state = updated
                    portrait?.state = updated
                    saves.autosave(updated)
                }
            }
        }.start()
        return from
    }

    /** 推进一回合。 */
    private fun performAction(kind: ActionResolver.Kind) {
        val cur = state ?: return
        val (next, lines) = Timeline.advance(cur, kind)
        state = next
        portrait?.state = next
        // 每回合自动存档：玩家退出时不该丢进度
        saves.autosave(next)

        // 每回合弹一张推演卡 —— 与三国那条线一致：
        // 叙事流是历史，这一次行动的结果需要停下来读
        if (!next.dead || lines.any { it.kind == ChronicleEntry.KIND_DEATH }) {
            showTurnReport(cur, next, lines, kind.label)
        }

        // 境界涨了 → 放突破过场（筑基以上附带天劫雷光）。
        if (next.tier > cur.tier && !next.dead) {
            val strikes = if (cur.tier >= 1) (cur.tier + 1).coerceIn(2, 5) else 0
            showBreakthrough(next.tier, strikes)
        }
    }

    /**
     * 回合推演卡：盖在主界面上，玩家读完点关闭。
     *
     * 正文走模型生成：
     *   1. 卡片**立刻**弹出，先显示骨架 + 「推演中…」
     *   2. 后台线程调 `/chat/completions`
     *   3. 回来之后打字机浮现
     *   4. 没配模型 / 调用失败 → 回退引擎的固定文案，并在卡上标一行小字
     *
     * 「立刻弹出」是关键：同步等待的话，十几秒里界面是死的，
     * 玩家会以为卡住了。
     */
    private fun showTurnReport(
        before: RunState,
        after: RunState,
        lines: List<ChronicleEntry>,
        actionLabel: String,
    ) {
        val view = TurnReportView(this, xianText, art, before, after, lines)
        view.onClosed = {
            view.onClosed = null
            container.removeView(view)
            portrait?.scrollToLatestScene(instantReveal = true)
            portrait?.showMessage(lines.lastOrNull { !it.text.startsWith("⏳") }?.text ?: "")
        }
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val fallback = lines.filterNot { it.text.startsWith("⏳") }
            .joinToString("\n") { it.text }
            .ifBlank { "这一回无事发生。" }

        val cfg = AiPrefs.load(this)
        if (!cfg.ready) {
            view.setNarrative(fallback, fallback = true, reason = "未配置密钥")
            return
        }

        Thread {
            val system = XianAi.systemPrompt(cfg.narrativeLength, cfg.writingStyle)
            val lore = Lore.retrieveForState(loreSections, after, actionLabel, budget = 800, maxSections = 2)
            val user = XianAi.actPrompt(before, after, lines, actionLabel, lore, cfg.writingStyle)
            val acc = StringBuilder()
            val result = XianAi.replyStream(cfg.copy(sessionUser = after.gameId), system, user) { delta ->
                acc.append(delta)
                val snapshot = acc.toString()
                runOnUiThread { view.updateStreamingText(snapshot) }
            }
            runOnUiThread {
                result.fold(
                    onSuccess = { fullText ->
                        view.updateStreamingText(fullText)
                        val cur = state ?: return@fold
                        val year = after.elapsedDays / com.donghan.wanjie.engine.Lifespan.DAYS_PER_YEAR
                        val month = com.donghan.wanjie.engine.Lifespan.monthOf(after.elapsedDays)
                        val place = after.currentPlace.ifBlank { after.region.name }
                        val updated = cur.copy(
                            memory = cur.memory.appendTurn(
                                turn = after.turn,
                                year = year,
                                month = month,
                                place = place,
                                input = actionLabel,
                                narration = fullText,
                            ),
                        )
                        state = updated
                        portrait?.state = updated
                        saves.autosave(updated)
                    },
                    onFailure = { view.setNarrative(fallback, fallback = true, reason = it.message) },
                )
            }
        }.start()
    }

    /** 重温历史 AI 回合的完整行止录。 */
    private fun showReplayTurn(step: Int) {
        val cur = state ?: return
        val rec = cur.memory.turns.firstOrNull { it.step == step } ?: return
        val textBody = rec.narration.ifBlank { rec.event }
        if (textBody.isBlank()) return
        val view = TurnReportView(this, xianText, art, cur, cur.copy(turn = rec.step), emptyList())
        view.onClosed = {
            view.onClosed = null
            container.removeView(view)
        }
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val header = if (rec.input.isNotBlank()) "〔你〕${rec.input}\n\n" else ""
        val tail = if (rec.battleSummary.isNotBlank()) "\n\n⚔ ${rec.battleSummary}" else ""
        view.setNarrative(header + textBody + tail, fallback = false)
    }

    /** 突破过场：盖在主界面上，播完自己消失。 */
    private fun recordMeta(st: RunState, clearedRealm: Boolean = false) {
        metaArchive = MetaArchive.record(metaArchive, st, secretRealmCleared = clearedRealm || st.secretRealmsCleared > 0)
        metaStore.save(metaArchive)
        portrait?.metaArchive = metaArchive
    }

    private fun showBreakthrough(newTier: Int, tribulationStrikes: Int = 0) {
        xianAudio.play(if (tribulationStrikes > 0) XianAudio.Cue.THUNDER else XianAudio.Cue.BREAKTHROUGH_BELL)
        val view = BreakthroughView(this, xianText, art, newTier, tribulationStrikes)
        view.onFinished = {
            view.onFinished = null
            container.removeView(view)
            portrait?.requestApplyInsets()
        }
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    override fun onPause() {
        super.onPause()
        // 退出前再存一次。创角还没走完时 state 为 null，不存 ——
        // 半成品角色不该覆盖已有存档。
        state?.let {
            saves.autosave(it)
            recordMeta(it)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        xianAudio.release()
    }

    private fun hideSystemBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }
}
