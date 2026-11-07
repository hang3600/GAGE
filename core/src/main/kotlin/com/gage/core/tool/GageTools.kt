/*
 * GAGE — v0.1 工具面：7 个手机动词 + 2 个常驻通用工具。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 全部走 ScreenPort 抽象；真机实现由 app 模块提供。
 * 命名与参数形状与 Mika 的 phone_* 家族对齐，方便日后扩充。
 */
package com.gage.core.tool

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 手机七动词。 */
class PhoneTools {

    class Observe : AgentTool {
        override val def = ToolDef(
            name = "phone_observe",
            description = "读取当前屏幕的可交互元素清单（引用、文字、位置、可点/可编辑/可滚）。操作屏幕前先观察；结果里每行有 ref 可供后续点按。",
            props = emptyMap(),
        )
        override val verb = Verb.OBSERVE
        override val risk = Risk.READ
        override suspend fun execute(args: Args, ctx: ToolContext) = ToolExecution(ctx.screen.observe())
    }

    class Tap : AgentTool {
        override val def = ToolDef(
            name = "phone_tap",
            description = "点按一个元素（给 ref）或屏幕坐标（0-999 归一化）。优先 ref。",
            props = mapOf(
                "ref" to ToolDef.str("要点按的元素引用，如 e12；与 x/y 二选一"),
                "x" to ToolDef.coord("归一化横坐标 0-999"),
                "y" to ToolDef.coord("归一化纵坐标 0-999"),
            ),
        )
        override val verb = Verb.TAP
        override val risk = Risk.WRITE
        override suspend fun execute(args: Args, ctx: ToolContext): ToolExecution {
            val ref = args.str("ref", null)
            val x = args.intOrNull("x", 0, 999)
            val y = args.intOrNull("y", 0, 999)
            if (ref == null && (x == null || y == null)) {
                throw ArgError("需要 ref 或完整坐标 x/y 之一")
            }
            return ToolExecution(ctx.screen.tap(ref, x, y))
        }
    }

    class TypeText : AgentTool {
        override val def = ToolDef(
            name = "phone_type_text",
            description = "向一个输入框（给 ref）或当前焦点输入文字；clear=true 时先清空原内容。",
            props = mapOf(
                "text" to ToolDef.str("要输入的完整文字"),
                "ref" to ToolDef.str("目标输入框引用；缺省用当前焦点"),
                "clear" to ToolDef.bool("输入前先清空（默认 false）"),
            ),
            required = listOf("text"),
        )
        override val verb = Verb.TYPE_TEXT
        override val risk = Risk.WRITE
        override suspend fun execute(args: Args, ctx: ToolContext) =
            ToolExecution(ctx.screen.typeText(args.str("text"), args.str("ref", null), args.bool("clear")))
    }

    class Scroll : AgentTool {
        override val def = ToolDef(
            name = "phone_scroll",
            description = "滚动：direction=down/up；给 ref 则在该元素内滚，否则整屏滚。",
            props = mapOf(
                "direction" to ToolDef.str("down 或 up"),
                "ref" to ToolDef.str("要滚动的元素引用；缺省整屏"),
            ),
            required = listOf("direction"),
        )
        override val verb = Verb.SCROLL
        override val risk = Risk.WRITE
        override suspend fun execute(args: Args, ctx: ToolContext): ToolExecution {
            val d = args.str("direction")
            if (d != "down" && d != "up") throw ArgError("direction 只能是 down 或 up")
            return ToolExecution(ctx.screen.scroll(d, args.str("ref", null)))
        }
    }

    class Back : AgentTool {
        override val def = ToolDef(
            name = "phone_back",
            description = "按返回键。",
            props = emptyMap(),
        )
        override val verb = Verb.BACK
        override val risk = Risk.WRITE
        override suspend fun execute(args: Args, ctx: ToolContext) = ToolExecution(ctx.screen.back())
    }

    class Screenshot : AgentTool {
        override val def = ToolDef(
            name = "phone_screenshot",
            description = "截取当前屏幕为图片，随结果一起返回给你看。页面看不懂（图片/自绘界面）时用它。",
            props = emptyMap(),
        )
        override val verb = Verb.SCREENSHOT
        override val risk = Risk.READ
        override suspend fun execute(args: Args, ctx: ToolContext): ToolExecution {
            val shot = ctx.screen.screenshot()
            return ToolExecution(
                content = buildJsonObject { put("ok", true); put("note", "截图已随本结果附带") }.toString(),
                imageBase64 = shot.pngBase64,
                imageWidth = shot.width,
                imageHeight = shot.height,
            )
        }
    }

    class LaunchApp : AgentTool {
        override val def = ToolDef(
            name = "phone_launch_app",
            description = "在代理屏上启动一个应用（包名，如 com.android.settings）。启动后自动观察一次。",
            props = mapOf(
                "package" to ToolDef.str("应用包名"),
            ),
            required = listOf("package"),
        )
        override val verb = Verb.LAUNCH_APP
        override val risk = Risk.WRITE
        override suspend fun execute(args: Args, ctx: ToolContext) =
            ToolExecution(ctx.screen.launchApp(args.str("package")))
    }
}

/** 常驻通用工具。 */
class GeneralTools {

    class AskUser : AgentTool {
        override val def = ToolDef(
            name = "ask_user",
            description = "向用户提问并等待回答。缺信息、二选一、需要授权时用；不要为每一步都问。",
            props = mapOf(
                "question" to ToolDef.str("要问的问题"),
            ),
            required = listOf("question"),
        )
        override val verb = Verb.ASK_USER
        override val risk = Risk.READ
        override suspend fun execute(args: Args, ctx: ToolContext): ToolExecution {
            val answer = ctx.askUser(args.str("question"))
            return ToolExecution(buildJsonObject { put("answer", answer) }.toString())
        }
    }
}
