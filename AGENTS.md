# Project Specification: RearTouchpad (小米 17 Pro 背屏全权接管触控板)

## 1. 项目概述与真机环境基准
- **项目定位**：运行在小米 17 Pro（HyperOS / Android 15–16）上的独立原生 Android 应用。开启接管后，在背屏挂载全黑防误触覆盖层，彻底拦截官方背屏手势，并将单指在背屏的滑动/双击/长按实时映射为主屏触摸事件（优先打磨刷抖音、看书、信息流滑动的跟手度与防误触）。
- **工程与工具链基准**（严禁随意改动）：
  - 工程路径：<PROJECT_ROOT>
  - 包名：com.example.reartouchpad
  - 构建配置：AGP 8.13.2 / Kotlin 2.0.21 / Jetpack Compose + Material 3 / Kotlin DSL
  - SDK 版本：compileSdk = 36，targetSdk = 36，minSdk = 34（无需兼容旧版 Android，全面使用 API 34+ 现代接口）
  - 本机 JDK 路径：<PATH_TO_JDK>（终端执行 Gradle 时按需指定 JAVA_HOME）
  - 调试真机 ADB 序列号：<DEVICE_SERIAL>
- **真机屏幕实测参数**：
  - 主屏（Display.DEFAULT_DISPLAY, displayId = 0）：1220 x 2656（代码内仍须通过 WindowMetrics 动态获取，严禁硬编码像素坐标）
  - 背屏（displayId = 1, FLAG_PRESENTATION, canHostTasks = true）：904 x 572（按常规横屏坐标系处理：X 轴 904 负责左右镜像映射，Y 轴 572 负责上下惯性滑动）
- **开源与知识产权合规**：所有业务、手势算法与跨屏调度代码必须 100% 原创编写，禁止拷贝任何 GPL-3.0 协议源码，保持模块边界清晰以便后续开源与软著整理。

---

## 2. 严格解耦的包目录架构

所有代码放置在 app/src/main/java/com/example/reartouchpad/ 下，各子包职责单一，禁止跨层循环依赖：

- model/ ：纯数据模型与跨模块契约（Config、TouchpadAction、TouchSample、ServiceState）
- data/ ：配置持久化（SharedPreferences / DataStore）与全局状态仓库（TouchpadRepository）
- agent/ ：预留扩展模块（长按 800ms 触发震动反馈与未来本地/远程 AI Agent 回调钩子）
- shizuku/ ：Shizuku 权限检测、状态监听及 AIDL UserService（自动授予无障碍权限与提权兜底）
- rear/ ：背屏显示查找、ForegroundService 保活、纯黑全屏覆盖窗口与触摸事件截获
- gesture/ ：纯 Kotlin 手势状态机（防误触死区、速度判定、X轴镜像、双击与长按识别）
- injector/ ：无障碍服务（Display 0 手势注入、动态坐标换算、白名单前台包名监听）
- ui/ ：Jetpack Compose 主控面板、权限自检卡片、实时手势调试日志、QuickSettings TileService

---

## 3. 各模块详细工程规格

### 3.1 model & data（契约与配置中心）
- TouchpadConfig 数据类（支持实时修改并立即生效，无需重启服务）：
  - isMasterEnabled: Boolean = false（总开关）
  - deadzoneDp: Float = 30f（防误触静止/微动死区，范围 10f..80f）
  - minFlingDistanceDp: Float = 45f（有效滑动最小触发位移）
  - minFlingVelocityDpPerSec: Float = 250f（最小有效滑动速度）
  - invertHorizontalAxis: Boolean = true（背屏 X 轴镜像开关，默认开启）
  - doubleTapTimeoutMs: Long = 260L（双击最大间隔）
  - longPressTimeoutMs: Long = 800L（长按触发预留 Agent 的时长）
  - swipeDurationMs: Long = 160L（向主屏注入滑动手势的持续时间，模拟自然惯性）
  - whitelistModeEnabled: Boolean = false（是否仅在白名单 App 前台时自动接管）
  - whitelistedPackages: Set<String> = setOf("com.ss.android.ugc.aweme")（默认预置抖音包名）
- TouchpadAction 密封接口（gesture -> injector / agent 的唯一通信协议）：
  - SwipeUp(intensity: Float)、SwipeDown(intensity: Float)
  - SwipeLeft(intensity: Float)、SwipeRight(intensity: Float)
  - DoubleTapCenter
  - LongPressAgentTrigger
- TouchpadEventBus：基于 MutableSharedFlow<TouchpadAction> 与 MutableStateFlow<TouchpadRuntimeState>，同时保留最近 20 条手势识别日志，供主页 UI 实时显示便于真机调试。

### 3.2 agent（最小独立模块，适合作为本地 MCP 首次验收试点）
- 定义 RearAgentCallback 接口：fun onLongPressTriggered(timestampMs: Long)。
- 实现 DefaultAgentTriggerHandler：
  - 使用 API 31+ VibratorManager（context.getSystemService(VibratorManager::class.java).defaultVibrator）触发 VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK) 短震动反馈。
  - 写入一条调试事件日志，预留后续对接本地/远程 AI Agent 的开关与回调入口，当前不引入任何网络或大模型依赖。

### 3.3 shizuku（权限检测与自动赋权兜底）
- 依赖配置：dev.rikka.shizuku:api:13.1.5 与 dev.rikka.shizuku:provider:13.1.5。
- 严禁调用已设为私有的 Shizuku.newProcess() 或反射隐藏 API。
- ShizukuManager 负责：
  1. 监听 Binder 存活状态与权限回调（Shizuku.pingBinder()、Shizuku.checkSelfPermission()、Shizuku.requestPermission()）。
  2. 通过官方 Shizuku.bindUserService() + 轻量 AIDL 接口（IShellExecutor.aidl，需在 build.gradle.kts 开启 buildFeatures { aidl = true }）执行受控 shell 命令，提供一键自动开启无障碍服务的能力：
     - 读取当前 settings get secure enabled_accessibility_services 并安全追加 com.example.reartouchpad/.injector.RearAccessibilityService（严禁覆盖用户已开启的其他无障碍服务），随后设置 accessibility_enabled 1。
  3. 架构上预留扩展位：若真机实测普通 TYPE_APPLICATION_OVERLAY 仍被 HyperOS 边缘手势抢占，可在后续无缝升级为 Shizuku 提权方案。

### 3.4 rear（背屏全权接管与 HyperOS 保活）
- 前台保活服务（RearTouchpadService）：
  - 必须作为 Foreground Service 运行，否则切到抖音后 HyperOS 会回收窗口。
  - Android 14+ 强制合规：在 AndroidManifest.xml 中声明 FOREGROUND_SERVICE 与 FOREGROUND_SERVICE_SPECIAL_USE 权限，为 Service 配置 android:foregroundServiceType="specialUse" 及 <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="rear_display_touchpad_overlay" />，启动通知时显式传入 ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE，避免抛出 MissingForegroundServiceTypeException。
- 背屏窗口挂载（RearOverlayManager）：
  - 通过 DisplayManager 查找 displayId == 1 的背屏（若按 ID 未找到则回退查找首个非默认 Display）。
  - 通过 context.createDisplayContext(rearDisplay) 获取背屏专属 Context 及对应的 WindowManager。
  - 窗口参数（WindowManager.LayoutParams）：
    - type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    - width = MATCH_PARENT, height = MATCH_PARENT
    - flags = FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS or FLAG_KEEP_SCREEN_ON（配合纯黑背景实现 OLED 零功耗且背屏触控不休眠）
    - layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    - format = PixelFormat.OPAQUE
- 纯黑防穿透触控视图（RearTouchView）：
  - 背景恒为纯黑 #000000。
  - 在 onLayout 中调用 View.setSystemGestureExclusionRects(listOf(Rect(0, 0, width, height))) 尽力屏蔽系统边缘手势。
  - 重写 dispatchTouchEvent：收到 ACTION_DOWN 时调用 parent?.requestDisallowInterceptTouchEvent(true)；重写 onTouchEvent：将原始触摸点转为 TouchSample 交给 GestureMappingEngine，并恒返回 true 彻底吞掉事件。
  - 关闭总开关或 Service 销毁时，必须安全调用 windowManager.removeViewImmediate(view)，100% 恢复 HyperOS 原生背屏交互。

### 3.5 gesture（纯 Kotlin 手势识别与防误触状态机）
- 可单测设计：核心状态机 GestureMappingEngine 不强依赖 Android View，输入为标准化的 TouchSample(action, xPx, yPx, timestampMs, pointerCount) 与 density，便于本地 MCP 编写无 Bug 的纯逻辑代码及单元测试。
- 手势与防误触规则：
  1. 多指/掌压过滤：pointerCount > 1 时直接进入 IGNORED 状态，直到全部手指抬起才复位，防止握持手机时手掌/多指误触。
  2. 死区过滤：手指按下并保持静止，或抬起时总位移 < deadzoneDp（且未触发双击/长按）时，直接静默丢弃，不向主屏派发任何事件。
  3. 长按触发（800ms）：单指按下且在 longPressTimeoutMs 内位移始终 < deadzoneDp * 0.6f，触发 TouchpadAction.LongPressAgentTrigger 并锁定本次触摸流，避免抬起时再误触发点击或滑动。
  4. 双击判定：两次有效轻触（每次位移 < deadzoneDp * 0.6f、按压时长 < 220ms）间隔 <= doubleTapTimeoutMs 且落点间距 < 40dp，触发 TouchpadAction.DoubleTapCenter。
  5. 四向惯性滑动（Fling）：
     - 位移 >= minFlingDistanceDp 且速度 >= minFlingVelocityDpPerSec 时判定为滑动。
     - 主轴仲裁：|dx| > |dy| * 1.15f 判为横向滑动，|dy| >= |dx| 判为纵向滑动。
     - 纵向映射：背屏上划（dy < 0）-> SwipeUp（主屏从下往上划，抖音切下一个视频）；背屏下划（dy > 0）-> SwipeDown。
     - 横向镜像映射：当 invertHorizontalAxis == true 时，背屏往右划（dx > 0）-> SwipeLeft（主屏从右往左划）；背屏往左划（dx < 0）-> SwipeRight。关闭开关则按同向映射。

### 3.6 injector（无障碍主屏手势派发与白名单监听）
- RearAccessibilityService 继承 AccessibilityService，在 res/xml/accessibility_service_config.xml 中声明 android:canPerformGestures="true" 与 android:accessibilityEventTypes="typeWindowStateChanged"。
- 主屏坐标动态计算：通过主屏 WindowManager.currentWindowMetrics.bounds 获取实时宽高 (W, H)。
- 自然滑动轨迹注入：
  - 使用 GestureDescription.Builder().setDisplayId(Display.DEFAULT_DISPLAY)（API 30+ 精准定向主屏）。
  - SwipeUp：从 (0.50W, 0.72H) 滑动至 (0.50W, 0.25H)，时长由 config.swipeDurationMs 控制（并按 intensity 在 110ms..220ms 内自适应微调，防止过快导致 App 漏检惯性）。
  - SwipeDown：从 (0.50W, 0.28H) 滑动至 (0.50W, 0.75H)。
  - SwipeLeft：从 (0.80W, 0.50H) 滑动至 (0.20W, 0.50H)。
  - SwipeRight：从 (0.20W, 0.50H) 滑动至 (0.80W, 0.50H)。
  - DoubleTapCenter：在 (0.50W, 0.48H) 处连续派发两次间隔 70ms、单次按压 35ms 的短点击。
- 白名单自动接管：当 whitelistModeEnabled == true 且总开关处于就绪状态时，监听 TYPE_WINDOW_STATE_CHANGED 的 packageName（过滤掉输入法与系统弹窗 com.android.systemui），命中白名单自动挂载背屏覆盖层，切出白名单自动卸载。

### 3.7 ui（Compose 主界面与快捷磁贴）
- 主页（MainActivity）：Material 3 简洁卡片布局，包含：
  1. 顶部醒目的【全权接管背屏】主开关 + 当前运行状态指示（背屏分辨率检测结果、服务是否存活）。
  2. 权限自检面板：悬浮窗权限、无障碍服务（支持 Shizuku 一键自动开启 + 系统设置跳转兜底）、Shizuku 授权状态、通知权限（FGS 必需），每一项显示红/绿状态灯与一键引导按钮。
  3. 交互参数调优区：防误触死区滑块（10–80dp）、滑动灵敏度/时长调节、左右手势镜像开关、白名单自动接管开关（支持快捷勾选抖音或手动输入包名）。
  4. 实时手势日志卡片：展示最近识别到的背屏手势动作（如 SwipeUp -> Display 0），方便真机闭环排错。
- 下拉控制中心磁贴（RearTouchpadTileService）：实现 TileService，支持任意界面下拉一键启停接管，状态与主 App 实时同步。

---

## 4. Multi-Agent 与本地 MCP 协同开发规范

### 4.1 角色严格分工
- **主控 Agent（云端模型）职责**：
  1. 维护项目级配置（build.gradle.kts、libs.versions.toml、AndroidManifest.xml、XML 资源、AIDL 声明）。
  2. 定义清晰的模块接口与文件清单，将所有 Kotlin 业务类实现与单元测试代码拆分为单文件/单模块任务，派发给本地 MCP 工具（local_coder_worker / local_coder_mcp）生成。
  3. 审阅本地 MCP 生成的代码（严查是否使用了废弃 API 或遗漏空安全）、执行终端编译/安装命令，并根据精确报错日志决定直接修补或让 MCP 返工。
- **调用本地 MCP 时的强制提示词要求**：
  - 每次下发任务必须提供：目标包名、完整接口签名、依赖的数据类定义，以及硬约束（Kotlin 2.0.21、minSdk = 34、严禁 Shizuku.newProcess()、严禁已废弃的 Vibrator 直接构造或 defaultDisplay API）。

### 4.2 分阶段渐进交付（严禁一次性全量生成）
- **Phase 0（底座配置 + MCP 最小模块冒烟测试）**：
  1. 主控 Agent 升级 minSdk = 34、开启 aidl = true、添加 Shizuku 依赖及 Manifest 权限骨架。
  2. 挑选最小独立模块（model 核心契约 + agent 模块）交由本地 MCP 生成，主控验收代码质量并执行编译验证，向用户汇报 MCP 工作效果。
- **Phase 1（背屏接管与权限面板闭环）**：
  - 调度本地 MCP 依次实现 data、shizuku、rear、ui（先留空手势注入桥接）。
  - 执行编译与真机安装，验证：小米 17 Pro 背屏可正常盖上纯黑防误触层、官方背屏手势被吞掉、关闭开关立即 100% 恢复原状。
- **Phase 2（跨屏手势映射与白名单完结）**：
  - 调度本地 MCP 实现 gesture（含 JUnit 单元测试验证死区、镜像与防误触）与 injector（无障碍主屏注入与白名单监听），并补全 RearTouchpadTileService。
  - 全量编译、运行单元测试并安装到真机 <DEVICE_SERIAL> 验收刷抖音上下切视频、双击点赞与左右镜像翻页。

### 4.3 编译、测试与真机安装标准命令
在 Windows PowerShell 终端中统一采用以下环境命令（注意先设定 JAVA_HOME）：
- $env:JAVA_HOME = "<PATH_TO_JDK>"
- .\gradlew.bat testDebugUnitTest assembleDebug
- adb -s <DEVICE_SERIAL> install -r app\build\outputs\apk\debug\app-debug.apk