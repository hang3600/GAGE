/*
 * GAGE — 工具基座：动词、风险级、工具上下文与屏幕端口。
 * SPDX-License-Identifier: Apache-2.0
 *
 * ScreenPort 是 GAGE 对"一块可操作的屏"的抽象：核心层的手机工具只认这个
 * 接口；真机实现（虚拟显示器 + 无障碍）在 app 模块，测试用假实现。
 * 写操作只能经 ActionExecutor 执行（单一咽喉），这与 Mika 的 ActionPass
 * 思路一致：工具本身拿不到旁路执行权。
 */
package com.gage.core.tool

/** 语义动词：跨工具的逻辑（守卫、确认、限流）都认动词而不是名字。 */
enum class Verb {
    OBSERVE, TAP, TYPE_TEXT, SCROLL, BACK, SCREENSHOT, LAUNCH_APP,
    ASK_USER, END_TASK,
}

/** 风险级：READ 只读不碰屏；WRITE 会改变屏幕状态。 */
enum class Risk { READ, WRITE }

/** 一次工具执行返回给模型的结果文本（约定为 JSON 字符串）。 */
class ToolExecution(
    val content: String,
    val isError: Boolean = false,
    /** 要随结果一起给模型看的截图（base64 PNG）。 */
    val imageBase64: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

/** 一块可操作屏幕的抽象。所有坐标都是 0-999 归一化值。 */
interface ScreenPort {
    /** 读当前屏的可交互元素清单（JSON）。 */
    suspend fun observe(): String

    /** 点按：优先 ref（元素引用），否则归一化坐标。 */
    suspend fun tap(ref: String?, x: Int?, y: Int?): String

    /** 向指定元素（或当前焦点）输入文本。 */
    suspend fun typeText(text: String, ref: String?, clear: Boolean): String

    /** 滚动：up/down，优先元素内滚动。 */
    suspend fun scroll(direction: String, ref: String?): String

    /** 返回键。 */
    suspend fun back(): String

    /** 截屏，返回 base64 PNG 与像素尺寸。 */
    suspend fun screenshot(): Screenshot

    /** 启动应用（包名）；已在前台则直接成功。 */
    suspend fun launchApp(packageName: String): String

    data class Screenshot(val pngBase64: String, val width: Int, val height: Int)
}

/** 每个任务一份的共享上下文；工具自身无状态。 */
class ToolContext(
    val screen: ScreenPort,
    /** 需要用户回答时挂起等待。 */
    val askUser: suspend (question: String) -> String,
    /** 进度事件汇（UI 步骤标签等）。 */
    val onEvent: (String) -> Unit,
    /** 任务内共享状态。 */
    val state: MutableMap<String, Any?> = mutableMapOf(),
)

/** 一个 GAGE 工具。 */
interface AgentTool {
    val def: ToolDef
    val verb: Verb
    val risk: Risk

    /** 传给 execute 前已通过 Args.parse 校验。 */
    suspend fun execute(args: Args, ctx: ToolContext): ToolExecution
}

/** 按名字取工具；v1 全量提供，不做分组折叠（结构留给后续版本）。 */
class ToolRegistry(tools: List<AgentTool>) {
    private val byName: Map<String, AgentTool> = tools.associateBy { it.def.name }
    val all: List<AgentTool> = tools.toList()

    fun get(name: String): AgentTool? = byName[name]

    /** 发给模型的工具面。 */
    fun specs(): List<com.gage.core.model.ToolSpec> = all.map {
        com.gage.core.model.ToolSpec(it.def.name, it.def.description, it.def.spec())
    }
}
