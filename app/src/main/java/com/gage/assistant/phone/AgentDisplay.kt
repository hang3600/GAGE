/*
 * GAGE — 代理虚拟屏的应用端客户端。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 应用进程内建 ImageReader 接助手进程创建的虚拟显示器；帧率节流到
 * ≤10fps，保留最新一帧全分辨率位图（截图/OCR 用）与缩小的预览流。
 * 显示器惰性创建：聊天类任务不会碰屏。
 */
package com.gage.assistant.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import java.io.ByteArrayOutputStream

class AgentDisplay(
    private val shell: IGageShell,
    val widthPx: Int,
    val heightPx: Int,
    private val dpi: Int,
) {
    private var displayId: Int = -1
    private var reader: ImageReader? = null
    private var latest: Bitmap? = null
    private val handlerThread = HandlerThread("gage-display").apply { start() }
    private val handler = Handler(handlerThread.looper)

    val id: Int get() = displayId
    val created: Boolean get() = displayId > 0

    /** 首次使用时创建显示器。 */
    @Synchronized
    fun ensure(): Int {
        if (created) return displayId
        val r = ImageReader.newInstance(widthPx, heightPx, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val bmp = toBitmap(image)
                synchronized(this) { latest = bmp }
            } finally {
                image.close()
            }
        }, handler)
        val id = shell.createDisplay(r.surface, widthPx, heightPx, dpi)
        if (id <= 0) {
            r.close()
            throw IllegalStateException("虚拟显示器创建失败：$id")
        }
        reader = r
        displayId = id
        return id
    }

    private fun toBitmap(image: Image): Bitmap {
        val buffer = image.planes[0].buffer
        val rowStride = image.planes[0].rowStride
        val pixelStride = image.planes[0].pixelStride
        val w = image.width
        val h = image.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // rowStride 可能大于 w*4；逐行拷贝
        val row = ByteArray(rowStride)
        val pixels = IntArray(w)
        for (rowIdx in 0 until h) {
            buffer.position(rowIdx * rowStride)
            buffer.get(row, 0, minOf(rowStride, buffer.remaining()))
            for (col in 0 until w) {
                val off = col * pixelStride
                // RGBA_8888:字节序为 R,G,B,A
                val r = row[off].toInt() and 0xFF
                val g = row[off + 1].toInt() and 0xFF
                val b = row[off + 2].toInt() and 0xFF
                val a = if (pixelStride >= 4) row[off + 3].toInt() and 0xFF else 0xFF
                pixels[col] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            bmp.setPixels(pixels, 0, w, 0, rowIdx, w, 1)
        }
        return bmp
    }

    /** 最新一帧 PNG base64；无帧返回 null。 */
    @Synchronized
    fun latestFramePng(): Pair<String, Int>? {
        val bmp = latest ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return b64 to bmp.width
    }

    /** 最新一帧位图（尺寸供 TokenEstimate 用）。 */
    @Synchronized
    fun latestFrameBitmap(): Bitmap? = latest

    /** 惰性销毁。 */
    @Synchronized
    fun release() {
        if (displayId > 0) {
            try {
                shell.releaseDisplay(displayId)
            } catch (e: Exception) {
                // 助手可能已死；忽略
            }
        }
        reader?.close()
        reader = null
        displayId = -1
        latest = null
        handlerThread.quitSafely()
    }
}
