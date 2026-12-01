package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 叙事记忆内核 —— 存在引擎侧，跟着存档走。
 *
 * ## 三层确定性结构（对齐三国模拟器，不花额外 token 压记忆）
 *
 * ```
 * turns     回合账本：最近 10 回合留原文供界面回看，AI 只读最近 2 回合全文
 *           更早的回合由引擎确定性生成一行要点（≤46字），删去旧正文省体积
 * chapters  阶段纪要：每 30 回合自动并成一条阶段纪要，千回合不膨胀
 * ```
 *
 * 同时保留旧版 `recent` / `compressed` 字段与 `append` / `shouldCompress` 等方法，
 * 确保老存档与现有测试完全兼容。
 */
object NarrativeMemory {

    /** 最近保留多少回合原文供存档/界面使用。 */
    const val RECENT_TURNS = 10

    /** 喂给 AI 的全文回合数：只看最近 2 回合，其余一律一行要点。 */
    const val AI_FULL_TURNS = 2

    /** 每多少回合合成一条阶段纪要。 */
    const val CHAPTER_TURNS = 30

    /** 攒够多少回合触发一次旧式压缩（兼容旧路径）。 */
    const val COMPRESS_EVERY = 5

    /** 每次旧式压缩吃掉多少条最旧的原文。 */
    const val COMPRESS_BATCH = 5

    /** 一条旧式压缩摘要（保留以兼容旧存档）。 */
    @Serializable
    data class Entry(
        val fromTurn: Int,
        val toTurn: Int,
        val summary: String,
        val keyFacts: List<String> = emptyList(),
    )

    /** 确定性回合记录（对齐三国 `turns[]`）。 */
    @Serializable
    data class TurnRecord(
        val step: Int,
        val year: Int = 0,
        val month: Int = 1,
        val place: String = "",
        val input: String = "",
        val event: String = "",
        val narration: String = "",
        val battleSummary: String = "",
    )

    /** 阶段纪要（每 30 回合一条）。 */
    @Serializable
    data class ChapterRecord(
        val fromStep: Int,
        val toStep: Int,
        val year: Int = 0,
        val month: Int = 1,
        val text: String,
    )

    /**
     * 记忆记录（存进 [RunState]）。所有新字段带默认值，旧存档可直接反序列化。
     */
    @Serializable
    data class State(
        /** 最近若干回合的原文，**末尾最新**（兼容旧版）。 */
        val recent: List<String> = emptyList(),
        /** 压缩过的更早回合，**按时间正序**（兼容旧版）。 */
        val compressed: List<Entry> = emptyList(),
        /** 最近一次压缩覆盖到的回合号。 */
        val compressedThroughTurn: Int = 0,
        /** 新版确定性回合账本（末尾最新）。 */
        val turns: List<TurnRecord> = emptyList(),
        /** 新版阶段纪要（每 30 回合一条）。 */
        val chapters: List<ChapterRecord> = emptyList(),
    ) {
        /** 旧版追加接口（保留兼容）。 */
        fun append(turn: Int, narrative: String): State =
            copy(recent = (recent + narrative).takeLast(RECENT_TURNS))

        /** 新版确定性追加：入账本 + 截断旧全文 + 每 30 回合合并阶段纪要（零 token）。 */
        fun appendTurn(
            turn: Int,
            year: Int,
            month: Int,
            place: String,
            input: String,
            narration: String,
            memoryLine: String = "",
            battleSummary: String = "",
        ): State {
            val clean = narration.trim()
            val summary = summarizeEvent(clean, memoryLine)
            val rec = TurnRecord(
                step = turn,
                year = year,
                month = month,
                place = place.take(24),
                input = input.trim().take(60),
                event = summary,
                narration = clean.take(12000),
                battleSummary = battleSummary.take(120),
            )
            // 只保留最近 RECENT_TURNS 条的全文，更早的只留 event 一行要点
            val rawTurns = turns + rec
            val keepFullFrom = (rawTurns.size - RECENT_TURNS).coerceAtLeast(0)
            val trimmedTurns = rawTurns.mapIndexed { idx, t ->
                if (idx < keepFullFrom && t.narration.isNotEmpty()) t.copy(narration = "") else t
            }

            // 走出 AI_FULL_TURNS 窗口的每 30 回合压成一条阶段纪要
            val cutoffStep = turn - AI_FULL_TURNS
            val newChapters = chapters.toMutableList()
            while (true) {
                val from = (newChapters.lastOrNull()?.toStep ?: 0) + 1
                val to = from + CHAPTER_TURNS - 1
                if (cutoffStep < to) break
                val slice = trimmedTurns.filter { it.step in from..to }
                if (slice.isEmpty()) break
                newChapters += ChapterRecord(
                    fromStep = from,
                    toStep = to,
                    year = slice.first().year,
                    month = slice.first().month,
                    text = buildChapterLine(slice),
                )
            }

            return copy(
                recent = (recent + clean).takeLast(RECENT_TURNS),
                turns = trimmedTurns,
                chapters = newChapters,
            )
        }

        /** 攒够了吗（旧版接口，已迁移到 appendTurn 时无需再调模型）。 */
        fun shouldCompress(): Boolean = turns.isEmpty() &&
            recent.size > RECENT_TURNS - 1 &&
            recent.size >= COMPRESS_EVERY

        fun batchToCompress(): List<String> = recent.take(COMPRESS_BATCH)

        fun afterCompress(turn: Int, summary: String, facts: List<String>): State {
            if (summary.isBlank()) return this
            val rest = recent.drop(COMPRESS_BATCH)
            val entry = Entry(
                fromTurn = compressedThroughTurn + 1,
                toTurn = turn,
                summary = summary,
                keyFacts = facts,
            )
            return copy(
                recent = rest,
                compressed = (compressed + entry).takeLast(MAX_COMPRESSED),
                compressedThroughTurn = turn,
            )
        }
    }

    const val MAX_COMPRESSED = 12

    /** 确定性提取一行要点（优先使用模型返回的 `memory`，否则从正文首句截取 ≤46 字）。 */
    fun summarizeEvent(narration: String, memoryLine: String = ""): String {
        val m = memoryLine.replace(Regex("\\s+"), " ").trim()
        if (m.isNotEmpty()) return m.take(56)
        val first = narration.replace(Regex("\\s+"), " ").trim()
            .split('。', '！', '？', '\n')
            .firstOrNull { it.isNotBlank() } ?: narration
        return first.trim().take(46)
    }

    private fun lineOf(t: TurnRecord): String {
        val ym = if (t.year > 0) "第${t.year}年${t.month}月" else ""
        return listOf(ym, t.input.take(20), t.event.take(46))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    private fun buildChapterLine(rows: List<TurnRecord>): String {
        val parts = rows.chunked(5).mapNotNull { seg ->
            if (seg.isEmpty()) return@mapNotNull null
            val key = seg.firstOrNull { it.battleSummary.isNotBlank() } ?: seg.last()
            listOf(key.input.take(12), key.event.take(22))
                .filter { it.isNotBlank() }
                .joinToString("→")
        }
        return parts.joinToString("；").take(260)
    }

    /**
     * 拼成注入提示词的记忆段：
     * - 优先走新版 3 层结构（阶段纪要 → 旧事一行摘要 → 最近 2 回合全文）
     * - 若只有旧存档 `compressed` / `recent`，则回退到旧结构。
     */
    /**
     * 缓存友好前情前缀（只追加、极少回改）：阶段纪要 + 未归档的旧事一行摘要。
     * 置于 user 消息最前、角色底档之后，可最大化命中服务端 KV Cache。
     */
    fun stablePrefixSection(mem: State): String {
        if (mem.turns.isEmpty()) {
            if (mem.compressed.isEmpty()) return ""
            return buildString {
                appendLine("【往事】")
                for (e in mem.compressed) {
                    appendLine("· 第 ${e.fromTurn}–${e.toTurn} 回合：${e.summary}")
                    if (e.keyFacts.isNotEmpty()) {
                        appendLine("  要紧的：${e.keyFacts.joinToString("；")}")
                    }
                }
            }.trim()
        }
        return buildString {
            if (mem.chapters.isNotEmpty()) {
                appendLine("【阶段纪要 · 每 30 回合一条（只作前情，勿复述细节）】")
                for (c in mem.chapters) {
                    val ym = if (c.year > 0) "（第${c.year}年${c.month}月起）" else ""
                    appendLine("· 第 ${c.fromStep}–${c.toStep} 回合$ym：${c.text}")
                }
                appendLine()
            }
            val split = (mem.turns.size - AI_FULL_TURNS).coerceAtLeast(0)
            val coveredTo = mem.chapters.maxOfOrNull { it.toStep } ?: 0
            val older = mem.turns.take(split).filter { it.step > coveredTo }
            if (older.isNotEmpty()) {
                appendLine("【旧事摘要 · 每回合一行要点（只作前情，勿重演）】")
                for (t in older) {
                    val l = lineOf(t)
                    if (l.isNotBlank()) appendLine("· $l")
                }
            }
        }.trim()
    }

    /** 每回合滚动变化的近况全文（放在 user 消息易变尾部，不破坏前半段前缀缓存）。 */
    fun volatileRecentSection(mem: State): String {
        if (mem.turns.isEmpty()) {
            if (mem.recent.isEmpty()) return ""
            return buildString {
                appendLine("【近况】（最近 ${mem.recent.size} 回合发生的事，逐字记录）")
                mem.recent.forEach { t -> appendLine("· ${t.replace("\n", " ").take(400)}") }
            }.trim()
        }
        val split = (mem.turns.size - AI_FULL_TURNS).coerceAtLeast(0)
        val recent = mem.turns.drop(split).filter { it.narration.isNotBlank() }
        if (recent.isEmpty()) return ""
        return buildString {
            appendLine("【最近 ${recent.size} 回合全文（必须从最后一回合落点往下写）】")
            for (t in recent) {
                val head = buildString {
                    append("第${t.step}回合")
                    if (t.year > 0) append(" · 第${t.year}年${t.month}月")
                    if (t.place.isNotBlank()) append(" · ${t.place}")
                }
                appendLine(head)
                if (t.input.isNotBlank()) appendLine("〔你〕${t.input}")
                appendLine(t.narration)
                appendLine()
            }
        }.trim()
    }

    fun promptSection(mem: State): String {
        if (mem.turns.isEmpty()) {
            return legacyPromptSection(mem)
        }
        return listOf(stablePrefixSection(mem), volatileRecentSection(mem))
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
    }

    /**
     * 续写锚点（防回弹）：放到用户消息末尾，把上一回合末尾 300 字与当前落点钉死。
     */
    fun continuityAnchor(state: RunState): String {
        val mem = state.memory
        val lastText = mem.turns.lastOrNull { it.narration.isNotBlank() }?.narration
            ?: mem.recent.lastOrNull { it.isNotBlank() }
            ?: return ""
        val clean = lastText.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""
        val tail = if (clean.length > 300) clean.takeLast(300) else clean
        val place = state.currentPlace.ifBlank { state.region.name }
        val step = mem.turns.lastOrNull()?.step ?: state.turn
        return buildString {
            appendLine("【续写锚点 · 必须承接（防回弹）】")
            appendLine("上一回合（第${step}回合）最后写到：「$tail」")
            appendLine("当前落点：$place · ${state.dateLabel()}")
            append("本回合第一段必须紧接此处往下写：不得重演已经发生的对话/动作/场景，不得时间回退，不得无故切回已离开之地。")
        }
    }

    private fun legacyPromptSection(mem: State): String {
        if (mem.compressed.isEmpty() && mem.recent.isEmpty()) return ""
        return buildString {
            appendLine("【往事】")
            if (mem.compressed.isEmpty()) {
                appendLine("（这是开局，没有更早的事）")
            } else {
                for (e in mem.compressed) {
                    appendLine("· 第 ${e.fromTurn}–${e.toTurn} 回合：${e.summary}")
                    if (e.keyFacts.isNotEmpty()) {
                        appendLine("  要紧的：${e.keyFacts.joinToString("；")}")
                    }
                }
            }
            if (mem.recent.isNotEmpty()) {
                appendLine()
                appendLine("【近况】（最近 ${mem.recent.size} 回合发生的事，逐字记录）")
                mem.recent.forEachIndexed { i, t ->
                    appendLine("· ${t.replace("\n", " ").take(400)}")
                    if (i == mem.recent.lastIndex) appendLine()
                }
            }
            append("承接上面的事继续写，不要重述、不要自相矛盾。")
        }
    }

    /** 旧版压缩提示词（保留兼容）。 */
    fun compressPrompt(batch: List<String>, keyEventHint: String): String = buildString {
        appendLine("下面是一位修士最近几回合的经历原文。请把它压成一段 300–500 字的记忆摘要，")
        appendLine("供日后回顾时使用。")
        appendLine()
        appendLine("要求：")
        appendLine("- 按时间顺序，保留因果，不写成感想")
        appendLine("- **硬事实一个都不能丢**：人名、地名、欠债、承诺、恩怨、拿到或失去的东西")
        appendLine("- 不写评价、不写抒情、不用感叹号")
        appendLine("- 另起一行，用「要紧的：」开头，把硬事实列成一行，用「；」分隔")
        appendLine()
        if (keyEventHint.isNotBlank()) {
            appendLine("这段时间里的关键事件：$keyEventHint")
            appendLine()
        }
        appendLine("原文：")
        batch.forEachIndexed { i, t -> appendLine("[${i + 1}] $t") }
        append("只输出摘要与「要紧的：」那一行，不要别的话。")
    }

    /** 从压缩结果里拆出摘要与硬事实。 */
    fun parseCompression(raw: String): Pair<String, List<String>> {
        val text = raw.trim()
        val marker = "要紧的："
        val idx = text.indexOf(marker)
        if (idx < 0) return text to emptyList()
        val summary = text.substring(0, idx).trim()
        val facts = text.substring(idx + marker.length)
            .split("；", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return summary to facts
    }
}
