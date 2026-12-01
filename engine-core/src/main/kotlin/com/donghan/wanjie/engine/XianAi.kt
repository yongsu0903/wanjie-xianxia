package com.donghan.wanjie.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 剧情生成 —— 接 OpenAI 兼容的 `/chat/completions`。
 *
 * ## 与三国那条线保持同一套口径
 *
 * - 玩家**自己在设置里**填 baseUrl / apiKey / model，密钥不进包
 * - 默认 `https://api.deepseek.com`
 * - 只发「静态规则 + 本回合变量」两条消息
 *
 * ## 三条硬规矩
 *
 * 1. **数据权威在引擎**。模型只负责把已发生的事写成文字，
 *    不得改动任何数值；提示词里写死了这条。
 * 2. **失败必须可回退**。返回 [Result.failure]，调用方用本地模板兜底 ——
 *    「模型没接上」不该让玩家玩不下去。
 * 3. **不重试**。一次行动只调一次；重试会让玩家等两倍时间，
 *    而且可能拿到两段互相矛盾的剧情。
 */
object XianAi {

    /** 玩家配置。默认指向 DeepSeek，与三国那条线一致。 */
    data class Config(
        val baseUrl: String = DEFAULT_BASE,
        val apiKey: String = "",
        val model: String = DEFAULT_MODEL,
        val temperature: Double = 0.85,
        val timeoutMs: Int = 45_000,
        val narrativeLength: String = WritingStyles.DEFAULT_LENGTH_ID,
        val writingStyle: String = WritingStyles.DEFAULT_ID,
        /** 是否为 system 消息附加显式 cache_control（适配 OpenRouter / Claude 中转站）。 */
        val enableCacheControl: Boolean = false,
        /** 粘性路由标识（传局号 gameId），帮助支持会话亲和的中转站把同局固定落到同一上游渠道。 */
        val sessionUser: String = "",
    ) {
        val ready: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()

        /**
         * 拼出完整的 chat/completions 地址。
         *
         * **照三国那条线的口径**：直接 `base + "/chat/completions"`，不替用户补 `/v1`。
         * 理由：DeepSeek 的地址就是 `https://api.deepseek.com/chat/completions`，
         * 而 OpenAI 的 baseUrl 通常已经带 `/v1`。自作聪明补 `/v1` 会把后者拼成
         * `/v1/v1/chat/completions`。
         */
        fun endpoint(): String {
            val b = baseUrl.trim().trimEnd('/')
            return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
        }
    }

    const val DEFAULT_BASE = "https://api.deepseek.com"

    /**
     * 模型预设。照三国的口径：给三个常用档 + 自定义。
     *
     * 不列「所有厂商的官方模型」—— 那些名字变化很快，写死一张表半年就过期。
     * 真正通用的是「服务商地址 + 模型名」两个自由字段，
     * 预设只是把最常见的三种摆出来省一次输入。
     */
    /**
     * 一家服务商。
     *
     * ⚠ 端点路径与模型名都有时效性：厂商改名、换路径、下架模型是常事。
     * 所以这里给的是**起点**，不是权威 —— 设置页的地址与模型名始终可编辑。
     */
    data class Provider(
        val id: String,
        val name: String,
        val baseUrl: String,
        val note: String,
        /** 选这家时填进去的默认模型。 */
        val defaultModel: String,
        /** 需要外网才能连的（国内直连不通）。 */
        val needsVpn: Boolean = false,
    )

    val PROVIDERS = listOf(
        Provider("custom", "自定义 / 中转站", "", "任意 OpenAI 兼容接口 · 自己填地址与模型名", "deepseek-chat"),
        Provider("deepseek", "DeepSeek 官方", "https://api.deepseek.com", "api.deepseek.com", "deepseek-flash"),
        Provider(
            "dashscope", "阿里云百炼 · 通义", "https://dashscope.aliyuncs.com/compatible-mode/v1",
            "百炼兼容口", "qwen-plus",
        ),
        Provider("moonshot", "月之暗面 Kimi", "https://api.moonshot.cn/v1", "api.moonshot.cn", "moonshot-v1-8k"),
        Provider("zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "open.bigmodel.cn", "glm-4-flash"),
        Provider(
            "hunyuan", "腾讯混元", "https://api.hunyuan.cloud.tencent.com/v1",
            "api.hunyuan.cloud.tencent.com", "hunyuan-turbo",
        ),
        Provider(
            "volces", "字节 · 火山方舟（豆包）", "https://ark.cn-beijing.volces.com/api/v3",
            "方舟 · 模型名填接入点 ID", "doubao-pro-32k",
        ),
        Provider("minimax", "MiniMax", "https://api.minimax.chat/v1", "OpenAI 兼容", "abab6.5s-chat"),
        Provider(
            "siliconflow", "硅基流动 SiliconFlow", "https://api.siliconflow.cn/v1",
            "托管多家模型", "deepseek-ai/DeepSeek-V3",
        ),
        Provider(
            "openrouter", "OpenRouter（聚合）", "https://openrouter.ai/api/v1",
            "一个 key 走多家", "deepseek/deepseek-chat",
        ),
        Provider("xai", "xAI Grok", "https://api.x.ai/v1", "需外网", "grok-2-latest", needsVpn = true),
        Provider(
            "openai", "OpenAI", "https://api.openai.com/v1",
            "需外网", "gpt-4o-mini", needsVpn = true,
        ),
    )

    /** 按 baseUrl 认回是哪一家（认不出就当自定义）。 */
    fun providerOf(baseUrl: String): Provider {
        val b = baseUrl.trim().trimEnd('/')
        return PROVIDERS.firstOrNull { it.baseUrl.isNotEmpty() && it.baseUrl.trimEnd('/') == b }
            ?: PROVIDERS.first()
    }

    data class ModelPreset(val id: String, val label: String, val note: String)

    val MODEL_PRESETS = listOf(
        ModelPreset("deepseek-flash", "deepseek-flash", "默认 · 快、便宜"),
        ModelPreset("deepseek-chat", "deepseek-chat", "均衡"),
        ModelPreset("deepseek-reasoner", "deepseek-reasoner", "强推理 · 慢且贵"),
    )
    const val DEFAULT_MODEL = "deepseek-flash"

    const val LENGTH_SHORT = "low"
    const val LENGTH_STANDARD = "mid"
    const val LENGTH_LONG = "high"

    /** 篇幅档位对应的字数引导（与 WritingStyles 三档对齐：400-700 / 700-1200 / 1200-2000）。 */
    fun lengthGuidance(length: String): String {
        val p = WritingStyles.lengthById(length)
        return "${p.min}–${p.max} 字"
    }

    /**
     * 解析一条 OpenAI SSE `data: ...` 行，取出增量正文（兼容 `delta.content` 与兜底完整块）。
     */
    fun parseStreamDelta(dataLine: String): String? {
        val payload = dataLine.trim().removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        parseUsageCacheStats(payload)?.let { lastCacheStats = it }
        return runCatching {
            val root = json.parseToJsonElement(payload).jsonObject
            val first = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
            val delta = first["delta"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            if (!delta.isNullOrEmpty()) return delta
            first["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    /**
     * 流式调用 `/chat/completions`（原生 `HttpURLConnection` SSE，零外部依赖）。
     * 每次收到文本片段会回调 [onDelta]（调用方自行切回 UI 线程）。
     */
    fun replyStream(
        cfg: Config,
        system: String,
        user: String,
        onDelta: (String) -> Unit,
    ): Result<String> {
        if (cfg.apiKey.isBlank()) {
            return Result.failure(XianAiException("未配置密钥：长按「档」格填写"))
        }
        if (cfg.baseUrl.isBlank()) return Result.failure(XianAiException("未配置服务地址"))

        val body = buildJsonObject {
            put("model", JsonPrimitive(cfg.model))
            if (!isReasoningModel(cfg.model)) {
                put("temperature", JsonPrimitive(cfg.temperature))
            }
            put("max_tokens", JsonPrimitive(maxTokensFor(cfg)))
            put("stream", JsonPrimitive(true))
            if (cfg.sessionUser.isNotBlank()) {
                put("user", JsonPrimitive(cfg.sessionUser))
            }
            put("messages", buildJsonArray {
                add(systemMsg(cfg, system))
                add(msg("user", user))
            })
        }.toString()

        return try {
            val conn = (URL(cfg.endpoint()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = cfg.timeoutMs
                readTimeout = cfg.timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                    return Result.failure(XianAiException(friendlyHttpError(code, err)))
                }
                val contentType = conn.contentType.orEmpty().lowercase()
                val full = StringBuilder()
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    if (!contentType.contains("text/event-stream")) {
                        val raw = reader.readText()
                        // 部分中转站忽略 stream=true 直接回整段 JSON，这里兼容两种格式
                        if (raw.trimStart().startsWith("{")) {
                            val whole = parseContent(raw)
                            if (whole.isNotBlank()) {
                                full.append(whole)
                                onDelta(whole)
                            }
                        } else {
                            raw.lineSequence().forEach { line ->
                                if (line.startsWith("data:")) {
                                    parseStreamDelta(line)?.let { d ->
                                        full.append(d)
                                        onDelta(d)
                                    }
                                }
                            }
                        }
                    } else {
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (!line.startsWith("data:")) continue
                            val delta = parseStreamDelta(line) ?: continue
                            full.append(delta)
                            onDelta(delta)
                        }
                    }
                }
                val text = full.toString().trim()
                if (text.isBlank()) {
                    Result.failure(XianAiException("服务商返回了空内容"))
                } else {
                    Result.success(text)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(XianAiException("流式请求失败：${e.message ?: e.toString()}"))
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 带中文说明的失败。界面直接显示 message。 */
    class XianAiException(message: String) : Exception(message)

    /** 最近一次 API 响应的上下文缓存命中统计（兼容 DeepSeek / OpenAI / New-API / Anthropic）。 */
    data class CacheStats(
        val promptTokens: Int = 0,
        val cachedTokens: Int = 0,
    ) {
        val hitRatePct: Int
            get() = if (promptTokens <= 0) 0 else Math.round(cachedTokens * 100.0 / promptTokens).toInt().coerceIn(0, 100)
    }

    @Volatile
    var lastCacheStats: CacheStats? = null
        private set

    /** 从任意 OpenAI 兼容响应（含流式末尾 usage 块）中解析缓存命中数。 */
    fun parseUsageCacheStats(raw: String): CacheStats? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        val usage = root["usage"]?.jsonObject ?: return null
        val prompt = usage["prompt_tokens"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: usage["input_tokens"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: 0
        val hit = usage["prompt_cache_hit_tokens"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: usage["prompt_tokens_details"]?.jsonObject?.get("cached_tokens")?.jsonPrimitive?.content?.toIntOrNull()
            ?: usage["cache_read_input_tokens"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: 0
        if (prompt <= 0 && hit <= 0) null else CacheStats(promptTokens = prompt, cachedTokens = hit)
    }.getOrNull()

    /** 是否应启用显式 cache_control（手动开启，或检测到 OpenRouter/Claude）。 */
    fun shouldUseCacheControl(cfg: Config): Boolean {
        if (cfg.enableCacheControl) return true
        val m = cfg.model.lowercase()
        val u = cfg.baseUrl.lowercase()
        return m.contains("claude") || (u.contains("openrouter.ai") && (m.contains("claude") || m.contains("gemini")))
    }

    /** max_tokens 阶梯：先按默认量要，被服务商嫌大就降额重试。 */
    private val MAX_TOKENS_LADDER = listOf(8192, 4096, 2048)
    private const val MAX_TOKENS_DEFAULT = 12288

    /** 识别思考型推理模型（此类模型通常不支持或忽略 temperature，且需要更高的 token 预算）。 */
    fun isReasoningModel(model: String): Boolean {
        val m = model.lowercase()
        return m.contains("reasoner") || m.contains("deepseek-r1") ||
            Regex("""(^|[/\-_])o[134]($|[\-_])""").containsMatchIn(m)
    }

    /** 按篇幅档位与模型类型动态计算 max_tokens，降低中转站拒单率与首字延迟。 */
    fun maxTokensFor(cfg: Config): Int {
        if (isReasoningModel(cfg.model)) return 8192
        return when (WritingStyles.lengthById(cfg.narrativeLength).id) {
            "low" -> 2048
            "mid" -> 3500
            else -> 5000
        }
    }

    private val RE_MAX_TOKENS =
        Regex("max_tokens|max_completion_tokens|too large|exceed", RegexOption.IGNORE_CASE)

    /**
     * 调一次模型，返回正文。
     *
     * 阻塞调用 —— 调用方负责放到后台线程。
     */
    fun reply(cfg: Config, system: String, user: String): Result<String> {
        if (cfg.apiKey.isBlank()) {
            return Result.failure(XianAiException("未配置密钥：长按「档」格填写"))
        }
        if (cfg.baseUrl.isBlank()) return Result.failure(XianAiException("未配置服务地址"))

        var budget = maxTokensFor(cfg)
        var attempt = 0
        var lastError = "请求失败"
        while (attempt < 4) {
            attempt++
            val out = sendOnce(cfg, system, user, budget)
            out.content?.let { return Result.success(it) }
            lastError = out.error ?: "请求失败"

            // 服务商嫌 max_tokens 太大 —— 沿阶梯降额再试一次。
            // 不同服务商上限差很多，写死一个值总有人撞墙。
            if (out.code == 400 && RE_MAX_TOKENS.containsMatchIn(lastError)) {
                val next = MAX_TOKENS_LADDER.firstOrNull { it < budget }
                if (next != null) {
                    budget = next
                    continue
                }
            }
            return Result.failure(XianAiException(lastError))
        }
        return Result.failure(XianAiException(lastError))
    }

    private class Out(val content: String?, val error: String?, val code: Int = 0)

    private fun sendOnce(cfg: Config, system: String, user: String, maxTokens: Int): Out {
        val body = buildJsonObject {
            put("model", JsonPrimitive(cfg.model))
            if (!isReasoningModel(cfg.model)) {
                put("temperature", JsonPrimitive(cfg.temperature))
            }
            put("max_tokens", JsonPrimitive(maxTokens))
            put("stream", JsonPrimitive(false))
            if (cfg.sessionUser.isNotBlank()) {
                put("user", JsonPrimitive(cfg.sessionUser))
            }
            put("messages", buildJsonArray {
                add(systemMsg(cfg, system))
                add(msg("user", user))
            })
        }.toString()

        val pair: Pair<Int, String> = try {
            val conn = (URL(cfg.endpoint()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = cfg.timeoutMs
                readTimeout = cfg.timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val c = conn.responseCode
                val stream = if (c in 200..299) conn.inputStream else conn.errorStream
                c to stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            return Out(null, "请求失败：${e.message ?: e.toString()}（网络被拒或超时）")
        }

        val (code, text) = pair
        if (code !in 200..299) return Out(null, friendlyHttpError(code, text), code)

        val content = try {
            parseContent(text)
        } catch (e: Exception) {
            return Out(null, "无法解析服务商响应", code)
        }
        if (content.isBlank()) {
            // 三国那条线踩过的：有的服务商回 200 但内容是空的
            return Out(null, "服务商返回了空内容（可能被截断或被内容策略拦截）", code)
        }
        return Out(content.trim(), null, code)
    }

    /** HTTP 错误 → 玩家看得懂的一句话。分类照三国。 */
    private fun friendlyHttpError(code: Int, text: String): String = when (code) {
        401, 403 -> "密钥无效或受限（HTTP $code）——检查设置里的 apiKey"
        402 -> "余额不足（HTTP 402）——到服务商充值"
        429 -> "请求过于频繁（HTTP 429）——稍后再试"
        in 500..599 -> "服务商故障（HTTP $code）——稍后再试"
        else -> "服务商返回 HTTP $code：${text.take(160)}"
    }

    /**
     * 验 Key。**只把 401/403 判为无效**，网络不通按「未判定」处理 ——
     * 这是三国的口径：连不上不等于 key 错，别让玩家白改半天。
     */
    fun verify(cfg: Config): Pair<Boolean, String> {
        if (cfg.apiKey.isBlank()) return false to "还没填密钥"
        val body = buildJsonObject {
            put("model", JsonPrimitive(cfg.model))
            put("max_tokens", JsonPrimitive(8))
            put("temperature", JsonPrimitive(0))
            put("stream", JsonPrimitive(false))
            put("messages", buildJsonArray { add(msg("user", "回复两个字：可用")) })
        }.toString()
        return try {
            val conn = (URL(cfg.endpoint()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                when {
                    code == 401 || code == 403 -> false to "密钥无效或受限（HTTP $code）"
                    code in 200..299 -> true to "可用"
                    else -> true to "服务商返回 HTTP $code（未判定为密钥无效）"
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            true to "网络未通：${e.message ?: e.toString()}"
        }
    }

    /** 从 OpenAI 兼容的返回里取 `choices[0].message.content`。 */
    fun parseContent(raw: String): String {
        parseUsageCacheStats(raw)?.let { lastCacheStats = it }
        val root = json.parseToJsonElement(raw).jsonObject
        val choices: JsonArray = root["choices"]?.jsonArray ?: return ""
        val first: JsonObject = choices.firstOrNull()?.jsonObject ?: return ""
        val message = first["message"]?.jsonObject ?: return ""
        return message["content"]?.jsonPrimitive?.contentOrNull ?: ""
    }

    private fun msg(role: String, content: String) = buildJsonObject {
        put("role", JsonPrimitive(role))
        put("content", JsonPrimitive(content))
    }

    private fun systemMsg(cfg: Config, content: String): JsonObject {
        if (!shouldUseCacheControl(cfg)) return msg("system", content)
        return buildJsonObject {
            put("role", JsonPrimitive("system"))
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", JsonPrimitive("text"))
                    put("text", JsonPrimitive(content))
                    put("cache_control", buildJsonObject { put("type", JsonPrimitive("ephemeral")) })
                })
            })
        }
    }

    // ── 提示词 ────────────────────────────────────────────────────

    /**
     * 静态规则。**这段每次请求都一样**，服务商的 prompt 缓存能直接命中。
     */
    fun systemPrompt(
        narrativeLength: String = WritingStyles.DEFAULT_LENGTH_ID,
        writingStyle: String = WritingStyles.DEFAULT_ID,
    ): String {
        val styleBlock = WritingStyles.blockLines(writingStyle, narrativeLength).joinToString("\n")
        return """
你是《万界模拟器·修仙》的叙事者。玩家扮演一名刚踏入修行路的修士。

$styleBlock

写作要求：
- 用第二人称「你」，简体中文，不写标题、不写编号、不分点。
- 只写**已经发生的事**。不要替玩家做新决定，不要预测下一回合。
- 不要出现任何数值（修为、寿元、灵石、境界层数）。数值由系统显示，你只写感受与景象。
- 如果这次行动触发了突破、奇遇、拾得物品、结识人物或坐化，要把它写成这段文字里的**重点**，
  但仍然不要报数字。
- 不要使用「系统提示」「您」这类词。不要提及你是 AI。

世界观：灵气可养人也可杀人；修行要花时间，时间从寿元里扣；境界是一道道门槛。
""".trimIndent()
    }

    /**
     * 本回合的变量。只放**这一回合真正变化的东西**，不把整个存档塞进去 ——
     * 上下文越长越贵，而模型并不需要全部状态。
     */
    fun actPrompt(
        before: RunState,
        after: RunState,
        lines: List<ChronicleEntry>,
        actionLabel: String,
        lore: String = "",
        writingStyle: String = WritingStyles.DEFAULT_ID,
    ): String {
        val facts = mutableListOf<String>()
        facts += "行动：$actionLabel"
        facts += "地点：${after.region.name}（${after.region.desc}）"
        facts += "当前境界：${after.realmName}"
        facts += "身份：${after.name}，${after.origin?.label ?: "来历不明"}，${after.path?.label ?: "散修"}，" +
            "${CharacterGen.GRADE_NAMES.getOrElse(after.rootGrade) { "凡体" }} ${after.rootAttribute}"

        val days = after.elapsedDays - before.elapsedDays
        if (days != 0) facts += "过去了 ${if (days > 0) days else -days} 天"
        if (after.tier > before.tier) {
            facts += "**突破了**，从${RealmCatalog.nameOf(before.tier)}到${RealmCatalog.nameOf(after.tier)}"
        }
        if (after.spiritStones != before.spiritStones) {
            facts += "灵石${if (after.spiritStones > before.spiritStones) "增加" else "减少"}"
        }
        if (after.items != before.items) {
            val gained = after.items.filter { a -> before.countOf(a.id) < a.count }.map { a ->
                ContentCatalog.itemOf(a.id)?.name ?: a.id
            }
            if (gained.isNotEmpty()) facts += "拾得：${gained.joinToString("、")}"
        }
        if (after.relations != before.relations) {
            val met = after.relations.filter { r -> before.affinityOf(r.npcId) == null }
                .mapNotNull { ContentCatalog.npcOf(it.npcId)?.let { n -> "${n.name}（${n.role}）" } }
            if (met.isNotEmpty()) facts += "结识：${met.joinToString("、")}"
        }
        if (after.dead && !before.dead) facts += "**寿元耗尽，坐化了**"

        val engineText = lines
            .filterNot { it.text.startsWith("⏳") }
            .joinToString(" / ") { it.text }

        return buildString {
            // 缓存稳定前缀：固定角色底档 + 只追加的阶段纪要与旧事摘要
            appendLine("【角色】${after.name}，${after.origin?.label ?: "来历不明"}，${after.path?.label ?: "散修"}，" +
                "${CharacterGen.GRADE_NAMES.getOrElse(after.rootGrade) { "凡体" }} ${after.rootAttribute}")
            val stableMem = NarrativeMemory.stablePrefixSection(before.memory)
            if (stableMem.isNotEmpty()) {
                appendLine()
                appendLine(stableMem)
            }
            val recentMem = NarrativeMemory.volatileRecentSection(before.memory)
            if (recentMem.isNotEmpty()) {
                appendLine()
                appendLine(recentMem)
            }
            appendLine()
            appendLine("本回合发生的事（事实依据，必须全部覆盖）：")
            for (f in facts) appendLine("- $f")
            after.nemesis?.takeIf { !it.dead }?.let { nem ->
                appendLine("- 宿敌动向：${nem.name}（${nem.title}，${RealmCatalog.nameOf(nem.tier)}）")
            }
            appendLine()
            appendLine("引擎给出的原始记述（只作为事实参考，不要照抄措辞）：")
            appendLine(engineText)
            if (lore.isNotBlank()) {
                appendLine()
                appendLine("【与此地此境相关的背景设定】（只作语境约束，勿照抄）")
                appendLine(lore)
            }
            val anchor = NarrativeMemory.continuityAnchor(before)
            if (anchor.isNotEmpty()) {
                appendLine()
                appendLine(anchor)
            }
            appendLine()
            appendLine(WritingStyles.tailReminder(writingStyle))
            append("请把这个回合写成一段剧情。")
        }
    }
}
