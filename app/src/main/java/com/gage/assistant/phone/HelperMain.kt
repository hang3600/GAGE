/*
 * GAGE — shell uid 助手进程入口。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 由 ADB exec: 以 `CLASSPATH=<apk> setsid app_process /system/bin
 * --nice-name=com.gage.assistant:helper com.gage.assistant.phone.HelperMain
 * <pkg> <uid> <nonce>` 启动。校验自身 uid 与传入 uid 一致后，把
 * IGageShell Binder 经 HelperHandoffProvider 回交应用进程，然后常驻。
 */
package com.gage.assistant.phone

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Process

object HelperMain {

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            Looper.prepareMainLooper()
            val pkg = args.getOrNull(0) ?: fail("缺少包名")
            val uid = args.getOrNull(1)?.toIntOrNull() ?: fail("缺少 uid")
            // 口令不进命令行（同为 shell 的进程能读 /proc/<pid>/cmdline），与 Mika 一致
            val nonce = System.`in`.bufferedReader().readLine()?.trim().takeUnless { it.isNullOrBlank() }
                ?: fail("nonce 必须经 stdin 传入")

            // 必须真的跑在 shell uid 下；否则退出（这是安全边界）
            if (Process.myUid() != uid) fail("uid 不符：${Process.myUid()} != $uid")
            if (uid != ShellService.EXPECTED_UID) fail("仅支持 shell uid")

            val ctx = systemContext()
            val service = ShellService(ctx)

            val bundle = Bundle().apply {
                putBinder("binder", service.asBinder())
                putString("nonce", nonce)
                putString("pkg", pkg)
            }
            val reply = ctx.contentResolver.call(
                Uri.parse("content://$pkg.helper"),
                "bind",
                null,
                bundle,
            )
            if (reply?.getBoolean("ok") != true) fail("交接失败：应用未接受 Binder")

            Looper.loop() // 常驻
        } catch (e: Throwable) {
            System.err.println("gage-helper: ${e.message}")
            Runtime.getRuntime().exit(1)
        }
    }

    /** app_process 进程里取系统上下文（显示管理器等系统服务入口）。 */
    private fun systemContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
            .getMethod("systemMain")
            .invoke(null)
        return at.javaClass.getMethod("getSystemContext").invoke(at) as Context
    }

    private fun fail(reason: String): Nothing {
        System.err.println("gage-helper: $reason")
        Runtime.getRuntime().exit(125)
        throw IllegalStateException(reason)
    }
}
