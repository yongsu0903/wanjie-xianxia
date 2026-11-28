package com.donghan.wanjie.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonElement

/**
 * JSON 读取的防护层。
 *
 * ## 为什么需要这一层
 *
 * 项目 CLAUDE.md 点名的坑：**`JsonNull` 在 kotlinx 里也是 `JsonPrimitive`**，
 * 它的 `.content` 返回字符串 `"null"`，而不是抛异常、也不是空。
 *
 * 于是下面这种写法会静默出错：
 *
 * ```kotlin
 * val name = obj["style_name"]!!.jsonPrimitive.content   // 显式 null 时得到 "null"（字符串！）
 * ```
 *
 * 存档一旦写入过显式 null（比如 `"title": null`），读出来就会变成字符串 `"null"`，
 * 界面上直接显示「null」两个字 —— **不会崩、不会报错**，正是本项目最怕的那类缺陷。
 *
 * 所以凡读「可能显式为 null」的字段，一律经本类。
 */
object JsonText {

    val pretty = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    val compact = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /** 是否为显式 null。 */
    fun isNull(el: JsonElement?): Boolean = el == null || el is JsonNull

    /** 取字符串。显式 null 或缺省一律给 [default]（**不会**得到字符串 "null"）。 */
    fun str(obj: JsonObject, key: String, default: String = ""): String {
        val el = obj[key]
        if (isNull(el)) return default
        val v = el!!.jsonPrimitive.contentOrNull ?: return default
        return v
    }

    /** 取可空字符串。显式 null 与缺省都给 null。 */
    fun strOrNull(obj: JsonObject, key: String): String? {
        val el = obj[key] ?: return null
        if (isNull(el)) return null
        return el.jsonPrimitive.contentOrNull
    }

    /** 取整数。显式 null 给 [default]；非数字给 [default]（不抛）。 */
    fun int(obj: JsonObject, key: String, default: Int = 0): Int {
        val el = obj[key]
        if (isNull(el)) return default
        return el!!.jsonPrimitive.contentOrNull?.toIntOrNull() ?: default
    }

    /** 取长整数。 */
    fun long(obj: JsonObject, key: String, default: Long = 0L): Long {
        val el = obj[key]
        if (isNull(el)) return default
        return el!!.jsonPrimitive.contentOrNull?.toLongOrNull() ?: default
    }

    /** 取布尔。 */
    fun bool(obj: JsonObject, key: String, default: Boolean = false): Boolean {
        val el = obj[key]
        if (isNull(el)) return default
        val s = el!!.jsonPrimitive.contentOrNull ?: return default
        return s.equals("true", ignoreCase = true)
    }

    /** 取浮点。 */
    fun double(obj: JsonObject, key: String, default: Double = 0.0): Double {
        val el = obj[key]
        if (isNull(el)) return default
        return el!!.jsonPrimitive.contentOrNull?.toDoubleOrNull() ?: default
    }

    /** 取对象。显式 null 给 null。 */
    fun obj(obj: JsonObject, key: String): JsonObject? {
        val el = obj[key] ?: return null
        if (isNull(el)) return null
        return runCatching { el.jsonObject }.getOrNull()
    }

    /** 取整数数组。显式 null 给空表。 */
    fun intList(obj: JsonObject, key: String): List<Int> {
        val el = obj[key] ?: return emptyList()
        if (isNull(el)) return emptyList()
        val arr = runCatching { el as kotlinx.serialization.json.JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { e ->
            if (isNull(e)) null else e.jsonPrimitive.contentOrNull?.toIntOrNull()
        }
    }

    /**
     * 规范化一个 JSON 对象：把显式 null 一律**删掉**（而不是留着）。
     *
     * 写入路径上做这一步，可以让「null 与缺省」在存档里只有一种表示 ——
     * 读的时候就不用猜「这个字段是没写过，还是写过但是 null」。
     */
    fun pruneNulls(el: JsonElement): JsonElement = when (el) {
        is JsonObject -> JsonObject(el.mapNotNull { (k, v) -> pruneNulls(v).let { if (it is JsonNull) null else k to it } }.toMap())
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(el.map { pruneNulls(it) })
        else -> el
    }

    /** 便于测试的构造。 */
    fun prim(s: String): JsonPrimitive = JsonPrimitive(s)
}
