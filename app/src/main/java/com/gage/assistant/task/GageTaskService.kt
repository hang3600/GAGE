/*
 * GAGE — 前台服务：任务执行期间保持进程与通知可见。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.assistant.task

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

class GageTaskService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        return START_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "任务执行", NotificationManager.IMPORTANCE_LOW),
            )
        }
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("GAGE 正在后台屏幕上执行任务")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "gage_tasks"
        private const val NOTIFICATION_ID = 7

        /** 任务开始时调用；结束调 stop。 */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, GageTaskService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GageTaskService::class.java))
        }
    }
}
