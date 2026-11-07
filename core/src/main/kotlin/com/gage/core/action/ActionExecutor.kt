/*
 * GAGE — 动作执行咽喉 + 守卫 + 确认门。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 与 Mika 相同的原则：所有写屏幕的操作只能经这一个入口执行，确认、守卫、
 * 审计因此不会旁路。v0.1 守卫做三件事：
 *   1. 完全相同调用重复检测（同工具同参数第 3 次直接终止）
 *   2. 连续失败熔断（同动词连败 3 次停止）
 *   3. Ask 模式下 WRITE 工具逐次确认
 */
package com.gage.core.action

import com.gage.core.model.Part
import com.gage.core.tool.AgentTool
import com.gage.core.tool.ArgError
import com.gage.core.tool.Args
import com.gage.core.tool.ToolContext
import com.gage.core.tool.ToolExecution
import kotlinx.serialization.json.put

/** 一次工具执行的总结果。 */
class ActionOutcome(
    /** 回填给模型的工具结果文本（JSON）。 */
    val content: String,
    val isError: Boolean,
    /** 随结果携带的截图（由 Loop 转成独立图像消息）。 */
    val image: Part.Image? = null,
    /** 模型给的步骤说明。 */
    val narration: String?,
)

/** 确认门：挂起等待用户裁决，返回 true=放行。 */
fun interface ConfirmationGate {
    suspend fun confirm(question: String): Boolean
}

class OperationGuards {
    private val consecutiveFailures = mutableMapOf<String, Int>()
    private val recentCalls = mutableListOf<String>()

    fun beforeAction(tool: AgentTool, args: Args): Pair<Boolean, String?> {
        val fp = tool.def.name + "|" + args.fingerprint()
        val sameCount = recentCalls.count { it == fp }
        // 第 4 次完全相同的调用才熔断：允许合理重复（连续滚动翻页等），
        // 只拦真正的原地打转
        if (sameCount >= 3) {
            return false to "同样的 ${tool.def.name} 已连发 ${sameCount + 1} 次，页面没有变化；换路或结束任务"
        }
        recentCalls.add(fp)
        if (recentCalls.size > 20) recentCalls.removeAt(0)

        val fails = consecutiveFailures[tool.verb.name] ?: 0
        if (fails >= 3) {
            return false to "${tool.verb.name} 已连续失败 $fails 次，熔断；总结现状并求助"
        }
        return true to null
    }

    fun afterAction(tool: AgentTool, isError: Boolean) {
        if (isError) {
            consecutiveFailures[tool.verb.name] = (consecutiveFailures[tool.verb.name] ?: 0) + 1
        } else {
            consecutiveFailures[tool.verb.name] = 0
        }
    }
}

/**
 * 写操作唯一入口。
 *
 * @param confirmRisky Ask 模式：WRITE 工具每次执行前确认。
 */
class ActionExecutor(
    private val gate: ConfirmationGate?,
    private val confirmRisky: Boolean,
    private val guards: OperationGuards = OperationGuards(),
) {

    /**
     * 执行一次工具调用。
     * @param callId 模型给出的调用 id，用于结果回填。
     */
    suspend fun run(
        tool: AgentTool,
        callId: String,
        argsJson: String,
        ctx: ToolContext,
        onConfirmNeeded: () -> Unit,
    ): ActionOutcome {
        // 参数解析（失败即结果错误，回给模型）
        val args = try {
            Args.parse(argsJson, tool.def)
        } catch (e: ArgError) {
            return ActionOutcome(errJson(e.message ?: "参数错误"), isError = true, narration = null)
        }
        val narration = args.reason

        // 守卫前置
        val (allowed, why) = guards.beforeAction(tool, args)
        if (!allowed) {
            return ActionOutcome(errJson(why ?: "守卫终止"), isError = true, narration = narration)
        }

        // 确认门：与 Mika 的 Ask 语义一致——只有花钱/不可逆的步骤才问，
        // 普通写屏（点按、滚动、输入）不打扰用户。v0.1 以模型自述的
        // reason（narration）作支付判定。
        if (confirmRisky && gate != null && isPaymentRelated(narration ?: "")) {
            val q = "GAGE 要执行 ${tool.def.name}${narration?.let { "（$it）" } ?: ""}，这涉及支付/下单，允许吗？"
            onConfirmNeeded()
            val ok = gate.confirm(q)
            if (!ok) {
                return ActionOutcome(
                    errJson("用户拒绝了本步操作；换个不写入的方式，或如实收尾"),
                    isError = true,
                    narration = narration,
                )
            }
        }

        // 执行
        return try {
            val execution: ToolExecution = tool.execute(args, ctx)
            guards.afterAction(tool, execution.isError)
            ActionOutcome(
                content = execution.content,
                isError = execution.isError,
                image = execution.imageBase64?.let { Part.Image(it, execution.imageWidth, execution.imageHeight) },
                narration = narration,
            )
        } catch (e: ArgError) {
            guards.afterAction(tool, isError = true)
            ActionOutcome(errJson(e.message ?: "参数错误"), isError = true, narration = narration)
        } catch (e: Exception) {
            guards.afterAction(tool, isError = true)
            ActionOutcome(errJson("工具执行失败：${e.message ?: e::class.simpleName}"), isError = true, narration = narration)
        }
    }

    private fun errJson(message: String): String =
        kotlinx.serialization.json.buildJsonObject {
            put("ok", false)
            put("error", message)
        }.toString()

    companion object {
        private val paymentWords = listOf("支付", "付款", "下单", "转账", "购买", "充值", "pay", "checkout", "order now")

        /** v0.1 的支付判定：模型自述的步骤说明里出现支付词。 */
        fun isPaymentRelated(text: String): Boolean =
            paymentWords.any { text.contains(it, ignoreCase = true) }
    }
}
