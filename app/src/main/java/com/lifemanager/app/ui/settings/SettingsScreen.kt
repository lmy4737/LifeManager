package com.lifemanager.app.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.data.settings.sha256Hex
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.BulletItem
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.ToggleRow
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 设置页里一个可开关的导航模块 */
data class NavToggleItem(
    val id: String,
    val label: String,
    val visible: Boolean,
)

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

@Composable
fun SettingsScreen(
    repository: SettingsRepository,
    hiddenIds: Set<String>,
    onVisibleChange: (id: String, visible: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val themeMode by repository.themeMode.collectAsState(initial = SettingsRepository.THEME_LIGHT)
    val timeFormat24h by repository.timeFormat24h.collectAsState(initial = true)
    val lockEnabled by repository.appLockEnabled.collectAsState(initial = false)
    val lockScope by repository.appLockScope.collectAsState(initial = SettingsRepository.SCOPE_ALL)
    val pinHash by repository.appLockPinHash.collectAsState(initial = "")

    var showTutorial by rememberSaveable { mutableStateOf(false) }
    var showLicenseDialog by rememberSaveable { mutableStateOf(false) }
    var showPinDialog by rememberSaveable { mutableStateOf(false) }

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
                    val json = repository.buildBackupJson()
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
                val ok = text != null && repository.restoreBackupJson(text)
                Toast.makeText(
                    context,
                    if (ok) "导入成功" else "导入失败：选的不是人生管理器的备份文件",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    if (showTutorial) {
        BackupTutorialScreen(onBack = { showTutorial = false }, modifier = modifier)
        return
    }

    PageContainer(modifier = modifier) {
        PageHeader(
            title = "设置",
            subtitle = "按自己的习惯调整人生管理器。",
        )

        // 1. 底部导航显隐
        SectionCard(title = "底部导航栏") {
            LifeTabSettingsItems(hiddenIds, onVisibleChange)
        }
        Footnote("关掉某个模块只是隐藏它的入口，里面存的数据原封不动；想让它回来，把开关再打开即可。")

        // 2. 主题（黑白两种）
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
        Footnote("关闭 = 白色主题（浅色）；打开 = 黑色主题（深色）。")

        // 3. 时间格式
        SectionCard(title = "时间格式") {
            ToggleRow(
                label = "24 小时制",
                checked = timeFormat24h,
                onCheckedChange = { use24h ->
                    scope.launch { repository.setTimeFormat24h(use24h) }
                },
            )
        }
        Footnote("打开：15点；关闭：下午3点。首页问候语会跟着这个格式显示。")

        // 4. 应用锁
        SectionCard(title = "应用锁") {
            ToggleRow(
                label = "开启应用锁（4 位数字密码）",
                checked = lockEnabled && pinHash.isNotEmpty(),
                onCheckedChange = { checked ->
                    if (checked) {
                        if (pinHash.isEmpty()) {
                            showPinDialog = true
                        } else {
                            scope.launch { repository.setAppLockEnabled(true) }
                        }
                    } else {
                        scope.launch { repository.setAppLockEnabled(false) }
                    }
                },
            )
            if (lockEnabled && pinHash.isNotEmpty()) {
                ToggleRow(
                    label = "仅锁定「记录」模块",
                    checked = lockScope == SettingsRepository.SCOPE_LOG_ONLY,
                    onCheckedChange = { onlyLog ->
                        scope.launch {
                            repository.setAppLockScope(
                                if (onlyLog) SettingsRepository.SCOPE_LOG_ONLY else SettingsRepository.SCOPE_ALL
                            )
                        }
                    },
                )
                AppButton(text = "修改密码", onClick = { showPinDialog = true })
            }
        }
        Footnote("关闭「仅锁定记录模块」= 打开 App 就要输密码。密码只存在本机，忘了只能清除应用数据。")

        // 5. 备份与恢复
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
                onClick = { showTutorial = true },
            )
        }
        Footnote("备份是一个 .json 文件：换手机、重装 App 后导入即可恢复设置。不会操作就点上面的教程。")

        // 6. 关于
        SectionCard(title = "关于") {
            BulletItem("版本：$versionName")
            BulletItem("开源许可：MIT License")
            BulletItem("GitHub 仓库：发布后填写在这里")
        }
        AppButton(text = "查看开源许可", onClick = { showLicenseDialog = true })
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("开源许可") },
            text = { Text(text = LICENSE_TEXT, style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showPinDialog) {
        PinSetDialog(
            onDismiss = { showPinDialog = false },
            onConfirm = { pin ->
                scope.launch {
                    repository.setAppLockPinHash(sha256Hex(pin))
                    repository.setAppLockEnabled(true)
                    showPinDialog = false
                    Toast.makeText(context, "应用锁已开启", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

/** 四个模块的显隐开关 */
@Composable
private fun LifeTabSettingsItems(
    hiddenIds: Set<String>,
    onVisibleChange: (String, Boolean) -> Unit,
) {
    val modules = listOf(
        "today" to "今日待办",
        "fitness" to "健身记录",
        "docs" to "我的文档",
        "log" to "私密记录",
    )
    modules.forEach { (id, label) ->
        ToggleRow(
            label = label,
            checked = id !in hiddenIds,
            onCheckedChange = { visible -> onVisibleChange(id, visible) },
        )
    }
}

/** 设置 / 修改 4 位数字密码的弹窗 */
@Composable
private fun PinSetDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置 4 位数字密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.gapSm)) {
                OutlinedTextField(
                    value = pin1,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all(Char::isDigit)) pin1 = input
                    },
                    label = { Text("输入密码") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                OutlinedTextField(
                    value = pin2,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all(Char::isDigit)) pin2 = input
                    },
                    label = { Text("再输一次") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    pin1.length != 4 -> "密码必须是 4 位数字"
                    pin1 != pin2 -> "两次输入不一致"
                    else -> {
                        onConfirm(pin1)
                        null
                    }
                }
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}