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
START_ASSISTANT
OPEN_HOME
```

## 构建

```bash
bash build_shell.sh
adb install -r shell/out/margin-shell.apk
```

## 注意

- Shell 与桌面是两个包，签名可以不同
- 若控制中心背景使用 MediaProjection，需要用户授权；未授权时走暗色遮罩兜底
- 不要和原厂系统 UI 同时启用，避免重复状态栏/手势
