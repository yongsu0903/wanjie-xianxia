# 万界模拟器·修仙线 v0.2 深度进化实施计划

**Goal:** 完成战斗胜负收归引擎、金丹以上天劫渡劫、人际互动与天下周期大事件、SSE 流式叙事与篇幅档位、20+回合记忆压测、坐化轮回转世，以及 MuMu 真机 UI 巡检脚本（不含音效）。

## 模块划分

1. **引擎权威（战斗 + 天劫）**：`Combat.kt` 新增 `arbitrateOutcome`（支持 `"fought"` 由引擎按境界差/法宝/功法/体况掷骰定胜负）；`ActionResolver.kt` + `Timeline.kt` 新增金丹及以上雷劫 `resolveTribulation`；`BreakthroughView.kt` 增加天劫雷光表现。
2. **人际 + 天下大事件**：`RunState.kt`、`ContentCatalog.kt`、`Timeline.kt`、`PanelActions.kt`、`PanelContent.kt` 新增 NPC 赠礼/切磋/80好感馈赠，以及每 3 年触发的「洛水拍卖会 / 九州宗门大比 / 古修秘境」周期事件。
3. **SSE 流式叙事 + 篇幅切换 + 记忆验证**：`XianAi.kt` 新增原生 `HttpURLConnection` SSE `replyStream`；`AiPrefs.kt` + `SettingsView.kt` 新增简炼/中章/长章三档篇幅；`TurnReportView.kt` 支持流式增量追加；`SmokeCreation.kt` 增加 26 回合多轮记忆压缩测试。
4. **轮回转世 + 巡检脚本**：`CreationFlow.kt` / `Timeline.kt` / `PrologueView.kt` / `PortraitView.kt` / `MainActivity.kt` 接通坐化后带遗泽重入轮回；新增 `tools/test-xianxia-ui.mjs`。
