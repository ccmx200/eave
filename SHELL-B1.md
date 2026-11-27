# 檐下 Shell B1（独立控制中心 + 边缘手势）交付

## 产物

- `xiaodu/dist/margin-home-3.2.apk`
  SHA256 `777B878039C0EE3A615FEDD7F07D3B91D4B67B9FDC13AE0FEF5C7E864057DF51`
  - App 名称改为 **桌面软件**
  - versionCode 4 / versionName 3.2
- `xiaodu/dist/margin-shell-0.1.apk`
  SHA256 `AF209EA985F1F7CAFF8BF994CE2D6FC1EA0E59988628EAD96A5646A8464ADF38`
  - 独立包 `com.margin.shell`
  - 控制中心页面直接复用原 `ControlCenter.java` / `PillSlider.java` / `Fonts.java` / 原图标资源
  - 左右边缘滑动返回、底部上滑 Home / 上滑停住 Recents、顶部下拉控制中心
  - 控制中心背景支持 MediaProjection 截屏 + 模糊；没授权时走原来的暗色遮罩兜底

## 已做的关键点

1. **控制中心 1:1**
   - 没有重写简化版；`ControlCenter.java` 是从 `marginhome` 原文件复制过来，只替换了跨 App 依赖：
     - `MainActivity.onNightVolumeChanged/onDimPrefsChanged` → `Bridge`
     - `WakeService.isRunning()` → `Bridge.wakeRunning()`
     - `Assistant.start()` → `Bridge.startAssistant()`
     - `MainActivity.class` 跳转 → `Bridge.openHome()`
   - 字体使用同一套 `MarginSans-SC.ttf` / `MarginSerif-SC.ttf`（shell APK 已内置）
   - 图标使用同一套 `ic_moon/ic_loop/ic_dim/ic_assistant/ic_music/ic_settings/ic_apps/ic_about/ic_prev/ic_play/ic_pause/ic_next/ic_close`
2. **Shell 独立进程**
   - `com.margin.shell` 前台服务，所有悬浮窗、手势、控制中心都在 shell 进程里，首页只负责媒体/设置状态。
3. **首页联动**
   - 首页新增 `ShellBridgeReceiver`：接收 shell 的 `SET_NIGHT_VOL / SET_AUTO_QUEUE / SET_DIM / START_ASSISTANT / OPEN_HOME`，保持首页仍是状态持有者。
   - 首页 `MainActivity.onCreate` 会尝试拉起 `com.margin.shell/.ShellService`，避开 ROM 对三方 `BOOT_COMPLETED` 的 skip。
4. **改名**
   - `app_name` 改为「桌面软件」；
   - 首页页脚、关于页、控制中心通知、语音唤醒通知、配置页标题同步改为「桌面软件」；
   - 音乐 App 仍叫「檐下音乐」，没有改名。

## 安装步骤（你自己验证）

1. 把 `margin-home-3.2.apk` 覆盖到系统里的 `com.margin.home`（当前设备在 `/system/priv-app/MarginHome/MarginHome.apk`）。
2. 安装 shell：
   ```bash
   adb install -r margin-shell-0.1.apk
   adb shell appops set com.margin.shell SYSTEM_ALERT_WINDOW allow
   adb shell appops set com.margin.shell WRITE_SETTINGS allow
   ```
3. 把 shell 的无障碍追加到已有服务（不要覆盖首页的 NavService）：
   ```bash
   adb shell settings put secure enabled_accessibility_services \
     "com.margin.home/com.margin.home.NavService:com.margin.shell/com.margin.shell.ShellNavService"
   adb shell settings put secure accessibility_enabled 1
   ```
4. 打开 Shell 授权页：
   ```bash
   adb shell am start -n com.margin.shell/.MainActivity
   ```
   - 点「授权悬浮窗」
   - 点「开启无障碍」
   - 点「授权截屏（控制中心背景）」，允许一次，控制中心背景就会是模糊截图；不授权则走暗色兜底。
   - 点「启动 Shell」
5. 手势：
   - 左/右边缘向内滑：返回
   - 底部上滑：Home
   - 底部上滑停住：最近任务
   - 顶部下滑：新控制中心

## 本轮 Shell 优化（2026-11-26 02:4x）

- **重装后 appops 回到 default 时不再静默死亡**：`ShellService.ensureOverlays()`
  会持续重试添加悬浮层；用户补上悬浮窗权限后自动恢复，无需重启服务。
- **底部 Home 手势有兜底**：无障碍没开时，上滑 Home 仍会显式拉起桌面；
  back/recents 仍要求无障碍。
- **边缘触摸区 18dp → 22dp**，触发反馈改用统一 `EdgeIndicatorView` 震动，左右/底部都有。
- **首页启动时会自动补齐 Shell 无障碍**：`NavService.ensureEnabled()` 现在会检查
  `com.margin.shell` 是否安装，并把 `ShellNavService` 追加到无障碍列表。
- **授权页增加手势说明**；控制中心初始“待机变暗”状态与首页默认值对齐（默认 300s）。
- 当前设备已重新授权 Shell 悬浮窗/无障碍并启动，Shell 5 个悬浮窗均在。
- 注意：重装 Shell 后 `SYSTEM_ALERT_WINDOW`/`WRITE_SETTINGS` 会回到 default，
  需要重新 `appops set`（预装系统时由首次启动脚本处理）。

## 已知差异 / 说明

- 控制中心页面、字体、图标、布局、动效都是原版代码；唯一差异是背景模糊依赖 MediaProjection 授权，未授权时是暗色遮罩（原版在截屏失败时也是暗色兜底）。
- 独立 App 初始开关状态读的是 shell 自己的 `margin_settings`；点一次后会通过 `Bridge` 同步到首页。若你要求首次打开就完全同步首页状态，需要再加一个 state request 协议。
- 普通 App 的 `BOOT_COMPLETED` 仍会被 ROM skip，所以自动拉起靠首页 `MainActivity`；首页 APK 必须更新到 3.2。
- 当前只构建，没有安装/自测（按你的要求，由你验证）。
