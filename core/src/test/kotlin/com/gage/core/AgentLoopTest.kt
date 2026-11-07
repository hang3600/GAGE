/*
 * GAGE — AgentLoop 集成测试（假模型 + 假屏幕，全离线）。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.core

import com.gage.core.action.ConfirmationGate
import com.gage.core.agent.AgentLoop
import com.gage.core.agent.TaskState
import com.gage.core.model.Capabilities
import com.gage.core.model.ChatModel
import com.gage.core.model.Message
import com.gage.core.model.ModelReply
import com.gage.core.model.Part
import com.gage.core.model.ToolSpec
import com.gage.core.model.Usage
import com.gage.core.tool.ScreenPort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {

    // ---------- 假件 ----------

    /** 按剧本逐条吐 ModelReply 或抛异常的假模型；记录每次请求。 */
    private class FakeModel(private val script: MutableList<Any>) : ChatModel {
        val requests = mutableListOf<List<Message>>()
        override val name = "fake"
        override val capabilities = Capabilities(contextTokens = 128_000)

        override suspend fun complete(
            system: String,
            messages: List<Message>,
            tools: List<ToolSpec>,
        ): ModelReply {
            requests.add(messages)
            return when (val next = script.removeAt(0)) {
                is ModelReply -> next
                is Exception -> throw next
                else -> throw IllegalStateException("剧本类型错误")
            }
        }
    }

    /** 记录动作的假屏幕。 */
    private class FakeScreen : ScreenPort {
        val launched = mutableListOf<String>()
        val tapped = mutableListOf<String?>()
        override suspend fun observe(): String = """{"ok":true,"screen":{"pkg":"com.android.settings","size":[1080,2400],"elements":[{"ref":"e2","text":"显示与亮度","clickable":true}]}}"""
        override suspend fun tap(ref: String?, x: Int?, y: Int?): String {
            tapped.add(ref)
            return """{"ok":true,"note":"已点按 $ref"}"""
        }
        override suspend fun typeText(text: String, ref: String?, clear: Boolean): String = """{"ok":true}"""
        override suspend fun scroll(direction: String, ref: String?): String = """{"ok":true}"""
        override suspend fun back(): String = """{"ok":true}"""
        override suspend fun screenshot() = ScreenPort.Screenshot("iVBORw0KGgo=", 100, 50)
        override suspend fun launchApp(packageName: String): String {
            launched.add(packageName)
            return """{"ok":true,"pkg":"$packageName"}"""
        }
    }

    private fun replyOf(json: String) = ModelReply(
        stopReason = com.gage.core.model.StopReason.TOOL_USE,
        parts = listOf(Part.ToolCall("c1", nameOf(json), argsOf(json))),
        usage = Usage(inputTokens = 900, outputTokens = 30),
    )

    private fun nameOf(json: String): String = Regex(""""name"\s*:\s*"([^"]+)"""").find(json)!!.groupValues[1]
    private fun argsOf(json: String): String = Regex(""""args"\s*:\s*(\{[^}]*\})""").find(json)!!.groupValues[1]

    private fun scriptedCall(name: String, args: String): ModelReply = ModelReply(
        stopReason = com.gage.core.model.StopReason.TOOL_USE,
        parts = listOf(Part.ToolCall("c1", name, args)),
        usage = Usage(inputTokens = 900, outputTokens = 30),
    )

    private fun answer(text: String): ModelReply = ModelReply(
        stopReason = com.gage.core.model.StopReason.END_TURN,
        parts = listOf(Part.Text(text)),
        usage = Usage(inputTokens = 1200, outputTokens = 60),
    )

    private fun loop(
        screen: FakeScreen,
        model: FakeModel,
        confirm: ConfirmationGate? = null,
        askMode: Boolean = false,
    ) = AgentLoop(
        model = model,
        screen = screen,
        askUser = { it },
        confirm = confirm,
        onState = { },
        askMode = askMode,
    )

    // ---------- 测试 ----------

    @Test
    fun `happy path - launch observe tap answer`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            scriptedCall("phone_launch_app", """{"package":"com.android.settings","reason":"打开设置"}"""),
            scriptedCall("phone_observe", "{}"),
            scriptedCall("phone_tap", """{"ref":"e2","reason":"进入显示与亮度"}"""),
            answer("已进入显示与亮度页。"),
        ))
        val result = loop(screen, model).run("打开设置，进入显示与亮度")
        assertEquals("应成功", TaskState.Succeeded::class, result::class)
        assertTrue("应启动过设置", screen.launched.contains("com.android.settings"))
        assertTrue("应点过 e2", screen.tapped.contains("e2"))
        assertEquals("共请求 4 次", 4, model.requests.size)
    }

    @Test
    fun `extra parallel tool calls are skipped`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            ModelReply(
                stopReason = com.gage.core.model.StopReason.TOOL_USE,
                parts = listOf(
                    Part.ToolCall("c1", "phone_observe", "{}"),
                    Part.ToolCall("c2", "phone_tap", """{"ref":"e2"}"""),
                ),
                usage = Usage(800, 40),
            ),
            answer("只执行了一个。"),
        ))
        loop(screen, model).run("先看一眼再点")
        assertEquals("只应执行 observe", 0, screen.tapped.size)
    }

    @Test
    fun `ask_user flows through to user`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            scriptedCall("ask_user", """{"question":"选哪个？"}"""),
            answer("收到，继续。"),
        ))
        var asked: String? = null
        val l = AgentLoop(
            model = model,
            screen = screen,
            askUser = { q -> asked = q; "选 A" },
            confirm = null,
            onState = { },
        )
        l.run("问我问题")
        assertEquals("问题应送达用户", "选哪个？", asked)
    }

    @Test
    fun `payment step refused when gate denies`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            scriptedCall("phone_tap", """{"ref":"e2","reason":"点击支付按钮"}"""),
            answer("好的，已停手。"),
        ))
        val denying = ConfirmationGate { false }
        val result = loop(screen, model, confirm = denying, askMode = true).run("帮我付款")
        assertEquals("支付步骤应被拒", emptyList<String?>(), screen.tapped)
        assertEquals("任务应正常收尾", TaskState.Succeeded::class, result::class)
    }

    @Test
    fun `plain write does not ask in ask mode`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            scriptedCall("phone_tap", """{"ref":"e2","reason":"进入显示与亮度"}"""),
            answer("进去了。"),
        ))
        var asked = false
        val gate = ConfirmationGate { asked = true; true }
        loop(screen, model, confirm = gate, askMode = true).run("打开显示设置")
        assertEquals("普通写屏不该触发确认", false, asked)
        assertEquals("应正常执行", 1, screen.tapped.size)
    }

    @Test
    fun `identical calls fourth time hits guard`() = runBlocking {
        val screen = FakeScreen()
        val model = FakeModel(mutableListOf(
            scriptedCall("phone_tap", """{"ref":"e2"}"""),
            scriptedCall("phone_tap", """{"ref":"e2"}"""),
            scriptedCall("phone_tap", """{"ref":"e2"}"""),
            scriptedCall("phone_tap", """{"ref":"e2"}"""),
            answer("停了。"),
        ))
        val result = loop(screen, model).run("连点四下")
        assertEquals(TaskState.Succeeded::class, result::class)
        assertEquals("前三次执行、第四次被守卫拦下（合理重复放行）", 3, screen.tapped.size)
    }
}
