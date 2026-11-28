package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable

/**
 * 地点 —— AI 编出来的地名，要能存住、能复用。
 *
 * ## 要解决的是什么
 *
 * 模型会随手写「你到了黑风坳」「坳口有棵老槐树」。这些地名好听，
 * 但**引擎里不存在**：存档里还是「青牛村」，下一回合模型自己也可能忘掉，
 * 玩家想「回黑风坳」也没法说出口。
 *
 * 所以要有两层地名：
 *
 * ```
 * regionId    六个州域之一 —— 管机制（灵机倍率、坊市收入、迁居路费）
 * place       州域里的具体地点 —— 管叙事，由 AI 取，引擎存
 * ```
 *
 * 州域**不能**由模型改：那是数值的一部分（`ContentCatalog.REGIONS`）。
 * 模型只能在州域**内部**命名地点，跨州域要玩家自己走（面板上的「前往」）。
 *
 * ## 引擎的审核
 *
 * 模型给的地名一律过 [sanitize]：去空白、限长、去标点。
 * 不合规的一律丢弃 —— 宁可这回合没有地名，也不要往存档里塞垃圾。
 */
@Serializable
data class Place(
    /** 地名本身，如「黑风坳」。 */
    val name: String,
    /** 所属州域 id。 */
    val regionId: String,
    /** 一句话描述（模型给的，可空）。 */
    val note: String = "",
    /** 第一次到达的回合。 */
    val firstTurn: Int = 0,
    /** 到过几次。 */
    val visits: Int = 1,
)

object Places {

    /** 地名长度上限（汉字）。超过基本是模型写成了句子。 */
    const val MAX_NAME_LEN = 8

    /** 最多记住多少个地方（再多也没意义，且会撑大存档）。 */
    const val MAX_PLACES = 60

    /**
     * 清洗模型给的地名。
     *
     * @return 合规的地名；不合规返回 null
     */
    fun sanitize(raw: String?): String? {
        if (raw == null) return null
        val t = raw.trim()
            .replace(Regex("[\\s\\u3000]+"), "")
            .replace(Regex("[，。、；：！？·…—\"'（）()《》<>]"), "")
        if (t.isEmpty()) return null
        if (t.length > MAX_NAME_LEN) return null
        // 纯数字/纯符号不算地名
        if (t.none { it in '一'..'鿿' }) return null
        return t
    }

    /**
     * 到达一个地方。
     *
     * 已存在就加一次到访次数、保留首次描述；不存在就新建。
     */
    fun arrive(
        places: List<Place>,
        name: String,
        regionId: String,
        note: String,
        turn: Int,
    ): List<Place> {
        val idx = places.indexOfFirst { it.name == name && it.regionId == regionId }
        return if (idx >= 0) {
            val old = places[idx]
            places.toMutableList().apply {
                this[idx] = old.copy(visits = old.visits + 1)
            }
        } else {
            // 超上限时丢掉最久没去的那个
            val trimmed = if (places.size >= MAX_PLACES) {
                places.sortedBy { it.visits * 1000 - it.firstTurn }
                    .drop(places.size - MAX_PLACES + 1)
                    .sortedBy { it.firstTurn }
                    .let { kept -> places.filter { p -> kept.any { it.name == p.name && it.regionId == p.regionId } } }
            } else {
                places
            }
            trimmed + Place(name, regionId, note, turn)
        }
    }

    /** 当前州域里已知的地点（供提示词复用，防止模型重复编新名）。 */
    fun knownInRegion(places: List<Place>, regionId: String, limit: Int = 12): List<Place> =
        places.filter { it.regionId == regionId }
            .sortedByDescending { it.visits }
            .take(limit)

    /** 拼进提示词的一段：当前在哪、附近还有什么地方去过。 */
    fun promptSection(
        places: List<Place>,
        currentPlace: String,
        regionId: String,
        regionName: String,
    ): String {
        val here = currentPlace.ifBlank { regionName }
        val known = knownInRegion(places, regionId)
            .filter { it.name != currentPlace }
            .take(8)
        if (known.isEmpty() && currentPlace.isBlank()) return ""
        return buildString {
            appendLine("【眼下的地点】$here（属$regionName）")
            if (known.isNotEmpty()) {
                appendLine("【这一带你去过的地方】${known.joinToString("、") { it.name }}")
                appendLine("—— 写这些地方时用同一个名字，不要另起新称。")
            }
        }
    }
}
