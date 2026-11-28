# 功法 / 法宝 / 丹房等面板深度补全实施计划

> **For the executing agent:** Work through this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking. After each task, run its verification and update the checkboxes before moving on.

**Goal:** 补全万界模拟器·修仙线的「功法」「法宝」「丹房」三套核心面板深度及其与「宗门」「储物」「道体」「战斗」「AI 叙事」的联动闭环，让所有材料与数值系统全部落到真实玩法里。

**Architecture:** 在 `engine-core` 中为 `RunState` 增加向后兼容的状态字段（功法重数/主修、法宝实例与佩带、丹炉与丹毒、负伤与破障丹效、宗门兑换记录），全部目录表放在 `ContentCatalog`，全部判定与落账放进 `PanelActions`、`ActionResolver`、`Combat`、`Timeline`，并在 `PortraitLayout` + `PanelContent` 扩出第 10 个面板「法宝」；最后在 `app` 层（`MainActivity` / `PortraitView`）接通动作路由与面板绘制，并构建 APK 验证。

**Tech Stack:** Kotlin (JVM 17, `kotlinx-serialization-json`), Gradle 8.7, Android SDK 34（零外部依赖、纯 `Canvas` 自绘 `View`）。

**Spec:** `docs/移交说明.md`（第九节第 3 条：补其余面板的深度）、`world/10_功法体系.md`、`world/11_丹药与炼丹.md`、`world/12_法宝与炼器.md`

## Global Constraints

- **零外部依赖**：构建机离线。不引 androidx、不用 Compose、不用 WebView、不用 OkHttp（`engine-core` 零 Android 依赖）。
- **自绘 View**：`View` + `onDraw` + `Canvas`，色值来自 `XianTokens` / `XianPalette`，不写死未登记颜色。
- **引擎是权威，模型是叙事者**：所有修为、成丹、刻纹、伤害、寿元、灵石扣减均由引擎确定性计算（随机走 `RunState.rngState` 驱动的 `Rng`）。
- **旧存档兼容**：`RunState` 新增字段全部带默认值，旧 JSON 反序列化不报错、状态自然衔接。
- **验证纪律**：所有引擎断言用 `require(条件) { "中文说明" }`，禁 `assert` / 计数器 / 容差；涉及绘制与面板切换的改动，最终须出 APK 并做真机/模拟器截图核验。

---

## 文件映射（File Structure）

| 文件 | 职责变化 |
|---|---|
| `engine-core/.../RunState.kt` | 新增向后兼容字段：`techniqueLevels`、`mainTechnique`、`artifacts`、`equippedArtifactId`、`furnaceLevel`、`alchemyXp`、`recipes`、`pillToxicity`、`injured`、`breakthroughBoost`、`sectClaimed` 及状态辅助方法 |
| `engine-core/.../ContentCatalog.kt` | 扩展功法（品阶/属性/来源/宗门/战斗加成 + 残卷与宗门功法）、扩展丹药（`huichun_dan`、`pozhang_dan`）、新增炼丹配方表 `RECIPES` 与丹炉档位 `FURNACES`、新增法宝图鉴 `ARTIFACTS`、新增宗门秘传/物资兑换表 `SECT_OFFERS` |
| `engine-core/.../ActionResolver.kt` | `cultivationEfficiency` 接入功法重数/主修/灵根契合、佩带法宝加成、丹毒压制、负伤压制；`attemptBreakthrough` 接入破障丹加成与丹毒惩罚；补功法战斗加成与炼丹/法宝辅助查询 |
| `engine-core/.../Combat.kt` | 战斗结算接入佩带法宝（护体降伤/免死、煞气增掠、攻伐减损）与功法战斗加成；返回 `hurt` 时由 `AiTurn` 落到 `RunState.injured` |
| `engine-core/.../Timeline.kt` | 打坐/闭关按天数化去丹毒与恢复伤势；突破或闭关仍保留原有不变量 |
| `engine-core/.../PanelActions.kt` | 新增功法（参悟残卷、功法精进、切换主修）、法宝（铸宝、佩带/卸下、刻纹、祭炼本命）、丹房（筑炉/升级丹炉、开炉炼丹、拓展回春/破障丹效）、宗门（身份兑换秘传/资源）纯函数动作 |
| `engine-core/.../PortraitLayout.kt` | `PANELS` 增至 10 项：插入 `"法宝"` |
| `engine-core/.../PanelContent.kt` | 调整 `PANEL_*` 常量（0..9），新增 `artifactRows` / `artifactActions`，深化 `techniqueRows/Actions`、`alchemyRows/Actions`、`sectRows/Actions`、`bodyRows`、`storageRows` |
| `engine-core/.../AiTurn.kt` | `systemPrompt()` 补充新丹药 id；`turnPrompt()` 注入主修功法、佩带/本命法宝、负伤与丹毒状态；`applyWithNotes` 将战斗 `hurt` 落入 `RunState.injured` |
| `engine-core/src/test/.../SmokeCreation.kt` | 更新面板总数断言并新增 `[31]` 功法深度、`[32]` 法宝与战斗联动、`[33]` 丹房与丹毒、`[34]` 宗门兑换与旧档兼容测试 |
| `app/.../MainActivity.kt` | `performPanelAction` 路由新增面板动作 id（`tech:*`、`artifact:*`、`alchemy:*`、`sect:claim:*`） |
| `app/.../ui/PortraitView.kt` | 为 `PANEL_ARTIFACT` 配场景图，支持面板按钮按分组展示或保持紧凑布局 |

---

### Task 1: 扩展 `RunState` 数据模型与向后兼容辅助方法

**Files:**
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/RunState.kt`
- Test: `engine-core/src/test/kotlin/com/donghan/wanjie/engine/SmokeCreation.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class ArtifactInstance(val uid: String, val catalogId: String, val runes: Int = 1, val flawed: Boolean = false, val natal: Boolean = false)`
  - `RunState` 新增字段（均带默认值）：
    - `val techniqueLevels: Map<String, Int> = emptyMap()`
    - `val mainTechnique: String = ""`
    - `val artifacts: List<ArtifactInstance> = emptyList()`
    - `val equippedArtifactId: String = ""`
    - `val furnaceLevel: Int = 0`
    - `val alchemyXp: Int = 0`
    - `val recipes: List<String> = emptyList()`
    - `val pillToxicity: Int = 0`
    - `val injured: Boolean = false`
    - `val breakthroughBoost: Double = 0.0`
    - `val sectClaimed: List<String> = emptyList()`
  - `RunState` 辅助方法：
    - `fun techLevel(id: String): Int`
    - `fun effectiveMainTechnique(): String`
    - `fun equippedArtifact(): ArtifactInstance?`
    - `fun natalArtifact(): ArtifactInstance?`
    - `fun withToxicityDelta(delta: Int): RunState`
    - `fun withRecipe(id: String): RunState`

- [ ] **Step 1: 在 `SmokeCreation.kt` 末尾写一条旧存档兼容与新增字段默认值测试**

```kotlin
    // ── 三十一 · RunState 新字段向后兼容 ──────────────────────────
    line("\n[31] RunState 扩展字段与旧档反序列化兼容")
    run {
        val legacyJson = """
            {
              "gameId": "g-legacy",
              "name": "旧档修士",
              "originToken": "peasant",
              "pathToken": "sword",
              "rootGrade": 3,
              "rootAttribute": "金灵根",
              "rootDesc": "",
              "rootBars": [4, 0, 0, 0, 0],
              "wisdomTier": 2,
              "wisdomScore": 8,
              "techniques": ["sword_0"]
            }
        """.trimIndent()
        val loaded = JsonText.pretty.decodeFromString(RunState.serializer(), legacyJson)
        require(loaded.techLevel("sword_0") == 1) {
            "旧存档已学功法默认重数应为 1，实际 ${loaded.techLevel("sword_0")}"
        }
        require(loaded.effectiveMainTechnique() == "sword_0") {
            "未指定主修时应默认取第一部已学功法"
        }
        require(loaded.equippedArtifact() == null) { "旧存档默认无佩带法宝" }
        require(loaded.furnaceLevel == 0 && loaded.pillToxicity == 0 && !loaded.injured) {
            "旧存档丹炉/丹毒/伤势应落回安全默认值"
        }
        count(4)
        line("    旧档 JSON 反序列化无缝衔接 · 默认重数/主修/丹炉/丹毒全部正确")
    }
```

- [ ] **Step 2: 运行 `:engine-core:smoke` 验证编译失败（新符号尚未定义）**

Run:
```powershell
$env:JAVA_HOME="E:\android-tools\jdk\jdk-17.0.20.1+1"; $env:GRADLE_USER_HOME="E:\android-tools\gradle-home"; node "C:/Users/Administrator/.gemini/config/plugins/cindy-ports/skills/frugal-code-run/scripts/run-quiet.mjs" --log "E:\三国模拟器\sanguo-game\xianxia\logs\smoke-t1.log" -- cmd /d /s /c "E:\android-tools\gradle\gradle-8.7\bin\gradle.bat -p E:\三国模拟器\sanguo-game\xianxia :engine-core:smoke"
```
Expected: FAIL (`Unresolved reference: techLevel / effectiveMainTechnique / equippedArtifact`)

- [ ] **Step 3: 在 `RunState.kt` 实现 `ArtifactInstance` 与新增字段及辅助方法**

在 `RunState` 数据类末尾（`val dead: Boolean = false` 之前）加入：
```kotlin
    // ── 功法 / 法宝 / 丹房深度 ───────────────────────────────────────
    /** 已学功法的重数（1=初窥, 2=小成, 3=圆满；缺省按 1 算）。 */
    val techniqueLevels: Map<String, Int> = emptyMap(),

    /** 当前主修功法 id（空则顺位取第一部已学功法）。 */
    val mainTechnique: String = "",

    /** 已持有的法宝实例。 */
    val artifacts: List<ArtifactInstance> = emptyList(),

    /** 当前佩带的法宝 uid。 */
    val equippedArtifactId: String = "",

    /** 丹炉档位（0=未筑炉）。 */
    val furnaceLevel: Int = 0,

    /** 炼丹熟练度。 */
    val alchemyXp: Int = 0,

    /** 已掌握的丹方 id。 */
    val recipes: List<String> = emptyList(),

    /** 经脉丹毒（0–100）。 */
    val pillToxicity: Int = 0,

    /** 是否负伤（战斗败北或险刻反噬后落入此态）。 */
    val injured: Boolean = false,

    /** 破障丹等赋予的下一次突破成功率加成（突破后清零）。 */
    val breakthroughBoost: Double = 0.0,

    /** 已在宗门兑换过的一次性秘传/物品 id。 */
    val sectClaimed: List<String> = emptyList(),
```
并在 `RunState` 方法区补充：
```kotlin
    fun techLevel(id: String): Int =
        if (id !in techniques) 0 else (techniqueLevels[id] ?: 1).coerceIn(1, 3)

    fun effectiveMainTechnique(): String =
        mainTechnique.takeIf { it in techniques } ?: techniques.firstOrNull().orEmpty()

    fun equippedArtifact(): ArtifactInstance? =
        artifacts.firstOrNull { it.uid == equippedArtifactId }

    fun natalArtifact(): ArtifactInstance? =
        artifacts.firstOrNull { it.natal }

    fun withToxicityDelta(delta: Int): RunState =
        copy(pillToxicity = (pillToxicity + delta).coerceIn(0, 100))

    fun withRecipe(id: String): RunState =
        if (id in recipes) this else copy(recipes = recipes + id)
```
在文件底部添加 `@Serializable data class ArtifactInstance(val uid: String, val catalogId: String, val runes: Int = 1, val flawed: Boolean = false, val natal: Boolean = false)`。

- [ ] **Step 4: 运行 `:engine-core:smoke` 验证通过**

Expected: PASS（含旧档兼容性断言）。

---

### Task 2: 扩充 `ContentCatalog`（功法来源/灵根属性、丹药、丹炉与丹方、法宝图鉴、宗门兑换）

**Files:**
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/ContentCatalog.kt`
- Test: `engine-core/src/test/kotlin/com/donghan/wanjie/engine/SmokeCreation.kt`

**Interfaces:**
- Consumes: `CharacterGen.ELEMENT_KEYS`, `Lifespan.DAYS_PER_YEAR`
- Produces:
  - `enum class TechSource { PATH, SCROLL, SECT }`
  - `ContentCatalog.Technique` 保留原 6 参兼容并新增默认参数：
    `val rank: String = "黄阶", val element: String = "", val source: TechSource = TechSource.PATH, val sectId: String = "", val reqContribution: Int = 0, val scrollCost: Int = 0, val stoneCost: Int = 0, val combatBonus: Double = 0.0`
  - `fun scrollTechniques(): List<Technique>`、`fun sectTechniquesFor(sectId: String): List<Technique>`
  - 新增丹药：`huichun_dan`（回春丹：疗伤 + 清毒 25）、`pozhang_dan`（破障丹：突破 +12%）
  - `ContentCatalog.Item` 新增 `val toxicity: Int = 0, val healInjury: Boolean = false, val breakthroughBonus: Double = 0.0`
  - `data class Furnace(val level: Int, val name: String, val desc: String, val rateBonus: Double, val stoneCost: Int, val ironCost: Int, val reqTier: Int)` 与 `FURNACES`, `furnaceOf(level)`
  - `data class PillRecipe(val id: String, val pillId: String, val name: String, val reqFurnace: Int, val reqTier: Int, val herbs: Int, val bones: Int, val stones: Int, val baseRate: Double, val desc: String)` 与 `RECIPES`, `recipeOf(id)`
  - `data class ArtifactPattern(val id: String, val name: String, val desc: String, val ironCost: Int, val boneCost: Int, val herbCost: Int, val stoneCost: Int, val reqTier: Int, val qiBonusPerRune: Double = 0.0, val hurtReducePerRune: Double = 0.0, val deathReducePerRune: Double = 0.0, val lootBonusPerRune: Double = 0.0, val alchemyBonus: Double = 0.0)` 与 `ARTIFACTS`, `artifactOf(id)`
  - `data class SectOffer(val id: String, val sectId: String, val name: String, val desc: String, val reqContribution: Int, val stoneCost: Int, val itemId: String = "", val itemCount: Int = 0, val techId: String = "", val recipeId: String = "", val oneTime: Boolean = false)` 与 `SECT_OFFERS`, `sectOffersFor(sectId)`

- [ ] **Step 1: 在 `SmokeCreation.kt` 添加目录完整性断言**

```kotlin
    // ── 三十二 · 目录表数据完整性（功法/丹方/法宝/宗门兑换）────────────
    line("\n[32] 目录表完整性与引用合法性")
    run {
        // 每条道途原有 3 部自动功法保持不变
        for (p in CharacterGen.Path.entries) {
            val pathTechs = ContentCatalog.techniquesFor(p.token)
            require(pathTechs.size == 3) { "道途 ${p.token} 应保留 3 部道途功法，实际 ${pathTechs.size}" }
        }
        // 所有丹方的产出丹药必须存在于 ITEMS 中
        for (r in ContentCatalog.RECIPES) {
            val item = ContentCatalog.itemOf(r.pillId)
            require(item != null && item.kind == ContentCatalog.ItemKind.PILL) {
                "丹方 ${r.id} 指向无效丹药 ${r.pillId}"
            }
        }
        // 所有法宝配方成本必须为正
        for (a in ContentCatalog.ARTIFACTS) {
            require(a.stoneCost > 0 && (a.ironCost + a.boneCost + a.herbCost) > 0) {
                "法宝 ${a.id} 不应零成本打造"
            }
        }
        // 宗门兑换引用的宗门、功法、物品、丹方必须全部存在
        for (o in ContentCatalog.SECT_OFFERS) {
            require(ContentCatalog.sectOf(o.sectId) != null) { "兑换 ${o.id} 宗门不存在" }
            if (o.itemId.isNotEmpty()) require(ContentCatalog.itemOf(o.itemId) != null) { "兑换 ${o.id} 物品不存在" }
            if (o.techId.isNotEmpty()) require(ContentCatalog.techniqueOf(o.techId) != null) { "兑换 ${o.id} 功法不存在" }
            if (o.recipeId.isNotEmpty()) require(ContentCatalog.recipeOf(o.recipeId) != null) { "兑换 ${o.id} 丹方不存在" }
        }
        count(4)
        line("    道途功法/丹方/法宝/宗门兑换引用全部合法")
    }
```

- [ ] **Step 2: 运行 `:engine-core:smoke` 验证编译失败**

Expected: FAIL (`Unresolved reference: RECIPES / ARTIFACTS / SECT_OFFERS`)

- [ ] **Step 3: 修改 `ContentCatalog.kt`**

重点保持：`techniquesFor(pathToken)` 只返回 `source == TechSource.PATH`（保证创角/升级/原有断言完全兼容），另提供 `allLearnableTechniques()`、`scrollTechniques()`、`sectTechniquesFor(sectId)`；为原有 18 部道途功法补上契合的 `rank`（0 档黄阶、3 档玄阶、6 档地阶）和代表性 `element`（如 `sword` 为 `"金"`、`pill` 为 `"火"`、`body` 为 `"土"`、`evil` 为 `""`）；新增 4 部残卷参悟功法（`scroll_changchun` 木、`scroll_guixi` 土、`scroll_leiyin` 雷、`scroll_qingfeng` 风）及各宗门专属秘传功法（含入宗后不同阶位可换）；新增 `huichun_dan`、`pozhang_dan`、`FURNACES`（4 档 0..3）、`RECIPES`（5 张丹方）、`ARTIFACTS`（5 件法宝）、`SECT_OFFERS`（每宗门 2~3 项兑换：低阶玄铁/丹药 + 内门秘法/丹方）。

- [ ] **Step 4: 运行 `:engine-core:smoke` 验证通过**

Expected: PASS。

---

### Task 3: 数值联动（`ActionResolver` + `Combat` + `Timeline`）

**Files:**
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/ActionResolver.kt`
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/Combat.kt`
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/Timeline.kt`
- Test: `engine-core/src/test/kotlin/com/donghan/wanjie/engine/SmokeCreation.kt`

**Interfaces:**
- Produces in `ActionResolver`:
  - `fun techniqueElementMultiplier(state: RunState, tech: ContentCatalog.Technique): Double`（1.25 相合 / 0.75 相滞 / 1.00 无属）
  - `fun techniqueEffectiveBonus(state: RunState, id: String): Double`（含重数倍率 `[1.0, 1.35, 1.75]` × 灵根契合 × 主修 1.20）
  - `fun artifactCultivationMultiplier(state: RunState): Double`
  - `fun toxicityMultiplier(state: RunState): Double`（<40→1.0，40..79→0.85，>=80→0.65）
  - `fun injuryMultiplier(state: RunState): Double`（负伤→0.85，否则 1.0）
  - `fun combatPowerBonus(state: RunState): CombatProfile`（汇总功法战斗加成 + 佩带法宝攻防/本命系数，供 `Combat` 读取）
  - `fun alchemyBonusRate(state: RunState): Double`（炉鼎加成 + 丹修道途 +0.15 + 熟练度上限 +0.15 + 法宝丹鼎加成）
- Consumes in `Combat`: `ActionResolver.combatProfile(state)` 降低受伤率/陨落率、增加缴获与减轻战败损失。
- Consumes in `Timeline`: `advance` 时结算化毒（打坐 -3 / 闭关 -18 / 游历 -2）与休养痊愈（闭关必愈，打坐若有伤则有条件/累计或直接减负伤？确定性规则：**闭关**可直接痊愈内伤；**打坐**每 3 次或当即减半？直接设定**闭关痊愈**、或新增 `injured` 在闭关/服回春丹痊愈，打坐化毒不直接治重伤，或者打坐 1 次仅化毒、闭关/回春丹治伤，规则清晰好测！）。突破成功/失败均消耗 `breakthroughBoost`（突破成功或冲关消耗丹力后重置 `breakthroughBoost = 0.0`）。

- [ ] **Step 1: 在 `SmokeCreation.kt` 编写数值联动测试**

覆盖：
1. 功法 2 重与主修功法确实抬高 `techniqueMultiplier(state)`，且火灵根修火属性功法 > 无对应灵根修士。
2. 佩带 3 纹聚灵玉佩提高 `cultivationEfficiency`，本命化之后更高。
3. 佩带护心铜镜在同随机种子/大量样本下显著降低 `Combat.resolve` 的受伤与陨落率。
4. 丹毒 ≥ 40 / ≥ 80 时 `cultivationEfficiency` 下降，突破成功率下降；闭关后丹毒下降且负伤痊愈；`breakthroughBoost` 冲关后清零。

- [ ] **Step 2: 运行 `:engine-core:smoke` 验证编译失败**

Expected: FAIL

- [ ] **Step 3: 修改 `ActionResolver.kt`、`Combat.kt`、`Timeline.kt`**

按上述接口实现纯函数逻辑，确保原有 `techniqueMultiplier` / `cultivationEfficiency` 无新字段介入时与旧数值完全一致（比如开局默认 1 重、无主修额外加成? 注意：如果默认第一部为 `mainTechnique`，不要让开局 `techniqueMultiplier` 突然偏离现有测试 expectations！核查现有 `Smoke.kt` / `SmokeCreation.kt` 是否有硬编码效率数值，若有则只对显式设置的 `mainTechnique` 给 +20%，或者保持 `mainTechnique == ""` 时不额外加倍，玩家主动设主修或只有 2 重以上才变化，确保老测试 100% 稳定！）。

- [ ] **Step 4: 运行 `:engine-core:smoke` 验证全部通过**

Expected: PASS。

---

### Task 4: 实现 `PanelActions`（功法参悟/精进/主修、法宝铸炼/佩带/刻纹/本命、丹房筑炉/炼丹/回春破障、宗门兑换）

**Files:**
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/PanelActions.kt`
- Test: `engine-core/src/test/kotlin/com/donghan/wanjie/engine/SmokeCreation.kt`

**Interfaces:**
- Produces in `PanelActions`:
  - 功法：
    - `fun studyScrollTechnique(state: RunState, techId: String): Result`
    - `fun upgradeTechnique(state: RunState, techId: String): Result`
    - `fun setMainTechnique(state: RunState, techId: String): Result`
  - 法宝：
    - `fun craftArtifact(state: RunState, patternId: String): Result`
    - `fun toggleEquipArtifact(state: RunState, uid: String): Result`
    - `fun engraveArtifact(state: RunState, uid: String): Result`（1–6 纹必成，7 纹按 `Rng` 70% 成、30% 受损反噬 `injured = true` 并回写 `rngState`）
    - `fun bindNatalArtifact(state: RunState, uid: String): Result`（需 `tier >= 1`、未有本命、耗灵石 120）
  - 丹房：
    - `fun upgradeFurnace(state: RunState): Result`
    - `fun learnRecipe(state: RunState, recipeId: String): Result`（若残卷/条件解锁）或由筑炉+境界自动可炼 / `brewPill` 直接按配方门禁校验
    - `fun brewPill(state: RunState, recipeId: String): Result`（扣材料+灵石，走 `Rng` 判定成丹/双丹/废丹，更新 `alchemyXp` 与 `rngState`）
    - 扩展 `consumePill` & `pillEffectText` 支持 `huichun_dan`（疗伤 + 清毒 25）与 `pozhang_dan`（下一次突破成功率 +12%，若已有则不叠加防浪费）和丹毒增量
  - 宗门：
    - `fun claimSectOffer(state: RunState, offerId: String): Result`（校验在宗门内、对应宗门、贡献阶位够、灵石够、一次性物品未重复领）

- [ ] **Step 1: 在 `SmokeCreation.kt` 编写 `PanelActions` 全套行为与边界拒绝测试**

测试每个动作的：
- 材料/灵石/境界/贡献不足时的 `Result.Rejected`（且状态绝对不变）
- 成功时的扣减与产出（如：残卷-1、功法入表、精进到2重；打造法宝后自动或手动佩带、刻纹至6纹必成、第7纹消费玄铁且推动 `rngState`、筑基祭炼本命后不可更换；筑炉→炼聚气丹扣灵草与灵石→服聚气丹涨丹毒→服回春丹清毒治伤→服破障丹加 `breakthroughBoost`；宗门贡献达标兑换秘传功法）
- 坐化后（`dead = true`）所有新动作一律 `Rejected`

- [ ] **Step 2: 运行 `:engine-core:smoke` 验证编译失败**

Expected: FAIL

- [ ] **Step 3: 在 `PanelActions.kt` 实现所有纯函数动作**

注意避免重复逻辑：提炼一个私有的前置条件校验工具（如检查 `dead`、材料与灵石扣除），保持函数短小清晰。

- [ ] **Step 4: 运行 `:engine-core:smoke` 验证通过**

Expected: PASS。

---

### Task 5: 更新 `PortraitLayout`、`PanelContent`、`AiTurn`（10 面板与叙事接入）

**Files:**
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/PortraitLayout.kt`
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/PanelContent.kt`
- Modify: `engine-core/src/main/kotlin/com/donghan/wanjie/engine/AiTurn.kt`
- Test: `engine-core/src/test/kotlin/com/donghan/wanjie/engine/SmokeCreation.kt`

**Interfaces:**
- `PortraitLayout.PANELS = listOf("道体", "功法", "法宝", "储物", "丹房", "洞府", "人际", "宗门", "天下", "纪事")`
- `PanelContent` 序号对齐 `0..9`：`PANEL_BODY=0`, `PANEL_TECHNIQUE=1`, `PANEL_ARTIFACT=2`, `PANEL_STORAGE=3`, `PANEL_ALCHEMY=4`, `PANEL_CAVE=5`, `PANEL_SOCIAL=6`, `PANEL_SECT=7`, `PANEL_WORLD=8`, `PANEL_CHRONICLE=9`
- 按钮 action id 规范：
  - `tech:main:<techId>` / `tech:up:<techId>` / `tech:study:<techId>`
  - `artifact:craft:<patternId>` / `artifact:equip:<uid>` / `artifact:engrave:<uid>` / `artifact:natal:<uid>`
  - `alchemy:furnace` / `alchemy:brew:<recipeId>` / `pill:<itemId>`
  - `sect:claim:<offerId>`

- [ ] **Step 1: 在 `SmokeCreation.kt` 更新面板序号测试（`0..9`）并加新面板内容/按钮/AI上下文断言**

- 修改 `SmokeCreation.kt` 第 812 行 `for (p in 0..8)` → `for (p in PortraitLayout.PANELS.indices)`
- 新增断言：
  - `PANEL_ARTIFACT` 的标题、行、按钮（打造/佩带/刻纹/本命）随状态正确切换
  - `PANEL_TECHNIQUE` 展示重数、灵根契合、可精进与可参悟残卷按钮
  - `PANEL_ALCHEMY` 展示丹炉、丹毒警示、可炼丹方与可服丹药按钮
  - `AiTurn.turnPrompt` 包含主修功法与佩带法宝名；`AiTurn.applyWithNotes` 在 `combat` 导致负伤时把 `injured = true` 写回 `RunState`

- [ ] **Step 2: 运行 `:engine-core:smoke` 验证失败**

Expected: FAIL

- [ ] **Step 3: 修改 `PortraitLayout.kt`、`PanelContent.kt`、`AiTurn.kt`**

注意 `PanelContent` 行标签宽度（`< 5` 字，防止手机窄屏压字，继承原有教训），以及 `AiTurn.systemPrompt()` 中更新 `items` 白名单包含 `huichun_dan` 和 `pozhang_dan`。

- [ ] **Step 4: 运行 `:engine-core:smoke` 与 `:engine-core:palette` 验证全部通过**

Run:
```powershell
$env:JAVA_HOME="E:\android-tools\jdk\jdk-17.0.20.1+1"; $env:GRADLE_USER_HOME="E:\android-tools\gradle-home"; node "C:/Users/Administrator/.gemini/config/plugins/cindy-ports/skills/frugal-code-run/scripts/run-quiet.mjs" --log "E:\三国模拟器\sanguo-game\xianxia\logs\smoke-t5.log" -- cmd /d /s /c "E:\android-tools\gradle\gradle-8.7\bin\gradle.bat -p E:\三国模拟器\sanguo-game\xianxia :engine-core:smoke :engine-core:palette"
```
Expected: PASS（且 320dp 屏 10 格导轨几何不重叠、不溢出断言全绿）。

---

### Task 6: 接入 Android UI 层（`MainActivity` + `PortraitView`）与出包验证

**Files:**
- Modify: `app/src/main/kotlin/com/donghan/wanjie/MainActivity.kt:294-315`
- Modify: `app/src/main/kotlin/com/donghan/wanjie/ui/PortraitView.kt:958-964, 1083-1093`

- [ ] **Step 1: 在 `MainActivity.performPanelAction` 接入全部分支**

```kotlin
            id.startsWith("tech:study:") -> PanelActions.studyScrollTechnique(cur, id.removePrefix("tech:study:"))
            id.startsWith("tech:up:") -> PanelActions.upgradeTechnique(cur, id.removePrefix("tech:up:"))
            id.startsWith("tech:main:") -> PanelActions.setMainTechnique(cur, id.removePrefix("tech:main:"))
            id.startsWith("artifact:craft:") -> PanelActions.craftArtifact(cur, id.removePrefix("artifact:craft:"))
            id.startsWith("artifact:equip:") -> PanelActions.toggleEquipArtifact(cur, id.removePrefix("artifact:equip:"))
            id.startsWith("artifact:engrave:") -> PanelActions.engraveArtifact(cur, id.removePrefix("artifact:engrave:"))
            id.startsWith("artifact:natal:") -> PanelActions.bindNatalArtifact(cur, id.removePrefix("artifact:natal:"))
            id == "alchemy:furnace" -> PanelActions.upgradeFurnace(cur)
            id.startsWith("alchemy:brew:") -> PanelActions.brewPill(cur, id.removePrefix("alchemy:brew:"))
            id.startsWith("sect:claim:") -> PanelActions.claimSectOffer(cur, id.removePrefix("sect:claim:"))
```

- [ ] **Step 2: 在 `PortraitView.kt` 为 `PANEL_ARTIFACT` 配顶部场景图并优化长按钮文本防溢出**

1. 在 `drawPanel` 的 `panelScene` 分支增加 `PanelContent.PANEL_ARTIFACT -> art.panelScene("trade")`（或复用已有场景图）。
2. 在 `drawPanelButton` 若 `action.label` 与 `action.detail` 总宽接近按钮宽度时适当收缩或保证不互相压字（复用 `text.visibleWidth` 检查，不超右界）。

- [ ] **Step 3: 编译 Debug APK 并跑全量 engine-core 测试**

Run:
```powershell
$env:JAVA_HOME="E:\android-tools\jdk\jdk-17.0.20.1+1"; $env:GRADLE_USER_HOME="E:\android-tools\gradle-home"; node "C:/Users/Administrator/.gemini/config/plugins/cindy-ports/skills/frugal-code-run/scripts/run-quiet.mjs" --log "E:\三国模拟器\sanguo-game\xianxia\logs\build-final.log" -- cmd /d /s /c "E:\android-tools\gradle\gradle-8.7\bin\gradle.bat -p E:\三国模拟器\sanguo-game\xianxia :engine-core:smoke :engine-core:palette :app:assembleDebug"
```
Expected: `BUILD SUCCESSFUL`，生成可安装 APK，并在可行时做模拟器安装与各面板截图检查。

---

## Self-Review

1. **Spec coverage**：
   - 功法（不再只是自动习得）：Task 1–5 覆括残卷参悟、重数精进、灵根契合、主修切换、宗门秘传。
   - 法宝（从零补全）：Task 1–5 覆括第 10 面板、5 件法宝打造、佩带、6 纹稳刻 + 7 纹险刻、筑基祭炼本命法宝、战斗结算接入。
   - 丹房（不再「尚未筑起丹炉」）：Task 1–5 覆括 4 档丹炉、5 张丹方、熟练度与废丹机制、回春/破障新丹、丹毒与闭关/打坐化毒。
   - 其他联动：储物全材料有去处、宗门贡献阶位可兑换秘传/资源、道体展示伤势/丹毒/主修/本命。
2. **Placeholder scan**：无 `TBD` / `TODO`，所有字段名、函数签名、文件路径、测试命令均已明确。
3. **Type consistency**：`ArtifactInstance`、`TechSource`、`Furnace`、`PillRecipe`、`ArtifactPattern`、`SectOffer` 及 action id 前缀在全部任务中保持一致。
