/*
 * GAGE — 无障碍服务。
 * SPDX-License-Identifier: Apache-2.0
 *
 * GAGE 的两个特权来源之一：按 displayId 注入手势、读任意显示器（含代理
 * 虚拟屏）的窗口节点树。逻辑都在这一个类里；服务在 setup 向导引导下由
 * 用户在系统设置里开启。
 */
package com.gage.assistant.a11y

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class GageAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: GageAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // v0.1 不消费事件流；节点树按需拉取。事件订阅留到后续版本。
    }

    override fun onInterrupt() {}

    // ---- 手势 ----

    /** 在指定显示器上注入一笔手势。 */
    suspend fun gesture(displayId: Int, path: Path, durationMs: Long, willContinue: Boolean = false): Boolean =
        suspendCancellableCoroutine { cont ->
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs, willContinue)
            val desc = GestureDescription.Builder()
                .setDisplayId(displayId)
                .addStroke(stroke)
                .build()
            val ok = dispatchGesture(desc, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, null)
            if (!ok && cont.isActive) cont.resume(false)
        }

    /** 单击。 */
    suspend fun tap(displayId: Int, x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return gesture(displayId, path, 40)
    }

    /** 双击：两笔连续单击。 */
    suspend fun doubleTap(displayId: Int, x: Float, y: Float): Boolean {
        tap(displayId, x, y)
        Thread.sleep(80)
        return tap(displayId, x, y)
    }

    /** 滑动。 */
    suspend fun swipe(displayId: Int, x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return gesture(displayId, path, durationMs)
    }

    // ---- 读屏 ----

    /** 指定显示器的全部 a11y 窗口。 */
    fun windows(displayId: Int): List<AccessibilityWindowInfo> =
        windowsOnAllDisplays[displayId] ?: emptyList()

    /** 指定显示器前台包名（取窗口根节点 packageName）。 */
    fun foregroundPackage(displayId: Int): String? {
        return windows(displayId)
            .filter { it.isActive && it.isFocused }
            .mapNotNull { w ->
                w.root?.packageName?.toString()
            }
            .firstOrNull()
    }

    /** 服务是否就绪可用。 */
    val ready: Boolean get() = instance != null
}
