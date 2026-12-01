package com.donghan.wanjie

import android.content.Context
import com.donghan.wanjie.engine.XianAi

/**
 * 模型配置的本机存储。
 *
 * key 只落在这个应用的私有目录里，**不进包、不上传**。
 * 与三国那条线同一个口径：玩家自己填自己的。
 */
object AiPrefs {
    private const val FILE = "xian_ai"
    private const val K_BASE = "baseUrl"
    private const val K_KEY = "apiKey"
    private const val K_MODEL = "model"
    private const val K_TEMP = "temperature"
    private const val K_LEN = "narrativeLength"
    private const val K_STYLE = "writingStyle"
    private const val K_CACHE_CTRL = "enableCacheControl"
    private const val K_FONT_SCALE = "uiFontScale"
    private const val K_MUTED = "uiAudioMuted"

    fun loadFontScale(ctx: Context): Float =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(K_FONT_SCALE, 1.0f).coerceIn(0.95f, 1.30f)

    fun saveFontScale(ctx: Context, scale: Float) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putFloat(K_FONT_SCALE, scale.coerceIn(0.95f, 1.30f))
            .apply()
    }

    fun loadMuted(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(K_MUTED, false)

    fun saveMuted(ctx: Context, muted: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(K_MUTED, muted)
            .apply()
    }

    fun load(ctx: Context): XianAi.Config {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return XianAi.Config(
            baseUrl = sp.getString(K_BASE, XianAi.DEFAULT_BASE) ?: XianAi.DEFAULT_BASE,
            apiKey = sp.getString(K_KEY, "") ?: "",
            model = sp.getString(K_MODEL, XianAi.DEFAULT_MODEL) ?: XianAi.DEFAULT_MODEL,
            temperature = sp.getFloat(K_TEMP, 0.85f).toDouble(),
            narrativeLength = sp.getString(K_LEN, XianAi.LENGTH_LONG) ?: XianAi.LENGTH_LONG,
            writingStyle = sp.getString(K_STYLE, com.donghan.wanjie.engine.WritingStyles.DEFAULT_ID)
                ?: com.donghan.wanjie.engine.WritingStyles.DEFAULT_ID,
            enableCacheControl = sp.getBoolean(K_CACHE_CTRL, false),
        )
    }

    fun save(ctx: Context, cfg: XianAi.Config) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(K_BASE, cfg.baseUrl)
            .putString(K_KEY, cfg.apiKey)
            .putString(K_MODEL, cfg.model)
            .putFloat(K_TEMP, cfg.temperature.toFloat())
            .putString(K_LEN, cfg.narrativeLength)
            .putString(K_STYLE, cfg.writingStyle)
            .putBoolean(K_CACHE_CTRL, cfg.enableCacheControl)
            .apply()
    }
}
