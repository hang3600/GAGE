/*
 * GAGE — ToolDef/Args 单元测试。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.core

import com.gage.core.tool.ArgError
import com.gage.core.tool.Args
import com.gage.core.tool.ToolDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolDefTest {

    private val def = ToolDef(
        name = "phone_tap",
        description = "点按",
        props = mapOf(
            "ref" to ToolDef.str("元素引用"),
            "x" to ToolDef.coord("横坐标"),
            "y" to ToolDef.coord("纵坐标"),
        ),
    )

    @Test
    fun `schema contains reason auto-param and rejects unknown keys`() {
        val spec = def.spec()
        val props = spec.getValue("properties") as kotlinx.serialization.json.JsonObject
        assertTrue("reason 自动附带", props.containsKey("reason"))
        assertTrue("additionalProperties=false", spec["additionalProperties"].toString() == "false")
        assertTrue("required 数组", spec["required"].toString().contains("["))
    }

    @Test
    fun `args parses and range checks`() {
        val args = Args.parse("""{"x":500,"y":300,"reason":"点开设置"}""", def)
        assertEquals(500, args.int("x"))
        assertEquals(300, args.int("y"))
        assertEquals("点开设置", args.reason)
    }

    @Test(expected = ArgError::class)
    fun `coord out of range fails`() {
        Args.parse("""{"x":1200,"y":10}""", def)
    }

    @Test(expected = ArgError::class)
    fun `unknown key fails with hint`() {
        Args.parse("""{"refs":"e1"}""", def)
    }

    @Test
    fun `missing optional is fine`() {
        val args = Args.parse("""{"ref":"e1"}""", def)
        assertEquals("e1", args.str("ref"))
        assertEquals(null, args.reason)
    }
}
