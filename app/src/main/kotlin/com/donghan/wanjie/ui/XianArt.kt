package com.donghan.wanjie.ui

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Shader

/**
 * 美术资源。
 *
 * ## 为什么要单独一层
 *
 * 三张图（远山云海 / 祥云角饰 / 玉石纹理）是这一版「灵玉琉璃」观感的全部来源。
 * 它们必须**只解码一次**：`BitmapFactory.decodeStream` 每次调用都读盘 + 解码，
 * 放进 `onDraw` 会把每一帧都变成几十毫秒。
 *
 * ## 读不到图不能崩
 *
 * 三个字段都是可空的。读失败时上层退回纯色绘制 —— 观感会掉档，
 * 但**不会白屏、不会崩**。这和 [XianText] 加载字体是同一套原则。
 */
class XianArt(assets: AssetManager) {

    /** 远山云海（竖构图，主界面背景）。 */
    val mountains: Bitmap? = decode(assets, "art/bg_mountains.jpg")

    /** 祥云角饰（带 alpha 的金线，四角旋转复用）。 */
    val ornament: Bitmap? = decode(assets, "art/ornament_corner.png")

    /** 玉石纹理（低对比，铺在面板底下）。 */
    val jade: Bitmap? = decode(assets, "art/texture_jade.jpg")

    /** 序章插图。 */
    val prologue: Bitmap? = decode(assets, "art/prologue.jpg")

    /** 四边雕花外框（带 alpha，铺在最上层）。 */
    val frame: Bitmap? = decode(assets, "art/frame.png")

    /** 境界图标（0=练气 … 9=仙人），5×2 一张表切出来的。 */
    private val realmIcons: List<Bitmap?> =
        (0 until 10).map { decode(assets, "art/realm_$it.png") }

    /** 取某个境界的图标；越界夹到两端，缺图返回 null。 */
    fun realmIcon(tier: Int): Bitmap? =
        realmIcons.getOrNull(tier.coerceIn(0, realmIcons.lastIndex))

    /** 事件插图：修炼 / 奇遇 / 突破 / 坐化。 */
    private val eventCultivate = decode(assets, "art/event_cultivate.jpg")
    private val eventEncounter = decode(assets, "art/event_encounter.jpg")
    private val eventBreakthrough = decode(assets, "art/event_breakthrough.jpg")
    private val eventDeath = decode(assets, "art/event_death.jpg")

    private val sceneMarket = decode(assets, "art/scene_market.jpg")
    private val sceneCave = decode(assets, "art/scene_cave.jpg")
    private val sceneSocial = decode(assets, "art/scene_social.jpg")
    private val sceneTrade = decode(assets, "art/scene_trade.jpg")
    private val sceneRetreat = decode(assets, "art/scene_retreat.jpg")
    private val sceneTravel = decode(assets, "art/scene_travel.jpg")
    private val sceneArtifact = decode(assets, "art/scene_artifact.jpg")
    private val sceneAlchemy = decode(assets, "art/scene_alchemy.jpg")
    private val sceneSect = decode(assets, "art/scene_sect.jpg")

    /** 按纪事类型取插图；没有对应图的类型返回 null（不画即可）。 */
    fun eventArt(kind: String): Bitmap? = when (kind) {
        "breakthrough" -> eventBreakthrough
        "death" -> eventDeath
        "encounter" -> sceneTravel
        "cultivate" -> eventCultivate
        "retreat" -> sceneRetreat
        "market" -> sceneMarket
        else -> sceneSocial
    }

    /** 面板顶部的场景图（洞府 / 储物 / 法宝 / 丹房 / 宗门）。 */
    fun panelScene(key: String): Bitmap? = when (key) {
        "cave" -> sceneCave
        "trade" -> sceneTrade
        "artifact" -> sceneArtifact
        "alchemy" -> sceneAlchemy
        "sect" -> sceneSect
        else -> null
    }

    /** 六道途立绘。 */
    private val pathPortraits: Map<String, Bitmap?> = mapOf(
        "spirit" to decode(assets, "art/path_spirit.jpg"),
        "body" to decode(assets, "art/path_body.jpg"),
        "pill" to decode(assets, "art/path_pill.jpg"),
        "sword" to decode(assets, "art/path_sword.jpg"),
        "demon" to decode(assets, "art/path_demon.jpg"),
        "evil" to decode(assets, "art/path_evil.jpg"),
    )

    fun pathPortrait(pathToken: String?): Bitmap? = pathPortraits[pathToken]

    private val shaderCache = HashMap<Int, BitmapShader>()

    /** 玉石纹理的平铺 shader（按缩放档位缓存，避免每帧 new）。 */
    fun jadeShader(scale: Float): BitmapShader? {
        val bmp = jade ?: return null
        val key = (scale * 1000).toInt()
        return shaderCache.getOrPut(key) {
            BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    private fun decode(assets: AssetManager, path: String): Bitmap? = try {
        assets.open(path).use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        null
    }

    companion object {
        /** 给自检用：这三样齐了才算资源完整。 */
        fun report(art: XianArt): String {
            fun s(b: Bitmap?) = b?.let { "${it.width}×${it.height}" } ?: "缺失"
            return "远山 ${s(art.mountains)} · 云纹 ${s(art.ornament)} · " +
                "玉纹 ${s(art.jade)} · 序章 ${s(art.prologue)} · 外框 ${s(art.frame)}"
        }
    }
}
