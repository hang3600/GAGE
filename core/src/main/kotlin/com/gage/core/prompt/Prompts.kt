/*
 * GAGE — 提示词资源加载。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 借鉴 Mika 的分层思路：system/（身份+准则，不点名任何工具）+ 能力段。
 * {{name}} 占位填充，未填即抛错——拼错的提示词在测试期就炸，不进线上。
 */
package com.gage.core.prompt

object Prompts {
    private val cache = mutableMapOf<String, String>()

    /** 读取 classpath:/prompts/<path> 的文本。 */
    fun read(path: String): String = cache.getOrPut(path) {
        val stream = Prompts::class.java.classLoader.getResourceAsStream("prompts/$path")
            ?: throw IllegalStateException("缺少提示词资源：prompts/$path")
        stream.readBytes().toString(Charsets.UTF_8).trim()
    }

    /** 填充 {{name}} 占位；留下未填的占位即抛错。 */
    fun fill(template: String, values: Map<String, String>): String {
        var out = template
        values.forEach { (k, v) -> out = out.replace("{{$k}}", v) }
        val leftover = Regex("\\{\\{[a-zA-Z0-9_]+\\}\\}").findAll(out).map { it.value }.toList()
        if (leftover.isNotEmpty()) {
            throw IllegalStateException("提示词存在未填充占位：$leftover")
        }
        return out
    }

    /** P0 身份 + P1 准则。 */
    fun systemPrompt(): String = listOf(read("system/identity.md"), read("system/principles.md")).joinToString("\n\n")
}
