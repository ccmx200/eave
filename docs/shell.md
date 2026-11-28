# Shell

`com.margin.shell` 是独立进程的檐下 Shell，负责控制中心和边缘手势，不重写桌面。

## 产物

```text
shell/out/margin-shell.apk
```

版本：`0.1`

## 功能

- 左/右边缘滑动：返回
- 底部上滑：Home
- 上滑停住：Recents
- 顶部下拉：控制中心
- 控制中心：
  - 音乐播放/暂停/上一首/下一首
  - 亮度
  - 音量
  - 深色 / 亮色一键切换（原「夜间音量」磁贴已换成主题开关）
  - 快捷设置
  - 助手入口

## 控制中心

控制中心复用桌面版 `ControlCenter.java`、`PillSlider.java`、`Fonts.java` 和同一套图标。

跨 App 依赖替换为 `Bridge`：

| 原来 | Shell 中 |
|---|---|
| `MainActivity.onNightVolumeChanged` | `Bridge` |
| `MainActivity.onDimPrefsChanged` | `Bridge` |
| `WakeService.isRunning()` | `Bridge.wakeRunning()` |
| `Assistant.start()` | `Bridge.startAssistant()` |
| `MainActivity.class` | `Bridge.openHome()` |

夜间模式不再由 Shell 自己算时间或读本地 prefs。`ShellState` 接收桌面快照，
`ControlCenter.applyTheme()` 用同一套语义色重绘面板，实现日间/夜间无缝切换。

## 独立进程

- 所有悬浮窗、手势、控制中心都在 Shell 进程
- 桌面只负责媒体/设置状态
- 首页 `MainActivity.onCreate` 会尝试拉起 `com.margin.shell/.ShellService`

## 桌面联动

`ShellBridgeReceiver` 接收：

```text
SET_NIGHT_VOL
SET_AUTO_QUEUE
SET_DIM
SET_NIGHT_MODE
QUERY_STATE
START_ASSISTANT
OPEN_HOME
```

桌面向 Shell 发送：

```text
com.margin.home.NIGHT_STATE_CHANGED
  night, mode, bg, start, end
  nightvol, autoqueue, dim, accent
```

Shell 启动时会主动发 `QUERY_STATE`，桌面立即回一帧状态快照；状态变化时才广播，
避免主页 tick 惊动 Shell 进程。`night` 表示桌面**最终呈现**的明暗，而不是模式字段本身，
所以桌面手选星空/红流时 Shell 也会跟着进入深色。

## 构建

```bash
bash build_shell.sh
adb install -r shell/out/margin-shell.apk
```

### 夜间联动验证

```bash
# 强制夜间（桌面与 Shell 应同时变深）
adb shell am broadcast -a com.margin.shell.SET_NIGHT_MODE \
  --es mode night -p com.margin.home

# 强制日间
adb shell am broadcast -a com.margin.shell.SET_NIGHT_MODE \
  --es mode day -p com.margin.home

# Shell 重新拉取桌面状态
adb shell am broadcast -a com.margin.shell.QUERY_STATE -p com.margin.home

# 顶部下拉打开控制中心
adb shell input swipe 640 5 645 120 350
```

### 已验证场景（XD_SDD08_2106 / Android 8.1 / 1280x800）

| 场景 | 结果 |
|---|---|
| 强制 night | 桌面星空深色，控制中心面板/媒体卡/文字同步深色 |
| 强制 day | 桌面浅色，控制中心同步浅色 |
| auto 且处于时段内（23:36） | 判为夜间，桌面与控制中心均为深色 |
| 面板打开期间切换模式 | `applyTheme()` 实时重绘，无需重建 View，无闪烁 |
| `QUERY_STATE` | Shell 能重新拉取到桌面当前快照 |
| 深色/亮色磁贴 | 亮色态显示「亮色模式 + 太阳」关闭；深色态显示「深色模式 + 月亮」点亮；点击只发 SET_NIGHT_MODE，状态由桌面回传 |

注意：验证时若 Shell 的授权页在前台，下拉手势命中授权页而非桌面，会看到「模式没变」的假象；
先按返回键或 `am start com.margin.home/.MainActivity` 回到桌面再操作。

## 注意

- Shell 与桌面是两个包，签名可以不同
- 若控制中心背景使用 MediaProjection，需要用户授权；未授权时走暗色遮罩兜底
- 不要和原厂系统 UI 同时启用，避免重复状态栏/手势
