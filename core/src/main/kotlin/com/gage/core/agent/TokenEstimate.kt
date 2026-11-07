/*
 * GAGE — 无 tokenizer 的用量估算。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 思路移植自 Mika 的 TokenEstimate：非 CJK 字符约 4 字符/令牌，CJK 约 0.75
 * 令牌/字，图像按 像素/750 估算。锚定校准见 UsageAnchor。
 */
package com.gage.core.agent

object TokenEstimate {

    /** 估算一段文本的令牌数。 */
    fun text(s: String): Int {
        if (s.isEmpty()) return 0
        var cjk = 0
        for (ch in s) {
            if (ch.code in 0x2E80..0x9FFF || ch.code in 0xF900..0xFAFF || ch.code in 0xFF00..0xFFEF) cjk++
        }
        val nonCjk = s.length - cjk
        return (cjk * 0.75).toInt() + (nonCjk + 3) / 4
    }

    /** 估算一张图的令牌数（按宽×高）。 */
    fun image(width: Int, height: Int): Int = maxOf(200, width * height / 750)

    /** 估算一条消息。 */
    fun message(system: String, parts: List<com.gage.core.model.Part>): Int {
        var total = text(system) / 8 // 系统提示词每轮都重发，不必精确
        for (p in parts) {
            when (p) {
                is com.gage.core.model.Part.Text -> total += text(p.text)
                is com.gage.core.model.Part.Image -> total += image(p.width, p.height)
                is com.gage.core.model.Part.ToolCall -> total += text(p.argsJson) + text(p.name) + 24
                is com.gage.core.model.Part.ToolResult -> total += text(p.content) + 16
            }
        }
        return total + 8
    }
}

/**
 * 锚定校准：以同模型最近一次真实上报的用量为准，缩放后续估算。
 * Mika 的想法：估算值乘一个随真实/估算比平滑移动的系数（0.5–3.0 夹紧）。
 */
class UsageAnchor {
    private var scale: Double = 1.2

    /** 记录一次真实用量与当时估算，更新缩放系数。 */
    fun observe(realInputTokens: Int, estimatedTokens: Int) {
        if (estimatedTokens <= 0 || realInputTokens <= 0) return
        val ratio = realInputTokens.toDouble() / estimatedTokens
        val smoothed = scale * 0.7 + ratio * 0.3
        scale = smoothed.coerceIn(0.5, 3.0)
    }

    fun estimate(rawTokens: Int): Int = (rawTokens * scale).toInt()
}
