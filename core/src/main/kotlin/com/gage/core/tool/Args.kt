/*
 * GAGE — 工具参数严格解析。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 未知键直接报错（附解释），必填缺失报错，整数带范围检查。
 * 解析错误以 ArgError 抛出，调用方把它作为工具结果回给模型。
 */
package com.gage.core.tool

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 参数解析失败；message 会原样回给模型。 */
class ArgError(message: String) : Exception(message)

class Args private constructor(private val obj: JsonObject) {

    val reason: String? = (obj["reason"] as? JsonPrimitive)?.content

    fun str(name: String, default: String? = null): String {
        val v = obj[name]
        if (v == null || v is kotlinx.serialization.json.JsonNull) {
            if (default != null) return default
            throw ArgError("缺少参数 `$name`")
        }
        return (v as? JsonPrimitive)?.content ?: throw ArgError("参数 `$name` 应为字符串")
    }

    fun int(name: String, default: Int? = null, min: Int? = null, max: Int? = null): Int {
        val v = obj[name]
        if (v == null || v is kotlinx.serialization.json.JsonNull) {
            if (default != null) return default
            throw ArgError("缺少参数 `$name`")
        }
        val n = (v as? JsonPrimitive)?.content?.toIntOrNull() ?: throw ArgError("参数 `$name` 应为整数")
        if (min != null && n < min) throw ArgError("参数 `$name` 小于最小值 $min")
        if (max != null && n > max) throw ArgError("参数 `$name` 大于最大值 $max")
        return n
    }

    /** 可缺省整数：缺省返回 null，给了就做范围检查。 */
    fun intOrNull(name: String, min: Int? = null, max: Int? = null): Int? {
        val v = obj[name] ?: return null
        if (v is kotlinx.serialization.json.JsonNull) return null
        return int(name, min = min, max = max)
    }

    fun bool(name: String, default: Boolean = false): Boolean {
        val v = obj[name] ?: return default
        if (v is kotlinx.serialization.json.JsonNull) return default
        return (v as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: throw ArgError("参数 `$name` 应为布尔值")
    }

    fun strList(name: String): List<String> {
        val v = obj[name] ?: return emptyList()
        val arr = v as? kotlinx.serialization.json.JsonArray ?: throw ArgError("参数 `$name` 应为字符串数组")
        return arr.map { (it as? JsonPrimitive)?.content ?: throw ArgError("参数 `$name` 含非字符串项") }
    }

    /** 除 reason 外的参数指纹，供守卫做重复调用检测。 */
    fun fingerprint(): String = kotlinx.serialization.json.JsonObject(
        obj.keys.filter { it != "reason" }.sorted().associateWith { obj[it] ?: kotlinx.serialization.json.JsonPrimitive(null) },
    ).toString()

    companion object {
        private val json = Json { ignoreUnknownKeys = false }

        /** 按 def 校验：拒绝未知键（给出最接近的建议键名），其余交给访问器。 */
        fun parse(argsJson: String, def: ToolDef): Args {
            val obj = try {
                json.parseToJsonElement(argsJson.ifBlank { "{}" }) as? JsonObject
                    ?: throw ArgError("参数不是 JSON 对象")
            } catch (e: ArgError) {
                throw e
            } catch (e: Exception) {
                throw ArgError("参数 JSON 解析失败：${e.message}")
            }
            val known = def.props.keys + "reason"
            val unknown = obj.keys - known
            if (unknown.isNotEmpty()) {
                val hint = unknown.joinToString("、") { u ->
                    "`$u`（是不是想用 " + (known.minByOrNull { levenshtein(u, it) } ?: "?") + "？）"
                }
                throw ArgError("未知参数：$hint；本工具只接受：${known.joinToString("、")}")
            }
            def.required.forEach { r ->
                if (obj[r] == null || obj[r] is kotlinx.serialization.json.JsonNull) {
                    throw ArgError("缺少必填参数 `$r`")
                }
            }
            // schema 里的 integer min/max 在解析期校验（coord 等）
            def.props.forEach { (name, schema) ->
                val v = obj[name] as? JsonPrimitive ?: return@forEach
                val type = (schema["type"] as? JsonPrimitive)?.content
                if (type == "integer") {
                    val n = v.content.toIntOrNull() ?: throw ArgError("参数 `$name` 应为整数")
                    val min = (schema["minimum"] as? JsonPrimitive)?.content?.toIntOrNull()
                    val max = (schema["maximum"] as? JsonPrimitive)?.content?.toIntOrNull()
                    if (min != null && n < min) throw ArgError("参数 `$name` 小于最小值 $min")
                    if (max != null && n > max) throw ArgError("参数 `$name` 大于最大值 $max")
                }
            }
            return Args(obj)
        }

        private fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            val dp = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) dp[i][0] = i
            for (j in 0..b.length) dp[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            }
            return dp[a.length][b.length]
        }
    }
}
