package com.lifemanager.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/**
 * 全局偏好设置（DataStore）。
 * 目前只存：底部导航栏被隐藏的 Tab id 集合。
 * 后续新增全局开关（主题、单位、提醒等）都往这里加，不要另起一套存储。
 */
class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val hiddenTabsKey = stringSetPreferencesKey("hidden_tabs")

    /** 用户隐藏的 Tab id 集合（空 = 全部显示） */
    val hiddenTabIds: Flow<Set<String>> = appContext.settingsDataStore.data.map { prefs ->
        prefs[hiddenTabsKey] ?: emptySet()
    }

    suspend fun setTabHidden(tabId: String, hidden: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            val current = prefs[hiddenTabsKey] ?: emptySet()
            prefs[hiddenTabsKey] = if (hidden) current + tabId else current - tabId
        }
    }
}