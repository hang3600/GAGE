/*
 * GAGE — 任务状态机。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 状态比 Mika 精简：Running / WaitingConfirmation / WaitingInput /
 * Succeeded / Failed / Cancelled。UI 只消费这一个密封类。
 */
package com.gage.core.agent

sealed class TaskState {
    object Idle : TaskState()

    /** 执行中：step 从 1 起；label 是当前步骤说明（reason 或工具名）。 */
    data class Running(val step: Int, val label: String) : TaskState()

    /** 等用户确认一次写操作。confirmId 用于回填答案。 */
    data class WaitingConfirmation(val confirmId: String, val question: String) : TaskState()

    /** 等用户回答 ask_user。 */
    data class WaitingInput(val question: String) : TaskState()

    data class Succeeded(val answer: String) : TaskState()
    data class Failed(val reason: String) : TaskState()
    object Cancelled : TaskState()
}
