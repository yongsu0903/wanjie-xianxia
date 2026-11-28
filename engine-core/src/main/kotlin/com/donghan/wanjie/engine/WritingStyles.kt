package com.donghan.wanjie.engine

/**
 * 修仙线叙事文风与篇幅体系（对齐三国模拟器三道保险：anchor 语感示例 + 文风自检 + 末尾尾钉）。
 */
object WritingStyles {

    data class Style(
        val id: String,
        val label: String,
        val desc: String,
        val text: String,
        val anchor: String,
    )

    data class LengthPreset(
        val id: String,
        val label: String,
        val min: Int,
        val max: Int,
        val note: String,
    )

    const val DEFAULT_ID = "xianshi"
    const val DEFAULT_LENGTH_ID = "high"

    val LENGTH_PRESETS = listOf(
        LengthPreset("low", "低档 400-700", 400, 700, "每回合 400~700 字：节奏轻快，适合快速推进修炼与游历"),
        LengthPreset("mid", "中档 700-1200", 700, 1200, "每回合 700~1200 字：交代周全，张弛有度"),
        LengthPreset("high", "高档 1200-2000", 1200, 2000, "每回合 1200~2000 字：默认档，仙途细节与交锋写得透"),
    )

    private val LEGACY_LENGTH_IDS = mapOf(
        "short" to "low",
        "standard" to "mid",
        "long" to "high",
    )

    fun lengthById(id: String?): LengthPreset {
        val key = LEGACY_LENGTH_IDS[id] ?: id
        return LENGTH_PRESETS.find { it.id == key } ?: LENGTH_PRESETS.first { it.id == DEFAULT_LENGTH_ID }
    }

    val LIST = listOf(
        Style(
            id = "xianshi",
            label = "苍茫仙史",
            desc = "陈寿式克制与天地灵气并重，重因果、寿元与道途取舍",
            text = "以苍茫仙史笔法叙事（克制冷峻而不失灵气）：多写灵脉枯荣、寿元消长、法器损益与人心幽微，不做廉价感叹与浮夸形容；句子偏短，分量落在取舍与代价上。",
            anchor = "灵脉渐枯，洞府外松影西斜。你看着玉简上余下的三年寿数，只把半瓶聚气丹收进袖中。",
        ),
        Style(
            id = "huaben",
            label = "话本演义",
            desc = "说书人口吻，「且说」「却说」起承，对话鲜明、节奏紧凑",
            text = "以传统仙侠话本演义笔法叙事：可用「且说」「正是」「好个不知死活」等说书过渡，对话密度高、冲突鲜明，人物一言一行见性情，读来如听先生醒木拍案。",
            anchor = "「道友既不肯让出灵草，那便手底下见真章！」话音未落，那散修袖中已飞出一道青芒。",
        ),
        Style(
            id = "baihua",
            label = "白话细描",
            desc = "现代白话密写心理与感官细节，灵气冷暖、药气、伤痛具象",
            text = "以现代白话小说笔法叙事：心理活动与五感细节密写，写清丹炉焦苦、剑锋寒气、经脉刺痛与呼吸节律；语句自然沉稳，不堆砌四字成语。",
            anchor = "炉底炭火暗了一寸，苦杏仁味混着焦糊扑面而来。你屏住气，指尖贴上烫得发颤的炉耳。",
        ),
        Style(
            id = "wenyan",
            label = "半文言古韵",
            desc = "短句为主、骈散相间，典雅简古而一读即懂",
            text = "以雅正半文言叙事：短句为主，骈散相间，用词典重有古风；避免生僻晦涩典故，须令读者一读即懂，清气自生。",
            anchor = "夜半风起，松涛如沸。你盘膝吐纳，引一缕清气入膻中，久之方定。",
        ),
        Style(
            id = "fangshi",
            label = "市井坊市",
            desc = "讨价还价、坊市烟火气，小人物在修仙界的精明与温存",
            text = "以市井世情笔法写修仙坊市：讨价还价、灵石成色、摊主眼色、丹铺人情与底层散修的算计和体面；以烟火气见修仙界的残酷与真味。",
            anchor = "摊主把那株十年灵草掂了又掂，眯眼笑道：「道友，这品相少说十二块下品灵石，少一块都不卖。」",
        ),
        Style(
            id = "chaofeng",
            label = "黑色嘲讽",
            desc = "冷眼看仙门体面与长生妄念，自嘲与反讽犀利而不油滑",
            text = "以黑色幽默与冷嘲笔法叙事：用冷静反讽拆穿名门正派的虚伪、长生客的算计与天劫的荒唐；讽刺锋利落在事上，不油滑、不失仙途底色。",
            anchor = "掌门口口声声「大道无私」，可库房里那几块中品灵石，倒是一块没分给外门弟子。",
        ),
        Style(
            id = "fengliu",
            label = "诗酒风流",
            desc = "清丽留白，一壶灵酒一首残诗，名士气度入仙途",
            text = "以诗酒风流笔调叙事：月下小酌、竹林品茗、残碑题诗、同道论剑；辞藻清丽而节制，情致点到即止，留白胜于铺陈。",
            anchor = "竹梢露滴进酒盏里。你举杯向空山一敬：「今日有酒，明日再问长生。」",
        ),
        Style(
            id = "jianxia",
            label = "快意剑侠",
            desc = "短句落刀、恩怨分明，出剑前的肃杀与收剑后的留白",
            text = "以快意剑侠笔法叙事：句子短、落笔狠，重交手前的气机牵引与一击定生死；对话少而利落，恩怨分明，出剑不拖泥带水。",
            anchor = "剑出半寸，风声先断。你没有再问他名姓，只等他先拔刀。",
        ),
    )

    fun byId(id: String?): Style =
        LIST.find { it.id == id } ?: LIST.first { it.id == DEFAULT_ID }

    fun blockLines(
        id: String?,
        lengthId: String? = DEFAULT_LENGTH_ID,
        withLength: Boolean = true,
    ): List<String> {
        val s = byId(id)
        val len = lengthById(lengthId)
        val head = listOf(
            "【文风（本局选定：${s.label}）】**本回合叙事必须整体呈现出这一文风** —— " +
                "句法、节奏、意象与对话腔调都要贴合这一路；换一种文风来读，必须一眼读得出差别。${s.text}",
            "- **文风锚点（照此语感落笔）**：${s.anchor}",
        )
        if (!withLength) {
            return head + listOf(
                "- **文风自检**：写完在心里回读一遍，若换成别的文风也毫无违和，则重写腔调与节奏（只改文风，不改事实与数值）。",
            )
        }
        return head + listOf(
            "- **篇幅（硬性）**：本回合剧情 **不少于 ${len.min} 字**，写到 ${len.min}~${len.max} 字之间为宜，**不得超过 ${len.max} 字**；" +
                "把场景、感官、动作、对话与因果落到实处，不写空转水字。",
            "- **文风自检**：写完在心里回读一遍，若换成别的文风也毫无违和，说明没写出「${s.label}」，须重写腔调与节奏。",
        )
    }

    fun tailReminder(id: String?): String {
        val s = byId(id)
        return "【文风·落笔前最后确认】本回合按「${s.label}」来写：${s.anchor}（只定文风与语感，不改引擎事实与 JSON 结构）"
    }
}
