package com.lifemanager.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** 简单哈希：PIN 不明文存储 */
fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/**
 * 全局偏好设置（DataStore）+ 备份导出/恢复。
 * 所有全局开关都集中在这里，不要另起存储。
 */
class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val hiddenTabsKey = stringSetPreferencesKey("hidden_tabs")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val timeFormat24hKey = booleanPreferencesKey("time_format_24h")
    private val appLockEnabledKey = booleanPreferencesKey("app_lock_enabled")
    private val appLockScopeKey = stringPreferencesKey("app_lock_scope")
    private val appLockPinHashKey = stringPreferencesKey("app_lock_pin_hash")

    private val dataFlow = appContext.settingsDataStore.data

    /** 被用户隐藏的 Tab id 集合（空 = 全部显示）。隐藏不改任何数据。 */
    val hiddenTabIds: Flow<Set<String>> = dataFlow.map { it[hiddenTabsKey] ?: emptySet() }

    /** 主题：THEME_LIGHT（白）/ THEME_DARK（黑） */
    val themeMode: Flow<String> = dataFlow.map { it[themeModeKey] ?: THEME_LIGHT }

    /** 是否 24 小时制（false = 上午/下午 + 12 小时数字） */
    val timeFormat24h: Flow<Boolean> = dataFlow.map { it[timeFormat24hKey] ?: true }

    val appLockEnabled: Flow<Boolean> = dataFlow.map { it[appLockEnabledKey] ?: false }
    val appLockScope: Flow<String> = dataFlow.map { it[appLockScopeKey] ?: SCOPE_ALL }
    val appLockPinHash: Flow<String> = dataFlow.map { it[appLockPinHashKey] ?: "" }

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

    suspend fun setAppLockEnabled(enabled: Boolean) {
        appContext.settingsDataStore.edit { it[appLockEnabledKey] = enabled }
    }

    suspend fun setAppLockScope(scope: String) {
        appContext.settingsDataStore.edit { it[appLockScopeKey] = scope }
    }

    suspend fun setAppLockPinHash(hash: String) {
        appContext.settingsDataStore.edit { it[appLockPinHashKey] = hash }
    }

    // ===== 备份导出 / 恢复 =====

    /** 生成备份 JSON 字符串。schemaVersion = 1 */
    suspend fun buildBackupJson(): String {
        val prefs = dataFlow.first()
        val root = JSONObject()
        root.put("app", APP_TAG)
        root.put("schemaVersion", 1)
        root.put("exportedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))

        val settings = JSONObject()
        settings.put("hiddenTabs", JSONArray(prefs[hiddenTabsKey] ?: emptySet<String>()))
        settings.put("themeMode", prefs[themeModeKey] ?: THEME_LIGHT)
        settings.put("timeFormat24h", prefs[timeFormat24hKey] ?: true)
        settings.put("appLockEnabled", prefs[appLockEnabledKey] ?: false)
        settings.put("appLockScope", prefs[appLockScopeKey] ?: SCOPE_ALL)
        settings.put("appLockPinHash", prefs[appLockPinHashKey] ?: "")
        root.put("settings", settings)

        // 待办 / 健身 / 文档 / 私密记录的记录数据接入后，由母会话在这里补充
        root.put("modules", JSONObject())

        return root.toString(2)
    }

    /** 从备份 JSON 恢复设置；格式不对返回 false 且不改动任何数据 */
    suspend fun restoreBackupJson(json: String): Boolean {
        return try {
            val root = JSONObject(json)
            if (root.optString("app") != APP_TAG) return false
            if (root.optInt("schemaVersion", 0) != 1) return false
            val settings = root.optJSONObject("settings") ?: return false

            val hidden = mutableSetOf<String>()
            settings.optJSONArray("hiddenTabs")?.let { arr ->
                for (i in 0 until arr.length()) hidden.add(arr.getString(i))
            }
            val lockEnabled = settings.optBoolean("appLockEnabled", false)
            val pinHash = settings.optString("appLockPinHash", "")

            appContext.settingsDataStore.edit { prefs ->
                prefs[hiddenTabsKey] = hidden
                prefs[themeModeKey] =
                    if (settings.optString("themeMode", THEME_LIGHT) == THEME_DARK) THEME_DARK else THEME_LIGHT
                prefs[timeFormat24hKey] = settings.optBoolean("timeFormat24h", true)
                prefs[appLockScopeKey] =
                    if (settings.optString("appLockScope", SCOPE_ALL) == SCOPE_LOG_ONLY) SCOPE_LOG_ONLY else SCOPE_ALL
                prefs[appLockPinHashKey] = pinHash
                // 备份里开了锁但没有密码哈希时，不启用锁，避免把自己锁死
                prefs[appLockEnabledKey] = lockEnabled && pinHash.isNotEmpty()
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val APP_TAG = "life-manager"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val SCOPE_ALL = "all"
        const val SCOPE_LOG_ONLY = "log_only"
    }
}