package com.lifemanager.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.lifemanager.app.ui.docs.DocsScreen
import com.lifemanager.app.ui.fitness.FitnessScreen
import com.lifemanager.app.ui.log.LogScreen
import com.lifemanager.app.ui.today.TodayScreen

/** 四个一级入口：今日 / 健身 / 文档 / 记录 */
private enum class LifeTab(
    val label: String,
    val title: String,
    val icon: ImageVector,
) {
    Today("今日", "今日待办", Icons.Filled.CheckCircle),
    Fitness("健身", "健身记录", Icons.Filled.Favorite),
    Docs("文档", "我的文档", Icons.Filled.List),
    Log("记录", "私密记录", Icons.Filled.Lock),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeManagerApp() {
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = LifeTab.entries
    val tab = tabs[currentTab]

    Scaffold(
        topBar = { TopAppBar(title = { Text(tab.title) }) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = index == currentTab,
                        onClick = { currentTab = index },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)
        when (tab) {
            LifeTab.Today -> TodayScreen(contentModifier)
            LifeTab.Fitness -> FitnessScreen(contentModifier)
            LifeTab.Docs -> DocsScreen(contentModifier)
            LifeTab.Log -> LogScreen(contentModifier)
        }
    }
}