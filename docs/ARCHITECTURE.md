# 架构与实现说明

本文面向想读懂或继续维护代码的人，说明「人生管理器」的结构、关键实现约束与设计取舍。功能使用说明见 [README.md](../README.md)，版本记录见 [CHANGELOG.md](../CHANGELOG.md)。

---

## 1. 设计目标与约束

1. **纯离线**：不声明 `INTERNET` 权限，不引入网络库；数据全部在应用私有目录。
2. **单 Activity + 单栈页面**：母界面为根，所有模块整页拉起为子界面；不使用 Navigation 组件，路由状态集中在 `ui/LifeManagerApp.kt`。
3. **统一美术风格**：所有界面与弹窗使用同一套圆角液态玻璃令牌与公共组件，禁止模块页面自建样式。
4. **性能优先**：
   - 页面切换动画只更新 `graphicsLayer`，不触发布局重组/重测；
   - 玻璃绘制使用 `drawWithCache` 缓存渐变/描边/Path，不创建离屏层；
   - 根布局只解码一次整屏背景并向下分发。
5. **不引入未经真机验证的第三方库**：尤其不引入第三方模糊/云母/玻璃库（历史教训：skydoves/Cloudy 在模拟器闪退，v0.3.1 已移除）。Markdown 渲染使用成熟的 Markwon 4.6.2。
6. **数据可迁移**：所有持久化模块都有导出/恢复快照，由 `BackupManager` 汇总为单一 JSON。

---

## 2. 分层结构

```text
ui/                       Compose 界面层
  LifeManagerApp.kt       根布局、单栈路由、ScreenLayer 转场、背景解码与下发
  home/                   母界面（问候语 + 底部玻璃导航）
  today|fitness|docs|log|settings|splash/
  components/             公共组件与玻璃绘制
  theme/                  设计令牌（颜色、字号、Dimens、窗口宽度）

data/                     数据层（每个模块独立 Repository）
  today/                  SQLite today.db
  fitness/                SQLite fitness.db v3 + filesDir/fitness_images
  docs/                   SQLite docs.db + filesDir/docs/*.md
  log/                    SQLite log.db v2 + 计时状态机/统计纯函数
  settings/               DataStore + 设置快照
  background/             背景规格/归一化/仓库/亮度
  backup/                 BackupManager（schemaVersion 4）
```

- 每个 Repository 通过 `XxxRepository.shared(context)` 或独立构造获取；SQLite 操作同步执行，由调用方切到 IO 线程或 Compose 协程。
- 模块间不直接依赖彼此的 UI；备份层通过各模块的 `exportSnapshot` / `restoreSnapshot`（或 `exportAll` / `replaceAll`）读写数据。
- 纯逻辑（规格校验、亮度计算、计时状态机、统计、输入过滤、格式化）尽量独立成无 Android 依赖的 Kotlin 文件，便于 JVM 单测。

---

## 3. 导航与转场

- 路由状态：`var route by rememberSaveable { mutableStateOf("home") }`；`home` 是母界面；子界面用字符串标识（`today`、`fitness`、`docs`、`log`、`settings` 等）。
- `ScreenLayer` 自研过渡：
  - `Animatable` 进度 0→1，时长 300ms，曲线 `CubicBezierEasing(0.2f, 0f, 0f, 1f)`；
  - 位移/透明度只在 `graphicsLayer` 的 lambda 中读取动画进度；
  - 动画进行中忽略重复点击；
  - 子页面整页滑入，返回滑出；母界面保持组合在底层。
- 所有一级模块子界面必须包在 `SubPageScaffold(title, onBack, modifier)`：
  - 顶部玻璃胶囊栏（平板上限宽 `Dimens.contentMaxWidth = 720dp` 居中）+ 左上角返回箭头；
  - 已处理系统安全区与系统返回键；
  - 不在页面内容里另放返回按钮。
- 非一级页面（详情、编辑、教程、统计、对比等）同样整页包在 `SubPageScaffold` 中；模块内部二级状态（如 Docs 的阅读/编辑、Log 的记录/详情/统计/对比）用页面内状态切换，不新增路由。
- `MainActivity` 配置 `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`，旋转/窗口尺寸变化不重建 Activity。

---

## 4. 视觉系统

### 4.1 令牌

| 文件 | 内容 |
|---|---|
| `ui/theme/Theme.kt` | 纯黑白灰 `colorScheme`、`GlassTokens` / `LocalGlassTokens`（`isDark`、`backgroundScrim`、`imageTextOnDark/Light`、文字阴影等） |
| `ui/theme/Type.kt` | Material 3 字体排版；**不指定 `fontFamily`**，跟随设备系统字体 |
| `ui/theme/Dimens.kt` | 间距、圆角、卡片内边距、底栏高度、图标尺寸、开屏文字上浮距离 `splashTextRise`、`contentMaxWidth = 720.dp`、`dialogMaxWidth = 520.dp`、`backgroundPreviewHeight = 160.dp` 等 |
| `ui/theme/WindowSize.kt` | `WindowWidthClass` / `windowWidthClassFor` / `rememberWindowWidthClass` |

硬规则：页面里不允许出现 `Color(0x...)`、`fontSize =`、裸写 `dp` 数字；颜色用 `MaterialTheme.colorScheme.*` / `LocalGlassTokens.current`，字号用 `MaterialTheme.typography.*`，尺寸用 `Dimens.*`。

### 4.2 玻璃绘制

- `Modifier.liquidGlass(shape)`：
  - 读取 `LocalGlassAlpha`（来自设置滑杆 0.2–0.95，默认 0.55）与 `LocalCustomBackgroundLuma`（自定义背景平均亮度）；
  - 自定义背景下应用 `BackgroundTone.glassFloorAlpha` 可读性下限：`max(请求 alpha, floor)` 再乘滑杆系数；
  - 用 `drawWithCache` 缓存渐变、高光描边与圆角 Path，通过 `drawPath` 直接绘制，不创建离屏层；
  - 需要裁剪点击水波纹或子内容的调用方自行补 `.clip(shape)`（如底栏、顶栏、开始圆按钮、记录卡片）。
- `Modifier.frostedGlass(shape)`：卡片内部小件使用，自带裁剪与可读性下限。
- `glassDialogSurface(shape)`：先铺一层不透明底板（`lerp(0.82f, 0.94f, progress)`，`progress` 由玻璃滑杆归一化），再叠 `liquidGlass`，防止玻璃再透也透出下层文字。
- 公共弹窗 `ui/components/GlassDialog.kt`：
  - `Dialog(usePlatformDefaultWidth = false)`；
  - 外层居中限宽 `Dimens.dialogMaxWidth`；`testTag("glass_dialog")`；
  - 默认 `scrollable = true`，内容 `verticalScroll`；**需要自己用 `weight` 管理滚动区的表单（如 log 结束表单）必须传 `scrollable = false`**，否则 `weight` 在无限高度约束下会被压成 0。
  - 禁止在模块里直接用 Material3 `AlertDialog`。
- `LocalInsideGlassCard`：`SectionCard` / `GlassDialog` 内容区域提供 `true`，避免内部文字/控件重复垫轻玻璃底板。

### 4.3 自定义背景与亮度自适应

1. 选图：`ActivityResultContracts.OpenDocument()`（`image/*`），不申请存储权限。
2. 校验与归一化（`data/background/BackgroundSpec.kt`、`BackgroundNormalizer.kt`）：
   - 长宽比偏差 `MAX_ASPECT_DEVIATION = 0.35`（±35%）；
   - 短边低于屏幕短边 50% 拒绝（`MIN_SHORT_SIDE_RATIO = 0.5`）；
   - `inJustDecodeBounds` 先拿原尺寸 → 校验 → `inSampleSize` 采样解码 → 居中裁剪到屏幕比例 → 缩放到屏幕分辨率 → 套最长边 `4096px` / 总像素 `8_000_000` 上限 → JPEG 90；
   - 最终文件大小上限 `MAX_BACKGROUND_BYTES = 12MB`；临时文件写完再替换正式文件。
3. 亮度分析（`BackgroundTone.kt` + `BackgroundToneAnalyzer.kt`）：
   - sRGB 感知亮度：`0.2126R + 0.7152G + 0.0722B`；
   - 整图缩到 32×32 采样平均得到 `meanLuma`；
   - 再取中央横带（列 4..27、行 13..18，宽 75%、高约 19%）平均得到 `centerLuma`，用于母界面问候语选字色；
   - `scrimAlpha(meanLuma, darkTheme)`：明暗相反 ~2.5%，同向最多 15%；
   - `glassFloorAlpha(meanLuma, darkTheme)`：明暗冲突时白主题最高 0.84、黑主题最高 0.90；同向为 0；
   - `prefersLightText(meanLuma)`：阈值 `TEXT_LIGHT_THRESHOLD = 0.46`。
4. 根布局加载：`loadBackgroundVisual(repository, file)` 在 `Dispatchers.Default` 解码并计算亮度；只在 `file.absolutePath + revision` 变化时重新加载，通过 `LocalBackgroundVisual` / `LocalCustomBackgroundLuma` / `LocalCustomBackgroundCenterLuma` 下发；设置页预览复用根布局解码结果。
5. 默认背景（无自定义图）：走原纯黑白灰光斑绘制，上述自适应逻辑关闭。

### 4.4 主题与开屏

- 纯白 / 纯黑主题存于 DataStore `theme_mode`；自定义背景独立存储，不改变主题。
- `MainActivity` 在任何绘制前 `runBlocking { SettingsRepository.themeMode.first() }` 同步读主题：
  - `setTheme(Theme.LifeManager / Theme.LifeManager.Dark)`；
  - API 31+ 调用 `getSplashScreen().setSplashScreenTheme(...)` 持久化下次冷启动主题；
  - `applyThemeChrome` 同步状态栏/导航栏图标明暗、窗口底色与下次开屏主题。
- App 内开屏 `ui/splash/AppSplashScreen.kt`：
  - 纯色底（白主题白、黑主题黑），中间「管理你的人生」，系统默认字体，`headlineSmall` + 2sp 字距；
  - 420ms 淡入上浮 + 600ms 停留 + 340ms 整体淡出；只改 `graphicsLayer`；
  - `pointerInput` 吞掉触摸；仅 `savedInstanceState == null` 冷启动时播放；
  - 母界面在开屏下方提前组合，淡出后直接露出。
- `values-v31/themes.xml`：`windowSplashScreenBackground` 白/黑 + 透明图标 `ic_splash_transparent.xml`，系统启动窗口不显示图标。

---

## 5. 数据与存储

### 5.1 SQLite

| 数据库 | 版本 | 表 | 说明 |
|---|---|---|---|
| `today.db` | 1 | `tasks` | 字段含标题、备注、日期、完成状态、创建/完成时间；`purgeBefore(today)` 物理删除旧日期 |
| `docs.db` | 1 | `docs` | 元数据（文件名、排序/时间等）；正文在 `filesDir/docs/*.md` |
| `fitness.db` | 3 | `exercises` / `plans` / `plan_exercises` / `exercise_images` | 动作默认值、计划循环天数、按天安排、图片路径/字节；图片文件在 `filesDir/fitness_images/` |
| `log.db` | 2 | `sessions` / `stages` | 外键级联；v1→v2 迁移保留旧数据 |

- 数据库通过模块内 `SQLiteOpenHelper` 创建；Repository 提供 `Flow` 或同步查询方法。
- **当前未使用 Room**；README/早期规划文档中「Room 规划中」的说法已过时。
- 备份中图片以 base64 存储（健身图片 + 背景图），便于单文件迁移。

### 5.2 DataStore

`Preferences DataStore("settings")` 保存：

- `hidden_tabs: Set<String>`
- `theme_mode: "light" | "dark"`
- `glass_opacity: Float`（0.2–0.95，默认 0.55）
- `time_format_24h: Boolean`（默认 `true`）

### 5.3 私密记录数据模型

- `LogRecord` / `LogSession` / `LogStage`；
- `StimulusLevel { LOW, MEDIUM, HIGH }`，`EndReason { NORMAL, TIME_LIMIT }`；
- 常量：`LOG_MAX_DURATION_SECONDS = 1200`（20 分钟）、`LOG_MAX_STAGES = 20`；
- `LogTimerState` 纯逻辑计时状态机：
  - 基于 `SystemClock.elapsedRealtime()`；
  - 弹窗/填写期间暂停不计时；
  - 手动阶段：点「继续」结束当前阶段并记录本阶段下数，进入下一阶段；
  - 到 20 分钟产生 `TIME_LIMIT` 强制结束；
  - `toRecordDraft()` 转结束表单草稿。
- 输入过滤与校验（`LogInput.kt`）：下数为 ≥0 整数，最多 5 位；阶段数上限 20；`validateLogDraft` / `validateLogRecord`。
- 统计（`LogStats.kt`）与格式化（`LogFormat.kt`）为纯函数，跟随 `timeFormat24h` 输出 12/24 小时时间。
- 折线图 `ui/log/LogChart.kt` 使用 Compose `Canvas` + `TextMeasurer` 自绘，无第三方图表依赖；对比页使用不同线型/点形并以图例区分刺激强度。

---

## 6. 备份格式（schemaVersion 4）

顶层结构：

```json
{
  "app": "life-manager",
  "schemaVersion": 4,
  "exportedAt": "2026-12-26T21:14:25",
  "settings": {
    "hiddenTabs": [],
    "themeMode": "light",
    "timeFormat24h": true,
    "glassOpacity": 0.55
  },
  "background": {
    "format": "jpeg",
    "data": "<Base64 NO_WRAP>"
  },
  "modules": {
    "today": { "tasks": [] },
    "docs": { "docs": [] },
    "fitness": { "...": "..." },
    "log": { "...": "..." }
  }
}
```

- 无自定义背景时 `"background": null`。
- **导入流程**：
  1. 解析整份 JSON，验证 `app == "life-manager"`、版本为 1–4、各字段结构与约束（含背景 base64 合法性、完整 JPEG、`BitmapFactory` bounds > 0、归一化上限、完整解码非 null）；
  2. 解析/校验阶段有任何错误直接返回 `false`，不进入应用阶段，本机数据不动；
  3. 校验通过后按版本规则应用：
     - v1：只恢复设置；
     - v2：设置 + today + docs + fitness，不动 log 与 background；
     - v3：设置 + today + docs + fitness + log，不动 background；
     - v4：background（`null` 即清空）+ 设置 + 四模块。
  4. 应用阶段按 background → settings → today → docs → fitness → log 顺序执行；捕获异常返回 `false`。极端情况下若仓库写入中途抛出 I/O 异常，前面已写入的部分不会自动回滚——因此不要在存储空间不足时导入。
- 备份版本演进：
  - v1：仅 `settings`；
  - v2：新增 `modules.today/docs/fitness`（含动作图片）；
  - v3：新增 `modules.log`；
  - v4：新增顶层 `background`。

---

## 7. 测试

执行：

```bash
./gradlew --no-daemon testDebugUnitTest
```

共 **132 条**（Robolectric + JUnit 4）：

| 测试 | 条数 | 覆盖点 |
|---|---:|---|
| `AppStartupTest` | 1 | 启动后打开母界面与子页面跳转 |
| `SettingsRepositoryTest` | 2 | 设置持久化与旧版备份兼容 |
| `today/TodayRepositoryTest` | 9 | 增删勾选、跨天清理、日期隔离 |
| `docs/DocsRepositoryTest` | 14 | 导入/保存/搜索/重命名/删除/重名 |
| `docs/HtmlColorPluginTest` | 7 | 内联 HTML 颜色解析 |
| `fitness/FitnessRepositoryTest` | 16 | 动作、计划、默认值跟随与覆盖、图片 |
| `log/*`（5 个文件） | 41 | 计时、输入、仓库、统计、格式化 |
| `backup/BackupManagerTest` | 6 | v1–v4 兼容、背景、坏备份拒绝 |
| `background/BackgroundSpecTest` | 8 | 比例/分辨率/上限/裁剪/文案 |
| `background/BackgroundNormalizerTest` | 5 | 超图采样归一化与拒绝 |
| `background/BackgroundRepositoryTest` | 4 | 落盘/替换/清空/窗口尺寸 |
| `background/BackgroundToneTest` | 9 | 亮度权重、遮罩、玻璃下限、字色阈值 |
| `background/BackgroundToneAnalyzerTest` | 3 | 缩略图亮度与中央横带亮度 |
| `WindowWidthClassTest` | 1 | 窗口宽度分档 |
| `TabletExpandedLayoutTest` | 2 | 900dp 宽屏限宽居中与弹窗 |
| `TabletMediumLayoutTest` | 1 | 600dp 中屏冒烟 |
| `LogTimerEndFlowTest` | 1 | 开始→继续→结束本次→表单可见可填→保存 |
| `SplashScreenTest` | 1 | 浅色开屏显示与消失 |
| `SplashDarkThemeTest` | 1 | 黑主题冷启窗口底色 |

### 测试注意事项

- **Windows 文件占用**：Robolectric 在 Windows 上 `BitmapFactory.decodeFile` 会 mmap 占用文件导致随后删除失败；相关测试改用 `decodeByteArray`。
- **多 root**：弹窗打开后 Compose 有主窗口 + 弹窗两个 root，`onRoot()` 只能在弹窗出现前调用；尺寸需提前缓存。
- **开屏跳过**：涉及点击的 Compose 测试开头先 `mainClock.advanceTimeBy(2500)` 跳过开屏（约 1.36s）。
- **Robolectric 不支持 `captureToImage`**（`forceRedraw` 超时），开屏测试不使用像素截图。
- **DataStore 单例泄漏**：`SplashDarkThemeTest` 结尾还原浅色主题，避免同一 JVM 内的 DataStore 单例影响后续测试。
- **表单弹窗**：需要 `weight` 管滚动区的表单必须给 `GlassDialog` 传 `scrollable = false`（回归见 `LogTimerEndFlowTest`）。

---

## 8. 版本与交付约定

- 版本号：大更新次版本号 `+0.1`，修订号 `+0.0.1`；`app/build.gradle.kts` 中 `versionCode` / `versionName` 同步更新。
- 交付包：`assembleRelease` → `app/build/outputs/apk/release/app-release.apk`；复制到项目根目录并按 `人生管理器-vX.Y.Z.apk` 命名。
- release 配置：`signingConfig = signingConfigs.getByName("debug")`、`isMinifyEnabled = false`；沿用本机 debug keystore 便于个人覆盖升级；上架前需改为正式发布 keystore 并评估 R8/资源压缩。
- 历史实验（已回滚，不要重新引入）：v0.4.0/v0.4.1 的 R8 开启、不透明整页平移转场、预热帧、背景位图烘焙——其中不透明整页平移在返回母界面时会盖屏闪烁。

---

## 9. 后续可演进方向（非承诺）

- 应用锁/生物识别（当前明确不做；如做需配套备份/忘记密码策略）；
- 今日待办历史归档（当前明确不保留历史）；
- 可选的加密备份（当前为明文 JSON，导入导出说明已提示风险）；
- 更多自动化测试（真机 instrumentation 测试、截图回归等）。