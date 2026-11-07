/*
 * GAGE — Application：单例装配点（无 DI 框架，与 Mika 同风格）。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.assistant

import android.app.Application
import com.gage.assistant.phone.ShellManager
import com.gage.assistant.ui.ChatViewModel

class GageApp : Application() {

    lateinit var prefs: android.content.SharedPreferences
        private set
    lateinit var shellManager: ShellManager
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var chatViewModel: ChatViewModel
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("gage", MODE_PRIVATE)
        settingsStore = SettingsStore(prefs)
        shellManager = ShellManager(this, prefs)
        chatViewModel = ChatViewModel(this)
    }
}

/** 模型与模式设置。 */
class SettingsStore(private val prefs: android.content.SharedPreferences) {

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "https://api.deepseek.com/v1") ?: ""
        set(v) = prefs.edit().putString(KEY_BASE_URL, v.trimEnd('/')).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(v) = prefs.edit().putString(KEY_API_KEY, v.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, "deepseek-chat") ?: ""
        set(v) = prefs.edit().putString(KEY_MODEL, v.trim()).apply()

    /** Ask 模式：写屏动作逐次确认（默认开）。 */
    var askMode: Boolean
        get() = prefs.getBoolean(KEY_ASK_MODE, true)
        set(v) = prefs.edit().putBoolean(KEY_ASK_MODE, v).apply()

    val valid: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    companion object {
        const val KEY_BASE_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_ASK_MODE = "ask_mode"
    }
}
