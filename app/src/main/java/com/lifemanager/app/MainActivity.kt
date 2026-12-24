package com.lifemanager.app

import android.os.Bundle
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
}