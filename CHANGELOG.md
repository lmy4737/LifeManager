# 更新日志 · Changelog

本项目的版本号约定：

- **大更新**：次版本号 `+0.1`（`0.5.0 → 0.6.0`），`versionCode` 同步 `+1`；
- **修复 / 体验补丁**：修订号 `+0.0.1`（`0.5.0 → 0.5.1`），`versionCode` 同步 `+1`。

当前版本：**v0.6.0**（`versionCode 12`，2026-12-26）。

---

## v0.6.0 · 2026-12-26

**新沙漏图标 + 主题自适应文字开屏**

### 新增

- 应用图标更换为白底黑色扁平沙漏：
  - 生成各密度自适应图标前景 `drawable-{mdpi..xxxhdpi}/ic_launcher_foreground.png`；
  - 生成旧版圆角图标 `mipmap-{mdpi..xxxhdpi}/ic_launcher.png`；
  - `ic_launcher_background` 改为纯白，移除旧矢量前景 `drawable/ic_launcher_foreground.xml`。
- App 内 Compose 开屏 `ui/splash/AppSplashScreen.kt`：
  - 纯色底跟随用户选择的黑白主题（白主题白底黑字、黑主题黑底白字）；
  - 正中一行「管理你的人生」，`headlineSmall` + `2sp` 字距，不指定 `fontFamily`，沿用设备系统默认字体；
  - 动画约 1.36s：420ms 淡入上浮 + 600ms 停留 + 340ms 整体淡出；
  - 只改 `graphicsLayer` 的 alpha / translationY / scale，不触发布局重组；
  - 开屏层吞掉触摸，避免误触下层界面。
- 主题同步：
  - `MainActivity` 在任何绘制前同步读取主题，设置当前窗口主题与 API 31+ 系统启动窗口主题；
  - `values-v31/themes.xml` 为两个主题配置 `windowSplashScreenBackground`（白/黑）+ 透明启动图标；
  - `values/themes.xml` 为两个主题配置 `windowBackground`（白/黑）；
  - `applyThemeChrome` 同步状态栏/导航栏图标明暗与下次开屏主题。

### 测试

- 新增 `SplashScreenTest`（浅色主题开屏白底、文字显示、播完消失）。
- 新增 `SplashDarkThemeTest`（预置黑主题冷启动窗口底色为黑、文字显示、播完消失，并在结尾还原浅色避免 DataStore 单例泄漏）。
- 原有启动/平板/结束流程测试开头跳过开屏，避免开屏层拦截点击。
- 全量 **132 条**单元测试通过。

### 交付

- release APK：`人生管理器-v0.6.0.apk`；`versionCode 12` / `versionName 0.6.0`；沿用 debug keystore 签名；`zipalign` 校验通过。

---

## v0.5.3 · 2026-12-26

**结束表单修复 + 流畅度优化**

### 修复

- 修复「开始自慰后点击结束本次，不出现强度/下数/射精填写区，导致无法结束」：
  - 根因：公共 `GlassDialog` 外层无条件 `verticalScroll`，与 `EndFormDialog` 内层 `weight(1f, fill = false).verticalScroll(...)` 叠加后，表单区在无限高度约束下被压成 0 高度；
  - `GlassDialog` 新增 `scrollable: Boolean = true` 参数；`EndFormDialog` 传入 `scrollable = false`，恢复标题/按钮固定、中间表单区独立滚动；
  - 计时/结束流程与 v0.4.0 一致。
- `LogScreen` 的「已保存」Toast 改为经主线程 Handler 投递，避免协程线程不确定导致 Toast 异常。

### 性能

- `Modifier.liquidGlass` 去掉 `.clip(shape)` 离屏层：缓存圆角 outline Path，直接 `drawPath` 绘制渐变、高光与描边；视觉一致，设置页二十多个离屏层大幅减少。
- 需要裁剪水波纹/子内容的入口（首页底栏、子页面顶栏、Log 开始圆按钮、Log 记录卡片）在调用方补回 `.clip`；`frostedGlass` 仍自带裁剪。
- `BackgroundVisual.kt` 新增 `LocalBackgroundVisual`：根布局把已解码的整屏背景位图与亮度下发，设置页预览直接复用，删除设置页重复解码整屏大图的 `produceState`，减少进设置页卡顿。

### 测试

- 新增 `LogTimerEndFlowTest`（w411dp-h891dp）：记录 → 开始自慰 → 继续 → 推进 2 秒 → 结束本次 → 结束表单四类控件全部显示 → 填写完成 → 保存回到开始页。

---

## v0.5.2 · 2026-12-26

**母界面问候语去框**

### 变更

- 问候语不再套玻璃底板（解决「中间那句话外面套了个框不体面」）：
  - `BackgroundTone.TEXT_LIGHT_THRESHOLD = 0.46`（黑白对比度交叉点）+ `prefersLightText(meanLuma)`；
  - `BackgroundToneAnalyzer` 新增 `BackgroundToneSample(meanLuma, centerLuma)` 与 `analyze(bitmap)` / `centerLumaOf(bitmap)`；
  - 在 32×32 采样网格的中央横带（列 4..27、行 13..18，宽 75%、高约 19%）单独计算问候语落点亮度；
  - `BackgroundVisual` 增加 `centerLuma`，通过 `LocalCustomBackgroundCenterLuma` 下发；
  - `TimeGreeting` 自定义背景下按 `centerLuma` 自动切换深/浅字色，并加一层与字色相反的柔和文字阴影（alpha 0.60、模糊 12dp、零位移）；默认背景保持原主题色、无阴影；
  - 设置页「背景」说明文案同步更新。

### 测试

- `BackgroundToneTest` 增至 9 条；`BackgroundToneAnalyzerTest` 增至 3 条（覆盖中央横带亮度跟随问候语落点）。

---

## v0.5.1 · 2026-12-26

**壁纸自适应遮罩与玻璃可读性下限**

### 修复

- 解决「深色壁纸 + 白主题像蒙了一层白雾；浅色壁纸 + 黑主题同理」：
  - 遮罩不再固定 65%，改为按壁纸平均亮度与主题明暗自适应；
  - 新增 `data/background/BackgroundTone.kt`（纯 JVM，无 Android/Compose 依赖）：
    - `lumaOf(argb)` 按 sRGB 加权感知亮度（0.2126R + 0.7152G + 0.0722B）；
    - `meanLuma(pixels)` 空数组兜底 `DEFAULT_MEAN_LUMA = 0.5`；
    - `scrimAlpha(meanLuma, darkTheme)`：明暗相反时几乎不盖（`MIN_SCRIM_ALPHA = 0.025`），一致时最多 15%（`MAX_SCRIM_ALPHA = 0.15`）；
    - `glassFloorAlpha(meanLuma, darkTheme)`：明暗冲突时给玻璃底色抬可读性下限（白主题 + 深色壁纸最高 0.84；黑主题 + 浅色壁纸最高 0.90），明暗一致时为 0、完全听玻璃不透明度滑杆；
    - `BackgroundToneAnalyzer.meanLumaOf(bitmap)` 缩到 32×32 采样平均，异常兜底 0.5。
  - 新增 `ui/components/BackgroundVisual.kt` 的 `BackgroundVisual(bitmap, toneLuma)` 与 `loadBackgroundVisual(repository, file)`，在 `Dispatchers.Default` 后台解码并算亮度；根布局只按文件路径 + revision 加载一次，切页不重复解码。
  - `GlassTokens` 新增 `isDark`；`backgroundScrim` 改为纯色并由 `BackgroundTone.scrimAlpha` 计算 alpha。
  - `Glass.kt` 新增 `LocalCustomBackgroundLuma` 与 `LocalInsideGlassCard`；`liquidGlass` / `frostedGlass` 取 `max(请求 alpha, floor)` 再乘滑杆系数；`AppBackground(modifier, background, toneLuma)` 使用自适应遮罩。
  - 直接放在壁纸上的标题/脚注/输入框/空状态等自动垫轻玻璃（`glassPlateIfCustomBackground` / `glassBackdropIfCustomBackground`），卡片/弹窗内部不重复垫底板。
  - 设置页预览同样使用自适应遮罩；默认背景行为不变。

### 测试

- 新增 `background/BackgroundToneTest`（9 条，纯 JVM）与 `background/BackgroundToneAnalyzerTest`（3 条，Robolectric）。

---

## v0.5.0 · 2026-12-26

**自定义背景 + 安卓平板适配**

### 新增 · 自定义背景

- 背景独立于纯白/纯黑主题：换背景只换壁纸，不改 `theme_mode` 或任何配色；切换主题只换遮罩。
- 新增 `data/background/`：
  - `BackgroundSpec.kt`：纯逻辑规格与校验 —— 长宽比偏差 `MAX_ASPECT_DEVIATION = 0.35`（±35%）、短边低于屏幕短边 50% 拒绝、`MAX_LONG_SIDE_PX = 4096`、`MAX_TOTAL_PIXELS = 8_000_000`、JPEG 质量 90、`MAX_BACKGROUND_BYTES = 12MB`；
  - `BackgroundNormalizer.kt`：`inJustDecodeBounds` 读原尺寸 → 校验 → `inSampleSize` 采样解码 → 居中裁剪到设备屏幕比例 → 缩放到屏幕分辨率并套上限 → JPEG 90；OOM/异常转明确中文提示；
  - `BackgroundRepository.kt`：`BackgroundRepository.shared(context)`，`state: StateFlow<BackgroundState(file, revision)>`，文件 `filesDir/backgrounds/background.jpg`，临时文件写完再替换；支持 `importFromUri`、`clear`、`readImageBytes`、`replaceFromBackup`、`decodeImage`；顶层 `currentWindowSize(context)` 读取当前窗口尺寸。
- 设置页新增「背景」区块：预览、当前状态文案、选择/更换图片、恢复默认背景、失败提示；用系统 `ActivityResultContracts.OpenDocument()` 选图，不申请存储权限，纯离线，后台线程处理。
- 根布局按 `file.absolutePath + revision` 缓存一张 `ImageBitmap`；母界面、所有模块与二级页面共用 root 的 `AppBackground(background = bitmap)`（`ContentScale.Crop` + 主题遮罩）。
- 备份升级 `schemaVersion = 4`：顶层增加 `"background": null` 或 `{"format":"jpeg","data":"<base64 NO_WRAP>"}`；v1 不碰背景、v2/v3 保留本机背景、v4 先还原背景再应用设置与四模块；背景校验失败整份拒绝且本机不动。
- `AndroidManifest.xml` 的 `MainActivity` 增加 `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`：横竖屏/窗口尺寸变化不重建 Activity，保留页面状态。

### 新增 · 安卓平板适配

- `ui/theme/WindowSize.kt`：`WindowWidthClass { Compact(<600dp), Medium(600–839dp), Expanded(≥840dp) }`、`windowWidthClassFor(dp)`、`rememberWindowWidthClass()`，无新依赖。
- 尺寸令牌：`contentMaxWidth = 720.dp`、`dialogMaxWidth = 520.dp`、`backgroundPreviewHeight = 160.dp`。
- `PageContainer` 限宽 720dp 水平居中（compact 自然占满）；新增 `ContentWidthContainer` 给非滚动全屏内容。
- `SubPageScaffold` 顶栏外层居中限宽 720dp；母界面底部导航栏放进居中 `Box` + `widthIn(720.dp)`。
- 公共 `GlassDialog` 外层 `fillMaxWidth` 居中、内层限宽 `Dimens.dialogMaxWidth`，增加 `testTag("glass_dialog")`；内容可滚动。
- 不做双栏；所有模块页面/设置/教程自动受益。

### 测试

- 新增 `background/BackgroundSpecTest`（8）、`BackgroundNormalizerTest`（5）、`BackgroundRepositoryTest`（4）、`WindowWidthClassTest`（1）、`TabletExpandedLayoutTest`（2）、`TabletMediumLayoutTest`（1）。
- `BackupManagerTest` 扩展为 6 条，覆盖 v4 四模块 + 背景图换机往返、v4 无背景清本机背景、v1 只恢复设置、v2 不动 log、v3 保留本机背景、坏备份/坏背景整份拒绝且本机不动。

---

## v0.4.0 · 2026-12-26

**第四个模块：私密时长记录（18+）**

### 新增

- 开始页：大圆「开始自慰」+ 右上角「自慰记录」入口。
- 计时页：
  - `SystemClock.elapsedRealtime()` 计时、屏幕常亮、20 分钟强制结束；
  - 大号 `mm:ss` 显示；
  - 阶段由用户点「继续」按体感手动切分，填写本阶段下数（≥0 整数、最多 5 位、最多 20 阶段）；
  - 「结束本次」弹窗填写外界刺激强度（低/中/高）、本阶段下数、是否射精；填写期间计时暂停。
- 记录模块：
  - 战绩卡片列表 + 多选对比（2–4 条）；
  - 统计页：近一周 / 近一月 / 近一年的次数与射精次数；
  - 详情页：左上角刺激强度、折线图、阶段明细；
  - 对比页：2–4 条叠加折线图（纯灰度 + 不同线型/点形区分 + 图例）；
  - 纯 Compose Canvas + TextMeasurer 自绘折线图，不引第三方图表库。
- 持久化：`log.db` v2（`sessions` / `stages`，外键级联，v1→v2 保留旧数据）；`LogRepository.shared(context)` 提供 `sessions: Flow<List<LogRecord>>`、`saveRecord`、`exportSnapshot()/restoreSnapshot()`。
- 数据模型：`StimulusLevel { LOW, MEDIUM, HIGH }`、`EndReason { NORMAL, TIME_LIMIT }`、`LOG_MAX_DURATION_SECONDS = 1200`、`LOG_MAX_STAGES = 20`；纯逻辑计时状态机 `LogTimerState`。
- 备份升级 `schemaVersion = 3`，接入 log 的记录与阶段下数。
- release 构建改用本机 debug keystore 签名（可覆盖安装、保留数据），`isMinifyEnabled = false`；APK 体积较 debug 缩小。

### 优化

- 计时页读数卡片隔离每秒重组，降低整页重组开销。

### 测试

- 新增 `log/LogFormatTest`（7）、`LogInputTest`（4）、`LogRepositoryTest`（9）、`LogStatsTest`（6）、`LogTimerTest`（15），共 41 条。

---

## v0.3.6 · 2026-12-25

**第三个模块：健身记录**

### 新增

- 动作库：自定义动作名称、文字备注、最多 3 张图片（支持相册一次多选、全屏大图左右滑动）。
- 计划：自定义计划名称与循环天数；每天从动作卡片选择动作加入。
- 重量 / 组数 / 次数绑定：
  - 动作可设置默认值（均可留空）；
  - 加入计划某天时自动带入默认值并标记 `followDefault = true`，与其他天解耦；
  - 当天单独修改 `applyToDefault = false`，只改当天并标记 `followDefault = false`；
  - 修改动作默认值只同步所有 `followDefault = true` 的条目。
- 数据：`fitness.db` v3（`exercises` / `plans` / `plan_exercises` / `exercise_images`）；图片落盘 `filesDir/fitness_images/`；`FitnessSnapshot` 供备份使用。
- 全部界面与弹窗沿用圆角液态玻璃风格，弹窗委托公共 `GlassDialog`。
- 备份升级 `schemaVersion = 2`，接入今日待办 / 文档 / 健身（含图片 base64），不碰本机私密记录与背景。

### 测试

- 新增 `fitness/FitnessRepositoryTest`（16 条）。

---

## v0.3.5 · 2026-12-25

**第二个模块：Markdown 文档仓库**

### 新增

- 本地 Markdown 仓库：导入（仅 `.md`，其他格式拒绝并提示）、搜索（文件名 + 正文，不区分大小写）、阅读、编辑保存、重命名、删除。
- 阅读态使用 Markwon 4.6.2 渲染：标题、列表、任务列表、删除线、引用、代码、表格、内联 HTML 颜色（`HtmlColorPlugin`）。
- 编辑态多行输入 + 保存 + 未保存放弃确认；重命名/删除/放弃修改均为液态玻璃弹窗。
- 数据：正文档 `filesDir/docs/*.md`（UTF-8 去 BOM），元数据 `docs.db` 单表 `docs`；重名自动追加 `-1` 后缀。
- 引入 Markwon 4.6.2（core / ext-tables / ext-strikethrough / ext-tasklist）。

### 变更

- 按用户要求移除「新建空白文档」功能。

### 测试

- 新增 `docs/DocsRepositoryTest`（14）、`docs/HtmlColorPluginTest`（7）。

---

## v0.3.4 · 2026-12-24

**第一个完整模块：今日待办**

### 新增

- `ui/today/TodayScreen.kt`：默认只管理今天，新增、勾选完成、删除；列表行扁平、外层 SectionCard 一张玻璃；新增/删除为液态玻璃弹窗。
- `data/today/`：SQLite `today.db` 单表 `tasks`，`TodayRepository.shared(context)` 提供 `tasksOf(date): Flow`、`addTask`、`setDone`、`deleteTask`、`purgeBefore(today)`。
- 进入页面 / `ON_RESUME` / 停留跨本地 00:00 时，物理删除 `date < 今天` 的记录：不保留历史、不顺延。
- 跨天后自动刷新日期与列表；数据库连接复用、进页只清理一次、勾选与删除先本地反馈再落库。

### 修复

- 弹窗增加可读性底板并随玻璃不透明度线性同步，避免下层页面文字透出看不清。

### 测试

- 新增 `today/TodayRepositoryTest`（9）。

---

## v0.3.1 · 2026-12-24

**移除闪退的第三方模糊，改为纯 Compose 液态玻璃**

### 修复

- 移除第三方 Cloudy 模糊库（模拟器闪退根因）。
- 全部玻璃效果改为纯 Compose 绘制：`drawWithCache` 缓存渐变/描边/背景光斑，半透明渐变染色 + 高光描边 + 背景灰阶光斑；不使用 RenderEffect / GraphicsLayer / 模糊库。
- 新增 Robolectric 启动/跳转测试，避免回归模拟器闪退问题。

---

## v0.3.0 · 2026-12-24

**母界面 + 独立子界面导航，圆角液态玻璃，页面切换动画**

### 新增

- 重构为单 Activity 单栈导航：
  - 母界面为打开 App 默认页面，无顶栏，中间只有问候语；
  - 底部液态玻璃导航 5 个入口：今日待办 / 健身 / 文档 / 记录 / 设置（没有「首页」项）；
  - 点底栏整页拉起独立子界面，左上角返回箭头，无底部导航；
  - 设置教程页为第二层子界面。
- 全 UI 圆角液态玻璃风格；设置中可调玻璃不透明度。
- 页面切换动画：300ms 减速曲线，使用 GPU 合成层（`graphicsLayer`）避免每帧重组；动画进行中忽略重复点击。
- 字体改为系统默认字体；启动时申请同分辨率最高刷新率模式。

### 修复

- 今日待办改为独立子界面，不再被误删；母界面只承担问候与导航入口职责。

---

## v0.2.x · 2026-12-24

**设置、主题与基础架构**

- 新增设置 Tab：可自由显示/隐藏底部导航模块（DataStore 持久化，不改数据）。
- 纯白 / 纯黑主题、12/24 小时制、备份导出导入与教程、关于页、开源许可页。
- 母界面问候语随本机时间变化；字体一度尝试科黑体，最终确定跟随设备系统默认字体。
- 子界面统一左上角返回箭头；移除应用锁。
- 建立风格令牌与基础组件（`ui/theme`、`ui/components`），补充公共层与分支交付规范。

> 历史 APK：`v0.2.1`、`v0.2.2`（已被后续版本取代）。

---

## v0.1 · 2026-12-24

**项目雏形**

- 建立 Kotlin + Jetpack Compose + Material 3 工程。
- 四个 Tab 占位页（今日待办 / 健身 / 文档 / 记录）。
- 基础 Gradle 构建配置与最低版本约束（minSdk 26 / target 36）。

---

## 兼容性与迁移说明

- **备份兼容**：v0.6.0 导出 `schemaVersion = 4`，可导入 v1/v2/v3/v4 旧备份；v1 只恢复设置，v2 不动 log，v3 保留本机背景，v4 完整恢复。
- **签名兼容**：v0.4.0 起 release 包沿用本机 debug keystore 签名，可与历史 debug 包覆盖安装并保留数据；请勿与其它签名的 APK 混装。
- **数据兼容**：从 v0.5.0 起，`today.db` / `docs.db` / `fitness.db` / `log.db` 与 DataStore 设置均已稳定；升级不会清空数据（今日待办按设计只保留当天）。

---

[查看全部提交记录](https://github.com/lmy4737/LifeManager/commits/main) · [返回 README](README.md)