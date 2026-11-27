# 檐下 · MARGIN 面板 v4（浅色）

参考 [jiuyang5354/bilibili-margin](https://github.com/jiuyang5354/bilibili-margin) 的浅色主题与动效语言，
为 XD-SDD08-2106（小度 2S / MT8167s / Android 8.1 / 1280×800）做的展示型面板。

## v5 音乐播放页（对齐 ColorOS 17）

参考 ColorOS 17 的媒体体验：自适应取色（adaptive color sync）、进度条流光、
随节奏脉动的光晕、磨砂玻璃、流体波纹。

| ColorOS 17 特性 | 本实现 |
|---|---|
| 自适应取色 | `PaletteUtil.dominant()` 从封面采样（偏向高饱和像素）→ 强调色，驱动波纹 / 光晕 / 进度条 / 外圈描边 |
| 进度条流光 | SeekBar 上叠一颗 26dp 径向渐变光点，随进度移动 |
| 脉动光晕 | 封面背后 `GlowView` 径向渐变 + 1.6s 呼吸；封面 1.000↔1.012 微缩放；外圈描边 alpha 70↔230 |
| 磨砂背景 | 封面缩到 1/28 → 3×3 盒模糊 → 放大铺满，叠黑色渐变 scrim |
| 流体波纹 | `WaveView` 三层正弦水波，底部 300dp，振幅随播放状态变化 |
| 媒体控制 | 上一首 / 播放暂停 / 下一首；进度可拖动 seek |

入口：主面板底部 `Now` 条**点击**进入全屏播放页，**长按**切换播放/暂停。
设备上没有播放器时进入 **DEMO** 模式（内置渐层封面 + 模拟进度），方便验证效果。

## v4 新增（对齐截图的四个细节）

1. **顶部白色胶囊导航**：浮层叠在右上角（不占布局高度），四个自绘矢量图标——
   应用 / 相框 / 设置 / 关于，圆形按压态 `#E6F7FD`。
2. **年/月分段控件**：Footprint 卡右上，白色滑块 + `#F1EFEA` 轨道；
   年视图 26×7（近半年）、月视图 30×5（近一个月），切换时重新从左到右点亮。
3. **纸纹质感**：AuroraView 里叠了一张 160×160 的确定性噪点 Bitmap（BitmapShader REPEAT，
   透明度 2–5%），配合冷/暖两团 6–10% 光晕，接近参考的纸张底。
4. **数字滚动**：分钟跳变时时钟 `translateY 16dp + alpha .25 → 1`，260ms
   `PathInterpolator(.2,.8,.2,1)`，替代原来的纯淡入。



## 从参考项目提取的规格（这次逐项量过）

### 颜色（浅色 token）

| 用途 | 参考值 | 面板里的实现 |
|---|---|---|
| 画布 | `#f5f4f1` | 渐变 `#F9F8F5 → #F5F4F1 → #F1F0EC` |
| 卡片面 | `#ffffff` | 纯白 + 1px `#0F000000` 发丝 + elevation 阴影 |
| 主文字 | `#17181a` | 同值 |
| 次级 | `#5f6167` | `#5F6167` |
| 弱化 | `#66686d` | `#8E9096`（比参考再亮一点，补偿屏幕距离） |
| 分割线 | `rgb(23 24 26 / .09)` | `#0F000000` |
| chip | `rgb(23 24 26 / .05)` | 快捷行 `#F6F5F2`，按压 `#E6F7FD` |
| 强调 | `#00aeec` | 同值（热力图、媒体态、进度条） |

### 字体与排版

| 项 | 参考 | 面板 |
|---|---|---|
| 标题 | serif，`600 24px/1.1`，字距 `.03em` | MarginSerif-SC，时钟 96sp、指标值 34sp |
| 说明文字 | sans `12–14px`，行高 1.6–1.7 | MarginSans-SC `11–13sp` |
| 小标签 | mono / 大写 + `.04–.12em` 字距 | monospace + `.2em` 字距 |
| 弱文字字号 | `10–11px` | `10sp`（电视距离下比参考放大约 1.3 倍） |

### 动效（逐条对照）

| 参考动效 | 参数 | 面板实现 |
|---|---|---|
| `@keyframes rise` 入场 | `opacity 0→1`，`translateY(10px)→0`，`.5s cubic-bezier(.2,.8,.2,1)` | 时钟/指标行/底行分别延迟 0/110/190ms，500ms `PathInterpolator(.2,.8,.2,1)` |
| `fp-in` 足迹入场 | `.3s ease-out`，`translateY(-10px)` | 热力图 26 列从左到右逐列点亮，`1100ms Decelerate` |
| hover/press 过渡 | `transform .15–.3s var(--ease-spring)` | 卡片按下 `scale .985` 90ms，回弹 150ms |
| 数字切换 | `opacity .2s` | 分钟变化时时钟 `alpha .55 → 1`，320ms |
| 背景动效 | 动态照片/渐层 | 三团 6–10% 透明度的冷/暖光晕，38s 一个循环 |

## 复盘：参考项目做得不好的地方

1. **小字低对比**：10–12px `#5f6167` 铺在 `#f5f4f1` 上，1280 宽、两米外读不了。面板把弱文字提亮、字号乘 1.3。
2. **留白失衡**：FOOTPRINT 卡里大片空白、月份只标一半。面板 26 列铺满，方块等比。
3. **阴影/玻璃堆叠**：网页上 `blur(28px)` + 多层阴影成立，电视上会糊成一片。面板只用 elevation + 极淡发丝。
4. **网格不齐**：4 列卡片标题两行时高度不齐。面板固定 108dp 指标卡 + 三等分底行。
5. **动效抢注意力**：动态背景 + 高密度信息流，没有锚点。面板把动效压到入场 500ms 内结束，之后只剩极慢背景。

## 功能

- 天气：Open-Meteo 实时（本溪），温度/天气码/自绘线性图标，10 分钟刷新
- 媒体：MediaSession 标题/歌手/状态/进度，点卡片播放暂停
- 待机：2 分钟无操作自动变暗（轻点恢复），不再拉起相框
- 自启：Magisk 模块（DuerOS 拦第三方 BOOT_COMPLETED）
- 字体：参考仓库的 MarginSans/Serif SC 从 woff2 转 ttf 打包

## 构建 / 安装

```bash
wsl -d Ubuntu bash .../xiaodu/build_apk.sh
```

```powershell
adb install -r out/margin-home.apk
adb shell pm grant com.margin.home android.permission.READ_EXTERNAL_STORAGE
adb shell settings put secure enabled_notification_listeners com.margin.home/com.margin.home.MediaListener
```

## v6 首页 / 配置（2026-11）

### 足迹卡（真实数据）
- 数据源：系统 `UsageStatsManager` 的前台时长（≈亮屏时长），按本地午夜切分到天；
  全量扫 182 天每天最多一次，其余时间只增量扫最近 2 天。
- 授权：`appops set com.margin.home GET_USAGE_STATS allow`（已写进 magisk `service.sh`）。
  没授权时卡片显示「长按卡片开启使用情况权限」，不造假数据。
- 视图：年 = 26×7 热力图（今天描边呼吸），月 = 最近 30 天柱状图；
  上方三个数字：今天 / 近 7 天 / 连续使用天数。

### 天气卡
- 三级回退：**和风天气**（配置了 Key）→ **中国天气网**（有 city code）→ **Open-Meteo**（经纬度）。
- 显示：当前温度 / 天气 / 今日高低温 / 湿度 / 风力 / 空气质量 + 三天预报。
- 点城市名 → 城市列表；**长按城市名或天气卡 → 二维码配置**。

### 扫码配置（局域网后台）
- 长按打开后起一个 `8080..8085` 的极简 HTTP 服务，屏幕显示二维码（在线生成）与地址。
- 手机同一 Wi-Fi 扫码后：
  - `/` 首页：搜索框（任意城市名）+ 常用城市；
  - `/search?q=杭州`：先查内置常用城市，再用和风 GeoAPI（有 Key）或 Open-Meteo 地理编码兜底；
  - `/set?...`：切换城市立即生效；
  - `/settings`：**和风天气 API Key / Host** 配置（保存在本机 SharedPreferences，不上传）。
- 关闭浮层即停服务。

### 其它
- 右上角：问候语（按时段）+ 室外温度 + 语音状态（语音待命 / 正在对话）。
- 卡片入场：三卡 + 播放条依次上浮淡入；卡片圆角 24dp + 发丝描边。

## v7 语音技能（2026-11）

### 提醒 / 闹钟
- `set_reminder(text, minutes|at)`：AlarmManager `setExact(RTC_WAKEUP)`。
- 到点 → `ReminderReceiver` 拉起首页 → 全屏卡片（⏰ + 内容 + 「再睡 5 分钟」/「知道了」）+ TTS。
- `list_reminders` / `cancel_reminders(text|at)`：按内容或 `HH:mm` 匹配取消，都不传才全取消。
- 存储：`SharedPreferences margin_reminders`。

### 每日播报
- `set_briefing(at|hour+minute)` / `cancel_briefing`。
- `BriefingReceiver` 每次触发后重排下一天（API 19+ 的 setRepeating 不精确）。
- 内容：问候 + 当前天气/今日高低温 + 待响提醒 + 备忘条数 + 播报时间。
- 存储：`SharedPreferences margin_briefing`。

### 备忘 / 打开应用
- `memo_add` / `memo_list` / `memo_clear`（`margin_memo`）。
- `open_app(name)`：相框/设置/音乐走内置，其它按 label 匹配 launcher。

### 唤醒静音门控用 RMS
峰值判静音会被房间里的偶发咔哒声（peak 很高、能量很小）一直重置，导致 KWS 常驻 52% CPU。
改成 `rms < 300` 连续 5 块（≈1s）才跳过推理，实测首页 idle CPU 28% → 12%。

## v8 去掉相框（2026-11）

- 删除 `FrameActivity` / `FrameDream` / `Slideshow` 与 `activity_frame.xml`，
  相框入口（快捷行、顶部胶囊图标、语音 `open_app 相框`）一并移除；
  系统屏保设置也用 `settings delete secure screensaver_components` 清掉了。
- 待机改为「环境变暗」：2 分钟无操作盖一层 55% 黑（淡入 700ms），轻点任意处淡出恢复；
  小布唤醒时也会自动恢复亮度。
- 收益：少一个 Activity/服务，少了轮播位图（两张全屏图），实测 PSS 110MB → 104MB、可用内存 68MB → 94MB。

## v9 小布空间 + 主动建议（2026-11）

参考 OPPO AI / ColorOS 17 的 Living Flow 设计语言（凝光 / 流体动效 / 柔性反馈）。

### 小布空间（SpacePanel）
- 入口：顶栏 ✦ 图标、首页建议条、语音「打开小布空间」（`open_space` 工具，走 `com.margin.home.OPEN_SPACE` 广播）。
- 结构：今日（天气 hero + 建议）/ 待办（提醒+备忘，空态居中引导）/ 正在听 / 记忆（偏好 chip）/ 快捷（说一句、放首歌、看天气）。
- 视觉：半透明纸面 + AuroraView + 随建议主色变化的光晕；卡片 22–24dp 圆角、1px 发丝、白底；标题 serif 斜体、标签 mono 小字。
- 动效：卡片 55ms 错开、520ms Overshoot 上浮；页面 320ms 淡入上移。

### 主动建议（Suggestions）
- 规则驱动（不调模型）：雨/雪、极寒/高温、昼夜温差、空气质量、大风、深夜/上午兜底。
- 首页问候区下方显示一条建议 chip，点开进入小布空间；空间页展示 1–2 条，点击可播报。
- 语音：`get_suggestions` 返回当前建议文本。

## v10 悬浮小布（任意页面）+ 首页问小布（2026-11）

### 悬浮助手（FloatingAssistant）
- `SYSTEM_ALERT_WINDOW` + `TYPE_APPLICATION_OVERLAY` 全屏透明窗，复用 `WakePanel`；
- 首页在前台 → 用内置面板；在别的 App 上 → 弹悬浮窗，不把檐下拉到前台；
- 权限：`appops set com.margin.home SYSTEM_ALERT_WINDOW allow`（已加进 `magisk/service.sh` 开机执行）；
- 无权限时自动回退到「拉起首页 + 内置面板」。
- 调试：`am broadcast -a com.margin.home.TEST_FLOAT -p com.margin.home`。

### 首页「问小布」
- 右下角悬浮药丸：渐变光球 + 「问小布」，点击直接进入聆听。

### 修复
- `AssistantView` 缺 `(Context, AttributeSet)` 构造方法，XML 里使用时首页会 InflateException 循环崩溃 —— 已补。

## v11 光球 + 凝光玻璃（2026-11）

- 新增 `OrbView`：程序化彩色光球（底色 + 三团绕圈柔光 + 径向 alpha 边缘 + 外发光 + 底部反光 + 会眨的圆眼，3.2s 呼吸），
  替代原来的黑白序列帧形象，对齐 ColorOS 17 的小布新形象；面板和「问小布」药丸共用。
- 新增 `GlassFrameDrawable`：渐变描边（左上亮/右下淡）+ 顶部柔光，用于唤醒面板的玻璃卡。
- 首页天气卡加天空渐变叠层（随天气变色，颜色与空间页 hero 共用一套规则）。
- 「问小布」药丸：58dp、42dp 光球、10dp 投影、白→淡蓝渐变底。

## v12 全屏小布 + 官方光晕（2026-11）

- `WakePanel` 重写为**全屏语音页**：整屏柔光背景 + 中央光晕 + 煤球（380dp），顶部「小布 + 状态胶囊」，
  底部一颗圆角对话气泡（你说的话 / 回答 / 工具提示 / 聆听波形），无内容时气泡自动收起。
- 新增 `HaloView`：直接用从 ColorOS 助手 APK（`assets/os16/GlowButton-828.coz`，内含 540px 渐变 PNG）
  抠出来的渐变图做 BitmapShader，旋转 + 呼吸 + 径向蒙版柔边。
- 新增 `WaveBarsView`：五根圆角竖条相位错开的聆听波形，替代原来的三个小圆点。
- 煤球帧 200px → Lanczos 放大到 400px（assets/xiaobu），屏上缩小渲染更干净。

## v13 煤球形态（2026-11）

- 试过用 APK 里的 mp4 替换逐帧：那些 mp4 是「小欧」的抽象光带，不是小布，已回退。
- 煤球保留官方序列帧（400px），新增 4 种「形态」姿态：
  - idle：2.2s 轻浮
  - listening：前倾 -8dp、放大 1.03、0.9s 呼吸
  - thinking：1.5s 慢起伏
  - speaking：0.52s 快速点头
- 光晕用官方渐变图（`assets/os16/GlowButton-828.coz` 里的 540px PNG）。
- 修复：入场 alpha 动画被状态切换 cancel 导致煤球透明。

## v14 聆听波形接真实电平 + 歪头（2026-11）

- `Assistant` 每帧计算麦克风 RMS 并归一化到 0~1（`micLevel`），结束后归零。
- `WaveBarsView` 优先跟随真实电平（奇数条全幅、偶数条 0.72 倍），没有电平时退回匀速波浪。
- 煤球新增「歪头」：聆听 ±2.2°/2.6s，说话 ±1.2°/0.52s，其余无旋转。
- 修复：状态切换会 cancel 入场 alpha 动画，导致煤球透明 —— applyMood 里补 setAlpha(1f)。

## v15 解包结论（2026-11）

- 已解分区：`my_stock_a`(4.4G)、`my_product_a`(1.2G)、`my_preload_a`(1.6G)、`system_ext_a`(895M)、`odm_a`(1.68G)、`system_a`(1G)。
- 小布相关候选只有两个 APK：
  - `AssistantScreen.apk`：负一屏，无角色动画
  - `HeyTapSpeechAssist.apk`：号称 xiaobu，但 `xiaobu_idle.mp4` 是**白机器人**、`thinking_anim.mp4` 是彩色光带，都不是煤球
- 结论：**煤球的动态素材只存在于 OPPO AI 官网播放器里**（我们已抠 99 帧），ROM 里没有视频版；
  因此面板继续用序列帧（400px），视频方案仅保留 `VideoOrbView` 备用。

## v16 高清煤球 + 程序化动效（2026-11）

- 官网扒到 `xiaobu-mascot.png`（1200×1200），替换原来的 200px 序列帧和 560px 旧图。
- 动画改为**纯变换**（呼吸挤压 + 漂浮 + 歪头），GPU 合成，不再逐帧解码 → 60fps 顺滑：
  - idle：3.2s 呼吸 ±0.8%、2.2s 漂浮 5px
  - listening：0.9s 呼吸 ±2.2%、前倾 8px、±2.2° 歪头
  - thinking：2.2s 呼吸 ±1%、1.5s 慢浮
  - speaking：0.62s 呼吸 ±1.6%、0.52s 点头
- 「问小布」药丸里的小煤球也换成同一张高清图。
- 调试：`am broadcast -a com.margin.home.TEST_VIDEO` 可全屏播官网演示视频。

## v17 抓全官网帧序列 + 四种姿态（2026-11）

### 爬取结果
- CN 页 `oppo-ai`：`xiaobu-mascot.png`(1200²)、`xiaobu-scene2-*.png`（样机图）、`assistant-1440-720.mp4`
- 帧序列三档（各 99 帧，0..98）：
  - `xiaobu-pc-N.png` **1200×1200**（34MB 全量，已存 D:\oppo_x\xiaobu_frames_1200）
  - `xiaobu-pc-N.webp` 800²
  - `xiaobu-mo-N.webp` 550² / `xiaobu-pad-N.webp` 660²
- EN 页与 ColorOS 页无小布素材。

### 四种姿态（从 1200px 帧里挑）
| 状态 | 帧 | 姿态 |
|---|---|---|
| 待机 | f98 | 双手收拢、安静 |
| 聆听 | f20 | 双手前伸、探头 |
| 思考 | f40 | 双手摊开 |
| 说话 | f50 | 单手举起、挥手 |

资源导出为 600px、按 alpha 裁边（`xb_idle/listen/think/speak.png`），切状态时换图 + 180ms 淡入，
再叠加呼吸/漂浮/歪头（纯变换，60fps）。

## v18 入场 + 新技能（2026-11）

- 入场：小点长大（scale 0.18 → 1，560ms，Overshoot 1.15），每次唤醒只播一次，之后是静态姿态 + 呼吸/漂浮/歪头。
- 主界面：日期行改成「11月22日 星期日 · 多云 -0.3°」，天气就绪后自动补上。
- 新技能：
  - `get_forecast`：未来三天天气（Weather.dayMin/dayMax）
  - `sleep_timer(minutes)`：广播给 WakeService，定时后暂停音乐（默认 30 分钟）

## v19 百变卡片（DeepSeek 写 JSON）+ API 配置（2026-11）

### 卡片 DSL
- 工具 `show_card(json)`：模型把结构化结果写成 JSON，App 渲染成一张卡。
- 块：`hero`（大数字+标签）/ `kv`（键值）/ `list`（标题+副标题+右侧值）/ `text` / `actions`（按钮）。
- 渲染器 `CardPanel`：白卡 + 28dp 圆角 + 阴影，点空白关闭；未知块跳过，JSON 坏了退化成一句话。
- 动作白名单：`ask`（回给助手）/`speak`（直接念）/`close`。
- 限流：blocks ≤ 12、文字 ≤ 400、JSON ≤ 8000 字符。
- 调试：`am broadcast -a com.margin.home.TEST_CARD -p com.margin.home --es json_b64 <base64>`

### API 配置（扫码页 /settings）
- 和风天气：Key + Host（原有）
- **DeepSeek：Key + Base URL**（新增，`/save_ds`），存 `margin_api` prefs
- `Assistant.dsKey()/dsUrl()` 优先读配置，没填才用内置 Key

## v20 源码整理（2026-11）

- 删除未使用的类：`AnimMascotView` `AssistantView` `GlassFrameDrawable` `MascotView` `OrbView` `VideoOrbView` `EntranceView`（约 870 行）。
- 删除未使用资源：99 帧 `assets/xiaobu/`、调试用 `xb_demo.mp4`；APK 29.4MB → **26.5MB**。
- `WakePanel` 清掉入场视图残留（entrance/entranceActive），统一走缩放式入场。
- 一次性脚本（260+ 个）从根目录收进 `tools/{patches,media,unpack,probes,misc}`，根目录只剩 4 个构建脚本。
- 新增 `marginhome/ARCHITECTURE.md`：目录、模块职责、测试钩子。

## v21 本地记账（2026-11）

- 新增 `Ledger`：`margin_ledger` 存最近 500 笔（时间/金额/分类/备注），只在本地。
- 新工具：
  - `ledger_add(amount, category, note)` → 「已记 35 元（餐饮），本月共 1 笔、合计 35 元」
  - `ledger_summary()` → 自动生成并推送账单卡片（hero 总额 + bars 分类占比 + 最近三笔 + 「记一笔」按钮）
- 实测：35 块午饭 + 128 买衣服 → 163 元账单卡，分类条/最近记录都对。

## v21 记账 + 配置页修复（2026-11）

- `Ledger`：本地记账（最多 500 笔），`ledger_add` / `ledger_summary` 两个工具，
  汇总自动推卡片（hero 总额 + bars 分类 + 最近三笔 + 记一笔）。
- `ApiConfig`：豆包 Key / TTS 音色 / ASR 资源、DeepSeek Key / Base、和风 Key / Host 全部集中，
  扫码页三块表单对应 `/save_db`、`/save_ds`、`/save`。
- 修 `/settings` 被 `/set` 前缀抢占的 bug；修温度带小数（统一 `Weather.roundTemp`）。

## v22 性能修复 + 仓库整理（2026-11）

- 唤醒门限改自适应：`noiseFloor` 约 2 秒跟随环境，`gate = max(300, floor*1.8)`。
  客厅有持续噪声时 CPU 从 **87% → 20%**（wake-kws 线程实测）。
- 去掉首页常驻动画：天气图标不再无限动画、足迹热力图去掉呼吸、Aurora 改用硬件层。
  实测空闲重绘从 **23fps → 2fps**。
- 封面下载失败不再每秒重试（同 key 60 秒冷却）。
- 仓库整理：删掉 `re` `refproj` `extract` `syspatch` 等临时目录，清理音乐 App 的
  `build/` `.dart_tool/` `.gradle/`（2.5GB → 235MB），新增根 `README.md` 与 `.gitignore`。

## v23 待机变暗可控（2026-11）

- 面板/空间/卡片打开、音乐播放中、App 不在前台时**不变暗**（30 秒后再判一次）。
- 变暗浓度 55% → 40%，默认时长 2 分钟 → **5 分钟**。
- 扫码设置页新增「待机变暗」：秒数可改，0 = 关闭。
- 注意：Android 系统超时是 30 分钟且 stay_on，屏幕变暗只可能是这个特性。

## v24 和风 JWT + 页面生成密钥（2026-11）

- 纯 Java 实现 Ed25519（RFC 8032，BigInteger 曲线运算，无第三方依赖），用 OpenSSL 验签通过。
- 设置页新增「和风 JWT（推荐）」：iss / sub / kid / PEM 私钥，
  还有 **「生成一对 Ed25519 密钥」按钮** —— 生成后页面直接显示公钥（复制到和风控制台）和私钥（已存本机）。
- `Weather` 请求优先 `Authorization: Bearer <jwt>`，否则 `X-QW-Api-Key`。
- **修路由 bug**：`path` 里带着 `?query`，所有 `/save_*` 的 equals 匹配从来没生效过
  （所以之前改待机变暗自测没反应）。现在拆出 `route` 再匹配，10 条路由全部生效。

## v25 说完再收面板 + 长对话（2026-11）

- **面板不再半句话消失**：`say()` 改成等 `CloudTts.isBusy()` 变 false（最多 60s），
  `finish()` 再兜底等 5s；`MainActivity`/`FloatingAssistant` 收到 done 后也先等 TTS 结束再收。
  实测：TTS 播 8.4s / 12.8s，面板都在播完后约 1.1s 才隐藏。
- **长对话**：历史 8 条 → **24 条（12 轮）**，总字数上限 7000，会话 TTL 120s → **30 分钟**；
  `max_tokens` 300 → 500；看门狗 45s → 70s。
- 回答气泡最多 8 行、超出省略（语音仍整段念完），防止长文本把卡片撑出屏幕。
- 新增调试入口：`am broadcast -a com.margin.home.TEST_SPEAK -p com.margin.home [--es text 长文本]`
  用来验证「说完才收面板」。

## v26 长文本播报修复（2026-11）

**根因**：`CloudTts.escape()` 只转义了 `\\` 和 `"`，没有转义换行。模型输出多段文本（如背诵原文）时
带 `\n`，请求体不是合法 JSON → 合成返回 0 段 → `isBusy` 立刻为 false → 面板字刚出来就关闭。

修复：
- `escape()` 补全 `\n` `\r` `\t` 和控制字符（`\u00xx`）
- `say()` 同时等「TTS 结束」和「最短展示时间」（1.2s + 60ms/字，上限 25s）；TTS 失败也不会秒关
- 打字机按长度提速：>400 字 6ms/字、>150 字 12ms、否则 22ms
- System prompt 给「背诵/原文/讲长一点」开例外，不再被 60 字规则截住
- `max_tokens` 900、看门狗 100s
- 新增日志：`llm finish=stop chars=143`、TTS 空响应原文

实测：过秦论第一段 143 字 → 83 段音频 / 34.7 秒，播完 1.1 秒后收面板。

## v27 多首点歌 + 过程胶囊 + 打字动画（2026-11）

- **一次找多首**：`music_play` 新增 `count`（默认 6，最多 12）。Provider 透传 count，
  Dart 侧用 `playOnlinePlaylist()` 整批进播放列表，第一首开播、后面接「下一首」。
- **多关键词补足**：主查询不够数时自动换「原唱 / 经典 / 歌手名」再搜，按 hash 去重。
- **过程胶囊**：小布面板左上依次出现「思考中 → 调用 播放音乐 …」小胶囊，
  回弹滑入、最多 5 个，新一轮对话自动清空。
- **打字动画**：从逐字蹦改成按块揭示（长文 4 字/帧），新出现的字先染成紫色再回落。
- 注意：`CloudTts` 已是「按句边合成边播」，不要改回整段合成。

## v28 统一配置层 + 控制台（2026-11）

- 新增 `Settings.java`：所有可调项集中登记（卡片顺序、点歌数量、自动续歌、夜间音量…），
  写入后发 `SETTING_CHANGED` 广播，界面可即时响应。
- 扫码页升级为控制台（同一套配色，不分叉视觉）：和风 / 桌面卡片 / 音乐 / JWT / 待机变暗 / 豆包 / DeepSeek。
- 桌面卡片：开关 + ↑↓ 排序（`footprint,weather,quick,media,pill`），启动时按顺序重排，未启用的 GONE。
- 音乐：一次点歌首数（1-12）、后台自动续歌、夜间自动音量（时段 + 档位）。
- 自动续歌实现：原生把 `autoqueue` 透传 → Provider → Dart；
  队列剩 ≤2 首时按「同歌手 → 种子查询 → 轻音乐」补 6 首，`appendPlaylist` 不打断播放；暂停即停。
- 实测：`count=2` 点《钢琴曲》→ 放完后自动补进《爱的纪念》《小步舞曲钢琴》。
- 8080 服务仍只在扫码面板打开时启动，关闭即 stop。

## v29 卡片重排后间距丢失修复（2026-11）

- 现象：控制台调完卡片顺序后，三张卡贴在一起没有间隔。
- 原因：`ViewGroup.removeView()` 之后子 View 的 `LayoutParams` 会丢，
  重新 `addView(v, v.getLayoutParams())` 拿到 null → 用默认参数（无 margin/weight）。
- 修复：移除前先复制 `LayoutParams`（`new LinearLayout.LayoutParams(lp)`）存表，按顺序放回时用拷贝；
  配置里没列出的卡直接不再加回（GONE），不再"先加回再隐藏"。

## v30 控制中心 + 桌面 UI 刷新（2026-11）

- 新增 `ControlCenter`：从屏幕顶部下滑拉出的控制中心（ColorOS 风）
  - 音乐：标题/歌手 + 上一首、播放暂停、下一首（走 md3Music Provider）
  - 亮度：调当前窗口亮度（`Window.screenBrightness`）
  - 音量：媒体音量 0-15
  - 开关：夜间自动音量、后台自动续歌、待机变暗
  - 点遮罩关闭；带抓手和回弹动画
- 桌面：Quick 行加图标（播放/应用/设置/关于）、时钟 96→88sp、卡片渐变微调
- 品牌名：檐下 · EAVE（音乐 App 同步改名为「檐下音乐」）

## v31 音量自动变小排查（2026-11）

**现象**：放歌一段时间后音量自己变小。

**根因**（我们自己的代码）：
- `NightVolume` 每 2 分钟巡检，音量 > level 就压到 level；
- 本机音量范围是 **0–100**（MTK），代码按 **0–15** 写死，level=3 约等于几乎静音；
- 每轮都重新压，用户手调大又被压回去 → 体感"音量自己变小"。

**修复**：
- 只在**进入时段**时压一次，用户手动改过音量就停止干预；
- 时段结束恢复进入前的音量；
- 目标音量改成按最大值比例：`target = max * level / 16`（level 3 ≈ 19/100）；
- 默认关闭，控制中心 / 扫码页可手动开启。

实测：关闭后 150 秒内音量保持 35 不变，日志无 lowering 记录。

## v32 控制中心独立成系统浮层 + 胶囊化（2026-11）

- 新增 `ControlService`：常驻前台服务，在屏幕顶部放一条 22dp 的透明热区，
  **任何应用**里下滑都能拉出控制中心（TYPE_APPLICATION_OVERLAY 浮层），点遮罩收起。
  开机由 BootReceiver 拉起，START_STICKY。
- 控制中心不再是檐下首页的一部分，首页里的手势代码已移除。
- 胶囊化：
  - 亮度/音量：40dp 胶囊轨道 + 26dp 圆形滑块（`pill_track.xml` / `pill_thumb.xml`）
  - 开关行：52dp 高、26dp 圆角，Switch 染成品牌蓝 #00AEEC
  - 音乐行：26dp 圆角胶囊
- 亮度改为系统亮度（`Settings.System.SCREEN_BRIGHTNESS` + appops WRITE_SETTINGS），
  音量仍是 STREAM_MUSIC。
