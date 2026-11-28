<div align="center">

# 檐下 · EAVE

**把一台小度 2S 智能屏，改造成自己的桌面和语音助手。**

Android 8.1 · MT8167s · arm32 · 1280×800 · 已 root

![Android](https://img.shields.io/badge/Android-8.1-3DDC84?logo=android&logoColor=white)
![Arch](https://img.shields.io/badge/arch-arm32-6C63FF)
![Build](https://img.shields.io/badge/build-aapt%20%7C%20javac%20%7C%20dx-FFB020)
![License](https://img.shields.io/badge/license-GPLv3-2EA043)

<img src="docs/preview.png" width="780" alt="檐下桌面" />

</div>

---

## 这是什么

不是“换一个启动器”，而是把整台设备的**桌面、语音入口、系统栏和音乐控制**重新做了一遍。

| 模块 | 说明 |
|---|---|
| **檐下桌面** | 自绘时钟、天气卡、足迹热力图、Quick 栏、播放条、夜间星空背景 |
| **小布助手** | 本地 KWS 唤醒 → 端上离线 ASR → DeepSeek 对话 / 工具调用 → 云端 TTS（识别与合成各可独立切换，共 4 种组合） |
| **连续对话** | DeepSeek 通过 `set_follow_up` 工具决定是否继续开麦；本地只保留开关和安全上限 |
| **檐下 Shell** | 替换系统栏/控制中心，支持音乐、亮度、音量、设置等快捷控制 |
| **MD3Music 接口** | 通过 ContentProvider + MethodChannel，把外部点歌/控制接到本地音乐 App |

> MD3Music 本体不在本仓库内。接入方法见 [MD3 接口改造](docs/md3-integration.md)。

---

## 界面

### 白天

<img src="docs/preview.png" width="720" alt="白天桌面" />

### 夜间

<img src="docs/night.png" width="720" alt="夜间桌面" />

---

## 架构

```text
┌────────────────────────────────────────────┐
│                WakeService                 │
│      本地 KWS：你好小布 / 小布小布          │
└───────────────────┬────────────────────────┘
                    │ 唤醒
┌───────────────────▼────────────────────────┐
│                 Assistant                   │
│  录音 VAD → ASR → DeepSeek → 工具调用 → TTS │
│  连续对话 / 打断 / 等待态 / 3~50 轮安全上限 │
└───────┬───────────────────────┬────────────┘
        │                       │
        ▼                       ▼
┌───────────────┐       ┌────────────────────┐
│ 系统能力       │       │  MD3Music          │
│ 音量/天气/提醒 │       │  ContentProvider   │
│ 导航/备忘/卡片 │       │  + MethodChannel   │
└───────────────┘       └────────────────────┘
```

### MD3 接入链路

```text
Assistant.java
  │  ContentResolver.query(
  │    content://<pkg>.skill/play?q=晴天&count=6&autoqueue=1)
  ▼
MusicSkillProvider.kt
  │  MethodChannel("margin/control").invokeMethod("skill", json)
  ▼
setupMarginControl()  (Dart)
  │
  ├── KugouProvider.search / searchMany
  └── PlayerProvider.playOnlinePlaylist / appendPlaylist
```

---

## 功能

### 桌面

- 衬线大时钟 + 日期
- 天气卡：实时天气、三日预报、湿度/风力
- Footprint：今日/近 7 天/连续使用
- Quick：音乐、应用、设置、关于
- Now：当前播放/暂停
- 日间暖纸背景 / 夜间星空、红色流动
- 空白点击冲击波
- 扫码配置页

### 语音助手

| 类别 | 工具 |
|---|---|
| 音乐 | `music_search` `music_play` `music_control` |
| 天气 | `get_weather` `get_forecast` |
| 时间/系统 | `get_time` `set_volume` `system_nav` `open_app` |
| 提醒 | `set_reminder` `list_reminders` `cancel_reminders` |
| 备忘/播报 | `memo_*` `set_briefing` `cancel_briefing` |
| 卡片/空间 | `show_card` `open_space` `get_suggestions` |
| 记账/睡前 | `ledger_*` `sleep_timer` |
| 连续对话 | `set_follow_up` |
| 画面唤醒 | `set_motion_wake`（开/关/暂停/查询小度的画面唤醒） |

### Shell

- 左/右边缘手势控制中心
- 音乐播放/暂停/上下首
- 亮度、音量滑杆
- 快捷设置入口
- 与桌面共享播放状态和夜间主题（自动 / 日间 / 夜间）

---

## 快速开始

### 依赖

- JDK 17
- Android SDK build-tools：`aapt` `dx` `zipalign` `apksigner`
- Android 8.1 的 `android.jar`
- WSL / Linux

脚本默认查找：

```text
$HOME/android-sdk/android-8.1.0
$HOME/tools/jdk-17*
```

路径不同就改脚本顶部。

### 构建

```bash
# 桌面 + 助手
bash build_apk.sh

# Shell
bash build_shell.sh
```

产物：

```text
out/margin-home.apk
shell/out/margin-shell.apk
```

### 安装

```bash
adb install -r out/margin-home.apk
adb install -r shell/out/margin-shell.apk
```

### 设备初始化

```bash
adb shell cmd package set-home-activity com.margin.home/.MainActivity

adb shell appops set com.margin.home GET_USAGE_STATS allow
adb shell appops set com.margin.home SYSTEM_ALERT_WINDOW allow
adb shell appops set com.margin.home PROJECT_MEDIA allow
adb shell settings put secure enabled_accessibility_services \
  com.margin.home/com.margin.home.NavService
adb shell cmd notification allow_listener \
  com.margin.home/com.margin.home.MediaListener
```

---

## 配置

仓库**不保存任何 API Key**。首次使用打开设备配置页填写：

| 服务 | 需要填写 |
|---|---|
| 豆包 | Api Key、TTS 音色、ASR 资源 ID（仅云端识别/合成时需要） |
| DeepSeek | API Key、Base URL |
| 和风天气 | API Key、Host（留空用 Open-Meteo） |

入口：

```text
长按天气卡 / 城市名 → 二维码
→ 手机连同一 Wi-Fi
→ http://<设备IP>:8080/
```

配置只写入设备本机 `margin_api`，由 `ApiConfig` 统一读取。

---

## MD3Music 接口改造

MD3Music 不在仓库内，但只需要在本地 fork 加 4 个接入点。

### 1. 注册 Provider

`android/app/src/main/AndroidManifest.xml`：

```xml
<provider
    android:name=".MusicSkillProvider"
    android:authorities="${applicationId}.skill"
    android:exported="true" />

<provider
    android:name=".NowPlayingProvider"
    android:authorities="${applicationId}.nowplaying"
    android:exported="true" />
```

### 2. 添加 Kotlin Provider

`MusicSkillProvider` 负责：

- 接收 `ContentResolver.query`
- 等待 Flutter 引擎 / Dart handler 就绪
- 通过 `MethodChannel("margin/control")` 把 JSON 转给 Dart
- 冷启动时静默预热宿主 Activity

### 3. 在 MainActivity 注册通道

```kotlin
marginChannel = MethodChannel(
    flutterEngine.dartExecutor.binaryMessenger,
    "margin/control"
)
MusicSkillProvider.channel = marginChannel

marginChannel?.setMethodCallHandler { call, result ->
    if (call.method == "ready") {
        MusicSkillProvider.dartReady = true
        result.success(null)
    } else {
        result.notImplemented()
    }
}
```

### 4. Dart 侧接住 skill

`lib/services/margin_control.dart`：

```dart
const _channel = MethodChannel('margin/control');

void setupMarginControl(GlobalKey<NavigatorState> navigatorKey) {
  _channel.setMethodCallHandler((call) async {
    if (call.method != 'skill') return null;
    final req = jsonDecode(call.arguments as String);
    // search / play / control / ping
    return handleSkill(req);
  });

  _channel.invokeMethod('ready');
}
```

在 `main.dart` 的 Provider 树就绪后调用：

```dart
setupMarginControl(appNavigatorKey);
```

### 接口一览

| URI | 参数 | 作用 |
|---|---|---|
| `/ping` | — | 探活，返回 `{"ok":true}` |
| `/search` | `q`, `limit` | 搜索歌曲 |
| `/play` | `q`, `hash`, `count`, `autoqueue` | 起播/入队 |
| `/control` | `cmd=pause/resume/play/next/prev` | 播放控制 |

### 测试

```bash
# 探活
adb shell content query \
  --uri "content://com.md3music.md3music.tv.skill/ping"

# 搜索
adb shell content query \
  --uri "content://com.md3music.md3music.tv.skill/search?q=%E6%99%B4%E5%A4%A9&limit=3"

# 点歌入队（autoqueue=1）
adb shell content query \
  --uri "content://com.md3music.md3music.tv.skill/play?q=%E5%91%A8%E6%9D%B0%E4%BC%A6&count=6&autoqueue=1"

# 控制
adb shell content query \
  --uri "content://com.md3music.md3music.tv.skill/control?cmd=pause"
```

完整代码、冷启动握手、NowPlaying 接口和 JSON 契约见：

**[MD3 接入](docs/md3-integration.md)**

---

## 目录

```text
.
├── build_apk.sh
├── build_shell.sh
├── marginhome/              # 桌面 + 助手
│   ├── assets/
│   ├── jniLibs/
│   ├── prebuilt/
│   ├── res/
│   └── src/
├── shell/                   # 檐下 Shell
├── docs/                    # 正式文档
│   ├── README.md
│   ├── architecture.md
│   ├── build.md
│   ├── configuration.md
│   ├── voice.md
│   ├── performance.md
│   ├── shell.md
│   ├── md3-integration.md
│   └── roadmap.md
└── magisk/
```

## 文档

| 文档 | 内容 |
|---|---|
| [文档索引](docs/README.md) | 全部文档入口 |
| [架构](docs/architecture.md) | 应用划分、语音链路、桌面运行时 |
| [构建](docs/build.md) | 依赖、构建、安装、初始化、排错 |
| [配置](docs/configuration.md) | API Key、扫码配置页、设置项 |
| [语音](docs/voice.md) | KWS、VAD、ASR/TTS、连续对话 |
| [性能](docs/performance.md) | CPU/帧耗时、优化项、生命周期 |
| [Shell](docs/shell.md) | 控制中心、手势、Bridge |
| [MD3 接入](docs/md3-integration.md) | MD3Music 接口改造 |
| [路线图](docs/roadmap.md) | 当前状态、已知限制、下一步 |

---

## 安全说明

- 仓库不包含 API Key、keystore、local.properties
- APK、ROM、boot、截图、诊断文件均已排除
- MD3 Provider 使用只读 `query`，不开放写入
- 建议给 Provider 加 `android:permission` 或签名校验，避免同设备其他应用随意控制音乐

---

## License

GNU General Public License v3.0，见 [LICENSE](LICENSE)。
