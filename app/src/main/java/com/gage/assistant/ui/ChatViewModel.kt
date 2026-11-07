/*
 * GAGE — 聊天视图模型。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 普通类 + 协程作用域 + StateFlow（无 ViewModel 库）。每条任务起一个
 * AgentLoop；确认与提问经 CompletableDeferred 回填。会话内存 + JSON 落盘。
 */
package com.gage.assistant.ui

import com.gage.assistant.GageApp
import com.gage.assistant.task.GageTaskService
import com.gage.core.action.ConfirmationGate
import com.gage.core.agent.AgentLoop
import com.gage.core.agent.TaskState
import com.gage.core.model.Models
import com.gage.core.model.OpenAiCompatConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

class ChatViewModel(private val app: GageApp) {

    enum class Role { USER, GAGE, STATUS }

    @Serializable
    data class ChatItem(val role: Role, val text: String, val time: Long = System.currentTimeMillis())

    data class UiState(
        val items: List<ChatItem> = emptyList(),
        val running: Boolean = false,
        val stepLabel: String? = null,
        val pendingConfirm: String? = null,
        val pendingInput: String? = null,
        val phoneReady: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }
    private var currentJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var inputDeferred: CompletableDeferred<String>? = null

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    init {
        loadConversation()
        refreshPhoneReady()
    }

    // ---- 对话 ----

    fun send(text: String) {
        if (text.isBlank() || _ui.value.running) return
        append(ChatItem(Role.USER, text.trim()))
        currentJob = scope.launch { runTask(text.trim()) }
    }

    fun cancel() {
        scope.coroutineContext[Job]?.cancelChildren()
        currentJob = null
        GageTaskService.stop(app)
        _ui.value = _ui.value.copy(running = false, stepLabel = null)
        append(ChatItem(Role.STATUS, "已取消"))
    }

    fun confirm(allowed: Boolean) {
        confirmDeferred?.complete(allowed)
        confirmDeferred = null
        _ui.value = _ui.value.copy(pendingConfirm = null)
    }

    fun answer(text: String) {
        inputDeferred?.complete(text)
        inputDeferred = null
        _ui.value = _ui.value.copy(pendingInput = null)
    }

    fun refreshPhoneReady() {
        val ok = try {
            app.shellManager.hasIdentity &&
                com.gage.assistant.a11y.GageAccessibilityService.instance != null
        } catch (e: Exception) {
            false
        }
        _ui.value = _ui.value.copy(phoneReady = ok)
    }

    private suspend fun runTask(task: String) {
        if (!app.settingsStore.valid) {
            append(ChatItem(Role.GAGE, "还没配好模型。请到「设置」里填服务地址、API Key 和模型名。"))
            return
        }
        _ui.value = _ui.value.copy(running = true, stepLabel = "准备")
        GageTaskService.start(app)
        try {
            val screen = app.shellManager.screen()
            val model = Models.openAiCompatible(
                OpenAiCompatConfig(
                    baseUrl = app.settingsStore.baseUrl,
                    apiKey = app.settingsStore.apiKey,
                    model = app.settingsStore.model,
                ),
            )
            // 折叠既往对话为 (用户, GAGE) 对；STATUS 行跳过
            val priorTurns = buildList {
                var pendingUser: String? = null
                for (item in _ui.value.items.takeLast(20)) {
                    when (item.role) {
                        ChatViewModel.Role.USER -> pendingUser = item.text
                        ChatViewModel.Role.GAGE -> {
                            add((pendingUser ?: "（略）") to item.text)
                            pendingUser = null
                        }
                        ChatViewModel.Role.STATUS -> {}
                    }
                }
            }.takeLast(5)

            val loop = AgentLoop(
                model = model,
                screen = screen,
                askUser = { q ->
                    inputDeferred = CompletableDeferred()
                    _ui.value = _ui.value.copy(pendingInput = q)
                    inputDeferred!!.await()
                },
                confirm = ConfirmationGate { q ->
                    confirmDeferred = CompletableDeferred()
                    _ui.value = _ui.value.copy(pendingConfirm = q)
                    confirmDeferred!!.await()
                },
                onState = { st ->
                    when (st) {
                        is TaskState.Running -> _ui.value = _ui.value.copy(stepLabel = "第 ${st.step} 步：${st.label}")
                        else -> {}
                    }
                },
                askMode = app.settingsStore.askMode,
            )
            val result = loop.run(task, priorTurns)
            when (result) {
                is TaskState.Succeeded -> append(ChatItem(Role.GAGE, result.answer))
                is TaskState.Failed -> append(ChatItem(Role.GAGE, "没做成：${result.reason}"))
                TaskState.Cancelled -> {}
                else -> {}
            }
        } catch (e: Exception) {
            append(ChatItem(Role.GAGE, "出错了：${e.message ?: e::class.simpleName}"))
        } finally {
            GageTaskService.stop(app)
            _ui.value = _ui.value.copy(running = false, stepLabel = null)
            saveConversation()
            refreshPhoneReady()
        }
    }

    private fun append(item: ChatItem) {
        _ui.value = _ui.value.copy(items = _ui.value.items + item)
    }

    // ---- 落盘 ----

    private fun conversationFile() = java.io.File(app.filesDir, "conversation.json")

    private fun loadConversation() {
        try {
            val f = conversationFile()
            if (f.exists()) {
                val items = json.decodeFromString(ListSerializer(ChatItem.serializer()), f.readText())
                _ui.value = _ui.value.copy(items = items)
            }
        } catch (e: Exception) {
            // 坏文件就当没有
        }
    }

    private fun saveConversation() {
        try {
            conversationFile().writeText(
                json.encodeToString(ListSerializer(ChatItem.serializer()), _ui.value.items),
            )
        } catch (e: Exception) {
            // 尽力而为
        }
    }
}
