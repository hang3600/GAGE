/*
 * GAGE — shell 助手进程的 Binder 合约。
 * SPDX-License-Identifier: Apache-2.0
 *
 * 与 Mika 的 IMikaShell 同构但精简：显示器生命周期、输入注入、剪贴板与
 * 白名单 shell 命令。由 shell uid 的助手进程实现；应用进程持有代理端。
 */
package com.gage.assistant.phone;

import android.view.Surface;

interface IGageShell {
    /** 在给定 Surface 上创建虚拟显示器，返回 displayId。 */
    int createDisplay(in Surface surface, int w, int h, int dpi);

    void releaseDisplay(int displayId);

    /** 在指定显示器上启动应用（白名单方式：am start --display）。 */
    String startApp(int displayId, String packageName);

    /** 注入一次点按（物理像素坐标）。 */
    void injectTap(long displayId, float x, float y);

    /** 注入按键（KEYCODE_*）。 */
    void injectKey(long displayId, int keycode, int meta);

    /** 注入一次滑动/拖拽。 */
    void injectSwipe(long displayId, float x1, float y1, float x2, float y2, long durationMs);

    /** 写剪贴板（供粘贴路径用）。 */
    void setClipText(String text);

    /** 白名单 shell 命令（am/wm/dumpsys/pm 前缀），返回输出。 */
    String runShellCommand(String command);

    /** 助手是否存活（心跳）。 */
    boolean ping();
}
