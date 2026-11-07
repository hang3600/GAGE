/*
 * GAGE — 模型层消息与类型。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 消息形状借鉴 Mika（wangzan101/Mika, Apache-2.0）的 Part/Message 设计：
 * 一个 Part 列表承载文本、图像、工具调用与工具结果，四个协议适配器各自负责换线。
 */
package com.gage.core.model

import kotlinx.serialization.json.JsonObject

/** 角色只有三种：用户的、模型的、工具结果的。 */
enum class Role { USER, MODEL, TOOL }

/** 消息内的一段内容。 */
sealed interface Part {
    data class Text(val text: String) : Part

    /** PNG base64 截图；screenshotId 供工具结果回指。 */
    data class Image(val pngBase64: String, val width: Int, val height: Int, val screenshotId: String? = null) : Part

    /** 模型发起的一次工具调用。 */
    data class ToolCall(val id: String, val name: String, val argsJson: String) : Part

    /** 工具执行结果，回填给模型。 */
    data class ToolResult(val callId: String, val content: String, val isError: Boolean = false) : Part
}

data class Message(val role: Role, val parts: List<Part>)

/** 交给模型的工具声明；parametersJsonSchema 是真 JSON Schema。 */
data class ToolSpec(val name: String, val description: String, val parametersJsonSchema: JsonObject)

/** 一次完成调用的结束原因。 */
enum class StopReason { END_TURN, TOOL_USE, MAX_TOKENS, OTHER }

/** 用量；inputTokens 用于锚定估算。 */
data class Usage(val inputTokens: Int, val outputTokens: Int, val cachedInputTokens: Int = 0)

data class ModelReply(val stopReason: StopReason, val parts: List<Part>, val usage: Usage? = null)

/** 模型能力，供上下文管理与工具面裁剪参考。 */
data class Capabilities(
    val toolCalls: Boolean = true,
    val vision: Boolean = true,
    val contextTokens: Int = 128_000,
)

/** 模型异常：带面向用户的一句话。 */
sealed class ModelError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Auth(message: String = "模型密钥无效或已过期") : ModelError(message)
    class QuotaExceeded(message: String = "模型额度已用尽") : ModelError(message)
    class ContextTooLong(message: String = "上下文超出模型窗口") : ModelError(message)
    class RateLimited(message: String = "模型限流，稍后重试") : ModelError(message)
    class Network(message: String, cause: Throwable? = null) : ModelError(message, cause)
    class StreamCut(message: String, cause: Throwable? = null) : ModelError(message, cause)
    class Unexpected(message: String, cause: Throwable? = null) : ModelError(message, cause)
}
