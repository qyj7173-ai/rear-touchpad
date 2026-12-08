# 技术复盘：小米 17 Pro 背屏全权接管触控板

## 1. 背景与目标

目标：在小米 17 Pro（HyperOS / Android 16，主屏 Display 0: 1220x2656，背屏 Display 1: 904x572）上实现背屏全权接管触控板，具体包括：

- 背屏显示自定义壁纸（或纯黑节能）；
- 完全屏蔽 HyperOS 原生背屏手势（拍照、双击息屏、边缘返回）；
- 背屏单指滑动 1:1 实时跟手映射为主屏操作；
- 背屏右侧（非摄像头侧）往左划触发主屏返回上一级；
- **绝不污染主屏**，确保主屏操作不受影响。

## 2. 核心踩坑与真机排查实录（为什么常规方案全军覆没）

### 坑 1：Shizuku 13.5.4 在 Android 16 上频繁闪退  
- **原因**：`java.lang.AbstractMethodError: IProcessObserver.onProcessStarted`  
- **解决**：升级至适配 Android 16 的新版 Shizuku。

### 坑 2：普通悬浮窗（`TYPE_APPLICATION_OVERLAY` / 2038）无法挂载到背屏  
- **原因**：`WindowManager` 硬编码拦截：`Not allow non-system app com.example.reartouchpad add window type = 2038 on rear display`  
- **解决**：绕过 `WindowManager`，直接操作 `SurfaceFlinger`。

### 坑 3：Activity 方案（`RearTouchActivity`）被系统拦截或拽回主屏  
- **原因**：HyperOS 锁死 `Display 1` 仅允许 `com.xiaomi.subscreencenter/.SubScreenLauncher`；  
- **解决**：强行 `am display move-stack` 移过去后，主屏重开 App 会把 `904x572` 的 Activity 拽回主屏左上角挡住操作。

### 坑 4：Shell 进程调用 `WindowManager.addView` 报错  
- **原因**：`Unknown pid=xxx uid=2000`  
- **解决**：Shizuku 拉起的 `app_process` 不在 AMS 进程表中。

### 坑 5：无障碍 `GestureDescription` 必须松手才滑  
- **原因**：无法做到手指慢滑时主屏 1:1 实时跟手。

## 3. 最终终极架构与核心突破

### 显示层（绕过 WindowManager）  
- 反编译真机 `/system/framework/framework.jar`  
- 利用 Shizuku（`uid=2000` 拥有 `INTERNAL_SYSTEM_WINDOW` 权限）  
- 直接创建 `904x572` 的 `SurfaceControl` + `Surface`  
- 调用 `IAccessibilityManager.attachAccessibilityOverlayToDisplay(1, sc)`  
- 将壁纸/纯黑层直接挂在 `SurfaceFlinger` 最高层（`z=2147483647`）  
- 物理隔离绝不污染主屏

### 防休眠层  
- 反射调用 `PowerManager.newWakeLock(0x1000000a, tag, displayId=1)`  
- 单独保持背屏常亮

### 触控拦截层（内核级独占）  
- 通过 `getevent -lp` 定位背屏独立触控节点 `Xiaomi_Touch_Input_1`（`/dev/input/event6`）  
- 在 Shizuku 进程中用 `Os.open` + 反射 `Libcore.os.ioctlInt(fd, 0x40044590)` 执行 `EVIOCGRAB` 内核独占  
- 在触摸事件进入 Android 系统前直接截走，100% 屏蔽小米背屏拍照、双击息屏与 `SPY` 级系统手势  
- 退出时关闭 fd 自动释放，比 `pm disable` 更安全

### 主屏注入层（1:1 实时跟手 + 右侧返回）  
- 通过 `InputManagerGlobal.injectInputEvent` 逐帧向 `Display 0` 注入 `MotionEvent`  
- 带 EMA 低通平滑滤波 `alpha=0.32f` + 10ms 节流 + 2.0px 最小步进消除慢滑抽搐  
- X 轴限制在 `[12%W, 88%W]` 安全区  
- 背屏右侧边缘（`x >= 740`）向左划超过 `48px` 时注入 `KEYCODE_BACK`

## 4. 核心文件清单

- `ShellWallpaperOverlay.kt`  
- `ShellExecutorService.kt`  
- `ShizukuManager.kt`  
- `RearTouchpadService.kt`  
- `MainActivity.kt`

## 5. 真机实测验证结果

- `SurfaceFlinger`: `RearTouchpadWallpaperLayer#478680 z=2147483647`  
- `WindowManager`: `Display{#1 state=ON size=904x572 ROTATION_0}`  
- `logcat`: `硬件背屏触控就绪: /dev/input/event6 (内核独占=true)`