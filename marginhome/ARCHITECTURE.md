# 檐下 · 源码结构

纯 Java + 手写打包（无 Gradle）。构建：`wsl -d Ubuntu bash xiaodu/build_apk.sh` → `out/margin-home.apk`。

## 目录

```
xiaodu/
  build_apk.sh            # aapt → javac → dx → zip → zipalign → apksigner
  marginhome/             # 桌面 App 源码
    src/com/margin/home/*.java
    res/                  # 布局 / drawable / values
    assets/               # 字体、小布姿态图、KWS 模型
  md3Music/               # 魔改音乐 App（Flutter，tv flavor）
  magisk/                 # 开机脚本（appops、自启、清理）
  tools/                  # 一次性脚本（patches/media/unpack/probes/misc）
  out/  shots/            # 产物和截图
```

## marginhome 模块划分

### 界面
| 文件 | 职责 |
|---|---|
| `MainActivity` | 首页：时钟、问候、天气卡、足迹卡、Quick、播放条、「问小布」药丸、待机变暗 |
| `WakePanel` | 小布全屏语音页：光晕 + 煤球姿态 + 状态胶囊 + 底部对话气泡 + 波形 |
| `SpacePanel` | 小布空间：今日建议 / 待办 / 正在听 / 记忆 / 快捷 |
| `CardPanel` | **百变卡片**：把模型给的 JSON 渲染成信息卡（hero/kv/list/text/actions） |
| `FloatingAssistant` | 悬浮窗版面板（任意 App 上弹出） |
| `AuroraView` `GlowView` `HaloView` | 背景氛围 / 光晕 |
| `WaveBarsView` `EqualizerView` `TempBarView` `WeatherIconView` `FootprintView` | 小部件 |
| `AppAdapter` `AppInfo` | 应用列表 |
| `Fonts` `PaletteUtil` | 字体与取色 |

### 助手
| 文件 | 职责 |
|---|---|
| `Assistant` | 对话主循环：录音 → ASR → DeepSeek（工具调用）→ TTS；19 个工具 |
| `AsrClient` `MiniWs` | 豆包流式识别 |
| `CloudTts` | 豆包 TTS，带 busy 状态和代次取消 |
| `WakeService` | 常驻前台服务：KWS 唤醒、麦克风交接、睡前定时、测试钩子 |
| `NavService` | 无障碍服务：返回/主页/最近任务 |
| `Suggestions` | 主动建议规则（天气/时段） |
| `Prefs` | 使用事件记录 + 偏好蒸馏（DeepSeek） |
| `Reminders` `ReminderReceiver` `Briefing` `BriefingReceiver` | 提醒与每日播报 |
| `UsageTracker` | 使用时长统计 |
| `Weather` | 和风天气 → 中国天气网 → Open-Meteo 三级回退 |
| `ConfigServer` | 扫码配置 HTTP 服务（城市 / 天气 Key / DeepSeek Key） |

### 数据与配置
- `margin_api`：DeepSeek Key / Base URL
- `margin_prefs`：城市、偏好、提醒、播报、备忘、建议忽略记录、上次卡片
- 唤醒词模型：`assets/kws`（sherpa-onnx）
- 小布形象：`assets/xiaobu.png` + 四张姿态图（`xb_*.png`）+ `assets/glow_sheet.png`（官方渐变图）

## 测试钩子

```
am broadcast -a com.margin.home.TEST_FLOAT -p com.margin.home          # 悬浮面板 + 一轮对话
am broadcast -a com.margin.home.TEST_CARD -p com.margin.home --es json_b64 <base64>   # 渲染卡片
am broadcast -a com.margin.home.OPEN_SPACE -p com.margin.home          # 打开小布空间
am startservice -a com.margin.home.TEST_CHAT -n com.margin.home/.WakeService --es text '…'
```

## API 配置（扫码页 /settings）

三块全部可改，存在 `margin_api`，`ApiConfig` 统一读取（留空回退内置值）：

| 区块 | 字段 | 影响 |
|---|---|---|
| 和风天气 | API KEY / API HOST | `Weather` 优先走和风，没有则中国天气网 → Open-Meteo |
| 豆包（语音） | API KEY / TTS 音色 / ASR 资源 ID | `CloudTts`、`AsrClient` |
| DeepSeek | API KEY / BASE URL | `Assistant`（对话 + 卡片 JSON） |

> 注意：路由 `/settings` 与城市切换 `/set?…` 都以 `/set` 开头，之前被前缀匹配抢掉，
> 导致设置页打不开 —— 现在 `/set` 改成精确匹配 + `/set?`，`/settings` 正常。
