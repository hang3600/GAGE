package com.gage.assistant

import com.gage.core.action.ActionExecutor
import com.gage.core.action.ActionRecorder
import com.gage.core.action.Origin
import com.gage.core.action.execution
import com.gage.core.safety.guard.OperationGuards
import com.gage.core.model.Part
import com.gage.core.run.record.RunSink
import com.gage.core.tool.ToolDispatcher
import com.gage.core.tool.ToolExecution

/** 设备测试里直接做一个工具调用:和产品一样经执行入口(不配确认关卡,不等锁屏)。 */
suspend fun ToolDispatcher.runAction(call: Part.ToolCall): ToolExecution =
    ActionExecutor(this, OperationGuards(), null, gate = {}, recorder = ActionRecorder(RunSink.NONE)).run(call, Origin.Model(0)).execution()
