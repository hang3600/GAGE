/*
 * GAGE — Agent 主循环 v0.1。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 骨架借鉴 Mika 的 AgentLoop：每步只执行模型的第一个工具调用（其余拒收），
 * 无调用的文本回复即终答；空回复、泄露的工具标记各回弹一次；步数耗尽进入
 * 收尾轮。写操作全部经 ActionExecutor 咽喉。上下文管理见 ContextCompressor。
 */
package com.gage.core.agent

import com.gage.core.action.ActionExecutor
import com.gage.core.model.Message
import com.gage.core.model.ModelError
import com.gage.core.model.Part
import com.gage.core.model.Role
import com.gage.core.model.ToolSpec
import com.gage.core.prompt.Prompts
import com.gage.core.tool.GeneralTools
import com.gage.core.tool.PhoneTools
import com.gage.core.tool.ToolContext
import com.gage.core.tool.ToolRegistry
import kotlinx.serialization.json.JsonPrimitive

/** 主循环装配。 */
class AgentLoop(
    private val model: com.gage.core.model.ChatModel,
    private val screen: com.gage.core.tool.ScreenPort,
    private val askUser: suspend (String) -> String,
    private val confirm: com.gage.core.action.ConfirmationGate?,
    private val onState: (TaskState) -> Unit,
    private val onEvent: (String) -> Unit = {},
    private val cancelled: () -> Boolean = { false },
    private val maxSteps: Int = 30,
    private val askMode: Boolean = true,
) {
    private val registry = ToolRegistry(
        listOf(
            PhoneTools.Observe(),
            PhoneTools.Tap(),
            PhoneTools.TypeText(),
            PhoneTools.Scroll(),
            PhoneTools.Back(),
            PhoneTools.Screenshot(),
            PhoneTools.LaunchApp(),
            GeneralTools.AskUser(),
        ),
    )
    private val compressor = ContextCompressor()
    private val executor = ActionExecutor(gate = confirm, confirmRisky = askMode)
    private val anchor = UsageAnchor()

    /** 一次任务的输入与输出容器。 */
    class TaskResult(val state: TaskState)

    suspend fun run(task: String, priorTurns: List<Pair<String, String>> = emptyList()): TaskState {
        val ctx = ToolContext(
            screen = screen,
            askUser = { q ->
                onState(TaskState.WaitingInput(q))
                askUser(q)
            },
            onEvent = onEvent,
        )

        val history = mutableListOf<Message>()
        val folded = foldPriorTurns(priorTurns)
        if (folded != null) history.add(folded)
        history.add(Message(Role.USER, listOf(Part.Text(task))))

        onState(TaskState.Running(step = 0, label = "开始"))

        var nudgedEmpty = false
        var nudgedLeak = false

        for (step in 1..maxSteps) {
            if (cancelled()) {
                onState(TaskState.Cancelled)
                return TaskState.Cancelled
            }

            val reply = try {
                callModel(history, ctx, level = 1)
            } catch (e: ModelError.ContextTooLong) {
                // 激进压缩后重试一次
                try {
                    callModel(history, ctx, level = 3)
                } catch (e2: ModelError) {
                    onState(TaskState.Failed(userReason(e2)))
                    return TaskState.Failed(userReason(e2))
                }
            } catch (e: ModelError) {
                onState(TaskState.Failed(userReason(e)))
                return TaskState.Failed(userReason(e))
            }

            val calls = reply.parts.filterIsInstance<Part.ToolCall>()
            val texts = reply.parts.filterIsInstance<Part.Text>()

            // ---- 终答路径 ----
            if (calls.isEmpty()) {
                val answer = texts.joinToString("\n") { it.text }.trim()
                if (answer.isBlank()) {
                    if (!nudgedEmpty) {
                        nudgedEmpty = true
                        history.add(Message(Role.MODEL, listOf(Part.Text(""))))
                        history.add(Message(Role.USER, listOf(Part.Text("回复是空的。直接给出结论或继续调用工具。"))))
                        continue
                    }
                    onState(TaskState.Failed("模型连续给出空回复"))
                    return TaskState.Failed("模型连续给出空回复")
                }
                onState(TaskState.Succeeded(answer))
                return TaskState.Succeeded(answer)
            }

            // ---- 工具路径：只执行第一个；全部调用进历史（与 Mika 一致，
            //      否则拒收结果的 tool_call_id 未在 assistant 消息里声明，
            //      严格的服务端会拒收后续请求）----
            val call = calls.first()
            val tool = registry.get(call.name)
            val label = parseReason(call.argsJson) ?: call.name
            onState(TaskState.Running(step = step, label = label))

            history.add(
                Message(
                    Role.MODEL,
                    calls.map { Part.ToolCall(it.id, it.name, it.argsJson) },
                ),
            )

            if (tool == null) {
                history.add(
                    Message(
                        Role.TOOL,
                        listOf(Part.ToolResult(call.id, """{"ok":false,"error":"不存在工具 ${call.name}；可用：${registry.all.joinToString("、") { it.def.name }}"}""", isError = true)),
                    ),
                )
                continue
            }

            // 其余调用拒收
            calls.drop(1).forEach { extra ->
                history.add(
                    Message(
                        Role.TOOL,
                        listOf(Part.ToolResult(extra.id, """{"ok":false,"error":"每步只执行一个工具调用；本调用被跳过（parallel_tool_call_skipped）""", isError = true)),
                    ),
                )
            }

            val outcome = executor.run(tool, call.id, call.argsJson, ctx) {
                onState(TaskState.Running(step = step, label = "等待确认…"))
            }
            history.add(
                Message(
                    Role.TOOL,
                    listOf(Part.ToolResult(call.id, outcome.content, outcome.isError)),
                ),
            )

            // 截图随行：转成独立用户消息给视觉模型
            outcome.image?.let { img ->
                history.add(
                    Message(
                        Role.USER,
                        listOf(
                            Part.Text("（上面 ${call.name} 的结果截图，供你查看）"),
                            img,
                        ),
                    ),
                )
            }
        }

        // ---- 步数耗尽：收尾轮 ----
        onState(TaskState.Running(step = maxSteps + 1, label = "收尾"))
        val closing = try {
            model.complete(
                Prompts.systemPrompt(),
                history + Message(
                    Role.USER,
                    listOf(Part.Text("步数已用完。停止调用工具，如实总结已完成的部分、未完成的部分与卡点。")),
                ),
                emptyList(),
            )
        } catch (e: ModelError) {
            onState(TaskState.Failed(userReason(e)))
            return TaskState.Failed(userReason(e))
        }
        val final = closing.parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text }.trim()
        val state = if (final.isBlank()) TaskState.Failed("步数用尽且模型未能总结") else TaskState.Succeeded(final)
        onState(state)
        return state
    }

    private suspend fun callModel(history: List<Message>, ctx: ToolContext, level: Int) =
        retryOnce {
            val specs = registry.specs()
            val compressed = compress(history, specs, ctx, level)
            val reply = model.complete(Prompts.systemPrompt(), compressed, specs)
            reply.usage?.let { u ->
                val estimated = estimate(compressed, specs)
                anchor.observe(u.inputTokens, estimated)
            }
            reply
        }

    private suspend inline fun <T> retryOnce(block: suspend () -> T): T = try {
        block()
    } catch (e: com.gage.core.model.ModelError.RateLimited) {
        kotlinx.coroutines.delay(4000)
        block()
    }

    private fun compress(history: List<Message>, specs: List<ToolSpec>, ctx: ToolContext, level: Int): List<Message> {
        val raw = estimate(history, specs)
        return compressor.compress(history, anchor.estimate(raw), model.capabilities.contextTokens, level)
    }

    private fun estimate(history: List<Message>, specs: List<ToolSpec>): Int {
        var total = TokenEstimate.text(Prompts.systemPrompt())
        specs.forEach { total += TokenEstimate.text(it.description) + 40 }
        history.forEach { total += TokenEstimate.message("", it.parts) }
        return total
    }

    /** 既往对话折成一条用户参考消息。 */
    private fun foldPriorTurns(priorTurns: List<Pair<String, String>>): Message? {
        if (priorTurns.isEmpty()) return null
        val lines = priorTurns.takeLast(5).joinToString("\n") { (user, assistant) ->
            "用户：${user.take(600)}\nGAGE：${assistant.take(600)}"
        }
        return Message(Role.USER, listOf(Part.Text("（此前对话的摘录，仅供背景；本轮任务以最后的消息为准）\n$lines")))
    }

    private fun parseReason(argsJson: String): String? = try {
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(argsJson) as? kotlinx.serialization.json.JsonObject
        (obj?.get("reason") as? JsonPrimitive)?.content
    } catch (e: Exception) {
        null
    }

    private fun userReason(e: ModelError): String = when (e) {
        is ModelError.Auth -> "模型密钥无效或已过期，请在设置里检查。"
        is ModelError.QuotaExceeded -> "模型额度已用尽。"
        is ModelError.ContextTooLong -> "任务太长，超出模型窗口。"
        is ModelError.RateLimited -> "模型限流，请稍后重试。"
        is ModelError.Network -> "网络不通：${e.message}"
        is ModelError.StreamCut -> "模型响应中断：${e.message}"
        is ModelError.Unexpected -> e.message ?: "未知模型错误"
    }
}
