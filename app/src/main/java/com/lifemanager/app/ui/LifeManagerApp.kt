package com.lifemanager.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.docs.DocsScreen
import com.lifemanager.app.ui.fitness.FitnessScreen
import com.lifemanager.app.ui.log.LogScreen
import com.lifemanager.app.ui.settings.BackupTutorialScreen
import com.lifemanager.app.ui.settings.SettingsScreen
import com.lifemanager.app.ui.today.TodayScreen
import kotlinx.coroutines.launch

/** 底部导航的 Tab：前四个模块可在设置里隐藏，「设置」永远显示 */
private enum class LifeTab(
    val id: String,
    val label: String,
    val title: String,
    val icon: ImageVector,
) {
    Today("today", "今日", "今日待办", Icons.Filled.CheckCircle),
    Fitness("fitness", "健身", "健身记录", Icons.Filled.Favorite),
    Docs("docs", "文档", "我的文档", Icons.Filled.List),
    Log("log", "记录", "私密记录", Icons.Filled.Lock),
    Settings("settings", "设置", "设置", Icons.Filled.Settings),
}

/** 全屏子界面：非 Tab 的二级页面（自带左上角返回箭头），新子界面往这里加成新分支即可 */
private const val SUBPAGE_BACKUP_TUTORIAL = "backup_tutorial"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeManagerApp() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val scope = rememberCoroutineScope()

    val hiddenIds by repository.hiddenTabIds.collectAsState(initial = emptySet())
    val timeFormat24h by repository.timeFormat24h.collectAsState(initial = true)

    // 当前打开的全屏子界面；null = 一级 Tab 页面
    var subPage by rememberSaveable { mutableStateOf<String?>(null) }

    if (subPage == SUBPAGE_BACKUP_TUTORIAL) {
        BackupTutorialScreen(onBack = { subPage = null })
        return
    }

    val visibleTabs = LifeTab.entries.filter { it == LifeTab.Settings || it.id !in hiddenIds }
    var currentTabId by rememberSaveable { mutableStateOf(LifeTab.Today.id) }
    // 当前 Tab 被隐藏时自动回落到第一个可见 Tab
    val currentTab = visibleTabs.firstOrNull { it.id == currentTabId } ?: visibleTabs.first()

    Scaffold(
        topBar = { TopAppBar(title = { Text(currentTab.title) }) },
        bottomBar = {
            NavigationBar {
                visibleTabs.forEach { item ->
                    NavigationBarItem(
                        selected = item.id == currentTab.id,
                        onClick = { currentTabId = item.id },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)
        when (currentTab) {
            LifeTab.Today -> TodayScreen(timeFormat24h = timeFormat24h, modifier = contentModifier)
            LifeTab.Fitness -> FitnessScreen(contentModifier)
            LifeTab.Docs -> DocsScreen(contentModifier)
            LifeTab.Log -> LogScreen(contentModifier)
            LifeTab.Settings -> SettingsScreen(
                repository = repository,
                hiddenIds = hiddenIds,
                onVisibleChange = { id, visible ->
                    scope.launch { repository.setTabHidden(id, hidden = !visible) }
                },
                onOpenTutorial = { subPage = SUBPAGE_BACKUP_TUTORIAL },
                modifier = contentModifier,
            )
        }
    }
}