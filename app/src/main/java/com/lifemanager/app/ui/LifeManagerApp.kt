package com.lifemanager.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.background.BackgroundRepository
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.components.AppBackground
import com.lifemanager.app.ui.components.BackgroundVisual
import com.lifemanager.app.ui.components.LocalBackgroundVisual
import com.lifemanager.app.ui.components.LocalCustomBackgroundCenterLuma
import com.lifemanager.app.ui.components.LocalCustomBackgroundLuma
import com.lifemanager.app.ui.components.LocalGlassAlpha
import com.lifemanager.app.ui.components.loadBackgroundVisual
import com.lifemanager.app.ui.docs.DocsScreen
import com.lifemanager.app.ui.fitness.FitnessScreen
import com.lifemanager.app.ui.home.HomeNavItem
import com.lifemanager.app.ui.home.HomeScreen
import com.lifemanager.app.ui.log.LogScreen
import com.lifemanager.app.ui.settings.BackupTutorialScreen
import com.lifemanager.app.ui.settings.SettingsScreen
import com.lifemanager.app.ui.today.TodayScreen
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

/** 页面切换动画时长（毫秒）与缓动：起步快、收尾柔（Material 强调减速曲线），观感更跟手 */
private const val TRANSITION_MS = 300
private val TransitionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** 动画里旧页面退场时向左/右偏移的比例（只退一小段，制造层次感） */
private const val EXIT_SHIFT_FRACTION = 0.25f

@Composable
fun LifeManagerApp() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val backgroundRepository = remember { BackgroundRepository.shared(context) }
    val scope = rememberCoroutineScope()

    val hiddenIds by repository.hiddenTabIds.collectAsState(initial = emptySet())
    val timeFormat24h by repository.timeFormat24h.collectAsState(initial = true)
    val glassOpacity by repository.glassOpacity.collectAsState(
        initial = SettingsRepository.DEFAULT_GLASS_OPACITY
    )
    val backgroundState by backgroundRepository.state.collectAsState()

    // 自定义背景只在 root 处按「文件 + 版本号」解码一次（后台线程），同时算一次平均亮度用于遮罩/玻璃自适应：
    // 页面切换（route 变化）不会触发重新解码；没换背景时旋转屏幕（Manifest 声明了 configChanges）也沿用同一张已解码位图，
    // 只重新居中裁剪。
    val backgroundVisual by produceState<BackgroundVisual?>(
        initialValue = null,
        backgroundState.file?.absolutePath,
        backgroundState.revision,
    ) {
        val file = backgroundState.file
        value = if (file == null) null else loadBackgroundVisual(backgroundRepository, file)
    }

    var route by rememberSaveable { mutableStateOf(ROUTE_HOME) }
    var outgoingRoute by remember { mutableStateOf<String?>(null) }
    var movingForward by remember { mutableStateOf(true) }
    // 0 = 刚开始切换，1 = 已停稳。只在 graphicsLayer 里读取，动画全程不触发重组/重新布局，只更新合成层
    val transition = remember { Animatable(1f) }

    val navItems = remember(hiddenIds) {
        ALL_NAV_ITEMS.filter { it.id == SETTINGS_ID || it.id !in hiddenIds }
    }

    // 统一的页面跳转入口：先同步把进度归零并换页，再驱动动画；动画进行中忽略重复点击
    val navigate: (String) -> Unit = { target ->
        if (target != route && transition.value >= 1f) {
            scope.launch {
                transition.snapTo(0f)
                movingForward = routeDepth(target) > routeDepth(route)
                outgoingRoute = route
                route = target
                transition.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(TRANSITION_MS, easing = TransitionEasing),
                )
                outgoingRoute = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 母界面 / 所有子界面 / 二级页面共用这一张根背景（自定义图 + 自适应主题遮罩，或默认灰阶光斑）
        AppBackground(
            background = backgroundVisual?.bitmap,
            toneLuma = backgroundVisual?.toneLuma,
        )

        CompositionLocalProvider(
            LocalGlassAlpha provides glassOpacity,
            LocalBackgroundVisual provides backgroundVisual,
            LocalCustomBackgroundLuma provides backgroundVisual?.toneLuma,
            LocalCustomBackgroundCenterLuma provides backgroundVisual?.centerLuma,
        ) {
            val current = route
            val outgoing = outgoingRoute

            // 旧页面在下层，新页面在上层
            if (outgoing != null) {
                key(outgoing) {
                    ScreenLayer(
                        transition = transition,
                        entering = false,
                        forward = movingForward,
                    ) {
                        RouteContent(
                            route = outgoing,
                            repository = repository,
                            hiddenIds = hiddenIds,
                            timeFormat24h = timeFormat24h,
                            navItems = navItems,
                            onNavigate = navigate,
                            onToggleTab = { id, visible ->
                                scope.launch { repository.setTabHidden(id, hidden = !visible) }
                            },
                        )
                    }
                }
            }
            key(current) {
                ScreenLayer(
                    transition = transition,
                    entering = true,
                    forward = movingForward,
                ) {
                    RouteContent(
                        route = current,
                        repository = repository,
                        hiddenIds = hiddenIds,
                        timeFormat24h = timeFormat24h,
                        navItems = navItems,
                        onNavigate = navigate,
                        onToggleTab = { id, visible ->
                            scope.launch { repository.setTabHidden(id, hidden = !visible) }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 一张整页的合成层：位移/透明度全部在 graphicsLayer 里按动画进度计算，
 * 只改渲染层的 translationX/alpha，不触发 measure/layout，也不重绘页面内容（整页作为纹理平移），
 * 因此在 90/120Hz 高刷屏上也能保持满帧。
 */
@Composable
private fun ScreenLayer(
    transition: Animatable<Float, AnimationVector1D>,
    entering: Boolean,
    forward: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = transition.value
                val fullWidth = size.width
                when {
                    // 前进：新页从右侧整页滑入
                    forward && entering -> {
                        translationX = (1f - p) * fullWidth
                        alpha = 1f
                    }
                    // 前进：旧页轻微左移并淡出
                    forward && !entering -> {
                        translationX = -EXIT_SHIFT_FRACTION * p * fullWidth
                        alpha = 1f - p
                    }
                    // 返回：下层页从左下方向右回位并淡入
                    !forward && entering -> {
                        translationX = -EXIT_SHIFT_FRACTION * (1f - p) * fullWidth
                        alpha = p
                    }
                    // 返回：当前页向右整页滑出并淡出
                    else -> {
                        translationX = p * fullWidth
                        alpha = 1f - p
                    }
                }
            },
    ) {
        content()
    }
}

@Composable
private fun RouteContent(
    route: String,
    repository: SettingsRepository,
    hiddenIds: Set<String>,
    timeFormat24h: Boolean,
    navItems: List<HomeNavItem>,
    onNavigate: (String) -> Unit,
    onToggleTab: (String, Boolean) -> Unit,
) {
    when (route) {
        ROUTE_HOME -> HomeScreen(
            timeFormat24h = timeFormat24h,
            items = navItems,
            onOpen = onNavigate,
        )
        ROUTE_TODAY -> TodayScreen(onBack = { onNavigate(ROUTE_HOME) })
        ROUTE_FITNESS -> FitnessScreen(onBack = { onNavigate(ROUTE_HOME) })
        ROUTE_DOCS -> DocsScreen(onBack = { onNavigate(ROUTE_HOME) })
        ROUTE_LOG -> LogScreen(onBack = { onNavigate(ROUTE_HOME) })
        ROUTE_SETTINGS -> SettingsScreen(
            repository = repository,
            hiddenIds = hiddenIds,
            onVisibleChange = onToggleTab,
            onOpenTutorial = { onNavigate(ROUTE_TUTORIAL) },
            onBack = { onNavigate(ROUTE_HOME) },
        )
        ROUTE_TUTORIAL -> BackupTutorialScreen(onBack = { onNavigate(ROUTE_SETTINGS) })
    }
}