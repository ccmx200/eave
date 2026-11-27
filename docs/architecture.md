# 架构

## 应用划分

| 包名 | 名称 | 说明 |
|---|---|---|
| `com.margin.home` | 桌面软件 / 檐下 | 桌面、语音助手、设置页、控制服务 |
| `com.margin.shell` | 檐下 Shell | 独立进程的控制中心和边缘手势 |
| `com.md3music.md3music.tv` | 檐下音乐 | 本地 fork 的 MD3Music，提供 ContentProvider 接口 |
| `com.local.camwake` | 画面唤醒 | 独立系统应用；通过显式广播与桌面联动，不共享签名 |

三个 APK 相互独立，但通过广播、ContentProvider 和共享设置联动。

---

## 总体结构

```text
┌──────────────────────────────────────────────┐
│                 com.margin.home              │
│                                              │
│  MainActivity    桌面 UI / 时钟 / 天气 / Quick │
│  WakeService     本地 KWS + 录音 + 助手流程    │
│  Assistant       ASR → DeepSeek → 工具 → TTS  │
│  ControlService  控制中心 / 设置页             │
│  ConfigServer    扫码配置页                    │
│  NavService      无障碍导航                    │
│  MediaListener   媒体通知监听                  │
└───────────────┬──────────────────────────────┘
                │ ContentProvider / 广播 / Intent
        ┌───────┴────────┐
        ▼                ▼
┌───────────────┐  ┌────────────────────┐
│ com.margin.shell │  │ MD3Music           │
│ 控制中心 / 手势   │  │ 播放 / 搜索 / 队列  │
└───────────────┘  └────────────────────┘
```

---

## 语音链路

```text
WakeService
  │  sherpa-onnx KWS
  ▼
Assistant.start()
  │
  ├─ 暂停音乐
  ├─ 播放提示音
  ├─ record()：VAD 录音
  ├─ AsrClient：豆包 ASR
  ├─ chat()：DeepSeek + 工具调用
  ├─ say()：豆包 TTS，等待播放结束
  └─ runTurns()：连续对话 / 恢复 KWS
```

关键状态：

```text
listening → waiting → thinking → speaking → followup
```

连续对话由 DeepSeek 的 `set_follow_up(listen)` 工具决定，本地只保留：

- 连续对话开关
- 6 秒 follow-up 窗口
- 50 轮安全上限
- 120 秒无活动看门狗

详见 [语音](voice.md)。

---

## 桌面运行时

`MainActivity` 负责：

- 自绘时钟、日期、问候
- 天气卡 + 三日预报
- Footprint 使用时长
- Quick 栏
- Now 播放条
- 环境背景 `AuroraView`
- 夜间自动切换

后台/服务：

| 服务 | 作用 |
|---|---|
| `WakeService` | KWS、录音、语音会话 |
| `ControlService` | 控制中心、扫码配置页 |
| `NavService` | 无障碍返回/主页/最近任务 |

### 背景生命周期

- 默认暂停，`onResume` 恢复
- WakePanel、SpacePanel、二维码、控制中心打开时暂停
- 窗口不可见/待机变暗时暂停
- 夜航三态（自动/日间/夜间）与共享时段（默认 22:00–07:00）
- 夜间状态统一由 `NightMode` 计算，`ShellStateNotifier` 推送给 Shell

详见 [性能](performance.md)。

---

## 语音工具

| 类别 | 工具 |
|---|---|
| 音乐 | `music_search` `music_play` `music_control` |
| 天气 | `get_weather` `get_forecast` |
| 系统 | `get_time` `set_volume` `system_nav` `open_app` |
| 提醒 | `set_reminder` `list_reminders` `cancel_reminders` |
| 备忘 | `memo_add` `memo_list` `memo_clear` |
| 播报 | `set_briefing` `cancel_briefing` |
| 卡片/空间 | `show_card` `open_space` `get_suggestions` |
| 记账/睡前 | `ledger_add` `ledger_summary` `sleep_timer` |
| 连续对话 | `set_follow_up` |

---

## Shell

`com.margin.shell` 是独立前台服务：

- 左/右边缘手势
- 控制中心
- 音乐控制、亮度、音量
- 夜航三态切换（顶部胶囊），主题用 `ShellState` 语义色重绘
- Shell 只发命令，不写本地影子设置；桌面是唯一状态源
- 与桌面通过 `ShellBridgeReceiver` / `ShellStateNotifier` 双向广播联动

详见 [Shell](shell.md)。

---

## MD3Music 接口

```text
Assistant.java
  │ ContentResolver.query
  ▼
MusicSkillProvider.kt
  │ MethodChannel("margin/control")
  ▼
setupMarginControl() → KugouProvider / PlayerProvider
```

MD3Music 不在本仓库，接入步骤见 [MD3 接入](md3-integration.md)。

---

## 源码位置

```text
marginhome/src/com/margin/home/
├── MainActivity.java          桌面
├── WakeService.java           KWS / 语音服务
├── Assistant.java             ASR / DeepSeek / TTS / 连续对话
├── WakePanel.java             语音面板
├── AuroraView.java            背景
├── WeatherIconView.java       天气图标
├── ConfigServer.java          扫码配置页
├── ControlCenter.java         控制中心
├── SpacePanel.java            小布空间
├── CardPanel.java             百变卡片
└── ...
```

---

## 数据与配置

- 设置：`SharedPreferences`
- API Key：`margin_api`
- 提醒/备忘/账本：本地 SharedPreferences / 文件
- 天气缓存：内存 + 本地
- MD3 播放快照：`now_playing.json`，通过 `NowPlayingProvider` 只读暴露

仓库不保存密钥，配置见 [配置](configuration.md)。
