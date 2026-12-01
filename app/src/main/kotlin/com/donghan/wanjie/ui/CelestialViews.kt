package com.donghan.wanjie.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.donghan.wanjie.engine.ArtifactSpirit
import com.donghan.wanjie.engine.BuildSynergy
import com.donghan.wanjie.engine.CelestialTide
import com.donghan.wanjie.engine.ContentCatalog
import com.donghan.wanjie.engine.MetaArchive
import com.donghan.wanjie.engine.RealmCatalog
import com.donghan.wanjie.engine.RealmGuidance
import com.donghan.wanjie.engine.RunState
import com.donghan.wanjie.engine.SecretRealm
import com.donghan.wanjie.engine.WorldCrisis
import kotlin.math.cos
import kotlin.math.sin

/**
 * 3A 级去表格化「器物化原生 Canvas 视图组件集」。
 *
 * 集中绘制：
 * 1. [drawDaoBodyAstrolabe] —— 道体星盘装备环（中央立绘 + 6 枚发光道途槽位 + 流派共鸣徽章 + 万界图鉴摘要）
 * 2. [drawAlchemyFurnace] —— 丹房八卦紫金丹炉（随 0–3 阶进化外形 + 弧形成丹率仪表 + 药材槽）
 * 3. [drawExpeditionMap] —— 秘境 5 步星图路径舞台（节点进度 + 暂存战利囊袋 + 煞气条）
 * 4. [drawSocialCardWall] —— 红尘双列人物命格卡墙（道侣/师尊/深交印章）
 * 5. [drawSectLadderAndBounties] —— 宗门 5 阶星梯 + 3 张悬赏令金卡
 * 6. [drawGuidanceRibbon] —— 分境渐进引导细带
 */
object CelestialViews {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** 1. 道体星盘装备环（用于 PANEL_BODY 顶部，替代单调纯文字表）。 */
    fun drawDaoBodyAstrolabe(
        canvas: Canvas,
        rect: RectF,
        s: RunState,
        meta: MetaArchive.Archive,
        text: XianText,
        art: XianArt,
        density: Float,
        phaseSec: Float,
    ) {
        drawCardPlate(canvas, rect, density, selected = true)
        val cx = rect.centerX()
        val cy = rect.top + rect.height() * 0.43f
        val ringR = (minOf(rect.width(), rect.height()) * 0.30f).coerceIn(58f * density, 92f * density)

        CelestialDraw.drawAstrolabe(canvas, cx, cy, ringR * 1.18f, density, phaseSec, 0.85f)

        // 中央道途立绘
        val avatarR = ringR * 0.46f
        val bmp = art.pathPortrait(s.pathToken)
        if (bmp != null) {
            val save = canvas.save()
            val clip = Path().apply { addCircle(cx, cy, avatarR, Path.Direction.CW) }
            canvas.clipPath(clip)
            XianMaterial.drawBitmapCover(
                canvas, bmp, RectF(cx - avatarR, cy - avatarR, cx + avatarR, cy + avatarR), bmpPaint, focusY = 0.28f,
            )
            canvas.restoreToCount(save)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.8f * density
        p.color = XianPalette.accentHi
        canvas.drawCircle(cx, cy, avatarR, p)

        // 六枚环绕装备/道基星槽
        val mainTech = ContentCatalog.techniqueOf(s.effectiveMainTechnique())?.name?.take(4) ?: "吐纳"
        val natal = s.natalArtifact()
        val natalLabel = natal?.let { ContentCatalog.artifactOf(it.catalogId)?.name?.take(4) } ?: "未祭"
        val spiritLabel = natal?.spirit?.name?.take(4) ?: "无灵"
        val eqArt = s.equippedArtifact()?.let { ContentCatalog.artifactOf(it.catalogId)?.name?.take(4) } ?: "空手"
        val avatarLabel = if (s.hasAvatar) "已成" else "未凝"
        val rootLabel = s.rootAttribute.take(4)

        val slots = listOf(
            Triple("主修", mainTech, XianPalette.astralHi),
            Triple("本命", natalLabel, XianPalette.accentHi),
            Triple("器灵", spiritLabel, if (natal?.spirit?.kind == ArtifactSpirit.KIND_DEMON_BOUND) XianPalette.danger else XianPalette.jade),
            Triple("佩器", eqArt, XianPalette.text1),
            Triple("化身", avatarLabel, if (s.hasAvatar) XianPalette.jade else XianPalette.text3),
            Triple("灵根", rootLabel, XianPalette.gradeColor(s.rootGrade)),
        )
        val slotW = 68f * density
        val slotH = 32f * density
        slots.forEachIndexed { i, (k, v, col) ->
            val ang = Math.toRadians(-90.0 + i * 60.0)
            val sx = cx + (cos(ang) * ringR * 1.18f).toFloat()
            val sy = cy + (sin(ang) * ringR * 0.96f).toFloat()
            val sr = RectF(
                (sx - slotW / 2f).coerceIn(rect.left + 6f * density, rect.right - slotW - 6f * density),
                (sy - slotH / 2f).coerceIn(rect.top + 6f * density, rect.bottom - slotH - 36f * density),
                0f, 0f,
            ).apply { right = left + slotW; bottom = top + slotH }

            p.style = Paint.Style.FILL
            p.color = 0xDD130F28.toInt()
            canvas.drawRoundRect(sr, 3f * density, 3f * density, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f * density
            p.color = XianMaterial.withAlpha(col, 0.72f)
            canvas.drawRoundRect(sr, 3f * density, 3f * density, p)

            val kp = text.paint(10.5f, XianPalette.text3)
            val vp = text.paint(11.5f, col)
            text.drawTextCentered(canvas, k, sr.centerX(), sr.top + 12f * density, kp)
            text.drawTextCentered(canvas, v, sr.centerX(), sr.bottom - 5f * density, vp)
        }

        // 底部流派共鸣 + 万界图鉴完成度条
        val build = BuildSynergy.evaluate(s)
        val syP = text.paint(XianDims.FS_TINY, if (build.active.isNotEmpty()) XianPalette.accentHi else XianPalette.text2)
        text.drawTextCentered(
            canvas,
            "✦ 流派共鸣：${build.summaryLabel()} · 临战：${BuildSynergy.stanceOf(s.combatStance).label}",
            cx, rect.bottom - 24f * density, syP,
        )
        val metaP = text.paint(10.5f, XianPalette.astralHi)
        text.drawTextCentered(
            canvas,
            "万界图鉴 ${meta.completionPct()}% · 已解天命 ${meta.unlockedFates().size}/${MetaArchive.FATE_PERKS.size} · 历世 ${maxOf(1, meta.totalRuns)}",
            cx, rect.bottom - 8f * density, metaP,
        )
    }

    /** 2. 丹房八卦紫金丹炉（用于 PANEL_ALCHEMY 顶部）。 */
    fun drawAlchemyFurnace(
        canvas: Canvas,
        rect: RectF,
        s: RunState,
        text: XianText,
        density: Float,
        phaseSec: Float,
    ) {
        drawCardPlate(canvas, rect, density, selected = s.furnaceLevel > 0)
        val cx = rect.centerX()
        val cy = rect.top + rect.height() * 0.46f
        val r = (minOf(rect.width(), rect.height()) * 0.28f).coerceIn(42f * density, 64f * density)

        // 八卦旋转光阵
        val save = canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(phaseSec * (if (s.furnaceLevel > 0) 14f else 4f))
        val oct = Path()
        for (i in 0 until 8) {
            val ang = Math.toRadians(i * 45.0)
            val ox = (cos(ang) * r * 1.18f).toFloat()
            val oy = (sin(ang) * r * 1.18f).toFloat()
            if (i == 0) oct.moveTo(ox, oy) else oct.lineTo(ox, oy)
        }
        oct.close()
        p.style = Paint.Style.STROKE
        p.strokeWidth = (1.2f + s.furnaceLevel * 0.35f) * density
        p.color = when (s.furnaceLevel) {
            0 -> XianPalette.text3
            1 -> XianPalette.accent
            2 -> XianPalette.astralHi
            else -> XianPalette.accentHi
        }
        canvas.drawPath(oct, p)
        canvas.restoreToCount(save)

        // 炉体轮廓 + 丹火脉冲
        val pulse = (0.5f + 0.5f * sin(phaseSec * 3.8)).toFloat()
        val furnaceColor = if (s.furnaceLevel > 0) XianPalette.accentHi else XianPalette.text3
        if (s.furnaceLevel > 0) {
            XianMaterial.glow(canvas, cx, cy, r * (0.9f + 0.18f * pulse), XianPalette.accent, 0.35f)
        }
        p.style = Paint.Style.FILL
        p.color = 0xEE18122E.toInt()
        canvas.drawCircle(cx, cy, r * 0.72f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * density
        p.color = furnaceColor
        canvas.drawCircle(cx, cy, r * 0.72f, p)

        // 炉身成丹率弧形仪表
        val rate = (0.55 + s.furnaceLevel * 0.12 + (s.alchemyXp / 100.0) * 0.15).coerceIn(0.40, 0.96)
        val arcRect = RectF(cx - r * 0.92f, cy - r * 0.92f, cx + r * 0.92f, cy + r * 0.92f)
        p.strokeWidth = 3f * density
        p.color = XianPalette.jade
        canvas.drawArc(arcRect, 140f, (260f * rate).toFloat(), false, p)

        val fName = if (s.furnaceLevel == 0) "未筑丹炉" else "${s.furnaceLevel} 阶紫金八卦炉"
        val titleP = text.paint(XianDims.FS_LABEL, furnaceColor)
        text.drawTextCentered(canvas, fName, cx, cy - 4f * density, titleP)
        val rateP = text.paint(XianDims.FS_TINY, XianPalette.jade)
        text.drawTextCentered(canvas, "基准成丹 ${(rate * 100).toInt()}%", cx, cy + 14f * density, rateP)

        // 底部三材槽 + 丹毒警示
        val matP = text.paint(XianDims.FS_TINY, XianPalette.text2)
        text.drawTextCentered(
            canvas,
            "灵草 ${s.countOf("lingcao")} · 兽骨 ${s.countOf("shougu")} · 丹道熟练 ${s.alchemyXp} · 丹毒 ${s.pillToxicity}/100",
            cx, rect.bottom - 12f * density, matP,
        )
    }

    /** 3. 秘境 5 步星图路线舞台（仅在 activeExpedition != null 时绘制在天下页顶部）。 */
    fun drawExpeditionMap(
        canvas: Canvas,
        rect: RectF,
        exp: SecretRealm.ExpeditionState,
        text: XianText,
        density: Float,
        phaseSec: Float,
    ) {
        drawCardPlate(canvas, rect, density, selected = true)
        val pad = 14f * density
        val headerP = text.paint(XianDims.FS_LABEL + 1f, XianPalette.accentHi)
        canvas.drawText("✦ 秘境星图 · ${exp.realmName}（第 ${exp.step + 1}/${exp.nodes.size} 步）", rect.left + pad, rect.top + 22f * density, headerP)

        val nodeCount = exp.nodes.size.coerceAtLeast(1)
        val lineY = rect.top + 56f * density
        val startX = rect.left + 26f * density
        val endX = rect.right - 26f * density
        val span = (endX - startX).coerceAtLeast(1f)

        // 星轨连线
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * density
        p.color = XianPalette.borderMid
        canvas.drawLine(startX, lineY, endX, lineY, p)

        val pulse = (0.5f + 0.5f * sin(phaseSec * 4.0)).toFloat()
        for (i in 0 until nodeCount) {
            val nx = startX + span * (i.toFloat() / (nodeCount - 1).coerceAtLeast(1))
            val isCur = i == exp.step
            val isDone = i < exp.step
            val r = if (isCur) 9f * density else 6f * density
            if (isCur) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.6f * density
                p.color = XianMaterial.withAlpha(XianPalette.accentHi, 0.5f + 0.5f * pulse)
                canvas.drawCircle(nx, lineY, r + 4f * density, p)
            }
            p.style = Paint.Style.FILL
            p.color = when {
                isDone -> XianPalette.jade
                isCur -> XianPalette.accentHi
                else -> XianPalette.text3
            }
            canvas.drawCircle(nx, lineY, r, p)

            val nTitle = exp.nodes.getOrNull(i)?.title?.take(4) ?: "节点"
            val np = text.paint(10.5f, if (isCur) XianPalette.accentHi else XianPalette.text2)
            text.drawTextCentered(canvas, nTitle, nx, lineY + 20f * density, np)
        }

        // 煞气进度条 + 暂存战利囊袋
        val barTop = lineY + 32f * density
        val barRect = RectF(rect.left + pad, barTop, rect.right - pad, barTop + 6f * density)
        p.style = Paint.Style.FILL
        p.color = 0x5530183A.toInt()
        canvas.drawRoundRect(barRect, 3f * density, 3f * density, p)
        val tRatio = (exp.tension / 100f).coerceIn(0f, 1f)
        p.color = if (exp.tension >= 60) XianPalette.danger else XianPalette.astralHi
        canvas.drawRoundRect(RectF(barRect.left, barRect.top, barRect.left + barRect.width() * tRatio, barRect.bottom), 3f * density, 3f * density, p)

        val lootP = text.paint(XianDims.FS_TINY, XianPalette.jade)
        canvas.drawText(
            "暂存战利：灵石 ${exp.lootStones} · 灵物 ${exp.lootItems.values.sum()} 件 · 煞气 ${exp.tension}%",
            rect.left + pad, rect.bottom - 10f * density, lootP,
        )
    }

    /** 4. 红尘双列人物命格卡墙（返回实际占用高度）。 */
    fun drawSocialCardWall(
        canvas: Canvas,
        left: Float,
        top: Float,
        availW: Float,
        s: RunState,
        text: XianText,
        density: Float,
    ): Float {
        if (s.relations.isEmpty()) return 0f
        val gap = 8f * density
        val cardW = (availW - gap) / 2f
        val cardH = 68f * density
        var y = top
        s.relations.forEachIndexed { idx, rel ->
            val col = idx % 2
            val row = idx / 2
            val cx = left + col * (cardW + gap)
            val cy = top + row * (cardH + gap)
            val r = RectF(cx, cy, cx + cardW, cy + cardH)
            val isComp = s.companionNpcId == rel.npcId
            val isMentor = s.mentorNpcId == rel.npcId
            drawCardPlate(canvas, r, density, selected = isComp || isMentor)

            val npc = ContentCatalog.npcOf(rel.npcId)
            val nameP = text.paint(XianDims.FS_LABEL, if (isComp) XianPalette.accentHi else XianPalette.text1)
            canvas.drawText(npc?.name ?: rel.npcId, r.left + 10f * density, r.top + 22f * density, nameP)

            val badge = when {
                isComp -> "道侣"
                isMentor -> "师尊"
                rel.affinity >= 70 -> "深交"
                rel.affinity >= 35 -> "结交"
                else -> "初识"
            }
            val bp = text.paint(10.5f, if (isComp || isMentor) XianPalette.jade else XianPalette.astralHi)
            bp.textAlign = Paint.Align.RIGHT
            canvas.drawText(badge, r.right - 10f * density, r.top + 22f * density, bp)
            bp.textAlign = Paint.Align.LEFT

            val roleP = text.paint(10.5f, XianPalette.text3)
            canvas.drawText((npc?.role ?: "修士").take(10), r.left + 10f * density, r.top + 40f * density, roleP)

            // 好感度细条
            val barR = RectF(r.left + 10f * density, r.bottom - 14f * density, r.right - 10f * density, r.bottom - 9f * density)
            p.style = Paint.Style.FILL
            p.color = 0x55221B3A.toInt()
            canvas.drawRoundRect(barR, 2f * density, 2f * density, p)
            p.color = if (isComp) XianPalette.accentHi else XianPalette.jade
            canvas.drawRoundRect(
                RectF(barR.left, barR.top, barR.left + barR.width() * (rel.affinity / 100f).coerceIn(0f, 1f), barR.bottom),
                2f * density, 2f * density, p,
            )
            y = cy + cardH
        }
        return (y - top) + 10f * density
    }

    /** 5. 宗门 5 阶星梯 + 悬赏令金卡总览。 */
    fun drawSectLadderAndBounties(
        canvas: Canvas,
        rect: RectF,
        s: RunState,
        text: XianText,
        density: Float,
    ) {
        drawCardPlate(canvas, rect, density, selected = s.sectId.isNotEmpty())
        val pad = 12f * density
        val sectName = s.sect?.name ?: "散修无门"
        val rank = com.donghan.wanjie.engine.PanelContent.rankOf(s.sectContribution)
        val hp = text.paint(XianDims.FS_LABEL + 1f, XianPalette.accentHi)
        canvas.drawText("$sectName · $rank（贡献 ${s.sectContribution}）", rect.left + pad, rect.top + 22f * density, hp)

        // 5 阶星梯
        val ranks = com.donghan.wanjie.engine.PanelContent.RANKS
        val y = rect.top + 48f * density
        val sx = rect.left + 22f * density
        val ex = rect.right - 22f * density
        val span = (ex - sx).coerceAtLeast(1f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * density
        p.color = XianPalette.borderMid
        canvas.drawLine(sx, y, ex, y, p)
        ranks.forEachIndexed { idx, (rkTitle, minContrib) ->
            val nx = sx + span * (idx.toFloat() / (ranks.size - 1).coerceAtLeast(1))
            val reached = s.sectId.isNotEmpty() && s.sectContribution >= minContrib
            p.style = Paint.Style.FILL
            p.color = if (reached) XianPalette.accentHi else XianPalette.text3
            canvas.drawCircle(nx, y, if (reached) 6f * density else 4.5f * density, p)
            val rp = text.paint(10.5f, if (reached) XianPalette.accentHi else XianPalette.text3)
            text.drawTextCentered(canvas, rkTitle.take(2), nx, y + 17f * density, rp)
        }

        val doneCount = s.bounties.count { it.done }
        val bp = text.paint(XianDims.FS_TINY, XianPalette.jade)
        canvas.drawText(
            if (s.sectId.isEmpty()) "择一仙门拜入后可领半年悬赏令" else "本期半年悬赏：已完成 $doneCount/${s.bounties.size}（下方可直接承接）",
            rect.left + pad, rect.bottom - 10f * density, bp,
        )
    }

    /** 6. 分境渐进引导细带（贴于星台顶部或主舞台下沿）。 */
    fun drawGuidanceRibbon(
        canvas: Canvas,
        rect: RectF,
        s: RunState,
        text: XianText,
        density: Float,
    ) {
        p.style = Paint.Style.FILL
        p.color = 0xCC16112C.toInt()
        canvas.drawRoundRect(rect, 3f * density, 3f * density, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = XianMaterial.withAlpha(XianPalette.astralHi, 0.45f)
        canvas.drawRoundRect(rect, 3f * density, 3f * density, p)

        val hint = RealmGuidance.hintFor(s)
        val hp = text.paint(11.5f, XianPalette.accentHi)
        canvas.drawText("✦ $hint", rect.left + 10f * density, text.baselineFor(hp, rect.top, rect.bottom), hp)
    }

    /** 7. 九州星图叠加天象 / 大劫状态水印。 */
    fun drawWorldOverlayBadges(
        canvas: Canvas,
        mapRect: RectF,
        s: RunState,
        text: XianText,
        density: Float,
    ) {
        val tide = CelestialTide.currentOf(s)
        val badgeP = text.paint(11f, XianPalette.accentHi)
        canvas.drawText("天象：${tide.label}", mapRect.left + 10f * density, mapRect.top + 18f * density, badgeP)

        val crisis = s.worldCrisis?.takeIf { !it.resolved }
        if (crisis != null) {
            val cp = text.paint(11f, if (crisis.stage == WorldCrisis.STAGE_CLIMAX) XianPalette.danger else XianPalette.astralHi)
            cp.textAlign = Paint.Align.RIGHT
            canvas.drawText("⚠ ${crisis.name}·${crisis.stageLabel}", mapRect.right - 10f * density, mapRect.top + 18f * density, cp)
            cp.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawCardPlate(canvas: Canvas, rect: RectF, density: Float, selected: Boolean) {
        sp.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            if (selected) 0xDC1C1638.toInt() else 0xCC120F24.toInt(),
            0xDC080716.toInt(),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, 4f * density, 4f * density, sp)
        sp.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * density
        p.color = if (selected) XianPalette.accent else XianPalette.borderSub
        canvas.drawRoundRect(rect, 4f * density, 4f * density, p)
    }
}
