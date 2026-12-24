package com.lifemanager.app

import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.settings.SettingsRepository
import com.lifemanager.app.ui.LifeManagerApp
import com.lifemanager.app.ui.theme.LifeManagerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyHighestRefreshRate()
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val repository = remember { SettingsRepository(context) }
            val themeMode by repository.themeMode.collectAsState(initial = SettingsRepository.THEME_LIGHT)
            LifeManagerTheme(darkTheme = themeMode == SettingsRepository.THEME_DARK) {
                LifeManagerApp()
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