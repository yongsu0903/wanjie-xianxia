package com.donghan.wanjie.engine

/**
 * 世界观检索 —— 26 万字怎么可能塞进提示词？只能按需取。
 *
 * ## 为什么不能整本塞
 *
 * 38 章 26 万字约 39 万 token，任何模型都装不下，就算装得下也不该花这个钱。
 * 每回合真正相关的通常只有几节：当前所在地、当前境界、正在做的事。
 *
 * ## 怎么选
 *
 * 按「关键词命中数」打分，取前若干节，总字数不超过 [budget]。
 * 这不是语义检索，是**关键词加权** —— 够用，且可解释、可断言、不花钱。
 * 真要语义检索得再加一个 embedding 服务，那是另一轮的事。
 *
 * ## 为什么不用 JSON
 *
 * 78 万字的 JSON 要全量解析才拿得到条目，启动就要几百毫秒和一份额外内存。
 * 用行分隔的纯文本，边读边切，取用哪节就只留哪节。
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
     * 挑出与当前处境最相关的几节。
     *
     * @param query 由调用方拼的检索词：所在地、境界、这一回合的行动
     * @param budget 总字数上限（按汉字数，不含空白）
     */
    fun retrieve(
        sections: List<Section>,
        query: String,
        budget: Int = 2500,
        maxSections: Int = 5,
    ): String {
        if (sections.isEmpty() || query.isBlank()) return ""

        // 检索词切成 2 字以上的片段；单字噪声太大
        val terms = query
            .split(Regex("[\\s，。、；：！？,.;:!?]+"))
            .flatMap { part ->
                // 长词本身 + 按 2 字滑窗切出的片段，兼顾「黑风坳」与「黑风」
                if (part.length <= 4) listOf(part) else {
                    listOf(part) + (0..part.length - 2).map { part.substring(it, it + 2) }
                }
            }
            .filter { it.length >= 2 }
            .distinct()

        if (terms.isEmpty()) return ""

        val scored = sections.map { s ->
            var score = 0
            val hay = s.searchable
            for (t in terms) {
                // 标题命中权重更高：标题就是一节的主题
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
