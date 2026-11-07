/*
 * GAGE — 助手进程 → 应用进程的 Binder 交接。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 导出组件，受 INTERACT_ACROSS_USERS_FULL 系统权限保护（只有 shell/system
 * 能调），再加一次性 nonce 校验。Mika 的做法一致；v0.1 未加证书固定，
 * 留给 release 前加固。
 */
package com.gage.assistant.phone

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class HelperHandoffProvider : ContentProvider() {

    companion object {
        private val lock = Any()
        private var pendingNonce: String? = null
        private val handed = CompletableFuture<IGageShell>()

        /** 发起助手启动前登记 nonce（一次性）。 */
        fun expect(nonce: String) {
            synchronized(lock) { pendingNonce = nonce }
        }

        /** 等待 Binder 交接完成。 */
        fun await(timeoutMs: Long): IGageShell =
            handed.get(timeoutMs, TimeUnit.MILLISECONDS)
    }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "bind") return null
        // 只允许 shell uid（助手进程）调用
        if (Binder.getCallingUid() != ShellService.EXPECTED_UID) return null
        val binder = extras?.getBinder("binder") ?: return null
        val nonce = extras.getString("nonce") ?: return null
        val expected = synchronized(lock) {
            val e = pendingNonce
            pendingNonce = null
            e
        }
        if (expected == null || expected != nonce) return null

        handed.complete(IGageShell.Stub.asInterface(binder))
        return Bundle().apply { putBoolean("ok", true) }
    }

    // 其余操作不支持：这是一个只做交接的 provider
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?): Int = 0
}
