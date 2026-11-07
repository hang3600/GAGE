# GAGE

**手机上的 AI 执行代理：说一句话，它在独立的后台屏幕上替你把应用操作到做完。**

GAGE 是借鉴 [Mika](https://github.com/wangzan101/Mika)（Apache-2.0）架构重新实现的开源 Android
应用：核心的 ADB 协议栈（SPAKE2 配对 / TLS 连接）自 Mika 移植并保留版权头，其余架构、引擎、
UI 与提示词均为新写。当前为 **v0.1 可跑真机的 MVP**。

## 架构

```
core（纯 Kotlin JVM，可全量单测）
├── model/      ChatModel 抽象 + OpenAI 兼容适配器（SSE，兼容 DeepSeek/GLM/Kimi/OpenRouter/本地）
├── tool/       ToolDef（真 JSON Schema + reason 参数）/ Args 严格校验 / 工具面
├── agent/      AgentLoop（单调用/步、终答闸门、收尾轮）+ 令牌估算 + 上下文压缩阶梯
├── action/     ActionExecutor 写操作唯一咽喉 + 守卫熔断 + Ask 模式确认门
├── prompt/     分层提示词资源（身份/准则，不点名工具）
└── adb/        自 Mika 移植的 ADB 客户端栈（mDNS 发现 + SPAKE2 + TLS + 多路复用流）

app（Android，Compose）
├── adb/        NSD 服务发现
├── phone/      ShellManager（配对→连接→助手）；HelperMain/ShellService（shell uid 进程，
│               持有受信任虚拟显示器）；AgentDisplay（ImageReader 帧）；AndroidScreen
│               （读=a11y 树，点/打字/滚=三级降级，截屏=帧）
├── a11y/       无障碍服务：按 displayId 注入手势、跨显示器读窗口树
├── task/       specialUse 前台服务（任务期间保活 + 通知）
└── ui/         聊天 / 设置 / 手机通道配对向导（无导航库，StateFlow 驱动）
```

关键机制（与 Mika 相同的设计判断）：**显示器必须由 shell uid 的助手进程创建**，
无障碍服务在应用进程内按 displayId 操控它——两个特权通过一次 nonce 校验的 Binder
交接会合；任务全程不占用用户正在使用的屏幕。

## 构建

本机已备工具链（mika-tooling：JDK 17 / Gradle 8.11.1 / android-sdk-36）：

```bash
export JAVA_HOME=/Users/Titansong/.local/share/mika-tooling/jdk-17.0.21+9/Contents/Home
cd ~/Documents/Trae-CN/GAGE
/Users/Titansong/.local/share/mika-tooling/gradle-8.11.1/bin/gradle :core:test assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## 使用（真机，Android 12+）

1. 安装 APK，进「手机」页：开启 GAGE 的无障碍服务；
2. 开发者选项 → 无线调试 → 「使用配对码配对设备」，把 6 位码填进 GAGE 点「配对」（一次即可）；
3. 「设置」页填 OpenAI 兼容服务地址、API Key、模型名；
4. 回聊天页发任务，如「打开设置，进入显示与亮度」。Ask 模式默认开启（与 Mika 语义一致）：
   普通写屏不打扰你，只有涉及支付/下单的步骤会先征求同意；登录、验证码、支付由模型交回给你。

## v0.1 已实现 / 路线图

已实现：聊天 + Agent 循环（工具面 9 个：observe/tap/type/scroll/back/screenshot/launch/ask/end）、
Ask 模式确认、守卫熔断、上下文压缩、会话落盘、后台屏任务、ADB 自配对、无障碍操控。

路线图：ML Kit OCR 补盲（自绘界面）、web 内置浏览器、Linux 沙箱、MCP 电脑接入、
skills 自学习、主/轻模型路由、语音输入、每 App 使用知识、release 证书固定加固。

## 许可

Apache-2.0。见 [NOTICE](NOTICE)：`core/adb/` 与部分上下文估算逻辑衍生自
Mika（wangzan101/Mika），保留原版权说明。
