package com.donghan.wanjie.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.donghan.wanjie.engine.ArtifactInstance
import com.donghan.wanjie.engine.ContentCatalog
import com.donghan.wanjie.engine.Nemesis
import com.donghan.wanjie.engine.PanelContent
import com.donghan.wanjie.engine.PortraitLayout
import com.donghan.wanjie.engine.RealmCatalog
import com.donghan.wanjie.engine.RunState
import kotlin.math.cos
import kotlin.math.sin

/**
 * 「玄曜星穹 · 紫金天命」原生 Canvas 自绘模块。
 *
 * 独立于 [PortraitView]，集中负责：
 * - 玄夜星穹背景与缓慢旋转的紫金星盘法阵
 * - 沉浸式「星台」主舞台（道途立绘徽章 + 境界法相 + 天象 + 九州盛会条）
 * - 交互式「九州星轨舆图」（节点点击直达迁居）
 * - 法宝灵纹器物卡、宿敌对峙战帖卡、对话引号分层高亮绘制
 */
object CelestialDraw {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** 紫金玄夜底景 + 场景图柔光叠印（不再压成死黑）。 */
    fun drawBackdrop(
        canvas: Canvas,
        W: Float,
        H: Float,
        art: XianArt,
        sceneBmp: Bitmap?,
        phaseSec: Float,
        tide: com.donghan.wanjie.engine.CelestialTide.Tide? = null,
    ) {
        // 1. 深玄夜靛竖向渐变底
        sp.shader = LinearGradient(
            0f, 0f, 0f, H,
            0xFF0A081A.toInt(), 0xFF040410.toInt(), Shader.TileMode.CLAMP,
        )
        sp.alpha = 255
        canvas.drawRect(0f, 0f, W, H, sp)
        sp.shader = null

        // 2. 场景/山水图柔光叠印（保持画面主体可见）
        val bg = sceneBmp ?: art.mountains
        if (bg != null && bg.width > 0 && bg.height > 0) {
            val scale = Math.max(W / bg.width, H / bg.height)
            val dw = bg.width * scale
            val dh = bg.height * scale
            val dx = (W - dw) / 2f
            val dy = (H - dh) / 2f
            bmpPaint.alpha = 115
            canvas.drawBitmap(bg, null, RectF(dx, dy, dx + dw, dy + dh), bmpPaint)
            bmpPaint.alpha = 255
        }

        // 3. 顶部星宿紫晕 + 右下流金微光
        sp.shader = RadialGradient(
            W * 0.5f, H * 0.16f, W * 0.78f,
            XianMaterial.withAlpha(XianPalette.astral, 0.22f),
            0x00000000,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, W, H, sp)
        sp.shader = RadialGradient(
            W * 0.85f, H * 0.78f, W * 0.55f,
            XianMaterial.withAlpha(XianPalette.accent, 0.08f),
            0x00000000,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, W, H, sp)
        sp.shader = null

        // 4. 微妙星尘闪烁
        p.style = Paint.Style.FILL
        for (i in 0 until 24) {
            val sx = ((i * 197 + 43) % 1000) / 1000f * W
            val sy = ((i * 353 + 17) % 1000) / 1000f * (H * 0.65f)
            val twinkle = (0.35f + 0.65f * ((sin(phaseSec * 1.4 + i * 1.7) + 1.0) * 0.5)).toFloat()
            val starCol = when (tide) {
                com.donghan.wanjie.engine.CelestialTide.Tide.SPIRIT_SURGE -> if (i % 2 == 0) XianPalette.accentHi else XianPalette.jade
                com.donghan.wanjie.engine.CelestialTide.Tide.THUNDER_SEASON -> if (i % 2 == 0) XianPalette.astralHi else XianPalette.accentHi
                com.donghan.wanjie.engine.CelestialTide.Tide.RIFT_OMEN -> if (i % 3 == 0) XianPalette.danger else XianPalette.astral
                com.donghan.wanjie.engine.CelestialTide.Tide.SPIRIT_DROUGHT -> XianPalette.text3
                null -> if (i % 3 == 0) XianPalette.accentHi else XianPalette.astralHi
            }
            p.color = XianMaterial.withAlpha(starCol, 0.30f * twinkle)
            val r = if (i % 5 == 0) 2.2f else 1.2f
            canvas.drawCircle(sx, sy, r, p)
        }
    }

    /** 绘制缓慢旋转的紫金星盘法阵。 */
    fun drawAstrolabe(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        phaseSec: Float,
        alphaScale: Float = 1f,
    ) {
        val save = canvas.save()
        canvas.translate(cx, cy)

        // 外环（顺时针缓转）
        canvas.save()
        canvas.rotate(phaseSec * 6f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.1f * density
        p.color = XianMaterial.withAlpha(XianPalette.astral, 0.42f * alphaScale)
        canvas.drawCircle(0f, 0f, radius, p)

        // 十二星辰刻度
        p.color = XianMaterial.withAlpha(XianPalette.accentHi, 0.55f * alphaScale)
        for (i in 0 until 12) {
            val ang = Math.toRadians(i * 30.0)
            val r1 = radius * 0.90f
            val r2 = radius * 1.03f
            canvas.drawLine(
                (cos(ang) * r1).toFloat(), (sin(ang) * r1).toFloat(),
                (cos(ang) * r2).toFloat(), (sin(ang) * r2).toFloat(),
                p,
            )
        }
        canvas.restore()

        // 中环虚线（逆时针缓转）
        canvas.save()
        canvas.rotate(-phaseSec * 9f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.9f * density
        p.color = XianMaterial.withAlpha(XianPalette.accent, 0.36f * alphaScale)
        p.pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
        canvas.drawCircle(0f, 0f, radius * 0.78f, p)
        p.pathEffect = null

        // 六芒星轨细线
        p.color = XianMaterial.withAlpha(XianPalette.astralHi, 0.20f * alphaScale)
        val poly = Path()
        for (i in 0 until 6) {
            val ang = Math.toRadians(i * 60.0)
            val px = (cos(ang) * radius * 0.78f).toFloat()
            val py = (sin(ang) * radius * 0.78f).toFloat()
            if (i == 0) poly.moveTo(px, py) else poly.lineTo(px, py)
        }
        poly.close()
        canvas.drawPath(poly, p)
        canvas.restore()

        canvas.restoreToCount(save)
    }

    /**
     * 沉浸式「星台」主舞台：展示道途立绘星盘徽章、境界法相、当前州域天象与状态印章。
     */
    fun drawMainStage(
        canvas: Canvas,
        box: PortraitLayout.Box,
        s: RunState,
        text: XianText,
        art: XianArt,
        density: Float,
        phaseSec: Float,
    ) {
        val pad = 12f * density
        val rect = RectF(box.left + pad, box.top + 6f * density, box.right - pad, box.bottom - 6f * density)
        if (rect.height() < 60f * density) return

        // 星穹玻璃舞台框
        sp.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            0xCC16112E.toInt(), 0xCC0A0818.toInt(), Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, 4f * density, 4f * density, sp)
        sp.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = XianPalette.borderSub
        canvas.drawRoundRect(rect, 4f * density, 4f * density, p)

        // 左侧圆形道途星盘立绘
        val avatarR = (rect.height() * 0.36f).coerceIn(32f * density, 54f * density)
        val acx = rect.left + avatarR + 18f * density
        val acy = rect.centerY()
        drawAstrolabe(canvas, acx, acy, avatarR * 1.18f, density, phaseSec, alphaScale = 0.9f)

        val portraitBmp = art.pathPortrait(s.pathToken)
        if (portraitBmp != null) {
            val save = canvas.save()
            val clip = Path().apply { addCircle(acx, acy, avatarR, Path.Direction.CW) }
            canvas.clipPath(clip)
            val dst = RectF(acx - avatarR, acy - avatarR, acx + avatarR, acy + avatarR)
            XianMaterial.drawBitmapCover(canvas, portraitBmp, dst, bmpPaint, focusY = 0.28f)
            canvas.restoreToCount(save)
        } else {
            p.style = Paint.Style.FILL
            p.color = XianPalette.bgSurface
            canvas.drawCircle(acx, acy, avatarR, p)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * density
        p.color = XianPalette.accentHi
        canvas.drawCircle(acx, acy, avatarR, p)

        // 立绘右下角叠加境界法相小徽章
        art.realmIcon(s.tier)?.let { rBmp ->
            val ir = 13f * density
            val icx = acx + avatarR * 0.74f
            val icy = acy + avatarR * 0.72f
            p.style = Paint.Style.FILL
            p.color = XianPalette.bgBase
            canvas.drawCircle(icx, icy, ir + 1.5f * density, p)
            canvas.drawBitmap(rBmp, null, RectF(icx - ir, icy - ir, icx + ir, icy + ir), bmpPaint)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f * density
            p.color = XianPalette.accent
            canvas.drawCircle(icx, icy, ir + 1.5f * density, p)
        }

        // 右侧信息纵列：姓名/道号 · 境界与主修 · 所在州域与天象 · 灵石与状态印章
        val infoL = acx + avatarR + 18f * density
        val infoR = rect.right - 12f * density
        var y = rect.top + 22f * density

        val nameP = text.paint(XianDims.FS_H2 - 2f, XianPalette.text1)
        val fullName = if (s.title.isNotBlank()) "${s.name} · ${s.title}" else s.name
        canvas.drawText(fullName, infoL, y, nameP)

        // 右上角境界流金标签
        val realmP = text.paint(XianDims.FS_LABEL, XianPalette.accentHi)
        realmP.textAlign = Paint.Align.RIGHT
        canvas.drawText(s.realmName, infoR, y, realmP)
        realmP.textAlign = Paint.Align.LEFT

        y += 18f * density
        val locP = text.paint(XianDims.FS_LABEL, XianPalette.astralHi)
        val placeLabel = s.currentPlace.ifBlank { s.region.name }
        val weatherTag = listOf(s.sceneTime, s.sceneWeather).filter { it.isNotBlank() }.joinToString("·")
        val locLine = if (weatherTag.isNotBlank()) "$placeLabel · $weatherTag" else "${s.region.name} · ${s.dateLabel()}"
        canvas.drawText(locLine, infoL, y, locP)

        y += 17f * density
        val statP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        val mainTech = ContentCatalog.techniqueOf(s.effectiveMainTechnique())?.name ?: "吐纳"
        val sectName = s.sect?.name ?: "散修"
        canvas.drawText("$sectName · $mainTech · 灵石 ${s.spiritStones}", infoL, y, statP)

        // 体况印章行（仅在触发异常或特殊态时浮现）
        y += 12f * density
        val seals = buildList {
            if (s.injured) add("伤" to XianPalette.danger)
            if (s.pillToxicity >= 40) add("毒" to XianPalette.danger)
            if (s.innerDemon >= 30) add("魔" to XianPalette.astral)
            if (s.hasAvatar) add("身" to XianPalette.jade)
            if (s.qi >= s.breakthroughCost && s.tier < RealmCatalog.maxTier) add("破" to XianPalette.accentHi)
        }
        var sx = infoL
        val sealSize = 18f * density
        for ((ch, col) in seals) {
            val sr = RectF(sx, y, sx + sealSize, y + sealSize)
            p.style = Paint.Style.FILL
            p.color = XianMaterial.withAlpha(col, 0.22f)
            canvas.drawRoundRect(sr, 2f * density, 2f * density, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f * density
            p.color = col
            canvas.drawRoundRect(sr, 2f * density, 2f * density, p)
            val spText = text.paint(XianDims.FS_TINY, col)
            text.drawTextCentered(canvas, ch, sr.centerX(), text.baselineFor(spText, sr.top, sr.bottom), spText)
            sx += sealSize + 5f * density
        }

        // 若有进行中的九州盛会且未参与，在舞台底沿贴一条细提示
        ContentCatalog.worldEventOf(s.activeWorldEvent)?.takeIf { !s.worldEventDone }?.let { ev ->
            val evP = text.paint(XianDims.FS_TINY, XianPalette.jade)
            canvas.drawText("✦ 九州盛会：${ev.name}（${ContentCatalog.regionOf(ev.regionId).name}）", infoL, rect.bottom - 8f * density, evP)
        }
    }

    /**
     * 交互式「九州星轨舆图」：画星轨灵脉、6 州节点、当前所在光环、九州盛会脉冲与宿敌标记。
     * 返回各节点的可点击区域列表 `(regionId, RectF)`。
     */
    fun drawWorldMap(
        canvas: Canvas,
        mapRect: RectF,
        s: RunState,
        text: XianText,
        density: Float,
        phaseSec: Float,
    ): List<Pair<String, RectF>> {
        // 深紫星图底板
        sp.shader = LinearGradient(
            mapRect.left, mapRect.top, mapRect.right, mapRect.bottom,
            0xE014102B.toInt(), 0xE0070614.toInt(), Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(mapRect, 4f * density, 4f * density, sp)
        sp.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = XianPalette.borderSub
        canvas.drawRoundRect(mapRect, 4f * density, 4f * density, p)

        // 中央淡星盘底纹
        drawAstrolabe(canvas, mapRect.centerX(), mapRect.centerY(), mapRect.height() * 0.42f, density, phaseSec * 0.5f, 0.35f)

        val mapBox = PortraitLayout.Box(mapRect.left, mapRect.top, mapRect.right, mapRect.bottom)
        val nodes = PortraitLayout.worldMapNodes(mapBox, density)
        val byId = nodes.associateBy { it.regionId }

        // 星轨连线
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.1f * density
        p.color = XianMaterial.withAlpha(XianPalette.astral, 0.42f)
        for ((a, b) in PortraitLayout.MAP_EDGES) {
            val na = byId[a] ?: continue
            val nb = byId[b] ?: continue
            canvas.drawLine(na.cx, na.cy, nb.cx, nb.cy, p)
        }

        val activeEv = ContentCatalog.worldEventOf(s.activeWorldEvent)?.takeIf { !s.worldEventDone }
        val pulse = (0.5f + 0.5f * sin(phaseSec * 3.2)).toFloat()
        val hitList = mutableListOf<Pair<String, RectF>>()

        for (n in nodes) {
            val isHere = n.regionId == s.locationId
            val isEvent = activeEv?.regionId == n.regionId
            val coreR = if (isHere) 9f * density else 6.5f * density

            if (isHere) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.5f * density
                p.color = XianMaterial.withAlpha(XianPalette.accentHi, 0.45f + 0.45f * pulse)
                canvas.drawCircle(n.cx, n.cy, coreR + (4f + 4f * pulse) * density, p)
            }
            if (isEvent) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.3f * density
                p.color = XianMaterial.withAlpha(XianPalette.jade, 0.50f + 0.45f * pulse)
                canvas.drawCircle(n.cx, n.cy, coreR + (7f + 3f * pulse) * density, p)
            }

            p.style = Paint.Style.FILL
            p.color = when {
                isHere -> XianPalette.accentHi
                isEvent -> XianPalette.jade
                else -> XianPalette.astralHi
            }
            canvas.drawCircle(n.cx, n.cy, coreR, p)

            val lblP = text.paint(
                XianDims.FS_TINY,
                if (isHere) XianPalette.accentHi else XianPalette.text1,
            )
            text.drawTextCentered(canvas, n.name, n.cx, n.cy + coreR + 13f * density, lblP)

            val reg = ContentCatalog.regionOf(n.regionId)
            val subP = text.paint(11f, XianPalette.text2)
            text.drawTextCentered(
                canvas,
                "灵${String.format("%.1f", reg.spirit)} 商${String.format("%.1f", reg.trade)}",
                n.cx, n.cy + coreR + 24f * density, subP,
            )

            hitList += n.regionId to RectF(
                n.cx - n.radius * 1.4f, n.cy - n.radius,
                n.cx + n.radius * 1.4f, n.cy + n.radius * 1.6f,
            )
        }

        CelestialViews.drawWorldOverlayBadges(canvas, mapRect, s, text, density)
        val hintP = text.paint(11f, XianPalette.text2)
        canvas.drawText("轻触星域节点即可直赴（耗 ${com.donghan.wanjie.engine.PanelActions.MOVE_COST_STONES} 灵石）", mapRect.left + 10f * density, mapRect.bottom - 8f * density, hintP)
        return hitList
    }

    /** 绘制带 1–7 道灵纹光点的法宝器物卡。 */
    fun drawArtifactCard(
        canvas: Canvas,
        rect: RectF,
        artInst: ArtifactInstance,
        equipped: Boolean,
        text: XianText,
        density: Float,
    ) {
        val pat = ContentCatalog.artifactOf(artInst.catalogId) ?: return
        sp.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            if (equipped) 0xD8211A3D.toInt() else 0xC8141126.toInt(),
            0xD80A0817.toInt(),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, 3f * density, 3f * density, sp)
        sp.shader = null

        // 左侧端柱
        p.style = Paint.Style.FILL
        p.color = when {
            artInst.flawed -> XianPalette.danger
            artInst.natal -> XianPalette.accentHi
            equipped -> XianPalette.astralHi
            else -> XianPalette.borderSub
        }
        canvas.drawRect(rect.left, rect.top + 3f * density, rect.left + 2.5f * density, rect.bottom - 3f * density, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = if (equipped) XianPalette.accent else XianPalette.borderSub
        canvas.drawRoundRect(rect, 3f * density, 3f * density, p)

        val nameP = text.paint(XianDims.FS_LABEL + 1f, if (artInst.natal) XianPalette.accentHi else XianPalette.text1)
        canvas.drawText(pat.name, rect.left + 12f * density, rect.top + 20f * density, nameP)

        val tagText = buildList {
            if (equipped) add("佩带")
            if (artInst.natal) add("本命")
            artInst.spirit?.let { add("${it.name}·${it.level}阶") }
            if (artInst.flawed) add("半截纹")
        }.joinToString("·")
        if (tagText.isNotEmpty()) {
            val tagP = text.paint(XianDims.FS_TINY, if (artInst.flawed) XianPalette.danger else XianPalette.accent)
            tagP.textAlign = Paint.Align.RIGHT
            canvas.drawText(tagText, rect.right - 10f * density, rect.top + 20f * density, tagP)
            tagP.textAlign = Paint.Align.LEFT
        }

        // 1–7 道灵纹星点
        val pipR = 3.2f * density
        var px = rect.left + 16f * density
        val py = rect.bottom - 14f * density
        for (i in 1..ContentCatalog.MAX_RUNES) {
            val lit = i <= artInst.runes
            p.style = if (lit) Paint.Style.FILL else Paint.Style.STROKE
            p.strokeWidth = 1f * density
            p.color = when {
                lit && artInst.flawed && i == artInst.runes -> XianPalette.danger
                lit && i == 7 -> XianPalette.astralHi
                lit -> XianPalette.accentHi
                else -> XianPalette.text3
            }
            canvas.drawCircle(px, py, pipR, p)
            px += 12f * density
        }
        val descP = text.paint(11f, XianPalette.text2)
        canvas.drawText("${artInst.runes}/${ContentCatalog.MAX_RUNES}纹", px + 4f * density, py + 3.5f * density, descP)
    }

    /** 绘制「宿敌对峙战帖卡」。 */
    fun drawNemesisCard(
        canvas: Canvas,
        rect: RectF,
        s: RunState,
        nem: Nemesis,
        text: XianText,
        density: Float,
    ) {
        sp.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            0xDD26112B.toInt(), 0xDD100A1C.toInt(), Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, 4f * density, 4f * density, sp)
        sp.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f * density
        p.color = if (nem.dead) XianPalette.text3 else XianPalette.danger
        canvas.drawRoundRect(rect, 4f * density, 4f * density, p)

        val pad = 12f * density
        val titleP = text.paint(XianDims.FS_LABEL + 1f, if (nem.dead) XianPalette.text2 else XianPalette.accentHi)
        canvas.drawText("道途宿敌 · ${nem.name}（${nem.title}）", rect.left + pad, rect.top + 22f * density, titleP)

        val stP = text.paint(XianDims.FS_TINY, if (nem.dead) XianPalette.text3 else XianPalette.danger)
        stP.textAlign = Paint.Align.RIGHT
        val stLabel = if (nem.dead) "已陨落" else "${RealmCatalog.nameOf(nem.tier)} · 恩怨 ${nem.rivalry}/100"
        canvas.drawText(stLabel, rect.right - pad, rect.top + 22f * density, stP)
        stP.textAlign = Paint.Align.LEFT

        // 恩怨血紫进度条
        val barTop = rect.top + 32f * density
        val barRect = RectF(rect.left + pad, barTop, rect.right - pad, barTop + 5f * density)
        p.style = Paint.Style.FILL
        p.color = 0x5530183A.toInt()
        canvas.drawRoundRect(barRect, 2f * density, 2f * density, p)
        val ratio = (nem.rivalry / 100f).coerceIn(0f, 1f)
        p.color = if (nem.rivalry >= 60) XianPalette.danger else XianPalette.astral
        canvas.drawRoundRect(RectF(barRect.left, barRect.top, barRect.left + barRect.width() * ratio, barRect.bottom), 2f * density, 2f * density, p)

        val noteP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        val record = "战绩：胜 ${nem.playerWins} · 负 ${nem.nemesisWins}（共 ${nem.encounters} 战）"
        canvas.drawText(record, rect.left + pad, barRect.bottom + 17f * density, noteP)
    }

    /**
     * 书卷对话引号分层高亮：将「……」内的台词以 [XianPalette.text1] 绘制，旁白以 [XianPalette.text2] 绘制。
     */
    fun drawDialogueLine(
        canvas: Canvas,
        line: String,
        x: Float,
        baselineY: Float,
        basePaint: Paint,
        inQuoteStart: Boolean,
    ): Boolean {
        var inQuote = inQuoteStart
        var curX = x
        val sb = StringBuilder()

        fun flush(isDialogue: Boolean) {
            if (sb.isEmpty()) return
            val seg = sb.toString()
            basePaint.color = if (isDialogue) XianPalette.text1 else XianPalette.text2
            canvas.drawText(seg, curX, baselineY, basePaint)
            curX += basePaint.measureText(seg)
            sb.setLength(0)
        }

        for (ch in line) {
            when (ch) {
                '「', '“' -> {
                    flush(inQuote)
                    inQuote = true
                    sb.append(ch)
                }
                '」', '”' -> {
                    sb.append(ch)
                    flush(true)
                    inQuote = false
                }
                else -> sb.append(ch)
            }
        }
        flush(inQuote)
        return inQuote
    }
}
