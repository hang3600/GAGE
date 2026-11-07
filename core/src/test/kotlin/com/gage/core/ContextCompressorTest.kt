/*
 * GAGE — ContextCompressor 单元测试。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.core

import com.gage.core.agent.ContextCompressor
import com.gage.core.model.Message
import com.gage.core.model.Part
import com.gage.core.model.Role
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCompressorTest {

    private fun roundtrip(i: Int): List<Message> = listOf(
        Message(Role.MODEL, listOf(Part.ToolCall("c$i", "phone_tap", """{"ref":"e$i","reason":"点元素$i"}"""))),
        Message(Role.TOOL, listOf(Part.ToolResult("c$i", """{"ok":true,"elements":[${"$"}{...}]}""", false))),
    )

    private fun history(roundtrips: Int): List<Message> =
        listOf(Message(Role.USER, listOf(Part.Text("任务：连点十下")))) +
            (1..roundtrips).flatMap { roundtrip(it) }

    @Test
    fun `over budget triggers fold with summary`() {
        val comp = ContextCompressor()
        val h = history(10)
        // 128k 窗口的触发线约 95k；120k 强制触发
        val out = comp.compress(h, estimatedTokens = 120_000, contextTokens = 128_000, level = 1)
        val joined = out.joinToString("\n") { it.parts.filterIsInstance<Part.Text>().joinToString { t -> t.text } }
        assertTrue("应出现压缩摘要", joined.contains("已压缩"))
        assertTrue("应保留最近轮次", out.any { it.parts.any { p -> p is Part.ToolCall && p.argsJson.contains("e9") } })
    }

    @Test
    fun `under budget is untouched`() {
        val comp = ContextCompressor()
        val h = history(3)
        val out = comp.compress(h, estimatedTokens = 1_000, contextTokens = 128_000, level = 1)
        assertTrue("不应压缩", out.size == h.size)
    }

    @Test
    fun `level 3 keeps only two roundtrips`() {
        val comp = ContextCompressor()
        val h = history(10)
        val out = comp.compress(h, estimatedTokens = 120_000, contextTokens = 128_000, level = 3)
        val calls = out.flatMap { it.parts.filterIsInstance<Part.ToolCall>() }
        assertTrue("L3 只留最近两轮：${calls.size}", calls.size <= 2)
    }
}
