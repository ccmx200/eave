# 檐下 EAVE · 控制中心续作提示词

> 供接手的 AI 使用。上下文已耗尽，下面是必须知道的。

---

## 0. 项目一句话

一台 **小度 2S 智能屏**（`XD-SDD08-2106`，MT8167s / Android 8.1 / **API 27** / armeabi-v7a / 1280×800 / **density=1.3375（214dpi）** / 已 root+Magisk）被改造成桌面「檐下 EAVE」（`com.margin.home`）+ 语音助手「小布」+ 魔改音乐 App（`com.md3music.md3music.tv`，Flutter tv flavor，名字「檐下音乐」）。

- 仓库：`C:\Users\cuicanmx\Documents\deepseek-harness\default-workspace\xiaodu`
- adb：`C:\Users\cuicanmx\.dsh\profiles\desktop\node_modules\dsh-phone-mirror\tools\platform-tools\adb.exe`
- 设备序列号：`MSKX20241013S2106R99`（每次都加 `-s MSKX20241013S2106R99`）
- **注意**：dp 换算按 1.3375 算；1280 宽里 30dp=40px，右侧基准线是 **1240px**。

## 1. 构建 / 装机 / 验证（每次改完必跑）

```powershell
# 构建（WSL，约 40 秒）
wsl -d Ubuntu bash /mnt/c/Users/cuicanmx/Documents/deepseek-harness/default-workspace/xiaodu/build_apk.sh
# 装机
& $adb -s MSKX20241013S2106R99 install -r "...\xiaodu\out\margin-home.apk"
& $adb -s MSKX20241013S2106R99 shell "am force-stop com.margin.home"
& $adb -s MSKX20241013S2106R99 shell "am start -n com.margin.home/.MainActivity"
# 打开控制中心（顶部下滑 120px+）
& $adb -s MSKX20241013S2106R99 shell "input swipe 640 8 640 420 300"
# 截图
& $adb -s MSKX20241013S2106R99 shell screencap -p /sdcard/x.png
& $adb -s MSKX20241013S2106R99 pull /sdcard/x.png "...\xiaodu\shots\x.png"
```

**重要**：装完机 10 秒内服务进程在重启，下滑没反应——**等 15 秒再测**。

## 2. 控制中心（v8，2026-11-23 08:20 优化）

文件：
- `ControlService.java` — 前台服务：顶部 **18dp** 透明热区 + `TYPE_APPLICATION_OVERLAY` 浮层；显示面板、音量 HUD、截屏模糊
- `ControlCenter.java` — 面板本体（v8）
- `PillSlider.java` — 自定义滑条（竖向：数值在轨道上方、图标在轨道下方、白色小圆钮）

当前布局（1280×800，右沿对齐 1240）：
```
00:17  11月23日 星期一                     ⚙  ✕
┌──────────────────────────────┐  54%     0%
│ 封面 120  NOW PLAYING         │  ┃┃      ┃┃
│       歌名 / 歌手    ◀ ▶ ▶▶   │  ┃┃      ┃┃
│ 0:00 ────────────── 3:42     │  ☀       ♪
└──────────────────────────────┘
圆磁贴：夜间音量 / 自动续歌 / 待机变暗 / 小布
圆磁贴：音乐 / 设置 / 应用 / 关于
```
- 面板 `0xCEF5F6F7`、底部 24dp 圆角、左右 30dp 内边距；主色 `#0080FF`；卡片白 18dp 圆角；轨道 56dp 宽、右沿与 1240 对齐
- 媒体卡：封面 120dp，标题 24sp，进度条 + 时间；整卡可点打开音乐；无播放时封面显示 ♪ 占位
- **打开面板期间每秒刷新**：媒体进度平滑推进、歌名/封面/播放态、系统音量与亮度（硬件音量键会实时同步到右滑条）
- 眉标三态：播放中 `NOW PLAYING`(蓝) / 暂停 `已暂停`(灰) / 无曲 `檐下音乐`(灰)
- 模糊底：`su screencap` → 1/4 采样 → **复用同一个 RenderScript** `ScriptIntrinsicBlur(24)` → 底图；日志 `blur ok`
- 音量 HUD：轮询 1s，面板打开时**不弹** HUD（否则会叠在磁贴上）
- 「应用」「关于」磁贴会拉起 MainActivity 的对应功能；「小布」磁贴调用 `Assistant.start`

已知小问题（可继续优化）：
- 音乐 App 冷启动时点播放，Skill Provider 可能阻塞 ~15-20s；播放键不再乐观翻转，点按先给回弹动画，状态等真实数据回来再更新
- 面板打开期间每秒查一次 NowPlaying Provider（本地 Provider，开销很小）；如果要更省可降到 2s
- 面板底部的 66px 留白是刻意的悬浮感；如果用户不喜欢可以让面板铺到底

## 3. 关于「ControlService 每 60 秒被系统重启」——**是误判**

本轮查证：`logcat -b events` 里 `Scheduling restart of crashed service com.margin.home/.ControlService`
**全部与装机时的 `am force-stop com.margin.home` 同一秒出现**（`am_kill` reason = `stop com.margin.home`），
是 force-stop 的日志，不是系统主动杀。

实测：连续监控 pid 2.5 分钟（00:22:39–00:24:57）pid 恒定 3632，ControlService 一直是 foreground；
00:32 装机后 pid 12136 一直存活，**跨夜 7.5 小时到 08:03 仍是同一个进程**（pid 13374），
期间还经历了多次面板开关、音乐播放。**服务是稳定的，不需要守护进程**。
（已补了 `onDestroy` 里 removeCallbacks + 移除 HUD 窗口，避免真销毁时泄漏。）

## 4. 用户审美偏好（别违背）

- 要 **ColorOS / COUI** 风格：克制圆角（面板底 24、卡片 18）、圆形磁贴、浅色玻璃、单一蓝色强调
- **不要**顶部小条、不要 100% 胶囊化、不要彩色 emoji 图标（用 `◀◀ ❚❚ ▶▶ ☾ ∞ ◐ ◉` 这类单色字形）
- 喜欢"和手机一样"：时间日期在顶、媒体卡 + 竖滑条并排、圆形功能多
- 参考：vivo OriginOS 风格控制中心（浅色 + 模糊 + 圆磁贴）
- COUI 令牌：surface `#F0F1F2`、primary `#0080FF`、文字 `#E6000000`/`#8A000000`

## 5. 硬约束

1. **Java 7 语法**，无第三方库（只有 sherpa-onnx 的 stub），不能用 Compose
2. API 27：没有 RuntimeShader 实时模糊、squircle 会退化成普通圆角
3. 不要动 `com.android.systemui`（这台机的 SystemUI 是 DuerShow 的，删了没状态栏）
4. 不要动 `NavService`（无障碍返回/主页/最近任务）
5. 改完必须**截图验证**再回复用户，用户不接受"只改代码"

## 6. 本轮顺带修的其他问题（2026-11-23 00:35）

- `MainActivity.java` 有一段代码被错误缩进到「足迹卡长按」监听里：`startMemoryJanitor()` 从未在启动时执行、
  `reminder/space/briefing` 冷启动 Intent 全丢。已挪回 `onCreate`（`handleLaunchExtras`）。
- `MainActivity.isForeground` 只在 onResume 置 true、从不置 false → 在别的 App 里唤醒会把用户拉回桌面。已修。
- 设置广播接收器 `settingsReceiver` 从未注销 → Activity 泄漏。已注销。
- 主界面 1Hz ticker 每秒重设 date/topdate/footer/greeting 会反复 requestLayout。改成只在变化时 setText，
  greeting/suggestion 降频；问候语在 onResume 立即刷新（否则开机 30 秒内显示错）。
- 封面全尺寸解码 → 现在 decode inSampleSize=2 + 缩到 ≤320px。
- 应用抽屉每次打开都重查 PackageManager + 重解所有图标 → 改为只加载一次。
- `Assistant.start()` 在唤醒链路里同步查音乐 Provider（可能阻塞数秒）→ 移到后台线程。
- `WakeService` KWS 循环异常退出后服务活着但「聋」→ onStartCommand 里 `if (!running) start()`，
  AudioRecord 重建失败时不再 NPE。
- 主页右上角 6 个图标挤成一排、日期被压 → 去掉「设置/关于」（Quick 卡里已有），只留
  返回/主页/小布空间/应用 4 个；日期右移；热区 22dp→18dp 给问候语留出空隙。
- 主页底部媒体条右侧文字被「问小布」气泡压住 → 媒体卡 paddingRight 180dp 预留气泡位置。

## 6.5 第二轮优化（2026-11-23 08:20）

- **控制中心实时化**：打开期间 1s 刷新媒体进度/歌名/封面/播放态，进度用本地时间外推，视觉上连续；
  硬件音量键、其他应用改音量/亮度会实时同步到右侧两条滑条；新增「已暂停 / 檐下音乐」眉标状态和无曲文案。
- **RenderScript 复用**：截屏模糊原来每次 `create/destroy`，会批量催生 native 线程池；改为服务内复用一个实例，
  `onDestroy` 再销毁。连续开 3 次面板线程数不再增长。`su screencap` 子进程加了 4s 超时，卡住就 destroy。
- **Aurora 背景降耗**：动画从 1fps 降到 0.5fps；待机变暗（ambient scrim）或 Activity 不可见（onPause）时
  直接暂停动画并停掉 1Hz ticker，亮屏/退出变暗后恢复。RenderThread 占用从 ~4.6% 降到 ~2.8%（单核百分比）。
- **KWS 日志减噪**：麦克风电平日志从每秒一条改成 30 秒一条。
- **实测空闲 CPU**（08:13，音乐暂停、面板关闭，单核百分比）：
  `wake-kws 17.8% + RenderThread 2.8% + main 2.7% ≈ 23.7%`。也就是说现在**主要开销是常开唤醒词的音频/模型**，
  UI 侧已经很轻。要再降只能动唤醒策略（例如插电才开、夜间降频），不建议随手改。
- 顺带验证：开机后 `MainActivity.onResume` 立即刷新问候语，早上正确显示「早上好」。

## 6.6 WebView 版控制中心（**已停用**）

> 2026-11-23 14:55：用户反馈 WebView 版太卡（首次 attach 约 1.3s 主线程卡顿、常驻多 ~70MB），
> 已设置 `ControlService.WEB_PANEL_ENABLED = false`，默认回到原生版。
> 下面的代码/资产仍保留，以后想再试只需把常量改回 true；长按齿轮切 Web 的入口已移除。

设备 WebView 是 **Chromium 85**（`com.android.webview 85.0.4183.99`），支持 CSS 变量 / flex / grid /
过渡动画 / SVG / data-URI，够做一版真正的 Web 渲染面板。

### 结构
- `ControlPanel.java` — 原生版和 Web 版共用的抽象基类（`show/hide/setBackdrop/setOnHide`）。
- `ControlCenter.java` — 原原生面板，改为 `extends ControlPanel`，保留可回退。
- `WebControlCenter.java` — 新版：透明 `WebView` + 下方原生模糊背板；JS 桥 `Eave`。
- `assets/cc/index.html` / `cc.css` / `cc.js` — 面板本体（HTML + CSS + 原生 JS，无第三方库、无网络资源）。
- `ControlService.java` — 选项：`Settings.getString("cc.engine", "web")`；默认 `web`。

### 交互
- 默认打开是 **Web 版**；**长按右上角齿轮** 可在「Web 版 ↔ 原生版」之间切换（重开生效，弹 Toast）。
- JS → Java：`Eave.ready/closed/close/setVolume/setBrightness/music/toggle/open/log`
- Java → JS：`CC.update(stateJson)` / `CC.show()` / `CC.hide()`
- 媒体：封面由 Java 下载 → 240px JPEG → base64 data URI，只在切歌时推一次；进度在 JS 里按本地时间外推。
- 滑条：CSS 轨道 + 指针事件，拖动时只把值发给 Java（音量走 AudioManager，亮度走 Settings+反射）；
  硬件音量键 / 系统改亮度会通过 1s 状态推送同步回来。
- 磁贴：`nightVol / autoQueue / dim / assistant / music / settings / apps / about`，
  前三项写 Settings，后几项拉起对应 Activity / Assistant。

### 性能 / 资源（实测）
- 截屏从 PNG 改 **原始帧**（`screencap` 不带 `-p`）：1.24s → **0.43s**；直接按 1/4 采样解成 320×200，省一次全图解码。
- RenderScript 在服务启动时预热（`rs warmed`），首次开面板不再等 create。
- 手指碰到顶部热区（ACTION_DOWN）就预建 WebView 并开始加载，等滑下来时页面通常已 ready。
- 面板对象缓存复用（WebView 只创建一次），连续开关不再重新加载；关闭 5 分钟后自动 `destroy` 回收。
- 实测：第二次打开约 **0.7s 可见**；关闭后 PSS ≈ 197MB（原生版约 120MB，其中 WebView 常驻约 70MB），
  5 分钟不打开会回收；`MemAvailable` 仍有约 440MB。
- **已知问题**：服务启动后第一次打开有约 1.3s 主线程卡顿（WebView 首次 attach 的 Chromium 初始化），
  之后正常；如果在意可以把 WebView 在服务启动后常驻/预热到窗口，但会一直占内存。

### 回退
`ControlService.WEB_PANEL_ENABLED = false`（当前就是 false），默认永远走原生版。

## 6.7 原生版回归 + 外观微调（2026-11-23 14:55）

- **WebView 版停用**：`WEB_PANEL_ENABLED=false`，不再建 WebView、不再预热、不再占内存；
  原生控制中心 PSS 回到 ~116MB（Web 版曾 ~197MB）。
- **滑条去圆点**：竖向滑条不再画白色圆钮，填充边缘即位置指示。
- **v15 控制中心（2026-11-23 15:30 最终版）**：
  - 媒体卡拉回 **长版**（约 938px 宽），右侧只剩 **184dp 的两条滑条区**（84+16+84），
    两条紧贴面板右缘（右沿 1240），不再有大片空白；
  - 两条滑条 84dp 宽、**24dp 圆角**，百分比在轨道上部，**矢量太阳/喇叭图标直接画在轨道底部**；
  - **两条填充都是白色**（图标/百分比在白色填充上自动变深灰）；
  - 8 个磁贴是横向长方形按钮（212×64，图标+文字都在里面），开启白底（1px 细边），关闭浅灰；
  - 播放键白底 + 蓝色图标 + 轻投影；顶部设置/关闭 48×40 圆角矩形。
- **待机变暗按钮修复**：原来面板初始状态读的是 `margin_settings` 里的 `dim_after_sec`，
  但点击写入的是 `margin_home`，所以永远显示“开”、点完再开面板又变回开，像按钮不可用。
  现在读写统一用 `margin_home`，状态能持久；切换时弹 Toast（“待机 5 分钟后自动变暗 / 已关闭待机变暗”）。
- **蓝色英文统一字体**：主页 `Footprint / Weather / Quick / Applications / Now` 和
  控制中心的 `Now playing` 全部是同一套 **系统 serif 斜体**。
- **主页斜体保留**：问候语、`Now`、`Applications` 都还在。
- **卡片阴影**：根布局 / 主 LinearLayout / `bottom_row` 设 `clipChildren=false`、`clipToPadding=false`；
  控制中心 `sheet` / `hero` 放开裁剪，媒体卡 `setElevation(6dp)`。
- 原生已有能力保留：1s 媒体/音量/亮度同步、原始帧截屏（0.43s）、RenderScript 预热、模糊背板复用。
- 测试后已把设备所有音频流音量置 0 并暂停音乐（用户要求静音）。

- **v16 系统问题修复（2026-11-23 23:5x）**：
  - **导航键“未就绪”**：实机 `enabled_accessibility_services` 被清空/服务连接 DEAD。
    现在 `MainActivity` 启动时由 `NavService.ensureEnabled()` 用 root 把服务写回设置，
    并在 nav_back/nav_home 里加 root shell 兜底（`input keyevent BACK/HOME`），失败才提示；
    `nav_home` 还会先收起应用抽屉/空间页。**重启后无障碍服务已重新绑定，实测 nav back 可关抽屉。**
    注意：覆盖安装 APK 后系统会再次把 NavService 置为 DEAD；`ensureEnabled` 只写回设置，
    真正重绑要等下次重启，期间 root shell 兜底已实测可用（nav home 关抽屉、nav back 关抽屉均通过）。
  - **关掉待机变暗仍变暗**：系统 `screen_off_timeout=30s`；已给 MainActivity 加
    `FLAG_KEEP_SCREEN_ON`，屏幕不会因系统超时变暗；待机变暗只由应用遮罩控制。
    控制中心关掉开关时立即 `exitAmbient()` 并重排计时；新增 `ACTION_SCREEN_ON` 接收器，
    任何来源点亮屏幕（含 CamWake 唤醒）都会退出遮罩，避免“亮了但很暗”。
    实测：把 dim 临时设 10s，36s 后出现 40% 黑遮罩；在控制中心关掉后约 2s 恢复正常亮度；
    熄屏 3s 再点亮，遮罩也会自动退出。
  - **音量一会儿自动降到 19**：根因是“夜间自动音量”功能当时是开着的，22:30–06:30 窗口
    用 `level 3 / 16` 把音量设为 **19%**（不是随机 bug）。已通过控制中心关闭“夜间音量”，
    音量恢复到 32%，并把 `music.nightvol=false` 持久化。
    代码新增保护：当前音量为 0 时不再记录/应用夜间音量（避免把用户静音打破），
    关闭开关后立即触发一次 tick，不用等 2 分钟。
  - **与 CamWake 联动**：CamWake 唤醒屏幕不注入触摸，原来会留着主页黑遮罩。
    现在主页监听 `ACTION_SCREEN_ON` 并退出遮罩（实测熄屏→点亮后主页恢复亮屏）。
  - 当前设备状态：亮度 **128**、自动亮度关、`stay_on_while_plugged_in=7`、音频流全部 0、
    待机变暗关、夜间音量关；CamWake v1.3.3 已装但保持 PAUSE。

- **v17 语音/音乐/唤醒（2026-11-24 00:4x）**：
  - **“暂停”只说不做**：DeepSeek 偶尔不调工具、直接说“已暂停”。现在 `Assistant.localFastAction()`
    对短指令「暂停/继续/下一首/上一首/换一首」走本地直接执行，不等模型；同时所有 music_control
    都会清掉 `resumeAfter`，避免回答完把刚暂停的音乐又恢复。
  - **说话时被唤醒**：KWS 命中后先查 `Assistant.isBusy()/CloudTts.isBusy()/isSpeaking()`，
    助手思考/播报期间直接 ignore；`onWake()` 也二次拦截。
  - **“在呢”**：唤醒后先播一句「在呢」再收音。第一次用豆包 TTS 合成并缓存
    `files/ack_zaina.mp3`，之后本地 MediaPlayer 秒播；不再只有面板文字。
  - **DeepSeek 限定词**：system prompt 强制保留歌名/作品名/剧名/歌手/版本；
    `Prefs.promptBlock` 改成软参考，明确“不要每句叫小明、不要用‘根据你的偏好’开头、不要主动复述偏好”。
  - **点歌/切歌逻辑**：
    - 具体歌/版本：search → 选 hash → **count=1**，不再把 6 个同名翻唱塞进队列；
    - 歌手/风格/随便放：count 4–6；
    - provider 的 next 在队列空时返回 ok 但不动，现在 1.6s 没换歌就 fallback 到
      `control?cmd=play`（每日推荐），实测能真正切歌。
  - **KWS 灵敏度/多核**：keywords 增加「小布」短词；threshold 0.25→**0.20**，
    score 1.0→1.15，maxActivePaths 4→6，trailingBlanks 2→1，
    噪声门 300/1.8→240/1.45；KWS `setNumThreads(3)`（MT8167 四核）。
    用 TTS 生成的「小布小布」WAV 喂给 `TEST_FILE`，约 0.6s 检出「小布」。
  - **ASR**：唤醒/KWS 是本地多核；整句语音识别仍是豆包 SeedASR 云端，
    APK 没有离线 ASR 模型；没有伪装成本地。需要完全本地要另加离线模型（体积较大）。
  - 设备仍保持全静音；测语音前需把媒体音量调上来。

  - **天气默认城市修复（2026-11-24 01:07）**：Assistant 里 `new Weather()` 一直用默认的本溪
    （101070501 / 41.294 / 123.765），从未同步首页保存的城市。现在 `syncWeatherCity()`
    从 `margin_home` 读取 `city_name/city_code/city_lat/city_lon`，并注入 QWeather key/host；
    实测“今天天气”→ 昌吉，“上海天气”→ 上海，“乌鲁木齐天气”→ 乌鲁木齐（geocode）。
  - 能力方向文档：`xiaodu/ASSISTANT-ROADMAP.md`（语音本地化、工具可靠路由、天气生活化、
    音乐队列、自动化、主动智能六方向 + 优先级）。

- **v18 / EAVE 3.1（2026-11-24 01:2x，新版本）**：
  - Manifest `versionCode 3 / versionName 3.1`，页脚/关于页 3.1；APK 在 `xiaodu/dist/margin-home-3.1.apk`。
  - **天气生活化**：`Weather.detailSummary()` 返回体感/湿度/风/降水/空气质量 AQI/紫外线/
    日出日落/能见度；`weatherAdviceReply()` 本地直接回答带伞/穿衣/跑步/空气/紫外线，
    不再让模型编。实测：明天昌吉小雨 0.7mm→建议带伞；AQI 127 轻度污染。
  - **更好玩**：随机唤醒语「在呢/哎，来啦/我在呢」并缓存；本地夸夸、学猫叫/狗叫、
    抛硬币、今天吃什么、猜拳（多轮判胜负）、晚安/早安/我回来了、今日运势；
    冷笑话/脑筋急转弯/成语接龙/背诗交给 DeepSeek，prompt 已加玩法规则。
  - **本地意图路由**：天气/时间/音量(0–15)/回桌面(ROM 不响应 HOME，改显式 am start)/
    打开应用/音乐暂停切歌/小游戏全部本地直接执行；DeepSeek 只处理复杂对话。
  - 重启后无障碍若再次 DEAD，nav_home/nav 兜底均改为显式拉起檐下，不再依赖 KEYCODE_HOME。
  - 设备当前：媒体音量 0、亮度 20/自动亮度关、CamWake PAUSE；无 FATAL。
  - 发布说明：`xiaodu/RELEASE-3.1.md`。

### 唤醒模型
- 用的是 **Zipformer2 流式 KWS 模型**（assets/kws/encoder.onnx 内部字符串为
  `zipformer2r` / `streaming zipformer2r`），通过 **sherpa-onnx** 推理，关键词
  `x iǎo b ù @小布` 和 `x iǎo b ù x iǎo b ù @小布小布`；v17 起 KWS 用 3 线程。
- `https://pkufool.github.io/zipformer/` 是小米新一代 Kaldi 团队（pkufool / k2-fsa）的 Zipformer 项目文档与模型入口，
  技术体系一致；但 App 运行时**不依赖这个网页**，模型是随 APK 打包的本地 ONNX 文件。
  仓库里没有记录具体 checkpoint 的下载 URL；从大小看是 3.3M 左右的流式 KWS 模型。
  要更新模型，直接替换 `assets/kws/` 下的 encoder/decoder/joiner/tokens/keywords 即可。



## 7. 其他已完成（别重复做）

- 品牌改名 檐下 / EAVE（含音乐 App）、13 个预装应用已从 /system 删除（备份在 `xiaodu\boot\removed_system_apps\`）
- 夜间自动音量已修、自动续歌、一次点歌 8 首
- 桌面卡片开关/排序（扫码页控制台 `http://<设备IP>:8080/settings`，只在扫码面板打开时启动）
- 面板入场 300ms `PathInterpolator(0.22,0.61,0.36,1)`，磁贴按下 0.92 回弹

## 8. 建议的下一步

1. 热区 18dp 仍会吃掉别的 App 顶部 24px 触摸，可考虑只在桌面/音乐 App 上启用
2. KWS 常开时 audio HAL 约占 1/3 个核（`android.hardware.audio@2.0-service-mediatek`），
   如果在意功耗，可研究只在前台或插电时开唤醒
3. 面板打开时 1s 查一次 NowPlaying，如果以后觉得费电可以降到 2s，或用 ContentObserver
4. 控制中心可以加「上滑关闭」手势（目前只能点空白 / ✕ 收起）
5. 如果用户想要更"手机"的感觉，可以把面板铺到屏幕底部（现在是离底 66px 的悬浮面板）
