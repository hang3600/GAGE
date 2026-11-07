/*
 * GAGE — MainActivity：极简路由（无导航库，与 Mika 的 NavStack 同思路）。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.assistant.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.gage.assistant.GageApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private enum class Route { CHAT, SETTINGS, SETUP }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as GageApp

        setContent {
            GageTheme {
                var route by rememberSaveable { mutableStateOf(Route.CHAT) }
                var pairingStatus by remember { mutableStateOf<String?>(null) }
                val ui by app.chatViewModel.ui.collectAsState()
                val scope = rememberCoroutineScope()

                when (route) {
                    Route.CHAT -> ChatScreen(
                        state = ui,
                        onSend = app.chatViewModel::send,
                        onCancel = app.chatViewModel::cancel,
                        onConfirm = app.chatViewModel::confirm,
                        onAnswer = app.chatViewModel::answer,
                        onOpenSettings = { route = Route.SETTINGS },
                        onOpenSetup = { route = Route.SETUP },
                    )

                    Route.SETTINGS -> SettingsScreen(
                        initial = Triple(app.settingsStore.baseUrl, app.settingsStore.apiKey, app.settingsStore.model),
                        initialAskMode = app.settingsStore.askMode,
                        onSave = { url, key, model, ask ->
                            app.settingsStore.baseUrl = url
                            app.settingsStore.apiKey = key
                            app.settingsStore.model = model
                            app.settingsStore.askMode = ask
                            route = Route.CHAT
                        },
                        onBack = { route = Route.CHAT },
                    )

                    Route.SETUP -> SetupScreen(
                        hasIdentity = app.shellManager.hasIdentity,
                        a11yEnabled = com.gage.assistant.a11y.GageAccessibilityService.instance != null,
                        status = pairingStatus,
                        onPair = { code ->
                            pairingStatus = "正在发现配对服务并配对…"
                            scope.launch {
                                val result = app.shellManager.pair(code)
                                pairingStatus = result.fold(
                                    onSuccess = { "配对成功！可以回聊天页派任务了" },
                                    onFailure = { "失败：${it.message}" },
                                )
                                app.chatViewModel.refreshPhoneReady()
                            }
                        },
                        onOpenDeveloperSettings = {
                            startActivity(
                                Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        },
                        onOpenA11ySettings = {
                            startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        },
                        onBack = {
                            app.chatViewModel.refreshPhoneReady()
                            route = Route.CHAT
                        },
                    )
                }
            }
        }
    }
}
