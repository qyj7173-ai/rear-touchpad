<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="88" alt="RearTouchpad Logo" />

# RearTouchpad · 背屏触控板

**将小米 17 Pro 副屏转化为 1:1 实时跟手主屏触控板，内核级独占拦截原生手势、零主屏污染。**

![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat-square&logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![MinSDK](https://img.shields.io/badge/MinSDK-34%20(Android%2014)-0288D1?style=flat-square)
![TargetSDK](https://img.shields.io/badge/TargetSDK-36-0288D1?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-F57C00?style=flat-square)

</div>

---

## 核心亮点

针对小米 17 Pro（HyperOS / Android 15–16）副屏在普通应用层面临的悬浮窗拦截、Activity 抢占主屏、无障碍手势延迟等痛点，本项目基于 Shizuku UserService 实现了一套物理隔离、低延迟的跨屏触控接管方案：

| 特性模块 | 技术实现与体验优势 |
| :--- | :--- |
| **内核级触控独占** | 动态识别副屏独立输入节点 `Xiaomi_Touch_Input_1`（`/dev/input/event*`），通过 `EVIOCGRAB` 在内核层直接截获原始触摸流，彻底屏蔽 HyperOS 原生背屏拍照、双击息屏与边缘手势；退出或进程异常时自动关闭 fd 释放，零系统残留。 |
| **SurfaceFlinger 副屏显示层** | 绕过 HyperOS 对副屏 `TYPE_APPLICATION_OVERLAY` 的拦截，利用 `SurfaceControl` 与 `IAccessibilityManager.attachAccessibilityOverlayToDisplay(1, sc)` 在副屏最高层（`z=Int.MAX_VALUE`）挂载纯黑 OLED 节能层或自定义壁纸，绝对不污染主屏窗口栈。 |
| **1:1 实时跟手注入** | 通过 `InputManagerGlobal.injectInputEvent` 逐帧向主屏（Display 0）注入 `MotionEvent`，结合 EMA 低通滤波（`alpha=0.32`）、10ms 节流与 2.0px 最小步进，消除慢滑抖动，同时支持灵敏度倍率、死区与 X 轴镜像实时热更新。 |
| **边缘返回与防误触** | 副屏右侧边缘左划自动注入 `KEYCODE_BACK` 返回上一级；内置多指/掌压自动过滤、可调静止死区（10–80dp）以及长按震动回调钩子（预留 AI Agent 触发接口）。 |
| **独立副屏常亮与生命周期守护** | 针对 Display 1 申请独立 WakeLock 保持背屏触控不休眠；前台服务（`specialUse`）监听主屏亮灭状态，并配合 Binder `DeathRecipient` 在主进程退出时自动卸载副屏覆盖层。 |
| **白名单自动接管与快捷磁贴** | 无障碍服务轻量监听前台包名（过滤系统界面与输入法），支持仅在抖音等白名单应用前台时自动启用；提供下拉控制中心 QuickSettings 磁贴一键启停。 |

---

## 界面预览

> 截图占位已就绪，将真机截图放入 `docs/images/` 对应文件名即可自动展示。

<div align="center">
  <table>
    <tr>
      <td align="center">
        <img src="docs/images/home_panel.png" width="240" alt="主控面板与权限自检" /><br />
        <sub><b>主控面板与权限自检</b></sub>
      </td>
      <td align="center">
        <img src="docs/images/gesture_tuning.png" width="240" alt="参数调优与实时日志" /><br />
        <sub><b>交互参数调优与实时日志</b></sub>
      </td>
      <td align="center">
        <img src="docs/images/rear_display_demo.png" width="240" alt="副屏接管实拍" /><br />
        <sub><b>副屏纯黑/壁纸接管效果</b></sub>
      </td>
    </tr>
  </table>
</div>

---

## 技术架构与核心原理

系统分为 **App 控制面** 与 **Shizuku 特权执行面（`uid=2000`）** 两层，通过 AIDL（`IShellExecutor` / `ITouchEventCallback`）解耦通信：

```mermaid
flowchart LR
    subgraph App["App 进程 (Jetpack Compose + Service)"]
        UI["MainActivity / QuickSettings Tile"] --> Repo["TouchpadRepository & EventBus"]
        A11y["RearAccessibilityService\n前台包名白名单监听"] --> Repo
        Repo --> FGS["RearTouchpadService\nForegroundService (specialUse)"]
        FGS --> SM["ShizukuManager\nAIDL Binder 管理"]
    end

    subgraph Shizuku["Shizuku UserService (uid=2000)"]
        SES["ShellExecutorService"]
        OVL["ShellWallpaperOverlay\nSurfaceControl + Display 1 WakeLock"]
        SES --> OVL
    end

    subgraph System["Android / Linux 内核与系统服务"]
        EVDEV["/dev/input/event*\nXiaomi_Touch_Input_1 (EVIOCGRAB)"]
        SF["SurfaceFlinger\nDisplay 1 (904x572)"]
        IM["InputManagerGlobal\nDisplay 0 (主屏 MotionEvent / Back)"]
    end

    SM <-->|"AIDL IPC + ParcelFileDescriptor"| SES
    EVDEV -->|"原始多点触控帧"| SES
    OVL -->|"attachAccessibilityOverlayToDisplay(1)"| SF
    SES -->|"EMA 平滑滤波 + 坐标映射"| IM
```

---

## 权限说明

本项目**不申请 `INTERNET` 网络权限**，所有触控数据与壁纸图片均仅在设备本地处理，不采集、不上传任何用户隐私。

| 权限 / 组件声明 | 具体用途 | 隐私与安全边界 |
| :--- | :--- | :--- |
| `SYSTEM_ALERT_WINDOW` | 悬浮窗前置校验与兜底覆盖层能力 | 仅用于副屏覆盖层生命周期控制，不拦截主屏内容 |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_SPECIAL_USE` | 维持 `RearTouchpadService` 后台存活，防止切入全屏应用时被 HyperOS 回收 | 常驻低优先级状态栏通知，关闭总开关或划掉任务立即销毁 |
| `POST_NOTIFICATIONS` | Android 14+ 前台服务保活通知展示 | 仅发送服务运行状态通知，无任何营销推送 |
| `VIBRATE` | 长按触发预留 Agent 钩子时提供短震动触觉反馈 | 仅在用户主动触发长按手势时调用 |
| `BIND_ACCESSIBILITY_SERVICE` | 监听 `TYPE_WINDOW_STATE_CHANGED` 获取当前前台包名以支持白名单自动接管 | 不读取屏幕文字、输入框内容或节点树 |
| `ShizukuProvider` (`INTERACT_ACROSS_USERS_FULL`) | 绑定 Shizuku UserService 实现副屏 `SurfaceControl` 挂载、内核触控独占与主屏事件注入 | 需用户主动在 Shizuku 中授权，未授权时无法执行提权逻辑 |

---

## 快速构建与目录结构

### 环境要求
- **JDK**: Java 11+（推荐 Android Studio 内置 JBR）
- **Android Gradle Plugin**: `8.13.2` / **Kotlin**: `2.0.21`
- **Android SDK**: `compileSdk = 36` / `targetSdk = 36` / `minSdk = 34`
- **真机运行前提**: 已安装并激活适配 Android 15/16 的 [Shizuku](https://shizuku.rikka.app/) 服务

### 构建与测试命令

```bash
# 运行纯 Kotlin 手势状态机单元测试并构建 Debug APK
./gradlew testDebugUnitTest assembleDebug

# 安装到已连接的调试设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

<details>
<summary><b>展开查看源码目录结构</b></summary>

```text
app/src/main/
├── aidl/com/example/reartouchpad/shizuku/
│   ├── IShellExecutor.aidl            # App <-> Shizuku UserService 控制接口
│   └── ITouchEventCallback.aidl       # 硬件触控事件与状态回调接口
└── java/com/example/reartouchpad/
    ├── MainActivity.kt                # Material 3 主控面板、权限自检与实时日志
    ├── agent/                         # 长按触发震动反馈与未来 Agent 扩展钩子
    ├── data/                          # SharedPreferences 配置持久化与 EventBus
    ├── gesture/                       # 纯 Kotlin 手势识别与防误触状态机（含单测）
    ├── injector/                      # 无障碍服务（前台包名白名单监听）
    ├── model/                         # TouchpadConfig / TouchSample / ServiceState
    ├── rear/                          # 前台保活服务与副屏覆盖层兜底实现
    ├── shizuku/                       # ShizukuManager、EVIOCGRAB 监听与 SurfaceFlinger 壁纸层
    └── ui/                            # QuickSettings TileService 与 Compose 主题
```

</details>

<details>
<summary><b>展开查看深度技术复盘</b></summary>

关于小米 17 Pro / HyperOS 副屏适配过程中遇到的 5 个核心系统限制（`TYPE_APPLICATION_OVERLAY` 拦截、`SubScreenLauncher` 栈锁定、`EVIOCGRAB` 独占与 `SurfaceFlinger` 挂载原理）及真机排查记录，请参阅 [TECHNICAL_RETROSPECTIVE.md](TECHNICAL_RETROSPECTIVE.md)。

</details>

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
