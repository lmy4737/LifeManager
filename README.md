<div align="center">
  <img src="docs/assets/banner.svg" alt="人生管理器 Life Manager" width="100%">
</div>

# 人生管理器 · Life Manager

> 一款**完全离线、无需账号**的安卓个人管理 App。没有云端、没有广告、没有数据采集——待办、健身计划、Markdown 攻略、私密记录和自定义背景，都只保存在你自己的手机里。

<p>
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-BOM%202025.10.01-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white">
  <img alt="Offline" src="https://img.shields.io/badge/Offline-No%20Network-111111?style=flat-square">
  <img alt="License" src="https://img.shields.io/badge/License-MIT-blue?style=flat-square">
  <img alt="Version" src="https://img.shields.io/badge/Version-v0.6.0-black?style=flat-square">
</p>

> [!WARNING]
> **适龄提示**：本应用包含面向成年人的私密时长记录模块（含明确性内容词汇），仅适合 **18 岁及以上成年人**使用。请仅在符合你所在地法律法规的前提下使用，本项目不提供任何医疗、心理或性健康建议。

---

## 目录

- [它是什么](#它是什么)
- [功能一览](#功能一览)
- [界面与设计](#界面与设计)
- [下载与安装](#下载与安装)
- [功能详解](#功能详解)
- [隐私与数据](#隐私与数据)
- [技术架构](#技术架构)
- [构建与测试](#构建与测试)
- [项目结构](#项目结构)
- [版本历史](#版本历史)
- [已知说明与限制](#已知说明与限制)
- [贡献与反馈](#贡献与反馈)
- [开源许可](#开源许可)

---

## 它是什么

「人生管理器」是一个给自己用的、纯本地的安卓工具箱，围绕四件日常小事展开：

| 模块 | 一句话 | 解决什么问题 |
|---|---|---|
| **今日待办** | 只记录今天的待办，过了本地 0 点自动清空 | 不背历史包袱，保持当下清爽 |
| **健身记录** | 自定义动作库 + 循环训练计划 | 一个动作只写一次，重量/组数/次数自动带入每一天，特殊当天再单独覆盖 |
| **文档仓库** | 本地 Markdown 攻略库 | 把 AI 生成的各种 `.md` 攻略收进来，能搜、能读、能改 |
| **私密记录** | 计时 + 阶段记录 + 战绩卡 + 折线图 | 用可量化的记录看见自己的变化（成人向，18+） |
| **设置** | 主题、背景、玻璃不透明度、备份 | 把整套体验调成自己舒服的样子，并支持换机完整迁移 |

母界面只保留居中的一句问候语与底部一条液态玻璃导航；所有模块都是整页拉起的独立子界面，左上角返回，不显示底部导航。没有「首页」这个多余的入口——**打开 App 本身就是首页**。

当前正式版本：**v0.6.0**（`versionCode 12`，2026-12-26）。完整更新记录见 [CHANGELOG.md](CHANGELOG.md)。

---

## 功能一览

- **母界面**：居中问候语随本机时间变化；底部导航 5 个入口：今日待办 / 健身 / 文档 / 记录 / 设置。
- **整页子界面**：点击底栏后 300ms 合成层滑入，子界面无底部导航，左上角返回箭头；页面切换只更新 `graphicsLayer`，不触发布局重组。
- **圆角液态玻璃**：所有卡片、按钮、顶栏、底栏、弹窗统一纯 Compose 绘制（半透明渐变 + 高光描边 + 背景灰阶光斑），**不依赖第三方模糊库**；可在「设置 → 液态玻璃」实时调节不透明度（0.20–0.95，默认 0.55）。
- **黑白双主题**：纯白 / 纯黑，无彩色；跟随主题调整状态栏、导航栏图标明暗与系统启动窗口底色。
- **自定义背景**：换背景只换壁纸，不改主题；自动归一化到当前设备分辨率；壁纸与主题明暗冲突时自动加玻璃可读性下限，母界面问候语自动切黑/白字并加柔和阴影。
- **安卓平板适配**：`Compact < 600dp`、`Medium 600–839dp`、`Expanded ≥ 840dp` 三档；页面内容列最大 720dp 居中，弹窗最大 520dp 居中；不做双栏。
- **完整备份**：一键导出一个 JSON（`schemaVersion = 4`），包含设置、四个模块全部数据、健身动作图片与自定义背景；导入前完整解析校验，校验不通过时不改动本机数据。
- **系统字体**：不内置字体，跟随设备系统默认字体；开屏文字「管理你的人生」同样使用系统字体。
- **纯离线**：`AndroidManifest.xml` 不声明 `INTERNET` 权限；没有账号、没有广告、没有统计 SDK。
- **132 条本地单元测试**：基于 Robolectric + JUnit 4，覆盖数据仓库、备份往返、背景归一化、壁纸亮度、平板布局、开屏、计时结束流程等。

---

## 界面与设计

### 母界面与导航

```text
打开 App
  └── 母界面（默认页面）
        ├── 中间：随本机时间变化的问候语
        └── 底部：圆角液态玻璃导航栏
              ├── 今日待办  ─┐
              ├── 健身      ─┤
              ├── 文档      ─┼── 整页拉起独立子界面（左上角返回，无底栏）
              ├── 记录      ─┤
              └── 设置      ─┘
```

- 底栏固定在 5 个入口：今日待办、健身、文档、记录、设置；**没有「首页」项**，母界面本身就是首页。
- 「设置 → 底部导航」可以隐藏任意模块入口；隐藏只影响母界面底栏显示，**不会删除任何数据**。
- 子界面统一包在 `SubPageScaffold` 中：顶部玻璃胶囊栏 + 左上角返回箭头，系统返回键同样生效。
- 设置里的备份教程页是第二层子界面，返回后回到设置。

### 圆角液态玻璃

- 风格令牌唯一来源：`ui/theme/Theme.kt`（`GlassTokens` / `LocalGlassTokens`）、`Dimens.kt`、`Type.kt`。
- 基础组件唯一来源：`ui/components/`（`liquidGlass`、`frostedGlass`、`AppBackground`、`GlassDialog`、`SubPageScaffold` 等）。
- 玻璃效果为纯 Compose 绘制：`drawWithCache` 缓存渐变/描边/背景光斑，把圆角轮廓 Path 直接用 `drawPath` 填充与描边，不创建离屏层。
- 弹窗必须是「可读性底板 + `Modifier.liquidGlass`」的液态玻璃 `Dialog`，使用公共 `GlassDialog` / `GlassDialogActions`；不使用实心 Material3 `AlertDialog`。
- 壁纸自适应：
  - 按壁纸平均亮度（sRGB 感知亮度）计算主题遮罩：壁纸与主题明暗相反时只盖约 2.5%，一致时最多 15%。
  - 明暗冲突时为玻璃抬一个可读性下限（白主题最高 0.84，黑主题最高 0.90）。
  - 母界面问候语不套玻璃框，按屏幕中央横带亮度自动选深色/浅色字，并加一层柔和阴影兜底。

### 应用图标与开屏

- 图标：白底黑色扁平沙漏，自适应图标（API 26+）与旧版圆角图标均已生成。
- 开屏：App 内 Compose 开屏，纯色底跟随用户选择的黑白主题（白主题白底黑字、黑主题黑底白字），正中一行「管理你的人生」。
- 动画约 1.36s：420ms 淡入上浮 + 600ms 停留 + 340ms 整体淡出；只改 `graphicsLayer` 的 alpha / translationY / scale。
- Android 12+ 的系统启动窗口也通过 `windowSplashScreenBackground` 跟随主题并隐藏默认图标；`MainActivity` 在任何绘制前同步读取主题，写入当前与下次冷启动使用的主题。

---

## 下载与安装

前往 **[Releases](https://github.com/lmy4737/LifeManager/releases/latest)** 下载最新 APK：

- 文件名：`人生管理器-v0.6.0.apk`
- 系统要求：**Android 8.0（API 26）及以上**
- 支持手机与安卓平板；横竖屏切换不重建 Activity，保留页面状态。

安装步骤：

1. 在手机浏览器下载 APK。
2. 点击安装；若系统提示，允许浏览器/文件管理器「安装未知应用」。
3. 安装完成即可使用，无需联网、无需注册。

说明：

- release 包沿用本机 debug keystore 签名，方便个人直接安装与覆盖升级；**与仓库外的正式发布 keystore 不同**，不适合直接上架 Google Play。
- 只要后续版本继续使用同一签名，覆盖安装会保留原有数据；卸载或清除应用数据会删除本地数据（请先导出备份）。
- 如果从旧版本升级且升级前是黑主题，升级后第一次冷启动的系统启动窗口可能短暂沿用旧白底，第二次启动起完全跟随主题；App 内文字开屏第一帧已经是对应底色。

---

## 功能详解

### 1. 今日待办

- 只管理「今天」的待办：新增、勾选完成、删除。
- 任务保存在 `today.db`（SQLite，单表 `tasks`），按本地日期 `date` 归属。
- 进入页面、页面回到前台、停留期间跨过本地 00:00 时，自动**物理删除** `date < 今天` 的记录：**不保留历史、不顺延**，让列表永远只有今天。
- 列表行使用扁平布局，只在外层保留一张液态玻璃卡片；新增/删除使用液态玻璃弹窗。
- 已接入完整备份（v4）。

### 2. 健身记录

- **动作库**：
  - 自定义动作名称、文字备注；
  - 每个动作最多 3 张图片，支持从相册一次多选；支持全屏大图左右滑动查看；
  - 每个动作可设置默认重量（kg）、默认组数、默认次数（均可留空）。
- **循环训练计划**：
  - 自定义计划名称与循环天数（例如 7 天循环）；
  - 每天从动作库选择动作卡片加入；
  - 将动作加入某一天时，自动带入该动作的默认重量/组数/次数，并标记「跟随默认值」。
- **默认值与当天覆盖**：
  - 修改动作的默认值，会同步所有「跟随默认值」的计划条目；
  - 在某一天单独修改重量/组数/次数，只影响当天，并标记为不复跟随默认值；
  - 也可以把动作什么都不填直接加入某一天，之后再补。
- 数据保存在 `fitness.db`（v3：`exercises` / `plans` / `plan_exercises` / `exercise_images`）；图片存 `filesDir/fitness_images/`，备份时以 base64 写入 JSON。

### 3. Markdown 文档仓库

- 导入系统文件选择器中的 `.md` 文件（**仅接受 `.md`**，其他格式会提示并拒绝）。
- 搜索框实时按「文件名 + 正文」过滤，不区分大小写。
- 使用 [Markwon 4.6.2](https://github.com/noties/Markwon) 原生渲染（不依赖 WebView）：标题、列表、任务列表、删除线、引用、代码、表格、内联 HTML 文字颜色。
- 支持阅读、编辑并保存、重命名、删除；编辑未保存退出会弹出放弃确认。
- 按产品取舍：**没有「新建空白文档」**，只做导入、阅读、编辑、重命名、删除、搜索。
- 正文以 UTF-8（去 BOM）保存到 `filesDir/docs/*.md`，元数据保存在 `docs.db`；重名文件自动追加 `-1` 后缀。
- 已接入完整备份（v4）。

### 4. 私密时长记录（18+）

> 本模块只做客观记录与可视化，不提供任何健康或医疗建议。

- **开始页**：极简页面，只有一个大圆形「开始自慰」按钮；右上角进入「自慰记录」。
- **计时页**：
  - 大号 `mm:ss` 显示已进行时间；使用 `SystemClock.elapsedRealtime()` 计时，屏幕保持常亮；
  - 最长 **20 分钟**，到点强制结束；
  - 阶段由用户点「继续」按体感手动切分：点击「继续」→ 填写本阶段下数（**≥ 0 的整数，最多 5 位**，最多 20 个阶段）→ 进入下一阶段；
  - 不是固定 5 分钟提醒，阶段可以任意秒数；
  - 点击「结束本次」→ 弹出结束表单：选择外界刺激强度（**低 / 中 / 高**）、填写本阶段下数、选择「射了 / 没射」→ 保存结束；
  - 弹窗打开与填写期间计时暂停。
- **自慰记录**：
  - 战绩卡片列表：开始时间（年/月/日/时/分，随设置 12/24 小时制）、时长、刺激强度、阶段数、是否射精；
  - 点击进入详情：左上角标注刺激强度，折线图纵轴为下数、横轴为时间，数据点对应阶段；下方列出各阶段明细；
  - 统计页：近一周 / 近一月 / 近一年的次数与射精次数；
  - 可多选 2–4 条记录进行叠加折线图对比（纯灰度，用不同线型/点形区分，图例标注刺激强度）。
- 数据保存在 `log.db`（v2：`sessions` / `stages`，外键级联）；已接入完整备份（v4）。

### 5. 设置

| 设置项 | 说明 |
|---|---|
| 底部导航 | 显示/隐藏各模块入口；隐藏不改数据 |
| 主题 | 纯白 / 纯黑；同步状态栏、导航栏与下次开屏主题 |
| 自定义背景 | 选择/更换图片、恢复默认；只换背景不改主题 |
| 液态玻璃 | 不透明度滑杆 0.20–0.95，默认 0.55 |
| 时间格式 | 12 / 24 小时制（记录模块等页面跟随） |
| 备份与恢复 | 导出整包 JSON、导入恢复、导出导入教程 |
| 关于 | 版本信息、开源许可（液态玻璃弹窗展示） |

**自定义背景的限制与处理**（按当前设备屏幕比例自动计算）：

- 长宽比偏差不超过 ±35%；
- 短边不低于屏幕短边的 50%；
- 归一化后长边 ≤ 4096px、总像素 ≤ 8,000,000；
- 居中裁剪到设备屏幕比例 → 缩放到屏幕分辨率 → JPEG 质量 90 → 文件上限 12MB；
- 处理在后台线程完成，失败会给出明确中文提示且保留原有背景。

**备份格式（`schemaVersion = 4`）**：一个 JSON 文件包含 `settings`、`background`（归一化 JPEG 的 base64 或 `null`）、`modules.today` / `modules.docs` / `modules.fitness`（含动作图片 base64）/ `modules.log`（记录与阶段下数）。导入语义为**整机覆盖**，先完整解析校验，全部通过后才应用；任何校验失败都返回失败且不改本机数据。

兼容旧备份：

- `v1`：只有设置 → 仅恢复设置，不动模块与背景；
- `v2`：设置 + 今日待办 + 文档 + 健身 → 恢复这三块与设置，不动本机记录与背景；
- `v3`：四个模块 + 设置 → 恢复四模块与设置，保留本机自定义背景；
- `v4`：四模块 + 设置 + 背景 → 完整恢复（备份里背景为 `null` 时清除本机自定义背景）。

---

## 隐私与数据

- **不联网**：`AndroidManifest.xml` 没有 `INTERNET` 权限，App 内没有任何网络请求代码。
- **无账号**：没有登录、注册、云同步或遥测。
- **本地存储**：每个模块的 SQLite 数据库、DataStore 偏好、Markdown 文件、健身图片、归一化背景图均位于应用私有目录。
- **无应用锁**：App 不提供应用锁/PIN；如需隐私保护，请依赖设备锁屏与应用私有目录隔离。
- **系统级备份说明**：`AndroidManifest.xml` 中 `android:allowBackup="true"`，Android 系统可能按用户系统设置参与整机备份；App 自身不会上传任何数据。
- **导出备份是明文 JSON**：包含你的待办、文档、健身图片、背景、私密记录与阶段下数。请自行妥善保管导出的备份文件，不要随意分享或上传到公共网盘。
- **图片处理**：健身图片与背景图都在本机处理；背景图会先按规则归一化，不会上传。

详见 [PRIVACY.md](PRIVACY.md)。

---

## 技术架构

<div align="center">
  <img src="docs/assets/architecture.svg" alt="人生管理器架构总览" width="100%">
</div>

### 技术栈

| 项 | 版本 / 选型 |
|---|---|
| 语言 | Kotlin `2.4.21` |
| 构建 | Android Gradle Plugin `8.13.2`，Gradle `8.14.9` Wrapper |
| UI | Jetpack Compose（BOM `2025.10.01`）+ Material 3 + material-icons-core |
| 最低 / 目标 SDK | minSdk `26`（Android 8.0）/ compileSdk & targetSdk `36` |
| 本地偏好 | Preferences DataStore `1.1.7` |
| Markdown | Markwon `4.6.2`（core / ext-tables / ext-strikethrough / ext-tasklist） |
| 持久化 | `SQLiteOpenHelper`（非 Room）+ 应用私有目录文件 |
| 图片 | Android 原生 `BitmapFactory` / `ActivityResultContracts`；不引入图片加载库 |
| 动画 | Compose `animation`（版本由 BOM 管理），自研 `ScreenLayer` 单栈过渡 |
| 测试 | JUnit `4.13.2` + Robolectric `4.18.1` + `androidx.test:core-ktx` + Compose UI Test |
| JDK | 17 |

> 不引入第三方模糊/云母/玻璃库；液态玻璃全部由 Compose 绘制。release 不开启 R8/资源压缩，避免未经真机验证的裁剪问题。

### 导航与页面切换

- `MainActivity` 单 Activity，根布局在 `ui/LifeManagerApp.kt` 中用 `route` 状态维护单栈：`home` ↔ 子界面；设置教程为第二层子界面。
- 自定义 `ScreenLayer` 过渡：`Animatable` 进度 300ms，`CubicBezierEasing(0.2f, 0f, 0f, 1f)`；位移/透明度只在 `graphicsLayer` 里读取进度，只更新合成层，不触发重组/重测；动画进行中忽略重复点击。
- `MainActivity.onCreate` 调 `applyHighestRefreshRate()`，在同分辨率下选择最高刷新率模式。
- 根布局 `produceState` 按背景文件路径 + revision 只解码一次整屏背景与亮度，下发给母界面、子界面与设置页复用。

### 数据存储一览

| 数据 | 位置 | 说明 |
|---|---|---|
| 今日待办 | `today.db` · `tasks` | 按本地日期；进入页面/回前台/跨零点清理旧日期 |
| 健身 | `fitness.db` v3 · `exercises` / `plans` / `plan_exercises` / `exercise_images` | 图片落盘 `filesDir/fitness_images/` |
| 文档 | `docs.db` + `filesDir/docs/*.md` | SQLite 存元数据，正文为独立 Markdown 文件 |
| 私密记录 | `log.db` v2 · `sessions` / `stages` | 外键级联；阶段下数与时长 |
| 设置 | Preferences DataStore `settings` | `hidden_tabs`、`theme_mode`、`glass_opacity`、`time_format_24h` |
| 自定义背景 | `filesDir/backgrounds/background.jpg` | 独立于主题；先写临时文件再替换 |
| 备份 | 用户通过系统文件选择器导出/导入 | JSON `schemaVersion = 4` |

更详细的模块职责、备份结构与设计取舍见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

---

## 构建与测试

### 环境要求

- JDK 17
- Android SDK：platform `36`、build-tools `36.0.0`
- Gradle 8.14.9（仓库自带 Wrapper；`gradle-wrapper.properties` 指向腾讯镜像）
- 在仓库根目录创建 `local.properties`，写入你的 SDK 路径（该文件被 `.gitignore` 忽略）：

```properties
sdk.dir=/path/to/Android/sdk
# Windows 示例：sdk.dir=D:/Other/android-sdk
```

### 命令

```bash
# 运行全部本地单元测试（132 条，Robolectric，无需真机/模拟器）
./gradlew --no-daemon testDebugUnitTest

# 构建 debug 包
./gradlew --no-daemon assembleDebug

# 构建 release 包（个人签名配置，沿用 debug keystore）
./gradlew --no-daemon assembleRelease
```

Windows PowerShell：

```powershell
$env:JAVA_HOME = "D:\Other\java\java17"
$env:ANDROID_HOME = "D:\Other\android-sdk"
.\gradlew.bat --no-daemon testDebugUnitTest
.\gradlew.bat --no-daemon assembleRelease
```

产物：

- debug：`app/build/outputs/apk/debug/app-debug.apk`
- release：`app/build/outputs/apk/release/app-release.apk`

> release 构建类型在 `app/build.gradle.kts` 中配置了 `signingConfig = signingConfigs.getByName("debug")` 且 `isMinifyEnabled = false`，仅用于个人安装与覆盖升级；如需上架应用商店，请替换为你自己的正式发布 keystore 并重新评估混淆/资源压缩。

---

## 项目结构

```text
LifeManager/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/lifemanager/app/
│       │   │   ├── MainActivity.kt
│       │   │   ├── data/
│       │   │   │   ├── background/     # 背景规格、归一化、亮度与自适应遮罩
│       │   │   │   ├── backup/         # BackupManager（schemaVersion 4）
│       │   │   │   ├── docs/           # Markdown 文档仓库
│       │   │   │   ├── fitness/        # 动作库、计划、图片
│       │   │   │   ├── log/            # 私密时长记录与计时状态机
│       │   │   │   ├── settings/       # DataStore 设置
│       │   │   │   └── today/          # 今日待办
│       │   │   └── ui/
│       │   │       ├── LifeManagerApp.kt
│       │   │       ├── home/           # 母界面
│       │   │       ├── today|fitness|docs|log|settings|splash/
│       │   │       ├── components/     # 玻璃、公共组件、弹窗
│       │   │       └── theme/          # 颜色、字号、尺寸、窗口宽度
│       │   └── res/                    # 图标、主题、透明启动图标
│       └── test/java/com/lifemanager/app/   # 132 条 Robolectric / JVM 测试
├── docs/
│   ├── ARCHITECTURE.md
│   └── assets/
├── CHANGELOG.md
├── PRIVACY.md
├── LICENSE
├── README.md
└── gradle/wrapper/
```

---

## 版本历史

完整版本记录见 [CHANGELOG.md](CHANGELOG.md)。当前版本线：

- **v0.6.0**：新沙漏图标 + 主题自适应文字开屏「管理你的人生」。
- **v0.5.x**：自定义背景、平板适配、壁纸自适应遮罩、问候语去框、结束表单修复与流畅度优化。
- **v0.4.0**：私密时长记录模块上线，release 签名构建与性能优化。
- **v0.3.x**：液态玻璃风格、母界面/子界面导航与转场、今日待办、Markdown 文档仓库、健身记录。
- **v0.1–v0.2**：初始雏形、设置页、黑白主题、12/24 小时制与基础架构。

版本号约定：大更新次版本号 `+0.1`（`0.5.0 → 0.6.0`），修复/体验补丁修订号 `+0.0.1`（`0.5.0 → 0.5.1`），`versionCode` 同步 `+1`。

---

## 已知说明与限制

- 当前 release 包使用本机 debug keystore 签名，适合个人侧载；换签名会导致无法覆盖安装（需先卸载并丢失本地数据）。
- `allowBackup="true"` 时，系统级备份行为取决于 Android 系统与用户设置；跨设备迁移请优先使用 App 内导出的 JSON 备份。
- 备份文件不加密，包含敏感内容（私密记录、文档、图片、背景）；请妥善保管。
- 应用不提供应用锁；请使用系统锁屏保护设备。
- 今日待办按本地日期清理，不保留历史；需要保留的内容请提前导出或写入文档。
- 自定义背景只在 App 内生效，不会修改系统壁纸；恢复默认背景不会修改主题。
- 平板适配为居中限宽布局，不做双栏；横竖屏切换通过 `configChanges` 保留页面状态。
- 从旧版本升级后，第一次冷启动的系统启动窗口可能短暂沿用旧主题底色，第二次起跟随当前主题。

---

## 贡献与反馈

这是一个个人向项目，但欢迎通过 [Issues](https://github.com/lmy4737/LifeManager/issues) 反馈 Bug 或建议。提交前请尽量说明：

- 设备型号、Android 版本、屏幕方向/是否平板；
- 复现步骤与预期行为；
- 是否使用了自定义背景/黑主题；
- 如涉及数据，请**不要**直接上传包含隐私内容的备份 JSON。

如果打算提交代码，请保持以下约束：

- 遵循现有 `ui/theme` 与 `ui/components` 令牌和公共组件，不在模块页面里另起一套样式；
- 弹窗使用公共 `GlassDialog`；
- 不引入未经真机验证的模糊/玻璃第三方库；
- 改动后运行 `./gradlew --no-daemon testDebugUnitTest`。

---

## 开源许可

本项目基于 [MIT License](LICENSE) 开源。

Copyright © 2026 lumingyu