package com.lifemanager.app.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.lifemanager.app.ui.components.AppTestTags
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.delay

/** 开屏动画节奏：淡入落定 420ms → 停留 600ms → 淡出 340ms */
private const val SPLASH_ENTER_MS = 420
private const val SPLASH_HOLD_MS = 600L
private const val SPLASH_EXIT_MS = 340
private val SplashEnterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val SplashExitEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

/**
 * 开屏：纯色底（跟随黑/白主题）+ 屏幕正中一行「管理你的人生」，使用设备系统默认字体。
 *
 * 动画只改 graphicsLayer 的透明度/位移/缩放，不触发布局与内容重组：
 * 文字从下方轻轻浮起并淡入，停留片刻后整层柔和淡出，露出下方已经准备好的母界面。
 * 开屏期间拦截所有触摸，避免用户点到下面母界面的导航栏。
 */
@Composable
fun AppSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enter = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    val currentOnFinished = rememberUpdatedState(onFinished)
    val risePx = with(LocalDensity.current) { Dimens.splashTextRise.toPx() }

    LaunchedEffect(Unit) {
        enter.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = SPLASH_ENTER_MS, easing = SplashEnterEasing),
        )
        delay(SPLASH_HOLD_MS)
        exit.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = SPLASH_EXIT_MS, easing = SplashExitEasing),
        )
        currentOnFinished.value()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(AppTestTags.APP_SPLASH)
            .graphicsLayer { alpha = 1f - exit.value }
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "管理你的人生",
            style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 2.sp),
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .testTag(AppTestTags.APP_SPLASH_TEXT)
                .graphicsLayer {
                    val e = enter.value
                    val q = exit.value
                    alpha = e
                    translationY = (1f - e) * risePx - q * risePx * 0.35f
                    val scale = 0.94f + 0.06f * e + 0.025f * q
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}