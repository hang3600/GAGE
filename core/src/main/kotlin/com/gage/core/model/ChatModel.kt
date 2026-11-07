/*
 * GAGE — 模型抽象。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.core.model

/** 任何可对话的模型。GAGE v0.1 只带 OpenAI 兼容适配器。 */
interface ChatModel {
    val name: String
    val capabilities: Capabilities

    /**
     * 一次补全：给系统提示词、历史消息与工具面，拿回回复。
     * 实现必须无状态；历史由调用方管理。
     */
    suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply
}

/** 构造 OpenAI 兼容模型的配置。 */
data class OpenAiCompatConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val contextTokens: Int = 128_000,
    val supportsVision: Boolean = true,
)

/** 便捷工厂。 */
object Models {
    fun openAiCompatible(config: OpenAiCompatConfig): ChatModel = OpenAiCompatModel(config)
}
