/*
 * GAGE — 三个页面：聊天 / 设置 / 手机通道配对。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

// ---------- 聊天 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: ChatViewModel.UiState,
    onSend: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: (Boolean) -> Unit,
    onAnswer: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    LaunchedEffect(state.items.size) {
        if (state.items.isNotEmpty()) listState.animateScrollToItem(state.items.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("GAGE") },
                actions = {
                    TextButton(onClick = onOpenSetup) { Text("手机") }
                    TextButton(onClick = onOpenSettings) { Text("设置") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            if (!state.phoneReady) {
                Card(Modifier.fillMaxWidth().padding(8.dp)) {
                    Text(
                        "手机通道未就绪：完成「手机」页的配对与无障碍授权后，GAGE 才能替你操作应用。",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.items) { item ->
                    Bubble(item)
                }
                if (state.running) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
                            Text(state.stepLabel ?: "执行中…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // 确认 / 提问对话框
            state.pendingConfirm?.let { q ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("需要确认") },
                    text = { Text(q) },
                    confirmButton = { Button(onClick = { onConfirm(true) }) { Text("允许") } },
                    dismissButton = { OutlinedButton(onClick = { onConfirm(false) }) { Text("拒绝") } },
                )
            }
            state.pendingInput?.let { q ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("GAGE 在问") },
                    text = { Text(q) },
                    confirmButton = {
                        var answer by remember(q) { mutableStateOf("") }
                        Column {
                            OutlinedTextField(value = answer, onValueChange = { answer = it }, Modifier.fillMaxWidth())
                            Button(onClick = { onAnswer(answer) }, Modifier.fillMaxWidth()) { Text("回答") }
                        }
                    },
                )
            }

            // 输入行
            Row(
                Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("要我做什么？") },
                    enabled = !state.running,
                )
                if (state.running) {
                    OutlinedButton(onClick = onCancel, Modifier.padding(start = 8.dp)) { Text("停") }
                } else {
                    Button(
                        onClick = { onSend(input); input = "" },
                        modifier = Modifier.padding(start = 8.dp),
                        enabled = input.isNotBlank(),
                    ) { Text("发送") }
                }
            }
        }
    }
}

@Composable
private fun Bubble(item: ChatViewModel.ChatItem) {
    val (bg, align) = when (item.role) {
        ChatViewModel.Role.USER -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) to Alignment.CenterEnd
        ChatViewModel.Role.GAGE -> MaterialTheme.colorScheme.surfaceVariant to Alignment.CenterStart
        ChatViewModel.Role.STATUS -> MaterialTheme.colorScheme.surface.copy(alpha = 0.5f) to Alignment.Center
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        Text(
            item.text,
            Modifier
                .background(bg, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = if (item.role == ChatViewModel.Role.STATUS) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        )
    }
}

// ---------- 设置 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initial: Triple<String, String, String>,
    initialAskMode: Boolean,
    onSave: (String, String, String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.first) }
    var apiKey by remember { mutableStateOf(initial.second) }
    var model by remember { mutableStateOf(initial.third) }
    var askMode by remember { mutableStateOf(initialAskMode) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("设置") }, actions = { TextButton(onClick = onBack) { Text("完成") } }) },
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("服务地址（OpenAI 兼容）") })
            OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API Key") })
            OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("模型名") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ask 模式")
                    Text("写屏动作前逐一确认（推荐）", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = askMode, onCheckedChange = { askMode = it })
            }
            Button(onClick = { onSave(baseUrl, apiKey, model, askMode) }, Modifier.fillMaxWidth()) { Text("保存") }
            Text(
                "兼容 DeepSeek / GLM / Kimi / OpenRouter / 本地 vLLM 等一切 chat/completions 服务。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------- 手机通道 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    hasIdentity: Boolean,
    a11yEnabled: Boolean,
    status: String?,
    onPair: (String) -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenA11ySettings: () -> Unit,
    onBack: () -> Unit,
) {
    var code by remember { mutableStateOf("") }

    Scaffold(
        topBar = { TopAppBar(title = { Text("手机通道") }, actions = { TextButton(onClick = onBack) { Text("完成") } }) },
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StepRow("1", "开启无障碍服务", a11yEnabled) { onOpenA11ySettings() }
            StepRow("2", "打开开发者选项 → 无线调试", true) { onOpenDeveloperSettings() }
            StepRow(
                "3",
                if (hasIdentity) "已配对过（可跳过）" else "在「无线调试」里点「使用配对码配对设备」",
                hasIdentity,
            ) { onOpenDeveloperSettings() }

            OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("6 位配对码") })
            Button(onClick = { onPair(code) }, Modifier.fillMaxWidth(), enabled = code.isNotBlank()) { Text("配对") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                "配对一次即可。之后 GAGE 通过无线调试在本机自建通道，在独立的后台屏幕上操作应用，不打扰你正在用的屏幕。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StepRow(no: String, text: String, done: Boolean, action: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            no,
            Modifier
                .background(
                    if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(text)
            if (done) Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = action) { Text("前往") }
    }
}
