# 万界模拟器 · 修仙线（xianxia/）

万界模拟器宿主 APK，首个世界是修仙模拟器。**竖屏、全自绘 View、零外部依赖。**

与 `native/`（三国线）是两个独立工程，不共用代码，只共用构建工具链。

## 环境

| 项 | 值 |
|---|---|
| JDK | `E:/android-tools/jdk/jdk-17.0.20.1+1` |
| Gradle | `E:/android-tools/gradle/gradle-8.7` |
| GRADLE_USER_HOME | `E:/android-tools/gradle-home` |
| Android SDK | `E:/android-tools/sdk`（platform 34 / build-tools 34.0.0） |
| AGP / Kotlin | 8.5.2 / 2.0.20 |

## 构建

```bash
node tools/build-xianxia.mjs            # debug 包
node tools/build-xianxia.mjs install    # debug 包并装到设备
node tools/build-xianxia.mjs release    # release 包
node tools/build-xianxia.mjs check      # 只核对字体覆盖与产物
```

**产物**（构建脚本自动复制到 `dist/`，文件名带中文与版本）：

```
xianxia/dist/万界模拟器-修仙-安卓版-v0.1.0.apk          ← 正式包
xianxia/dist/万界模拟器-修仙-安卓版-v0.1.0-debug.apk    ← 调试包
```

### 真机自检（出包之后跑这一条）

```bash
node tools/test-xianxia-device.mjs
```

装包 → 冷启动 → 创角五步 → 序章 → 主界面 → 九个面板逐个点开，
每步截图存 `xianxia/dist/devtest/`，最后打印结论并用退出码表达成败。

**编译过、smoke 全绿都不代表画出来了。** 这个项目历史上最贵的一次事故就是
断言全绿而创角界面在真机上从来没画过（`willNotDraw` 没关）。所以出包之后
必须跑这条 —— 它判的是**像素**，不是「有没有报错」。

只能驱动 **debug 包**（探针只在 debuggable 包里输出）。

### 签名

- 密钥库：`xianxia/keystore/wanjie-release.jks`（**已 gitignore，不在仓库里**）
- 口令：`xianxia/keystore/口令-本地留档.txt`，格式 `口令=xxxx`
- 构建脚本会自动读这个文件并塞进环境变量 —— 不用每次 export
- **Gradle 侧没有硬编码兜底**：拿不到口令就不出签名包
- **debug 与 release 用同一把钥匙**：换包不需要卸载，存档不丢

⚠ 这把钥匙丢了就再也无法覆盖升级，只能换包名重发。请自行另存一份到仓库之外。

**就地构建**：本工程住在中文路径下。`gradle.properties` 里设了
`android.overridePathCheck=true` 直接就地构建，**不需要**像三国线那样同步到
`E:/android-tools/build/sanguo-native` 那种 ASCII 构建区。

### 两个踩过的坑

1. **不要自己生成 `.bat` 再调用**。生成的 bat 是 ASCII 编码，
   中文路径 `三国模拟器` 会被写成乱码，脚本找不到目录。直接调
   `gradle-8.7/bin/gradle.bat`。
2. **Node 不能直接 spawn `.bat`**（`EINVAL`，status=null），
   必须经 `cmd.exe /d /s /c` 转发。`tools/build-xianxia.mjs` 里已处理。

## 引擎校验

```bash
cd xianxia
JAVA_HOME=... GRADLE_USER_HOME=... gradle.bat :engine-core:palette
```

对 CSS Color 4 规范参考值 + 数学必然值校验 oklch→ARGB 换算，
报告写到 `engine-core/palette-report.txt`（UTF-8，已 gitignore）。

> 报告为什么落盘而不是直接 println：Gradle 的 JavaExec 会捕获子进程 stdout
> 并按**平台编码**重编码，`-Dfile.encoding` 管不到这一层，中文在 GBK 控制台全是乱码。

## 字体

`app/src/main/assets/fonts/XianSerifSC-Regular.otf` —— 思源宋体 CN 子集，
**SIL OFL 1.1**，可商用可嵌入（许可全文在同目录 `OFL-SourceHanSerif.txt`）。

```bash
python tools/make-xianxia-font.py           # 重新生成
python tools/make-xianxia-font.py --check   # 校验覆盖度
```

字符集 = `docs/xiuxian.html` 实际用字 ∪ **GB2312 一级常用字 3755 个**。
带全量常用字是为了：主界面要写「道体/功法/储物/丹房/洞府/人际/天下/纪事」，
这些字当时还没出现在任何源文件里，漏掉就是豆腐块（□），而且不会编译失败。

体积取舍（实测）：

| 方案 | 字符数 | 体积 |
|---|---|---|
| 仅源文件用字 | 856 | 0.21 MB |
| **+ GB2312 一级（采用）** | 3951 | **1.08 MB** |

`--check` 会做**真渲染**检查（逐字数墨迹像素）——
cmap 里有记录 ≠ 画得出字形，子集化可能留下空轮廓。

## 安全

- 签名口令**只从环境变量取**（`WANJIE_KEYSTORE_PASSWORD`），无硬编码兜底
- 密钥库 `xianxia/keystore/` 已 gitignore，绝不入库
- 口令校验只在**确实要出签名包的构建**里触发，日常编译不会被拖垮
