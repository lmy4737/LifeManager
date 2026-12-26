package com.lifemanager.app

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.LifeManagerApp
import com.lifemanager.app.ui.splash.AppSplashScreen
import com.lifemanager.app.ui.theme.LifeManagerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // 在任何界面绘制前先同步读出用户选的黑白主题：
        // 系统启动窗口 + 第一帧开屏直接使用对应底色，避免深色主题启动先闪白（反之亦然）。
        val settingsRepository = SettingsRepository(this)
        val initialThemeMode = runCatching {
            runBlocking { settingsRepository.themeMode.first() }
        }.getOrDefault(SettingsRepository.THEME_LIGHT)
        val initialDark = initialThemeMode == SettingsRepository.THEME_DARK
        val themeRes = if (initialDark) R.style.Theme_LifeManager_Dark else R.style.Theme_LifeManager
        setTheme(themeRes)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+：系统启动窗口也切到对应主题的纯色底 + 透明图标，并记住给下次冷启动使用
            runCatching { getSplashScreen().setSplashScreenTheme(themeRes) }
        }
        super.onCreate(savedInstanceState)
        applyHighestRefreshRate()
        enableEdgeToEdge()
        applyThemeChrome(initialDark)
        setContent {
            val themeMode by settingsRepository.themeMode.collectAsState(initial = initialThemeMode)
            val darkTheme = themeMode == SettingsRepository.THEME_DARK
            // 用户在设置里切换主题后：系统栏图标、窗口底色、下次启动的开屏主题同步跟随
            LaunchedEffect(darkTheme) { applyThemeChrome(darkTheme) }
            // 只有真正的冷启动才播开屏；横竖屏切换等不重建 Activity，进程恢复重建时也不重播
            var showSplash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
            LifeManagerTheme(darkTheme = darkTheme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    LifeManagerApp()
                    if (showSplash) {
                        AppSplashScreen(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }

    /**
     * 让系统状态栏/导航栏图标明暗与 App 的黑白主题一致，同时更新窗口底色与 Android 12+ 系统启动窗口主题。
     */
    private fun applyThemeChrome(darkTheme: Boolean) {
        val background = if (darkTheme) Color.BLACK else Color.WHITE
        window.setBackgroundDrawable(ColorDrawable(background))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                getSplashScreen().setSplashScreenTheme(
                    if (darkTheme) R.style.Theme_LifeManager_Dark else R.style.Theme_LifeManager
                )
            }
        }
    }

    /**
     * 在相同分辨率的屏幕模式里选刷新率最高的那个，让页面切换动画跑在设备支持的最高帧率上
     * （90/120Hz 屏不再被系统默认锁在 60Hz）。失败时静默忽略，不影响启动。
     */
    private fun applyHighestRefreshRate() {
        runCatching {
            val display = getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            val current = display.mode ?: return
            val best = display.supportedModes
                .filter {
                    it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight
                }
                .maxByOrNull { it.refreshRate } ?: return
            if (best.modeId != current.modeId) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = best.modeId
                }
            }
        }
    }
}