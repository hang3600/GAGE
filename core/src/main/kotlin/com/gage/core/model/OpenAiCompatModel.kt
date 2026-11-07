/*
 * GAGE — OpenAI 兼容协议适配器（chat/completions，SSE 流式）。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 兼容 DeepSeek / GLM / Kimi / OpenRouter / vLLM / Ollama 等一切暴露
 * /chat/completions 的服务。流式接收以稳定拿到 usage，也便于后续接入流式 UI。
 */
package com.gage.core.model

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OpenAiCompatModel(private val config: OpenAiCompatConfig) : ChatModel {

    private val json = Json { ignoreUnknownKeys = true }

    override val name: String = config.model

    override val capabilities: Capabilities = Capabilities(
        toolCalls = true,
        vision = config.supportsVision,
        contextTokens = config.contextTokens,
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun complete(
        system: String,
        messages: List<Message>,
        tools: List<ToolSpec>,
    ): ModelReply = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", config.model)
            put("stream", true)
            put("stream_options", buildJsonObject { put("include_usage", true) })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", system)
                })
                // OpenAI 协议里每条工具结果必须是独立的 role:"tool" 消息，
                // 所以在边界把 GAGE 消息扁平化成 wire 消息序列。
                messages.flatMap { toWire(it) }.forEach { add(it) }
            })
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    tools.forEach { spec ->
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", spec.name)
                                put("description", spec.description)
                                put("parameters", spec.parametersJsonSchema)
                            })
                        })
                    }
                })
            }
        }

        val url = config.baseUrl.trimEnd('/') + "/chat/completions"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.apiKey}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            throw ModelError.Network("无法连接模型服务：${e.message}", e)
        }

        response.use { resp ->
            if (!resp.isSuccessful) throw httpError(resp)
            val stream = resp.body?.byteStream() ?: throw ModelError.StreamCut("响应体为空")
            collectStream(stream)
        }
    }

    // ---- 请求编码 ----

    /** 一条 GAGE 消息展开为一到多条 wire 消息。 */
    private fun toWire(message: Message): List<JsonObject> {
        val toolCalls = message.parts.filterIsInstance<Part.ToolCall>()
        val texts = message.parts.filterIsInstance<Part.Text>()
        val images = message.parts.filterIsInstance<Part.Image>()
        val results = message.parts.filterIsInstance<Part.ToolResult>()

        // 纯工具结果消息：逐条拆成 role:"tool"。
        if (results.isNotEmpty()) {
            return results.map { r ->
                buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", r.callId)
                    put("content", r.content)
                }
            }
        }

        // assistant 消息：工具调用 + 旁白文本合在一条。
        if (toolCalls.isNotEmpty()) {
            val narration = texts.joinToString("\n") { it.text }
            return listOf(buildJsonObject {
                put("role", "assistant")
                put("tool_calls", buildJsonArray {
                    toolCalls.forEach { call ->
                        add(buildJsonObject {
                            put("id", call.id)
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", call.name)
                                put("arguments", call.argsJson)
                            })
                        })
                    }
                })
                put("content", if (narration.isNotBlank()) narration else null)
            })
        }

        // user / 纯文本 assistant 消息：文本 + 图像。
        val content = buildJsonArray {
            texts.forEach { t ->
                add(buildJsonObject {
                    put("type", "text")
                    put("text", t.text)
                })
            }
            images.forEach { img ->
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", "data:image/png;base64,${img.pngBase64}")
                    })
                })
            }
        }
        return listOf(buildJsonObject {
            put("role", if (message.role == Role.USER) "user" else "assistant")
            put("content", content)
        })
    }

    // ---- 响应解码 ----

    private fun collectStream(stream: java.io.InputStream): ModelReply {
        val reader = stream.bufferedReader(Charsets.UTF_8)
        val textParts = StringBuilder()
        val toolCalls = mutableListOf<WireToolCall>()
        var usage: Usage? = null
        var finishReason: String? = null

        while (true) {
            val line = reader.readLine() ?: break
            if (!line.startsWith("data:")) continue
            val payload = line.removePrefix("data:").trim()
            if (payload == "[DONE]") break

            val chunk = try {
                json.parseToJsonElement(payload).jsonObject
            } catch (e: Exception) {
                continue
            }

            (chunk["usage"] as? JsonObject)?.let { u ->
                usage = Usage(
                    inputTokens = u.intOf("prompt_tokens"),
                    outputTokens = u.intOf("completion_tokens"),
                )
            }

            val choices = (chunk["choices"] as? JsonArray) ?: continue
            val choice = choices.firstOrNull() as? JsonObject ?: continue
            ((choice["finish_reason"] as? kotlinx.serialization.json.JsonPrimitive)?.content)?.let {
                if (it != "null") finishReason = it
            }
            val delta = (choice["delta"] as? JsonObject) ?: continue

            (delta["content"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.let {
                if (it.isNotEmpty()) textParts.append(it)
            }

            (delta["tool_calls"] as? JsonArray)?.forEach { raw ->
                val tc = raw as? JsonObject ?: return@forEach
                val index = (tc["index"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
                val fn = tc["function"] as? JsonObject
                val existing = toolCalls.getOrNull(index)
                if (existing == null) {
                    toolCalls.add(
                        WireToolCall(
                            id = (tc["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "call_$index",
                            name = fn?.strOf("name") ?: "",
                            arguments = StringBuilder(fn?.strOf("arguments") ?: ""),
                        )
                    )
                } else {
                    fn?.strOf("name")?.takeIf { it.isNotEmpty() }?.let { existing.name = it }
                    fn?.strOf("arguments")?.let { existing.arguments.append(it) }
                }
            }
        }

        val parts = mutableListOf<Part>()
        if (textParts.isNotBlank()) parts.add(Part.Text(textParts.toString()))
        toolCalls.forEach { tc ->
            parts.add(Part.ToolCall(id = tc.id, name = tc.name, argsJson = tc.arguments.toString()))
        }

        val stop = when {
            toolCalls.isNotEmpty() -> StopReason.TOOL_USE
            finishReason == "length" -> StopReason.MAX_TOKENS
            finishReason == "stop" || finishReason == null -> StopReason.END_TURN
            else -> StopReason.OTHER
        }
        return ModelReply(stopReason = stop, parts = parts, usage = usage)
    }

    private fun httpError(resp: Response): ModelError {
        val text = try {
            resp.body?.string()?.take(500) ?: ""
        } catch (e: Exception) {
            ""
        }
        return when (resp.code) {
            401, 403 -> ModelError.Auth()
            402 -> ModelError.QuotaExceeded()
            429 -> ModelError.RateLimited()
            400 -> if (text.contains("context", ignoreCase = true) || text.contains("maximum", ignoreCase = true)) {
                ModelError.ContextTooLong()
            } else {
                ModelError.Unexpected("请求被拒绝（400）：$text")
            }
            else -> ModelError.Unexpected("模型服务错误（${resp.code}）：$text")
        }
    }

    private class WireToolCall(val id: String, var name: String, val arguments: StringBuilder)

    private fun JsonObject.intOf(key: String): Int =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0

    private fun JsonObject.strOf(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.content != "null" }?.content
}

/** 挂起式 Call。 */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }

        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { cancel() }
}
