/*
 * GAGE — 上下文压缩。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 历史只增不减；发送前按预算压出一份拷贝（前缀缓存友好：压过的旧段+原样的新段）。
 * 阶梯借鉴 Mika 的 ContextCompressor：
 *   L1 旧轮次的工具结果内容替换为省略标记
 *   L2 更老的整轮折成确定性的单行摘要（无 LLM 参与）
 *   L3 激进：只留最近 2 轮 + 摘要（供 ContextTooLong 重试）
 */
package com.gage.core.agent

import com.gage.core.model.Message
import com.gage.core.model.Part
import com.gage.core.model.Role

object ContextLimits {
    /** 可用 = 窗口 − 安全余量；触发线 = 可用 − 机动余量。 */
    fun usable(contextTokens: Int): Int = contextTokens - minOf(20_000, contextTokens / 4)

    fun trigger(contextTokens: Int): Int {
        val usable = usable(contextTokens)
        val trigger = usable - minOf(13_000, usable / 4)
        return maxOf(trigger, contextTokens / 2)
    }
}

class ContextCompressor {

    /** 压到 trigger 以下；压不动就尽力而为。level 供重试升级。 */
    fun compress(
        messages: List<Message>,
        estimatedTokens: Int,
        contextTokens: Int,
        level: Int = 1,
    ): List<Message> {
        val trigger = ContextLimits.trigger(contextTokens)
        if (estimatedTokens <= trigger) return messages

        val target = ContextLimits.usable(contextTokens) / 2
        val keepRoundtrips = when (level) {
            1 -> 8
            2 -> 4
            else -> 2
        }

        val roundtrips = locateRoundtrips(messages)
        if (roundtrips.size <= keepRoundtrips) return messages

        val keepFrom = roundtrips[roundtrips.size - keepRoundtrips].first
        val out = mutableListOf<Message>()
        val summary = mutableListOf<String>()

        var i = 0
        while (i < messages.size) {
            if (i >= keepFrom) {
                out.addAll(messages.subList(i, messages.size))
                break
            }
            val msg = messages[i]
            val rt = roundtrips.firstOrNull { it.first == i }
            when {
                rt != null -> {
                    // 旧轮次：折成一行摘要
                    val call = msg.parts.filterIsInstance<Part.ToolCall>().firstOrNull()
                    val label = call?.let { c ->
                        val reason = parseReason(c.argsJson)
                        reason ?: c.name
                    } ?: c2n(msg)
                    summary.add("$label")
                    i = rt.second + 1
                }
                else -> {
                    // 任务消息与回答文本：保留（结果类内容压成省略标记）
                    out.add(lighten(msg))
                    i++
                }
            }
        }

        if (summary.isNotEmpty()) {
            val folded = "此前步骤（已压缩）：\n" + summary.joinToString("\n") { "· $it" }
            out.add(0, Message(Role.USER, listOf(Part.Text(folded))))
        }
        return out
    }

    private fun c2n(m: Message): String =
        m.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.take(60).ifBlank { "…" }

    private fun parseReason(argsJson: String): String? = try {
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(argsJson)
            as? kotlinx.serialization.json.JsonObject
        (obj?.get("reason") as? kotlinx.serialization.json.JsonPrimitive)?.content
    } catch (e: Exception) {
        null
    }

    /** 一轮 = 含 ToolCall 的 MODEL 消息 … 到最后一条随后的 TOOL 消息。返回 [start, end]。 */
    private fun locateRoundtrips(messages: List<Message>): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        while (i < messages.size) {
            val m = messages[i]
            if (m.role == Role.MODEL && m.parts.any { it is Part.ToolCall }) {
                var j = i
                while (j + 1 < messages.size && messages[j + 1].role == Role.TOOL) j++
                out.add(i to j)
                i = j + 1
            } else {
                i++
            }
        }
        return out
    }

    /** 保留消息但瘦身：旧图像丢弃。 */
    private fun lighten(m: Message): Message {
        if (m.role != Role.USER) return m
        val parts = m.parts.mapNotNull { p ->
            if (p is Part.Image) null else p
        }
        return if (parts.isEmpty()) m else Message(m.role, parts)
    }
}
