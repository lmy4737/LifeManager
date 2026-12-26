package com.lifemanager.app.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.background.BackgroundImportResult
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.background.BackgroundTone
import com.lifemanager.app.data.background.currentWindowSize
import com.lifemanager.app.data.backup.BackupManager
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.AppBackground
import com.lifemanager.app.ui.components.BackgroundVisual
import com.lifemanager.app.ui.components.loadBackgroundVisual
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.BulletItem
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.GlassDialog
import com.lifemanager.app.ui.components.GlassDialogActions
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SliderRow
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.components.ToggleRow
import com.lifemanager.app.ui.theme.Dimens
import com.lifemanager.app.ui.theme.LocalGlassTokens
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val LICENSE_TEXT = """
MIT License

Copyright (c) 2026 lumingyu

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
""".trimIndent()

/** 设置：独立子界面（左上角返回箭头 + 无底部导航） */
@Composable
fun SettingsScreen(
    repository: SettingsRepository,
    hiddenIds: Set<String>,
    onVisibleChange: (id: String, visible: Boolean) -> Unit,
    onOpenTutorial: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupManager = remember { BackupManager(context) }
    val backgroundRepository = remember { BackgroundRepository.shared(context) }

    // 读进来的备份 JSON 先放这里，等用户在液态玻璃确认框里点「确认导入」再真正覆盖本机数据
    var pendingImport by remember { mutableStateOf<String?>(null) }

    val themeMode by repository.themeMode.collectAsState(initial = SettingsRepository.THEME_LIGHT)
    val timeFormat24h by repository.timeFormat24h.collectAsState(initial = true)
    val glassOpacity by repository.glassOpacity.collectAsState(
        initial = SettingsRepository.DEFAULT_GLASS_OPACITY
    )
    val backgroundState by backgroundRepository.state.collectAsState()

    // 预览只在背景变化（导入/恢复默认/备份还原）时在后台解码并算一次亮度
    val backgroundVisual by produceState<BackgroundVisual?>(
        initialValue = null,
        backgroundState.file?.absolutePath,
        backgroundState.revision,
    ) {
        val file = backgroundState.file
        value = if (file == null) null else loadBackgroundVisual(backgroundRepository, file)
    }
    val backgroundPreview = backgroundVisual?.bitmap

    var backgroundBusy by remember { mutableStateOf(false) }
    var backgroundMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var backgroundMessageIsError by remember { mutableStateOf(false) }

    var showLicenseDialog by rememberSaveable { mutableStateOf(false) }

    // 背景选图：系统 OpenDocument("image/*")，不申请存储权限；uri 只在临时授权有效期内读取并复制进私有目录
    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                backgroundBusy = true
                backgroundMessage = null
                val result = backgroundRepository.importFromUri(uri, currentWindowSize(context))
                backgroundBusy = false
                when (result) {
                    is BackgroundImportResult.Success -> {
                        backgroundMessage = "已更换背景（${result.width}×${result.height}）"
                        backgroundMessageIsError = false
                    }
                    is BackgroundImportResult.Failure -> {
                        backgroundMessage = result.message
                        backgroundMessageIsError = true
                    }
                }
            }
        }
    }

    // 滑杆拖动时只改本地状态（实时预览、零磁盘写入），松手后才落盘，避免拖一下写几十次 DataStore 造成掉帧
    var glassValue by remember { mutableStateOf(glassOpacity) }
    var draggingGlass by remember { mutableStateOf(false) }
    LaunchedEffect(glassOpacity) {
        if (!draggingGlass) glassValue = glassOpacity
    }

    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }

    // 导出：系统"保存文件"界面，用户自己选位置
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = runCatching {
                    val json = backupManager.buildBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("no output stream")
                }.isSuccess
                Toast.makeText(
                    context,
                    if (ok) "已导出备份" else "导出失败，请重试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    // 导入：系统"选择文件"界面
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
                if (text == null) {
                    Toast.makeText(context, "导入失败：选的不是人生管理器的备份文件", Toast.LENGTH_SHORT).show()
                } else {
                    // 先弹液态玻璃确认框，用户确认后才覆盖本机数据
                    pendingImport = text
                }
            }
        }
    }

    // 在设置页内实时预览滑杆的玻璃不透明度，不必等落盘
    CompositionLocalProvider(LocalGlassAlpha provides glassValue) {
    SubPageScaffold(title = "设置", onBack = onBack, modifier = modifier) { innerPadding ->
        PageContainer(modifier = Modifier.padding(innerPadding)) {
            PageHeader(
                title = "设置",
                subtitle = "按自己的习惯调整人生管理器。",
            )

            // 1. 底部导航显隐
            SectionCard(title = "底部导航栏") {
                LifeTabSettingsItems(hiddenIds, onVisibleChange)
            }
            Footnote("关掉某个模块只是隐藏首页底栏的入口，里面存的数据原封不动；想让它回来，把开关再打开即可。")

            // 2. 主题（纯白 / 纯黑）
            SectionCard(title = "主题") {
                ToggleRow(
                    label = "深色主题（黑）",
                    checked = themeMode == SettingsRepository.THEME_DARK,
                    onCheckedChange = { dark ->
                        scope.launch {
                            repository.setThemeMode(
                                if (dark) SettingsRepository.THEME_DARK else SettingsRepository.THEME_LIGHT
                            )
                        }
                    },
                )
            }
            Footnote("关闭 = 纯白主题；打开 = 纯黑主题。")

            // 3. 背景（独立于主题：换背景只换背景图，不改变 theme_mode 与任何主题配色）
            SectionCard(title = "背景") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.backgroundPreviewHeight)
                        .clip(MaterialTheme.shapes.medium),
                ) {
                    if (backgroundPreview != null) {
                        val tokens = LocalGlassTokens.current
                        val previewScrim = tokens.backgroundScrim.copy(
                            alpha = BackgroundTone.scrimAlpha(
                                backgroundVisual?.toneLuma ?: BackgroundTone.DEFAULT_MEAN_LUMA,
                                darkTheme = tokens.isDark,
                            ),
                        )
                        Image(
                            bitmap = backgroundPreview,
                            contentDescription = "当前背景预览",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // 预览里叠上与实际页面一致的自适应主题遮罩（壁纸与主题明暗相反时几乎不盖）
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(previewScrim),
                        )
                    } else {
                        AppBackground(modifier = Modifier.fillMaxSize())
                    }
                }
                Text(
                    text = if (backgroundState.hasCustomBackground) {
                        "当前：自定义背景（已按屏幕比例居中裁剪并压缩保存）"
                    } else {
                        "当前：默认背景（纯黑白灰光斑）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppButton(
                    text = if (backgroundState.hasCustomBackground) "更换图片" else "选择图片",
                    enabled = !backgroundBusy,
                    onClick = { backgroundLauncher.launch(arrayOf("image/*")) },
                )
                if (backgroundState.hasCustomBackground) {
                    AppButton(
                        text = "恢复默认背景",
                        enabled = !backgroundBusy,
                        onClick = {
                            scope.launch {
                                backgroundBusy = true
                                backgroundRepository.clear()
                                backgroundBusy = false
                                backgroundMessage = "已恢复默认背景"
                                backgroundMessageIsError = false
                            }
                        },
                    )
                }
                if (backgroundBusy) {
                    Text(
                        text = "正在处理图片…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                backgroundMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (backgroundMessageIsError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Footnote("换背景只换背景图，不改变主题和其他设置；切换黑白主题时背景图不变，只换遮罩。遮罩按壁纸明暗自动调整：壁纸与主题明暗相反时几乎不盖，保留原色和通透感；页头、脚注、输入框会自动垫一层轻玻璃，母界面问候语不套框，按壁纸落点明暗自动切换黑/白字并加柔和阴影，玻璃卡片在需要时也会自动加一点底色，保证任意照片上文字清晰。图片按当前屏幕比例居中裁剪并压缩保存在本机私有目录，不申请存储权限、不联网。比例偏差超过 35% 或短边低于当前屏幕短边一半时会提示重新选择。")

            // 4. 液态玻璃
            SectionCard(title = "液态玻璃") {
                SliderRow(
                    label = "玻璃不透明度",
                    value = glassValue,
                    valueRange = SettingsRepository.GLASS_OPACITY_MIN..SettingsRepository.GLASS_OPACITY_MAX,
                    valueText = "${(glassValue * 100).roundToInt()}%",
                    onValueChange = { value ->
                        draggingGlass = true
                        glassValue = value
                    },
                    onValueChangeFinished = {
                        draggingGlass = false
                        scope.launch { repository.setGlassOpacity(glassValue) }
                    },
                )
            }
            Footnote("卡片、按钮、底栏、顶栏都是圆角液态玻璃。数值越低越通透（背景更明显），越高越接近实心。使用自定义背景且壁纸与主题明暗相反时，为保证文字清晰，玻璃底色会自动抬到可读下限（壁纸与主题明暗一致时完全按滑杆）。")

            // 5. 时间格式
            SectionCard(title = "时间格式") {
                ToggleRow(
                    label = "24 小时制",
                    checked = timeFormat24h,
                    onCheckedChange = { use24h ->
                        scope.launch { repository.setTimeFormat24h(use24h) }
                    },
                )
            }
            Footnote("打开：15点；关闭：下午3点。母界面的问候语会跟着这个格式显示。")

            // 6. 备份与恢复
            SectionCard(title = "备份与恢复") {
                AppButton(
                    text = "导出备份",
                    onClick = {
                        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
                        exportLauncher.launch("人生管理器-备份-$stamp.json")
                    },
                )
                AppButton(
                    text = "导入备份",
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                )
                AppButton(
                    text = "导出 / 导入教程",
                    onClick = onOpenTutorial,
                )
            }
            Footnote("备份是一个 .json 文件，包含设置、自定义背景、今日待办、文档、健身记录（含动作图片）、私密记录（含各阶段下数）：换手机、重装 App 后导入即可原样恢复。导入会覆盖本机现有数据；不会操作就点上面的教程。")

            // 7. 关于
            SectionCard(title = "关于") {
                BulletItem("版本：$versionName")
                BulletItem("开源许可：MIT License")
                BulletItem("GitHub 仓库：发布后填写在这里")
            }
            AppButton(text = "查看开源许可", onClick = { showLicenseDialog = true })
        }
    }
    }

    if (showLicenseDialog) {
        GlassDialog(onDismissRequest = { showLicenseDialog = false }) {
            Text(
                text = "开源许可",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = LICENSE_TEXT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            AppButton(text = "关闭", onClick = { showLicenseDialog = false })
        }
    }

    // 导入前的液态玻璃确认框：明确告知会覆盖本机全部数据，确认后才执行导入
    val importing = pendingImport
    if (importing != null) {
        GlassDialog(onDismissRequest = { pendingImport = null }) {
            Text(
                text = "导入备份",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "导入会用备份里的内容覆盖本机当前全部数据：设置、自定义背景、今日待办、文档、健身记录（含动作图片）、私密记录（含各阶段下数），本机原来的数据会被清掉且无法撤销。确定要导入吗？",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            GlassDialogActions(
                confirmText = "确认导入",
                confirmEnabled = true,
                onDismiss = { pendingImport = null },
                onConfirm = {
                    pendingImport = null
                    scope.launch {
                        val ok = runCatching { backupManager.restoreBackupJson(importing) }.getOrDefault(false)
                        Toast.makeText(
                            context,
                            if (ok) "导入成功" else "导入失败：备份文件不完整或已损坏",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }
}

/** 四个模块的 id 与名称（顶层常量，避免每次重组重新分配） */
private val MODULE_TOGGLES = listOf(
    "today" to "今日待办",
    "fitness" to "健身记录",
    "docs" to "我的文档",
    "log" to "私密记录",
)

/** 四个模块的显隐开关 */
@Composable
private fun LifeTabSettingsItems(
    hiddenIds: Set<String>,
    onVisibleChange: (String, Boolean) -> Unit,
) {
    MODULE_TOGGLES.forEach { (id, label) ->
        ToggleRow(
            label = label,
            checked = id !in hiddenIds,
            onCheckedChange = { visible -> onVisibleChange(id, visible) },
        )
    }
}