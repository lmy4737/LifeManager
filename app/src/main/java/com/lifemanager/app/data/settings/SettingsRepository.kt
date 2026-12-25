package com.lifemanager.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/**
 * 全局偏好设置（DataStore）+ 备份导出/恢复。
 * 所有全局开关都集中在这里，不要另起存储。
 */
class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val hiddenTabsKey = stringSetPreferencesKey("hidden_tabs")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val timeFormat24hKey = booleanPreferencesKey("time_format_24h")
    private val glassOpacityKey = floatPreferencesKey("glass_opacity")

    private val dataFlow = appContext.settingsDataStore.data

    /** 被用户隐藏的模块 id 集合（空 = 全部显示）。隐藏不改任何数据。 */
    val hiddenTabIds: Flow<Set<String>> = dataFlow.map { it[hiddenTabsKey] ?: emptySet() }

    /** 主题：THEME_LIGHT（纯白）/ THEME_DARK（纯黑） */
    val themeMode: Flow<String> = dataFlow.map { it[themeModeKey] ?: THEME_LIGHT }

    /** 是否 24 小时制（false = 上午/下午 + 12 小时数字） */
    val timeFormat24h: Flow<Boolean> = dataFlow.map { it[timeFormat24hKey] ?: true }

    /** 液态玻璃不透明度：0.2 ~ 0.95，默认 0.55（越大越接近实心） */
    val glassOpacity: Flow<Float> = dataFlow.map { prefs ->
        (prefs[glassOpacityKey] ?: DEFAULT_GLASS_OPACITY).coerceIn(GLASS_OPACITY_MIN, GLASS_OPACITY_MAX)
    }

    suspend fun setTabHidden(tabId: String, hidden: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            val current = prefs[hiddenTabsKey] ?: emptySet()
            prefs[hiddenTabsKey] = if (hidden) current + tabId else current - tabId
        }
    }

    suspend fun setThemeMode(mode: String) {
        appContext.settingsDataStore.edit { it[themeModeKey] = mode }
    }

    suspend fun setTimeFormat24h(use24h: Boolean) {
        appContext.settingsDataStore.edit { it[timeFormat24hKey] = use24h }
    }

    suspend fun setGlassOpacity(opacity: Float) {
        appContext.settingsDataStore.edit {
            it[glassOpacityKey] = opacity.coerceIn(GLASS_OPACITY_MIN, GLASS_OPACITY_MAX)
        }
    }

    // ===== 备份导出 / 恢复 =====

    /** 生成 settings 对象（备份用）：隐藏的 tab、主题、时间格式、液态玻璃不透明度 */
    suspend fun snapshotSettings(): JSONObject {
        val prefs = dataFlow.first()
        val settings = JSONObject()
        settings.put("hiddenTabs", JSONArray(prefs[hiddenTabsKey] ?: emptySet<String>()))
        settings.put("themeMode", prefs[themeModeKey] ?: THEME_LIGHT)
        settings.put("timeFormat24h", prefs[timeFormat24hKey] ?: true)
        settings.put("glassOpacity", (prefs[glassOpacityKey] ?: DEFAULT_GLASS_OPACITY).toDouble())
        return settings
    }

    /** 把备份里的 settings 对象写回本机（字段缺失时用默认值；glassOpacity 缺失时保留当前值） */
    suspend fun applySettings(settings: JSONObject) {
        val hidden = mutableSetOf<String>()
        settings.optJSONArray("hiddenTabs")?.let { arr ->
            for (i in 0 until arr.length()) hidden.add(arr.getString(i))
        }
        appContext.settingsDataStore.edit { prefs ->
            prefs[hiddenTabsKey] = hidden
            prefs[themeModeKey] =
                if (settings.optString("themeMode", THEME_LIGHT) == THEME_DARK) THEME_DARK else THEME_LIGHT
            prefs[timeFormat24hKey] = settings.optBoolean("timeFormat24h", true)
            // 老备份里没有 glassOpacity 时保留当前值
            if (settings.has("glassOpacity")) {
                prefs[glassOpacityKey] = settings
                    .optDouble("glassOpacity", DEFAULT_GLASS_OPACITY.toDouble())
                    .toFloat()
                    .coerceIn(GLASS_OPACITY_MIN, GLASS_OPACITY_MAX)
            }
        }
    }

    /**
     * 仅设置项的旧版备份（schemaVersion = 1，保留给旧备份兼容与单元测试）。
     * App 内「导出备份」已改走 data/backup/BackupManager（schemaVersion = 2，含全部模块数据）。
     */
    suspend fun buildBackupJson(): String {
        val root = JSONObject()
        root.put("app", APP_TAG)
        root.put("schemaVersion", 1)
        root.put("exportedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        root.put("settings", snapshotSettings())
        // 今日待办 / 健身 / 文档 / 私密记录的记录数据接入后，由母会话在这里补充
        root.put("modules", JSONObject())
        return root.toString(2)
    }

    /** 从备份 JSON 恢复设置（兼容 schemaVersion 1 与 2；模块数据由 BackupManager 负责）；格式不对返回 false 且不改动任何数据 */
    suspend fun restoreBackupJson(json: String): Boolean {
        return try {
            val root = JSONObject(json)
            if (root.optString("app") != APP_TAG) return false
            val version = root.optInt("schemaVersion", 0)
            if (version != 1 && version != 2) return false
            val settings = root.optJSONObject("settings") ?: return false
            applySettings(settings)
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val APP_TAG = "life-manager"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val DEFAULT_GLASS_OPACITY = 0.55f
        const val GLASS_OPACITY_MIN = 0.2f
        const val GLASS_OPACITY_MAX = 0.95f
    }
}