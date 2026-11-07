/*
 * GAGE — shell uid 助手进程的服务实现。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 思路来自 Mika：显示器必须由 shell uid 的进程创建（持有受信任显示器与
 * 输入注入特权），应用进程经 Binder 调它。GAGE v0.1 用最小实现：
 * DisplayManager 建屏、InputManager 注入（反射）、am/wm/dumpsys 白名单。
 */
package com.gage.assistant.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import java.io.BufferedReader
import java.io.InputStreamReader

class ShellService(private val systemContext: Context) : IGageShell.Stub() {

    private val displayManager = systemContext.getSystemService(DisplayManager::class.java)
    private val clipboard = systemContext.getSystemService(ClipboardManager::class.java)
    private var display: android.hardware.display.VirtualDisplay? = null

    /** 隐藏的 DisplayManager 虚拟屏标志：先反射，失败用 AOSP 已知常量。 */
    private fun hiddenFlag(name: String, fallback: Int): Int = try {
        DisplayManager::class.java.getField(name).getInt(null)
    } catch (e: Exception) {
        fallback
    }

    override fun createDisplay(surface: Surface, w: Int, h: Int, dpi: Int): Int {
        releaseDisplayQuiet()
        val fPublic = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        val fOwnContent = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        val fTouch = hiddenFlag("VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH", 1 shl 4)
        val fRotate = hiddenFlag("VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT", 1 shl 8)
        val fTrusted = hiddenFlag("VIRTUAL_DISPLAY_FLAG_TRUSTED", 1 shl 10)
        val fOwnGroup = hiddenFlag("VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP", 1 shl 11)
        val fAlwaysUnlock = hiddenFlag("VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED", 1 shl 12)
        val fOwnFocus = hiddenFlag("VIRTUAL_DISPLAY_FLAG_OWN_FOCUS", 1 shl 14)
        val fStealDisabled = hiddenFlag("VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED", 1 shl 16)
        // 受信任显示器标志在低版本/受限系统上可能被拒——逐级降级；
        // OWN_FOCUS + STEAL_TOP_FOCUS_DISABLED：代理屏有自己的焦点又不抢用户主屏
        val flagSets = listOf(
            fPublic or fOwnContent or fTouch or fRotate or fTrusted or fOwnGroup or fAlwaysUnlock or fOwnFocus or fStealDisabled,
            fPublic or fOwnContent or fTouch or fRotate,
        )
        var lastError: Exception? = null
        for (flags in flagSets) {
            try {
                val vd = displayManager.createVirtualDisplay(
                    "gage-agent",
                    w,
                    h,
                    dpi,
                    surface,
                    flags,
                )
                if (vd != null && vd.display != null && vd.display.displayId > 0) {
                    display = vd
                    val id = vd.display.displayId
                    setImePolicyQuiet(id)
                    return id
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("创建虚拟显示器失败：${lastError?.message ?: "displayId<=0"}")
    }

    /** 输入法只渲染在代理屏，不弹到用户主屏（隐藏 API，尽力而为）。 */
    private fun setImePolicyQuiet(displayId: Int) {
        try {
            val wm = systemContext.getSystemService(android.view.WindowManager::class.java)
            val local = try {
                android.view.WindowManager::class.java.getField("DISPLAY_IME_POLICY_LOCAL").getInt(null)
            } catch (e: Exception) {
                1
            }
            wm.javaClass
                .getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(wm, displayId, local)
        } catch (e: Exception) {
            // 不支持则跳过；v0.1 输入走 SET_TEXT/粘贴，不依赖 IME
        }
    }

    private fun releaseDisplayQuiet() {
        try {
            display?.release()
        } catch (e: Exception) {
            // ignore
        }
        display = null
    }

    override fun releaseDisplay(displayId: Int) {
        releaseDisplayQuiet()
    }

    override fun startApp(displayId: Int, packageName: String): String {
        requirePackage(packageName)
        // am start 不支持 -p 直启；先解析出 LAUNCHER 组件再 -n 启动
        val component = resolveLauncher(packageName)
            ?: return "no launcher activity for $packageName"
        return runWhitelisted("am start --display $displayId -n ${shellEscape(component)}")
    }

    /** 解析应用的启动 Activity。优先系统侧 resolve（无包可见性过滤）。 */
    private fun resolveLauncher(pkg: String): String? {
        val out = exec("cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $pkg")
        val fromCmd = out.lines()
            .map { it.trim() }
            .lastOrNull { it.contains("/") && !it.startsWith("priority=") }
        if (fromCmd != null && fromCmd.isNotBlank()) return fromCmd
        return try {
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
                .setPackage(pkg)
            val ri = systemContext.packageManager.queryIntentActivities(intent, 0).firstOrNull() ?: return null
            android.content.ComponentName(ri.activityInfo.packageName, ri.activityInfo.name).flattenToString()
        } catch (e: Exception) {
            null
        }
    }

    override fun injectTap(displayId: Long, x: Float, y: Float) {
        val down = motionEvent(MotionEvent.ACTION_DOWN, displayId, x, y)
        val up = motionEvent(MotionEvent.ACTION_UP, displayId, x, y)
        inject(down)
        SystemClock.sleep(30)
        inject(up)
    }

    override fun injectKey(displayId: Long, keycode: Int, meta: Int) {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keycode, 0, meta)
        val up = KeyEvent(now, now + 30, KeyEvent.ACTION_UP, keycode, 0, meta)
        // KeyEvent.setDisplayId 为隐藏 API；失败即拒绝，避免按到用户屏
        for (e in listOf(down, up)) {
            try {
                val m = KeyEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
                m.isAccessible = true
                m.invoke(e, displayId.toInt())
            } catch (e2: Exception) {
                throw IllegalStateException("无法把按键定向到代理屏：${e2.message}")
            }
        }
        inject(down)
        inject(up)
    }

    override fun injectSwipe(
        displayId: Long,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
    ) {
        val steps = 12
        inject(motionEvent(MotionEvent.ACTION_DOWN, displayId, x1, y1))
        for (i in 1 until steps) {
            val t = i.toFloat() / steps
            val x = x1 + (x2 - x1) * t
            val y = y1 + (y2 - y1) * t
            inject(motionEvent(MotionEvent.ACTION_MOVE, displayId, x, y))
            SystemClock.sleep(durationMs / steps)
        }
        inject(motionEvent(MotionEvent.ACTION_UP, displayId, x2, y2))
    }

    private fun motionEvent(action: Int, displayId: Long, x: Float, y: Float): MotionEvent {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            this.id = 0
            this.toolType = MotionEvent.TOOL_TYPE_FINGER
            // displayId 字段在部分 API 级别是隐藏的：反射设置
            try {
                MotionEvent.PointerProperties::class.java.getField("displayId").set(this, displayId.toInt())
            } catch (e: Exception) {
                // 无法定向时事件落在默认屏——调用方以 a11y 手势为主路径
            }
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            this.pressure = 1f
            this.size = 1f
        })
        return MotionEvent.obtain(now, now, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun inject(event: android.view.InputEvent) {
        // InputManager.injectInputEvent 为隐藏 API，shell uid 有 INJECT_EVENTS 特权
        val im = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "input") as IBinder
        val inputManager = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, im)
        val modeField = Class.forName("android.hardware.input.InputManager")
            .getDeclaredField("INJECT_INPUT_EVENT_MODE_ASYNC")
        modeField.isAccessible = true
        val mode = modeField.get(null) as Int
        val method = inputManager.javaClass.methods.first { it.name == "injectInputEvent" }
        method.invoke(inputManager, event, mode)
    }

    override fun setClipText(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("gage", text))
    }

    override fun runShellCommand(command: String): String {
        val allowed = listOf("am start", "am force-stop", "wm ", "dumpsys ", "pm list", "pm path")
        if (allowed.none { command.startsWith(it) }) {
            return "refused: 命令不在白名单"
        }
        return exec(command)
    }

    private fun exec(cmd: String): String = try {
        val p = Runtime.getRuntime().exec(cmd)
        val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
        val err = BufferedReader(InputStreamReader(p.errorStream)).readText()
        p.waitFor()
        (out + err).trim()
    } catch (e: Exception) {
        "exec failed: ${e.message}"
    }

    private fun runWhitelisted(cmd: String): String {
        val allowed = listOf("am start", "am force-stop")
        if (allowed.none { cmd.startsWith(it) }) return "refused"
        return exec(cmd)
    }

    private fun requirePackage(pkg: String) {
        if (!Regex("^[A-Za-z0-9_.]+$").matches(pkg)) throw IllegalArgumentException("非法包名")
    }

    private fun shellEscape(s: String): String = "'" + s.replace("'", "") + "'"

    override fun ping(): Boolean = true

    companion object {
        /** 交给宿主进程校验的身份信息。 */
        const val EXPECTED_UID = 2000
    }
}

/** 供 HelperMain 用：挂 Binder。 */
@Suppress("unused")
private val binderKeepAlive: Any = Unit
