/*
 * GAGE — ScreenPort 真机实现。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 读 = 代理虚拟屏的无障碍窗口树；点 = ACTION_CLICK → a11y 手势 → shell 注入
 * 三级降级；打字 = SET_TEXT → 剪贴板粘贴；滚 = 节点滚动 → 手势滑动；
 * 截屏 = ImageReader 帧。ref 稳定性策略：按（包名+类名+文本+描述）匹配
 * 当前树中最近的同款节点，页面没大变时 ref 可跨观察复用。
 */
package com.gage.assistant.phone

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.gage.core.tool.ScreenPort
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class AndroidScreen(
    private val a11y: com.gage.assistant.a11y.GageAccessibilityService,
    private val shell: IGageShell,
    private val display: AgentDisplay,
) : ScreenPort {

    /** ref → 上次观察到的节点描述，供跨观察匹配。 */
    private class RefSlot(
        val pkg: String,
        val cls: String,
        val text: String,
        val desc: String,
        val resId: String,
        val cx: Int,
        val cy: Int,
    )

    private val refs = mutableMapOf<String, RefSlot>()
    private var refSeq = 0

    // ---- 读屏 ----

    override suspend fun observe(): String {
        val id = display.ensure()
        val w = display.widthPx
        val h = display.heightPx
        val elements = mutableListOf<kotlinx.serialization.json.JsonObject>()
        var pkg = ""

        val roots = a11y.windows(id).mapNotNull { it.root }
        val visited = HashSet<AccessibilityNodeInfo>()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        roots.forEach { queue.add(it to 0) }

        while (queue.isNotEmpty() && elements.size < 600) {
            val (node, depth) = queue.removeFirst()
            if (depth > 40) continue
            if (!visited.add(node)) continue
            try {
                node.refresh()
            } catch (e: Exception) {
                // 节点已失效，用旧快照
            }
            val n = node
            val nodePkg = n.packageName?.toString() ?: ""
            if (nodePkg.isNotEmpty()) pkg = nodePkg

            val rect = Rect()
            n.getBoundsInScreen(rect)
            val text = n.text?.toString() ?: ""
            val desc = n.contentDescription?.toString() ?: ""
            val interesting = n.isClickable || n.isEditable || n.isScrollable ||
                text.isNotEmpty() || desc.isNotEmpty()
            if (interesting && rect.width() > 0 && rect.height() > 0) {
                val ref = "e${++refSeq}"
                refs[ref] = RefSlot(
                    pkg = nodePkg,
                    cls = n.className?.toString() ?: "",
                    text = text,
                    desc = desc,
                    resId = n.viewIdResourceName ?: "",
                    cx = rect.centerX(),
                    cy = rect.centerY(),
                )
                elements.add(buildJsonObject {
                    put("ref", ref)
                    if (text.isNotEmpty()) put("text", text)
                    if (desc.isNotEmpty()) put("desc", desc)
                    put("cls", n.className?.toString() ?: "")
                    if (n.viewIdResourceName != null) put("res", n.viewIdResourceName)
                    putJsonArray("bounds") {
                        add(JsonPrimitive(norm(rect.left, w)))
                        add(JsonPrimitive(norm(rect.top, h)))
                        add(JsonPrimitive(norm(rect.width(), w)))
                        add(JsonPrimitive(norm(rect.height(), h)))
                    }
                    if (n.isClickable) put("clickable", true)
                    if (n.isEditable) put("editable", true)
                    if (n.isScrollable) put("scrollable", true)
                    if (n.isFocused) put("focused", true)
                })
            }

            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it to depth + 1) }
            }
        }

        return buildJsonObject {
            put("ok", true)
            putJsonObject("screen") {
                put("pkg", pkg)
                putJsonArray("size") {
                    add(JsonPrimitive(w))
                    add(JsonPrimitive(h))
                }
                putJsonArray("elements") {
                    elements.forEach { add(it) }
                }
            }
        }.toString()
    }

    private fun norm(v: Int, total: Int): Int =
        if (total <= 0) 0 else ((v.toDouble() / total) * 999).toInt().coerceIn(0, 999)

    // ---- ref 解析 ----

    /** 在当前树上找 ref 指向的节点；找不到返回 null。 */
    private fun resolve(ref: String?): AccessibilityNodeInfo? {
        val slot = refs[ref ?: return null] ?: return null
        val id = display.id
        val visited = HashSet<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        a11y.windows(id).mapNotNull { it.root }.forEach { queue.add(it) }
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MAX_VALUE

        fun score(n: AccessibilityNodeInfo, rect: Rect): Int {
            var s = 0
            if ((n.text?.toString() ?: "") != slot.text) s += 4
            if ((n.contentDescription?.toString() ?: "") != slot.desc) s += 4
            if ((n.className?.toString() ?: "") != slot.cls) s += 2
            if ((n.viewIdResourceName ?: "") != slot.resId) s += 1
            val dx = n2(rect.centerX()) - n2(slot.cx)
            val dy = n2(rect.centerY()) - n2(slot.cy)
            s += (Math.abs(dx) + Math.abs(dy)) / 10
            return s
        }

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst() ?: continue
            if (!visited.add(node)) continue
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                val s = score(node, rect)
                if (s < bestScore) {
                    bestScore = s
                    best = node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return if (bestScore <= 20) best else null
    }

    private fun n2(px: Int): Int = px / 8 // 粗粒度位置量化

    // ---- 写屏 ----

    override suspend fun tap(ref: String?, x: Int?, y: Int?): String {
        val id = display.ensure()
        val node = if (ref != null) resolve(ref) else null
        val clicked = node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        if (clicked) return """{"ok":true,"how":"node"}"""

        val w = display.widthPx
        val h = display.heightPx
        val (px, py) = when {
            ref != null && node != null -> {
                val r = Rect()
                node.getBoundsInScreen(r)
                r.centerX() to r.centerY()
            }
            x != null && y != null -> (x * w / 999) to (y * h / 999)
            else -> return """{"ok":false,"error":"ref 失效且无坐标"}"""
        }
        val viaGesture = a11y.tap(id, px.toFloat(), py.toFloat())
        if (viaGesture) return """{"ok":true,"how":"gesture"}"""
        shell.injectTap(id.toLong(), px.toFloat(), py.toFloat())
        return """{"ok":true,"how":"shell"}"""
    }

    override suspend fun typeText(text: String, ref: String?, clear: Boolean): String {
        val node = resolve(ref)
        if (node == null) {
            // 找当前焦点输入框
            val focused = findFocusedEditable()
                ?: return """{"ok":false,"error":"找不到输入框；先点一下输入框再输入"}"""
            return doType(focused, text, clear)
        }
        return doType(node, text, clear)
    }

    private suspend fun doType(node: AccessibilityNodeInfo, text: String, clear: Boolean): String {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (clear) {
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            })
        }
        val set = node.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            },
        )
        if (set) return """{"ok":true,"how":"set_text"}"""
        // 粘贴路径
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        shell.setClipText(text)
        val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        return if (pasted) """{"ok":true,"how":"paste"}"""
        else """{"ok":false,"error":"SET_TEXT 与粘贴都失败"}"""
    }

    private fun findFocusedEditable(): AccessibilityNodeInfo? {
        val id = display.id
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        a11y.windows(id).mapNotNull { it.root }.forEach { queue.add(it) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst() ?: continue
            if (n.isFocused && n.isEditable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    override suspend fun scroll(direction: String, ref: String?): String {
        val id = display.ensure()
        val node = resolve(ref)
        if (node != null && node.isScrollable) {
            val action = if (direction == "down") {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (node.performAction(action)) return """{"ok":true,"how":"node"}"""
        }
        val w = display.widthPx
        val h = display.heightPx
        val ok = if (direction == "down") {
            a11y.swipe(id, w * 0.5f, h * 0.7f, w * 0.5f, h * 0.3f)
        } else {
            a11y.swipe(id, w * 0.5f, h * 0.3f, w * 0.5f, h * 0.7f)
        }
        if (ok) return """{"ok":true,"how":"gesture"}"""
        return if (direction == "down") {
            shell.injectSwipe(id.toLong(), w * 0.5f, h * 0.7f, w * 0.5f, h * 0.3f, 300)
            """{"ok":true,"how":"shell"}"""
        } else {
            shell.injectSwipe(id.toLong(), w * 0.5f, h * 0.3f, w * 0.5f, h * 0.7f, 300)
            """{"ok":true,"how":"shell"}"""
        }
    }

    override suspend fun back(): String {
        val id = display.ensure()
        shell.injectKey(id.toLong(), android.view.KeyEvent.KEYCODE_BACK, 0)
        return """{"ok":true}"""
    }

    override suspend fun screenshot(): ScreenPort.Screenshot {
        display.ensure()
        // 等一帧新鲜的
        var waited = 0L
        while (display.latestFramePng() == null && waited < 800) {
            kotlinx.coroutines.delay(50)
            waited += 50
        }
        val shot = display.latestFramePng()
            ?: throw IllegalStateException("暂无显示器帧")
        val bmp = display.latestFrameBitmap()
        return ScreenPort.Screenshot(shot.first, shot.second, bmp?.height ?: 0)
    }

    override suspend fun launchApp(packageName: String): String {
        val id = display.ensure()
        val out = shell.startApp(id, packageName)
        // 给应用一点起跳时间
        kotlinx.coroutines.delay(800)
        val fg = a11y.foregroundPackage(id) ?: ""
        return buildJsonObject {
            put("ok", true)
            put("requested", packageName)
            if (fg.isNotEmpty()) put("foreground", fg)
            if (out.isNotBlank()) put("out", out.take(300))
        }.toString()
    }
}
