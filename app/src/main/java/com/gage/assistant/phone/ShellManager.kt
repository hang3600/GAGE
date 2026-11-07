/*
 * GAGE — 手机通道总管：配对 → 连接 → 启动助手 → 持有 ScreenPort。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 复用 Mika 的分层：core/adb 提供协议栈，本类做编排。密钥由 Android
 * Keystore 的 AES 钥匙包裹后存私有目录（WrappedKeyFile）。
 */
package com.gage.assistant.phone

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.WindowManager
import com.gage.core.adb.AdbConnectPort
import com.gage.core.adb.AdbConnection
import com.gage.core.adb.AdbPairing
import com.gage.core.adb.AdbPairingException
import com.gage.core.adb.AdbServiceTypes
import com.gage.core.adb.AdbTls
import com.gage.core.adb.LocalPortScan
import com.gage.core.adb.NioPortScanner
import com.gage.core.adb.PortCache
import com.gage.core.adb.WrappedKeyFile
import com.gage.assistant.adb.NsdAdbServiceFinder
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class ShellManager(
    private val context: Context,
    private val prefs: SharedPreferences,
) {
    /** 供 UI 观察的通道状态。 */
    sealed interface Channel {
        object Idle : Channel
        data class Pairing(val message: String) : Channel
        data class Connected(val displayId: Int?) : Channel
        data class Error(val message: String) : Channel
    }

    private val finder = NsdAdbServiceFinder(context)
    private var connection: AdbConnection? = null
    private var shell: IGageShell? = null
    private var display: AgentDisplay? = null
    private var screenImpl: AndroidScreen? = null

    private val identitySource by lazy {
        com.gage.core.adb.AdbIdentitySource(
            WrappedKeyFile(File(context.filesDir, "gage_adb_key.pk8"), ::keystoreWrappingKey),
            { "gage" },
        )
    }

    /** Android Keystore 里的包裹钥匙（AES-256）。 */
    private fun keystoreWrappingKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("gage_adb_wrap", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                "gage_adb_wrap",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun tls(identity: com.gage.core.adb.AdbIdentity) = AdbTls(
        identity,
        exporter = com.gage.core.adb.KeyingMaterialExporter { socket, label, length ->
            android.net.ssl.SSLSockets.exportKeyingMaterial(socket, label, ByteArray(0), length)
                ?: throw javax.net.ssl.SSLException("keying material export failed")
        },
    )

    // ---- 配对 ----

    /**
     * 用系统弹出的 6 位配对码配对。必须先在系统设置打开
     * 「无线调试 → 使用配对码配对设备」，让 mDNS 服务出现。
     */
    suspend fun pair(code: String): Result<Unit> {
        val identity = try {
            identitySource.forPairing()
        } catch (e: Exception) {
            return Result.failure(IllegalStateException("密钥不可用：${e.message}"))
        }
        val tls = tls(identity)
        val ports = finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs = 8000)
        if (ports.isEmpty()) {
            return Result.failure(IllegalStateException("没发现配对服务；请确认系统配对对话框开着"))
        }
        var lastError: Exception? = null
        for (port in ports) {
            try {
                AdbPairing(tls).pair(AdbConnectPort.LOCALHOST, port, code.trim())
                return Result.success(Unit)
            } catch (e: AdbPairingException) {
                if (e.reason == AdbPairingException.Reason.WRONG_CODE) {
                    return Result.failure(IllegalStateException("配对码不对"))
                }
                lastError = e
            } catch (e: Exception) {
                lastError = e
            }
        }
        return Result.failure(IllegalStateException("配对失败：${lastError?.message ?: "全部端口尝试失败"}"))
    }

    // ---- 连接与助手 ----

    /** 确保助手 Binder 可用（必要时重连、重启助手）。 */
    suspend fun ensureShell(): IGageShell {
        shell?.let { s ->
            try {
                if (s.ping()) return s
            } catch (e: Exception) {
                // binder 死了，走重启
            }
        }
        val identity = try {
            identitySource.forConnect()
        } catch (e: Exception) {
            throw IllegalStateException("尚未配对或密钥不可用：${e.message}")
        }
        val tls = tls(identity)
        val cache = object : PortCache {
            override fun load(): Int? = prefs.getInt(KEY_LAST_PORT, 0).takeIf { it > 0 }
            override fun save(port: Int) {
                prefs.edit().putInt(KEY_LAST_PORT, port).apply()
            }
        }
        val conn = AdbConnectPort(
            property = { null },
            finder = finder,
            cache = cache,
            scan = LocalPortScan(NioPortScanner(), hosts = { listOf(AdbConnectPort.LOCALHOST) }),
        ).connect { host, port ->
            AdbConnection.open(host, port, tls)
        }
        connection = conn
        launchHelper(conn)
        val handed = HelperHandoffProvider.await(15_000)
        shell = handed
        return handed
    }

    private fun launchHelper(conn: AdbConnection) {
        val nonce = UUID.randomUUID().toString()
        HelperHandoffProvider.expect(nonce)
        val apk = context.applicationInfo.sourceDir
        // nonce 只走 stdin，不进命令行（/proc/cmdline 对同 uid 进程可见）
        val cmd = "CLASSPATH=$apk setsid app_process /system/bin" +
            " --nice-name=com.gage.assistant:helper" +
            " com.gage.assistant.phone.HelperMain com.gage.assistant ${android.os.Process.myUid()}"
        val stream = conn.exec(cmd)
        stream.write((nonce + "\n").toByteArray())
    }

    // ---- 屏 ----

    /** 代理屏的 ScreenPort（惰性创建虚拟显示器）。 */
    fun screen(): AndroidScreen {
        screenImpl?.let { return it }
        val s = ensureShellBlocking()
        val metrics = realScreenMetrics()
        val d = AgentDisplay(s, metrics.first, metrics.second, metrics.third)
        display = d
        val a11y = com.gage.assistant.a11y.GageAccessibilityService.instance
            ?: throw IllegalStateException("请先在系统设置里开启 GAGE 的无障碍服务")
        val screen = AndroidScreen(a11y, s, d)
        screenImpl = screen
        return screen
    }

    private fun ensureShellBlocking(): IGageShell = kotlinx.coroutines.runBlocking {
        try {
            ensureShell()
        } catch (e: Exception) {
            throw IllegalStateException("手机通道不可用：${e.message}", e)
        }
    }

    /** 主屏物理尺寸与密度。 */
    private fun realScreenMetrics(): Triple<Int, Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.maximumWindowMetrics.bounds
        val dpi = context.resources.displayMetrics.densityDpi
        return Triple(bounds.width(), bounds.height(), dpi)
    }

    /** 通道是否已经配过对（有密钥即可尝试直连）。 */
    val hasIdentity: Boolean
        get() = File(context.filesDir, "gage_adb_key.pk8").exists()

    /** 全部释放（任务结束）。 */
    fun release() {
        display?.release()
        display = null
        screenImpl = null
        shell = null
        try {
            connection?.close()
        } catch (e: Exception) {
            // ignore
        }
        connection = null
    }

    companion object {
        private const val KEY_LAST_PORT = "adb_last_port"
    }
}
