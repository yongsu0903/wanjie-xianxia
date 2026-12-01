package com.donghan.wanjie.engine

/**
 * 世界观检索 —— 26 万字怎么可能塞进提示词？只能按需取。
 *
 * ## 为什么不能整本塞
 *
 * 41 章近 30 万字，任何模型都不该整本塞。
 * 每回合真正相关的通常只有几节：当前所在地、当前境界、所属宗门、进行中的九州大事、正在做的事。
 *
 * ## 怎么选
 *
 * 双路关键词加权（零外部依赖、可解释、可断言）：
 * - **结构化锚点**（州域 / 境界 / 宗门 / 九州大事 / 宿敌）：命中章名或小节标题时给予更高权重，避免被通用词淹没；
 * - **自由行动词**：按 2 字以上片段与 2 字滑窗匹配，捕捉玩家本回合的具体意图。
 */
object Lore {

    /** 一节设定。 */
    data class Section(
        val chapter: String,
        val title: String,
        val body: String,
    ) {
        /** 供打分用的全文。 */
        val searchable: String get() = chapter + " " + title + " " + body
    }

    /** 解析打包后的文本（`#!章名` / `##!小节` / 正文）。 */
    fun parse(raw: String): List<Section> {
        val out = mutableListOf<Section>()
        var chapter = ""
        var title = ""
        val buf = StringBuilder()

        fun flush() {
            if (title.isNotEmpty()) {
                out += Section(chapter, title, buf.toString().trim())
            }
            buf.setLength(0)
        }

        for (line in raw.lineSequence()) {
            when {
                line.startsWith("#!") -> {
                    flush()
                    chapter = line.substring(2).trim()
                    title = ""
                }
                line.startsWith("##!") -> {
                    flush()
                    title = line.substring(3).trim()
                }
                else -> buf.append(line).append('\n')
            }
        }
        flush()
        return out
    }

    /**
     * 挑出与当前处境最相关的几节（基础入口，保留兼容既有调用与单测）。
     *
     * @param query 由调用方拼的检索词：所在地、境界、这一回合的行动
     * @param budget 总字数上限（按汉字数，不含空白）
     */
    fun retrieve(
        sections: List<Section>,
        query: String,
        budget: Int = 2500,
        maxSections: Int = 5,
    ): String = retrieveWeighted(sections, anchors = emptyList(), query = query, budget = budget, maxSections = maxSections)

    /**
     * 基于 [RunState] 的结构化锚点检索：
     * 自动抽取州域、当前境界（含上三境 39–41 补卷）、所属宗门、正在开启的九州大事与宿敌锚点，
     * 配合玩家本回合自由输入词打分，避免高境或宗门设定被高频通用词挤掉。
     */
    fun retrieveForState(
        sections: List<Section>,
        state: RunState,
        action: String,
        budget: Int = 2500,
        maxSections: Int = 5,
    ): String {
        val anchors = buildList {
            add(state.region.name)
            add(RealmCatalog.nameOf(state.tier))
            state.sect?.let { add(it.name) }
            ContentCatalog.worldEventOf(state.activeWorldEvent)?.let { ev ->
                if (!state.worldEventDone) {
                    add(ev.name)
                    when (ev.id) {
                        "sect_tournament" -> add("宗门大比")
                        "auction" -> add("拍卖会")
                        "secret_realm" -> add("秘境")
                    }
                }
            }
            state.nemesis?.let { nem ->
                if (!nem.dead && (action.contains(nem.name) || action.contains("宿敌") || action.contains("大比"))) {
                    add("宿敌")
                }
            }
            if (state.equippedArtifact() != null && (action.contains("法宝") || action.contains("剑") || action.contains("炼器"))) {
                add("法宝")
            }
        }.filter { it.length >= 2 }.distinct()

        val query = listOf(state.region.name, state.region.desc, state.realmName, action)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return retrieveWeighted(sections, anchors = anchors, query = query, budget = budget, maxSections = maxSections)
    }

    /**
     * 双路加权检索核心。
     */
    fun retrieveWeighted(
        sections: List<Section>,
        anchors: List<String>,
        query: String,
        budget: Int = 2500,
        maxSections: Int = 5,
    ): String {
        if (sections.isEmpty() || (query.isBlank() && anchors.isEmpty())) return ""

        val cleanAnchors = anchors.map { it.trim() }.filter { it.length >= 2 }.distinct()
        val anchorSet = cleanAnchors.toSet()

        // 检索词切成 2 字以上的片段；单字噪声太大
        val terms = query
            .split(Regex("[\\s，。、；：！？,.;:!?]+"))
            .flatMap { part ->
                // 长词本身 + 按 2 字滑窗切出的片段，兼顾「黑风坳」与「黑风」
                if (part.length <= 4) listOf(part) else {
                    listOf(part) + (0..part.length - 2).map { part.substring(it, it + 2) }
                }
            }
            .filter { it.length >= 2 && it !in anchorSet }
            .distinct()

        if (terms.isEmpty() && cleanAnchors.isEmpty()) return ""

        val scored = sections.map { s ->
            var score = 0
            val hay = s.searchable

            // 1. 结构化锚点加权（章名/标题命中高权，正文最多计 4 次防长文刷分）
            for (a in cleanAnchors) {
                if (s.title.contains(a)) score += 6
                if (s.chapter.contains(a)) score += 5
                var idx = hay.indexOf(a)
                var hits = 0
                while (idx >= 0 && hits < 4) {
                    hits++
                    idx = hay.indexOf(a, idx + a.length)
                }
                score += hits * 2
            }

            // 2. 自由行动词打分
            for (t in terms) {
                if (s.title.contains(t)) score += 4
                if (s.chapter.contains(t)) score += 2
                var idx = hay.indexOf(t)
                var hits = 0
                while (idx >= 0 && hits < 6) {
                    hits++
                    idx = hay.indexOf(t, idx + t.length)
                }
                score += hits
            }
            s to score
        }

        val picked = scored
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(maxSections)

        if (picked.isEmpty()) return ""

        // 按预算截断：预算用完就停，宁可少给也不截半句
        val sb = StringBuilder()
        var used = 0
        for ((s, _) in picked) {
            val body = s.body.take(1200)
            val cost = body.count { !it.isWhitespace() } + s.title.length
            if (used + cost > budget && used > 0) break
            sb.append("【").append(s.chapter).append(" · ").append(s.title).append("】\n")
            sb.append(body).append('\n')
            used += cost
        }
        return sb.toString().trim()
    }
}
