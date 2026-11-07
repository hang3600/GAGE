/*
 * GAGE — 工具声明与 JSON Schema 生成。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 借鉴 Mika 的 ToolDef 设计：真 JSON Schema + 每个工具自动附带一个 reason
 * 参数（模型用它解释本步在做什么，直接显示给用户当步骤标签）。
 */
package com.gage.core.tool

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 工具定义：属性 schema 以 JSON Schema 片段声明。 */
data class ToolDef(
    val name: String,
    val description: String,
    val props: Map<String, JsonObject> = emptyMap(),
    val required: List<String> = emptyList(),
) {
    /** 生成完整参数 Schema；追加 reason 参数，并拒绝未知键。 */
    fun spec(): JsonObject = buildJsonObject {
        put("type", "object")
        put("description", description)
        putJsonObject("properties") {
            putJsonObject("reason") {
                put("type", "string")
                put("description", "本步在做什么，一句话，用用户的语言；显示为步骤标签")
            }
            props.forEach { (name, schema) -> put(name, schema) }
        }
        putJsonArray("required") { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        put("additionalProperties", false)
    }

    companion object {
        fun str(description: String): JsonObject = buildJsonObject {
            put("type", "string")
            put("description", description)
        }

        fun int(description: String, min: Int? = null, max: Int? = null): JsonObject = buildJsonObject {
            put("type", "integer")
            put("description", description)
            min?.let { put("minimum", it) }
            max?.let { put("maximum", it) }
        }

        fun bool(description: String): JsonObject = buildJsonObject {
            put("type", "boolean")
            put("description", description)
        }

        fun strArray(description: String): JsonObject = buildJsonObject {
            put("type", "array")
            put("description", description)
            putJsonObject("items") { put("type", "string") }
        }

        /** 归一化坐标 0-999，与屏幕分辨率解耦。 */
        fun coord(description: String): JsonObject = int(description, min = 0, max = 999)
    }
}
