# 檐下 EAVE · 交接提示词

> 把这一份整段发给新的 AI 助手（或新会话），它就能接着干。最后更新：2026-11-22。

---

## 0. 你是谁、在做什么

你接手一个已经开发了约两个月的"智能屏改造"项目：把一台**小度 2S 智能屏**改造成自己的桌面 + 语音助手。

- 设备：**XD-SDD08-2106**，MT8167s，**Android 8.1（API 27）**，**armeabi-v7a**，1280×800，已 root（Magisk）
- 序列号 `MSKX20241013S2106R99`，局域网 IP `192.168.111.231`
- 应用：桌面 `com.margin.home`（"檐下"），音乐 `com.md3music.md3music.tv`（Flutter 魔改版）
- 代码仓库：`C:\Users\cuicanmx\Documents\deepseek-harness\default-workspace\xiaodu\`
- adb：`C:\Users\cuicanmx\.dsh\profiles\desktop\node_modules\dsh-phone-mirror\tools\platform-tools\adb.exe`

**最重要的一条**：所有改动都要"改代码 → 构建 → 装机 → 实测 → 截图确认"，不允许只改代码就说做完了。

---

## 1. 仓库结构

```
xiaodu/
├── README.md                 # 项目说明（构建/部署/配置/工具清单）
├── .gitignore
├── build_apk.sh              # 桌面 App 构建（aapt→javac→dx→zipalign→apksigner）
├── build_md3_release.sh      # 音乐 App 构建（flutter build apk --release --flavor tv）
├── marginhome/               # 桌面 + 助手（纯 Java，无 Gradle）
│   ├── ARCHITECTURE.md       # 模块职责表
│   ├── README.md             # 逐版本变更记录 v4→v24（很长，改东西前先查）
│   ├── src/com/margin/home/  # 全部 Java 源码（扁平包）
│   ├── res/  assets/  stubs/ prebuilt/
├── md3Music/                 # 音乐 App（Flutter，tv flavor）
├── magisk/service.sh         # 开机脚本：appops、自启、内存清理
├── tools/                    # 一次性脚本（patches / unpack / probes / media / misc），不参与构建
├── assets_src/ frames_src/   # 抠出来的原始素材
├── boot/ libs/               # boot 镜像与依赖
├── out/                      # 构建产物 margin-home.apk（约 26.6MB）
├── artifacts/                # margin-music-release.apk（约 31.8MB）
└── shots/                    # 开发截图（给用户看效果用）
```

## 2. 构建与部署

```powershell
# 桌面（约 3 分钟）
wsl -d Ubuntu bash /mnt/c/Users/cuicanmx/Documents/deepseek-harness/default-workspace/xiaodu/build_apk.sh

# 音乐（约 4 分钟，首次可能因 WSL 内存不足失败，清 daemon 重试）
wsl -d Ubuntu bash /mnt/c/Users/cuicanmx/Documents/deepseek-harness/default-workspace/xiaodu/build_md3_release.sh

# 安装
& $adb install -r ...\xiaodu\out\margin-home.apk
& $adb install -r ...\xiaodu\artifacts\margin-music-release.apk
```

**注意**：`build_apk.sh` 会 `rm -rf out/`，构建失败后目录可能为空；`md3` 构建偶尔报
`Cannot allocate memory`，处理方式是 `pkill -f GradleDaemon` 后重试。

## 3. 源码地图（marginhome，按重要度）

| 文件 | 职责 |
|---|---|
| `MainActivity` | 首页：时钟、问候、天气卡、足迹、Quick、播放条、"问小布"药丸、待机变暗、卡片接收 |
| `Assistant` | 对话主循环：录音→ASR→DeepSeek（function calling）→TTS；**24 个工具**；历史 8 条/120s |
| `WakePanel` | 小布全屏语音页：光晕 + 煤球姿态 + 状态胶囊 + 底部气泡 + 波形 |
| `SpacePanel` | 小布空间：建议/待办/正在听/记忆/快捷 |
| `CardPanel` | **百变卡片**：渲染模型给的 JSON（hero/kv/list/text/bars/chips/actions） |
| `FloatingAssistant` | 悬浮窗面板（任意 App 上弹出，需 SYSTEM_ALERT_WINDOW） |
| `WakeService` | 常驻前台服务：sherpa-onnx KWS、麦克风交接、睡前定时、测试钩子 |
| `Weather` | 和风(JWT/Key) → 中国天气网 → Open-Meteo 三级回退；`roundTemp` 统一取整 |
| `QWeatherJwt` + `Ed25519` | 自实现 Ed25519（RFC 8032），给和风签 JWT，Token 缓存 10 分钟 |
| `CityIndex` | 本地城市库（和风官方 CSV，3577 城，中英双语），离线搜索 |
| `ConfigServer` | 扫码配置 HTTP 服务（页面 + JWT + 待机 + 豆包 + DeepSeek） |
| `ApiConfig` | 所有 Key 的统一读取（`margin_api` prefs，留空回退内置默认） |
| `Ledger` | 本地记账（最多 500 笔） |
| `PowerSchedule` + `ScheduleReceiver` | 定时熄屏/亮屏（`input keyevent 223/224`） |
| `Reminders` `Briefing` `Prefs` `UsageTracker` `Suggestions` | 提醒、播报、偏好蒸馏、足迹、主动建议 |
| `NavService` | 无障碍服务：返回/主页/最近任务（**别删**） |
| `MediaListener` | 通知监听，读正在播放 |
| `AuroraView` `GlowView` `HaloView` `WaveBarsView` `EqualizerView` `WeatherIconView` `FootprintView` `TempBarView` | 自绘控件 |

## 4. 关键设计约束（别踩）

1. **Java 7 语法**（`-source 7`）：不能 lambda、不能 try-with-resources、匿名内部类变量要 `final`
2. **无第三方库**（除 sherpa-onnx 的 stub 与 prebuilt classes2.dex），新依赖要自己 dex 进去，尽量别加
3. **KWS 门控**：`WakeService` 里 `rms < 300` 持续 1s 就跳过解码。房间吵时会持续解码（CPU 高属正常）；
   支持自动优选 int8 模型（把 `encoder/decoder/joiner.int8.onnx` 放进 `assets/kws/` 即生效）
4. **待机变暗**：默认 5 分钟、40% 黑；面板/空间/卡片打开、音乐播放中、App 不在前台时不变暗；扫码页可改（0=关）
5. **路由**：ConfigServer 的 `path` 带 query，必须用 `route`（去掉 `?` 后）做等值判断——之前全踩过这个坑
6. **动画性能**：首页不要常驻动画（每次 invalidate 会整窗重绘），新动画要限帧 + 只在可见时跑
7. **临时改动**：改完记得跑 `tools/probes/` 下的脚本验证；不要留半成品开关

## 5. 配置（扫码页）

入口：长按天气卡或城市名 → 二维码 → 手机连同一 Wi-Fi 打开 `http://<设备IP>:8080/`

| 区块 | 字段 | 存哪 |
|---|---|---|
| 和风天气 | `key` `host` | `margin_api`: qw_key / qw_host |
| 和风 JWT | `iss` `sub` `kid` `私钥 PEM`（可点按钮一键生成密钥对） | qw_jwt_iss/sub/kid/key |
| 待机变暗 | `sec`（0=关） | `margin_home`: dim_after_sec |
| 豆包（语音） | `key` `voice` `asr 资源 ID` | db_key / db_voice / db_tts_res / db_asr_res |
| DeepSeek | `key` `base` | ds_key / ds_base |

**当前状态**：用户已配好和风 JWT（iss=Q16D8303CF、sub=27KW7TNAKQ、kid=C75DWG3E36、
host=k66pg37n84.re.qweatherapi.com），PC 侧验签 + 请求已确认 **200**；豆包/DeepSeek 用内置默认值。
**和风 JWT 必须同时填 API Host**，否则 401 退回中国天气网。

## 6. 测试钩子

```bash
# 悬浮面板 + 一轮对话（模拟唤醒）
adb shell am broadcast -a com.margin.home.TEST_FLOAT -p com.margin.home

# 文本注入一轮对话
adb shell am startservice -a com.margin.home.TEST_CHAT -n com.margin.home/.WakeService --es text '今天天气怎么样'

# 渲染固定卡片（base64，避免 shell 引号问题）
adb shell am broadcast -a com.margin.home.TEST_CARD -p com.margin.home --es json_b64 <base64>

# 小布空间 / 定时开关机 / 视频探针
adb shell am broadcast -a com.margin.home.OPEN_SPACE -p com.margin.home
adb shell am broadcast -a com.margin.home.TEST_SCHED -p com.margin.home --es off 23:00 --es on 07:00
```

音乐 App 的 Provider（桌面用它点歌）：
```
content://com.md3music.md3music.tv.skill/play?q=晴天
content://com.md3music.md3music.tv.skill/control?action=pause|next|prev|play|volume
content://com.md3music.md3music.tv.nowplaying/now
```

## 7. 助手能力清单（24 个工具）

音乐：`music_search` `music_play` `music_control`
天气：`get_weather` `get_forecast`
系统：`get_time` `set_volume` `system_nav` `open_app`
提醒：`set_reminder` `list_reminders` `cancel_reminders`
备忘：`memo_add` `memo_list` `memo_clear`
播报：`set_briefing` `cancel_briefing`
卡片/空间：`show_card` `open_space` `get_suggestions`
记账：`ledger_add` `ledger_summary`
睡前：`sleep_timer`
定时开关机：`set_power_schedule`

## 8. 当前状态与待办

**已稳定**：桌面、唤醒、对话、点歌、天气（和风 JWT）、小布空间、百变卡片、记账、定时开关机、
待机变暗、扫码配置、城市搜索（中文+拼音，3577 城）、定时熄屏/亮屏。

**已知限制 / 可继续做**：
1. App 内「点城市名」弹窗仍是 23 个城市的短列表，可以换成 `CityIndex` 全量搜索（加输入框）
2. 唤醒模型想换 int8（约 4MB）但 GitHub/HF 在当前网络都下不动；代码已支持自动优选
3. 房间很吵时 KWS 持续解码，CPU 会到 60–80%（安静时约 12%）
4. 首次点歌冷启动 5–10 秒（音乐 App 闲置 30 分钟自动退出省内存的代价）
5. 卡片块可再加 `image`、`progress ring` 等；`layout: split` 还没实现

## 9. 交付习惯（用户偏好）

- **每一步都要能看见**：改完构建 → 装机 → 截图 → 贴图说明
- 用户关心**颜值**（学 ColorOS：凝光/流体/柔性反馈）和**资源占用**，但明确说过"先做对再优化"
- 中文回复，简洁、给结论、给证据（日志/截图/命令输出）
- 大改动前先说方案；小改动直接做
- 破坏性操作（删文件/改系统设置）要说明清楚再动
- 设备上装了 `com.local.camwake`（第三方亮屏 App），会抢前台，测试时可能干扰

## 10. 常用排查命令

```bash
adb shell dumpsys activity activities | grep mResumedActivity
adb shell dumpsys power | grep mWakefulness=
adb logcat -d | grep -E "Assistant|WakeService|QWeatherJwt|FATAL"
adb shell su -c 'cat /data/data/com.margin.home/shared_prefs/margin_api.xml'
adb shell top -H -b -n 1 | grep <pid>        # 注意：这个 % 不准，用 tools/probes/thread_cpu.sh
```

## 11. 最近修复（v25）

- 面板要等 TTS 播完才收（`CloudTts.isBusy()`），不要再改成固定延时
- 长对话：历史 24 条 / 7000 字 / 30 分钟 TTL；`max_tokens` 500；看门狗 70s
- 调试长播报：`am broadcast -a com.margin.home.TEST_SPEAK -p com.margin.home --es text '...'`
