package com.lifemanager.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.AppBackground
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.LocalSky
import com.lifemanager.app.ui.docs.DocsScreen
import com.lifemanager.app.ui.fitness.FitnessScreen
import com.lifemanager.app.ui.home.HomeNavItem
import com.lifemanager.app.ui.home.HomeScreen
import com.lifemanager.app.ui.log.LogScreen
import com.lifemanager.app.ui.settings.BackupTutorialScreen
import com.lifemanager.app.ui.settings.SettingsScreen
import com.lifemanager.app.ui.today.TodayScreen
import com.skydoves.cloudy.rememberSky
import com.skydoves.cloudy.sky
import kotlinx.coroutines.launch

/**
 * 页面路由（单栈结构）：
 * - 母界面 = 默认页面（home），只有中间一句问候语 + 底部液态玻璃导航栏
 * - 点底栏任一项 → 整页「拉起」一个独立子界面（带左上角返回箭头、无底部导航）
 * - 子界面按返回箭头 / 系统返回键 → 回到母界面
 * - 设置里的教程页是第二层子界面，返回到设置
 */
private const val ROUTE_HOME = "home"
private const val ROUTE_TODAY = "today"
private const val ROUTE_FITNESS = "fitness"
private const val ROUTE_DOCS = "docs"
private const val ROUTE_LOG = "log"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_TUTORIAL = "backup_tutorial"

/** 页面层级：越大越深，决定打开/关闭动画方向 */
private fun routeDepth(route: String): Int = when (route) {
    ROUTE_HOME -> 0
    ROUTE_TUTORIAL -> 2
    else -> 1
}

/** 母界面底部导航栏的全部入口（四个模块 + 设置）；首页本身不出现在底栏里 */
private val ALL_NAV_ITEMS = listOf(
    HomeNavItem("today", "今日待办", Icons.Filled.CheckCircle),
    HomeNavItem("fitness", "健身", Icons.Filled.Favorite),
    HomeNavItem("docs", "文档", Icons.AutoMirrored.Filled.List),
    HomeNavItem("log", "记录", Icons.Filled.Lock),
    HomeNavItem("settings", "设置", Icons.Filled.Settings),
)
private val SETTINGS_ID = "settings"

/** 页面切换动画时长（毫秒） */
private const val TRANSITION_MS = 340
private const val FADE_MS = 240

@Composable
fun LifeManagerApp() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val scope = rememberCoroutineScope()

    val hiddenIds by repository.hiddenTabIds.collectAsState(initial = emptySet())
    val timeFormat24h by repository.timeFormat24h.collectAsState(initial = true)
    val themeMode by repository.themeMode.collectAsState(initial = SettingsRepository.THEME_LIGHT)
    val glassOpacity by repository.glassOpacity.collectAsState(
        initial = SettingsRepository.DEFAULT_GLASS_OPACITY
    )

    var route by rememberSaveable { mutableStateOf(ROUTE_HOME) }

    val navItems = ALL_NAV_ITEMS.filter { it.id == SETTINGS_ID || it.id !in hiddenIds }

    // 背景采样源：整个页面都在同一个 sky 容器里，玻璃表面就能模糊它下面的背景
    val sky = rememberSky()

    // 切换 themes 或页面滑动时，让玻璃重新采样背景，模糊跟着动
    LaunchedEffect(themeMode) { sky.invalidate() }
    LaunchedEffect(route) { sky.invalidate(TRANSITION_MS + 120L) }

    Box(modifier = Modifier.fillMaxSize().sky(sky)) {
        AppBackground()

        CompositionLocalProvider(
            LocalSky provides sky,
            LocalGlassAlpha provides glassOpacity,
        ) {
            AnimatedContent(
                targetState = route,
                transitionSpec = {
                    val forward = routeDepth(targetState) > routeDepth(initialState)
                    if (forward) {
                        // 打开子界面：新页面从右侧整页滑入，旧页面轻微左移淡出
                        (slideInHorizontally(
                            animationSpec = tween(TRANSITION_MS, easing = FastOutSlowInEasing),
                        ) { fullWidth -> fullWidth } + fadeIn(tween(FADE_MS))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(TRANSITION_MS, easing = FastOutSlowInEasing),
                            ) { fullWidth -> -fullWidth / 4 } + fadeOut(tween(FADE_MS)))
                    } else {
                        // 关闭子界面：当前页面向右滑出，下层页面从左侧轻微回位
                        (slideInHorizontally(
                            animationSpec = tween(TRANSITION_MS, easing = FastOutSlowInEasing),
                        ) { fullWidth -> -fullWidth / 4 } + fadeIn(tween(FADE_MS))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(TRANSITION_MS, easing = FastOutSlowInEasing),
                            ) { fullWidth -> fullWidth } + fadeOut(tween(FADE_MS)))
                    }.using(SizeTransform(clip = false))
                },
                label = "route",
            ) { currentRoute ->
                when (currentRoute) {
                    ROUTE_HOME -> HomeScreen(
                        timeFormat24h = timeFormat24h,
                        items = navItems,
                        onOpen = { id -> route = id },
                    )
                    ROUTE_TODAY -> TodayScreen(onBack = { route = ROUTE_HOME })
                    ROUTE_FITNESS -> FitnessScreen(onBack = { route = ROUTE_HOME })
                    ROUTE_DOCS -> DocsScreen(onBack = { route = ROUTE_HOME })
                    ROUTE_LOG -> LogScreen(onBack = { route = ROUTE_HOME })
                    ROUTE_SETTINGS -> SettingsScreen(
                        repository = repository,
                        hiddenIds = hiddenIds,
                        onVisibleChange = { id, visible ->
                            scope.launch { repository.setTabHidden(id, hidden = !visible) }
                        },
                        onOpenTutorial = { route = ROUTE_TUTORIAL },
                        onBack = { route = ROUTE_HOME },
                    )
                    ROUTE_TUTORIAL -> BackupTutorialScreen(onBack = { route = ROUTE_SETTINGS })
                }
            }
        }
    }
}