package com.donghan.wanjie.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 跨存档多周目元进度：万界图鉴与天命解锁树（纯 JVM Kotlin，独立持久化为 `meta.json`）。
 */
object MetaArchive {

    data class FatePerk(
        val id: String,
        val name: String,
        val milestoneId: String,
        val unlockCondition: String,
        val effectDesc: String,
    )

    const val MS_JINDAN = "ms_jindan"
    const val MS_SLAY_NEMESIS = "ms_slay_nemesis"
    const val MS_SECRET_REALM = "ms_secret_realm"
    const val MS_ENDING = "ms_ending"

    val FATE_PERKS: List<FatePerk> = listOf(
        FatePerk("sword_bone", "剑骨天生", MS_SLAY_NEMESIS, "斩杀一次道途宿敌", "开局自带 150 灵石与「清霜剑」初胚"),
        FatePerk("pill_ember", "丹火余韵", MS_JINDAN, "突破至金丹期", "开局自带一阶丹炉与 3 株灵草"),
        FatePerk("past_wisdom", "宿慧不昧", MS_SECRET_REALM, "通关一次五步秘境", "开局自带残卷×2 与悟性印记"),
        FatePerk("astral_fortune", "星穹眷顾", MS_ENDING, "达成任意仙人期终局", "开局自带 300 灵石与续命丹×1"),
    )

    @Serializable
    data class Archive(
        val totalRuns: Int = 0,
        val highestTier: Int = 0,
        val discoveredTechniques: Set<String> = emptySet(),
        val discoveredArtifacts: Set<String> = emptySet(),
        val discoveredRecipes: Set<String> = emptySet(),
        val discoveredRegions: Set<String> = emptySet(),
        val endingsUnlocked: Set<String> = emptySet(),
        val milestones: Set<String> = emptySet(),
    ) {
        fun unlockedFates(): List<FatePerk> = FATE_PERKS.filter { it.milestoneId in milestones }

        fun completionPct(): Int {
            val total = ContentCatalog.TECHNIQUES.size +
                ContentCatalog.ARTIFACTS.size +
                ContentCatalog.RECIPES.size +
                ContentCatalog.REGIONS.size
            if (total <= 0) return 0
            val got = discoveredTechniques.size +
                discoveredArtifacts.size +
                discoveredRecipes.size +
                discoveredRegions.size
            return ((got * 100) / total).coerceIn(0, 100)
        }
    }

    /** 将一局 [RunState] 的图鉴发现与里程碑无损并入全局档案。 */
    fun record(archive: Archive, state: RunState, secretRealmCleared: Boolean = false): Archive {
        val nextMilestones = archive.milestones.toMutableSet()
        if (state.tier >= 2) nextMilestones += MS_JINDAN
        if (state.nemesis?.dead == true) nextMilestones += MS_SLAY_NEMESIS
        if (secretRealmCleared) nextMilestones += MS_SECRET_REALM
        if (state.ending.isNotEmpty()) nextMilestones += MS_ENDING

        val nextEndings = archive.endingsUnlocked.toMutableSet()
        if (state.ending.isNotEmpty()) nextEndings += state.ending
        if (state.dead && state.ending.isEmpty()) nextEndings += "death_tier_${state.tier}"

        return archive.copy(
            totalRuns = maxOf(archive.totalRuns, state.pastLives + 1),
            highestTier = maxOf(archive.highestTier, state.tier),
            discoveredTechniques = archive.discoveredTechniques + state.techniques,
            discoveredArtifacts = archive.discoveredArtifacts + state.artifacts.map { it.catalogId },
            discoveredRecipes = archive.discoveredRecipes + state.recipes,
            discoveredRegions = archive.discoveredRegions + state.locationId,
            endingsUnlocked = nextEndings,
            milestones = nextMilestones,
        )
    }

    /** 将已解锁的天命遗泽注入新开局状态（安全可叠加）。 */
    fun applyUnlockedFates(state: RunState, archive: Archive): RunState {
        var next = state
        for (perk in archive.unlockedFates()) {
            when (perk.id) {
                "sword_bone" -> next = next.copy(spiritStones = next.spiritStones + 150)
                "pill_ember" -> next = next.copy(furnaceLevel = maxOf(next.furnaceLevel, 1)).withItemDelta("lingcao", 3)
                "past_wisdom" -> next = next.withItemDelta("canjuan", 2)
                "astral_fortune" -> next = next.copy(spiritStones = next.spiritStones + 300).withItemDelta("xuming_dan", 1)
            }
        }
        return next
    }
}

/** 独立持久化 `meta.json`（与单局存档完全隔离，不随删档丢失）。 */
class MetaStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val file: File get() = File(dir, "meta.json")

    fun load(): MetaArchive.Archive = runCatching {
        if (!file.exists()) return MetaArchive.Archive()
        json.decodeFromString<MetaArchive.Archive>(file.readText())
    }.getOrDefault(MetaArchive.Archive())

    fun save(archive: MetaArchive.Archive) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "meta.json.tmp")
            tmp.writeText(json.encodeToString(archive))
            tmp.renameTo(file)
        }
    }
}
