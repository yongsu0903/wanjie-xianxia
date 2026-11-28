package com.donghan.wanjie.engine

import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * 存档读写。
 *
 * ## 关键设计：原子写
 *
 * 直接往目标文件写，一旦写到一半掉电/被杀进程，**旧存档也跟着毁了** ——
 * 玩家丢的是整局进度。所以走 `写临时文件 → fsync → rename`：
 * rename 在同一文件系统上是原子的，要么完整旧档、要么完整新档，没有中间态。
 *
 * ## 与界面无关
 *
 * 本类只认目录路径，不依赖 Android API —— 这样无头测试能直接跑真实读写，
 * 而不是靠 mock（mock 测不出 rename 与编码问题）。
 */
class SaveStore(private val dir: File) {

    init {
        if (!dir.exists()) dir.mkdirs()
    }

    private fun fileFor(slot: Int): File = File(dir, "save_$slot.json")
    private fun tmpFor(slot: Int): File = File(dir, "save_$slot.json.tmp")

    /** 存档元信息，供存档界面列表显示（不必反序列化整份存档）。 */
    data class SlotInfo(
        val slot: Int,
        val exists: Boolean,
        val name: String = "",
        val title: String = "",
        val realm: String = "",
        val ageYears: Int = 0,
        val elapsedDays: Int = 0,
        val tier: Int = 0,
        val savedAtMillis: Long = 0L,
    )

    /** 写档。[slot] 通常 0–2。 */
    fun save(slot: Int, state: RunState): Result<File> = runCatching {
        val json = JsonText.pretty.encodeToString(RunState.serializer(), state)
        val target = fileFor(slot)
        val tmp = tmpFor(slot)

        tmp.writeText(json, Charsets.UTF_8)
        // 先落盘再改名：确保 rename 之后内容真的在磁盘上，而不是还在页缓存里
        java.io.FileOutputStream(tmp, true).use { it.fd.sync() }

        if (target.exists() && !target.delete()) {
            error("无法覆盖旧存档：${target.absolutePath}")
        }
        if (!tmp.renameTo(target)) {
            error("存档改名失败：${tmp.absolutePath} → ${target.absolutePath}")
        }
        target
    }

    /** 读档。文件不存在或内容损坏都返回 failure，不抛到调用方。 */
    fun load(slot: Int): Result<RunState> = runCatching {
        val f = fileFor(slot)
        require(f.exists()) { "存档不存在：${f.absolutePath}" }
        val text = f.readText(Charsets.UTF_8)
        JsonText.pretty.decodeFromString(RunState.serializer(), text)
    }

    fun delete(slot: Int): Boolean {
        // 临时文件一起清掉，否则「删档后还占着空间」且下次写会撞上残留
        tmpFor(slot).delete()
        return !fileFor(slot).exists() || fileFor(slot).delete()
    }

    /**
     * 枚举全部槽位。
     *
     * 只读顶层字段拼 [SlotInfo]，不反序列化整份存档 ——
     * 3 个槽位的列表页没必要把三份完整状态都解出来。
     */
    fun listSlots(slots: Int = 3): List<SlotInfo> = (0 until slots).map { slot -> slotInfo(slot) }

    /**
     * 单个槽位的元信息，**含自动存档槽**。
     *
     * ⚠ 有了这个才轮到 [listSlots] 拆开：存档界面要同时列出手动槽与自动槽，
     * 而 `listSlots(3)` 只枚举 0..2，从来没包含过自动槽 ——
     * 结果自动存档那一栏永远显示「空档位」，哪怕应用刚刚就是从它读档进来的。
     * 玩家会以为自动存档是空的，而且那一栏的「读」按钮永远是灰的。
     */
    fun slotInfo(slot: Int): SlotInfo {
        val f = fileFor(slot)
        if (!f.exists()) return SlotInfo(slot = slot, exists = false)
        return runCatching {
            val root = JsonText.pretty.parseToJsonElement(f.readText(Charsets.UTF_8)) as JsonObject
            val elapsed = JsonText.int(root, "elapsedDays")
            val tier = JsonText.int(root, "tier")
            SlotInfo(
                slot = slot,
                exists = true,
                // 全部经 JsonText —— 直接取 jsonPrimitive.content 会把显式 null 读成字符串 "null"
                name = JsonText.str(root, "name"),
                title = JsonText.str(root, "title"),
                realm = RealmCatalog.fullNameOf(tier, JsonText.int(root, "sublevel")),
                ageYears = Lifespan.ageYears(elapsed, Lifespan.DEFAULT_START_AGE),
                elapsedDays = elapsed,
                tier = tier,
                savedAtMillis = f.lastModified(),
            )
        }.getOrElse {
            // 存档损坏：仍然列出来（让玩家能删掉），但标明不可读
            SlotInfo(slot = slot, exists = true, name = "（存档损坏）")
        }
    }

    /** 自动存档槽。与手动槽分开，避免自动存覆盖玩家手动存的进度。 */
    fun autosave(state: RunState): Result<File> = save(AUTO_SLOT, state)

    fun loadAutosave(): Result<RunState> = load(AUTO_SLOT)

    companion object {
        /** 自动存档占用的槽位号（手动槽用 0–2）。 */
        const val AUTO_SLOT = 9
    }
}
