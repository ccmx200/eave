# 语音

## 链路

```text
KWS 唤醒
→ 暂停音乐
→ 提示音
→ 录音 + VAD
→ 本地 sherpa-onnx ASR（默认，离线）/ 豆包 ASR（可选）
→ DeepSeek + 工具调用
→ 端上 TTS（默认）/ 豆包 TTS（可选）
→ 连续对话 / 恢复 KWS
```

识别与播报各有一个开关（`voice.asr.local` / `voice.tts.local`），两两组合成 4 种模式，
配置页「语音引擎」单选：

| 模式 | 识别 | 合成 | 说明 |
|---|---|---|---|
| `lc` | 端上 | 云端 | **默认**：听得懂不依赖网络，音色保留小布 |
| `ll` | 端上 | 端上 | 全离线，一轮对话里没有任何音频离开设备 |
| `cl` | 云端 | 端上 | 识别更准，需要联网 |
| `cc` | 云端 | 云端 | 全云端，断网不可用 |

保存后下一句话生效，不用重启：两个开关都是每轮实时读的。

---

## 唤醒

本地 `sherpa-onnx` KWS，不联网。

- 默认唤醒词：`小布` / `小布小布`
- 关键词文件：`marginhome/assets/kws/keywords_*.txt`
- KWS 线程数：1
- 唤醒后暂停音乐，避免 TTS 被音乐盖住

唤醒词可以在配置页切换。

---

## 录音与 VAD

`Assistant.record()`：

| 参数 | 值 |
|---|---|
| 采样率 | 16kHz |
| 预录缓冲 | 500ms（前 5 帧） |
| 开口判定 | 连续 3 帧（300ms）超门限 |
| 噪声门限 | 取开头 5 帧的最小 RMS 作噪声底，门限 `max(350, 噪声×2)` |
| 峰值触发 | `max(2000, 噪声×6)` 且峰值 > 900 |
| 弱片段丢弃 | 时长 < 350ms 或峰值 < 3500，不送识别 |
| 结束静音 | 700ms |
| 单轮最长 | 15s |
| 无语音超时 | 5s |

设计目标：

- 首字不被切
- 环境噪音下不误触发
- 说完很快结束，不长时间挂麦

三个数字都是被实测逼出来的，不是拍的：纯风扇/空调声的峰值在 2400 上下，
门限低于 2000 就会把两秒噪声当成一句话，本地模型白跑一轮（RTF≈1.6，3 秒）
还容易吐出 1~2 个字，被当成指令发给大模型，用户听到一个牛头不对马嘴的回答。
噪声底虽然该自适应，但用单帧初始化会在「唤醒后立刻开口」时把人声当底噪，
门限直接抬到人声之上，整句都进不来，所以取前 5 帧最小值。

### 麦克风让渡

唤醒后不能直接开录：常驻 KWS 的一次 `read` 是 200ms，固定 `sleep(150)`
经常还没让出 `AudioRecord`，结果就是首字被吞、甚至直接判「没听清」。

现在 `WakeService` 用 `micReleased` 标志显式握手：

```text
Assistant.start() → suspended = true
WakeService 释放 AudioRecord → micReleased = true
Assistant 轮询到 true（上限 800ms）→ 才开始 record()
```

KWS 线程重新开麦前还会再确认一次 `suspended`，避免上一轮收尾和下一轮唤醒
挨得太近时两边抢设备。

---

## ASR / TTS

- ASR（默认）：端上 `sherpa-onnx` 流式 Zipformer 中文模型，离线
- ASR（可选）：豆包 SeedASR（WebSocket）
- TTS（默认）：豆包 SeedTTS（按句流式合成），音色接近小布
- TTS（可选）：系统端上合成，先本地后云端回退
- 长回答 TTS 会持续很久，本地等待必须等真正的播放结束

### 端上识别（`LocalAsr`）

| 项 | 值 |
|---|---|
| 模型 | `assets/asr/{encoder,decoder,joiner}.int8.onnx` + `tokens.txt`（约 25MB） |
| 语言 | 中文，16kHz 单声道 |
| 模型类型 | 由 encoder 元数据自动判定（模型写的是 `zipformer`，别写死 `zipformer2`） |
| 解码 | `greedy_search`，2 线程 |
| 预处理 | 去直流 + 峰值归一化到 0.6 满量程（只放大不衰减，上限 6 倍） |
| 端点 | 关闭：句尾由 Assistant 的 VAD（静音 700ms）判定，两边都判会互相截断 |
| 开关 | `voice.asr.local`（默认开），配置页「语音引擎」 |
| 预热 | `WakeService.onCreate` / `Assistant.start` 后台加载，失败 60s 后可重试 |

录音期间只攒 PCM，不做特征也不 `decode`——200ms 的录音节奏不能被解码拖慢；
录完 `finish()` 再统一预处理、一次性 `acceptWaveform`，补 `inputFinished` 后解码。

归一化必须在整段上做，不能逐帧做：这个 14M int8 模型对输入电平很敏感，
远场小声说话（峰值 3~5k）直接喂进去基本只吐出 1~2 个字，抬到 0.6 满量程
才能认全。代价是把特征计算从录音期挪到结束时刻，约多 0.2~0.3 秒。

本地模式不建任何网络连接，也不在失败时偷偷改走云端，避免「以为离线其实在联网」；
要回退需显式关掉开关。

连不上、模型加载失败、纯噪声三种情况要分开：只有第三种算「没听清」。

### ASR 错误分类

| 返回 | 含义 | 用户提示 |
|---|---|---|
| 文本 | 识别成功 | — |
| `ERR:io:` | 连不上 / TLS 握手失败 | 网络没连上，等会儿再试 |
| `ERR:timeout` | 连接后读超时、或对端直接断开 | 网络没连上，等会儿再试 |
| `ERR:srv:` | 服务端 ready 阶段返回业务错误码 | 语音服务出错了，等会儿再试 |
| `ERR:local:` | 本地模型缺失 / 加载失败 / 解码超时 | 本地语音模型没准备好，稍后再试 |
| 空 | 确实没听到人声 | 我没听清，再说一遍好吗 |

`ERR:io:` 会自动重试一次（连接失败通常几百毫秒就返回）；超时不重试，
避免让用户白等。`ERR:local:` 不重试也不切云端——重试一次仍失败只会多等一轮。

### TTS 等待

`say()` 会等：

```text
CloudTts.isBusy() == false
且
CloudTts.isSpeaking() == false
```

两个方法都会把端上合成（`LocalTts`）算进去，所以开关切到端上合成时，
等待语义不变，调用方不用改。

硬上限 5 分钟。等待期间持续刷新活动时间，避免 120 秒看门狗误判。

音频焦点被来电/导航短暂抢走时暂停播放，焦点回来后继续；永久丢失则直接停播。
合成失败会关闭文件句柄并记录服务端错误正文，不会因为句柄泄漏拖垮后续请求。

---

## DeepSeek 工具

| 类别 | 工具 |
|---|---|
| 音乐 | `music_search` `music_play` `music_control` |
| 天气 | `get_weather` `get_forecast` |
| 时间/系统 | `get_time` `set_volume` `system_nav` `open_app` |
| 提醒 | `set_reminder` `list_reminders` `cancel_reminders` |
| 备忘 | `memo_add` `memo_list` `memo_clear` |
| 播报 | `set_briefing` `cancel_briefing` |
| 卡片/空间 | `show_card` `open_space` `get_suggestions` |
| 记账/睡前 | `ledger_add` `ledger_summary` `sleep_timer` |
| 连续对话 | `set_follow_up` |

模型只说不做时，本地会做一次动作兜底；暂停/切歌等短指令还有本地快速路径。
本地快速路径的 `set_follow_up` 也在本地判定（回答里带问号才继续开麦），
不会为这类回复多发一次 DeepSeek 决策请求。模型只调 `set_follow_up` 而正文为空时不再播报"好。"。

---

## 连续对话

是否继续由 **DeepSeek** 决定，不靠本地猜。

### 正常路径

每次回答后模型调用：

```json
{"name":"set_follow_up","arguments":{"listen":true}}
```

- `true`：回答完继续开麦
- `false`：结束本轮，恢复 KWS

### 漏调兜底

如果模型没调用 `set_follow_up`：

- 再发一次**强制决策请求**
- `tool_choice` 强制只允许 `set_follow_up`
- 由 DeepSeek 根据“用户上一句 + 助手回答”判断

### 本地安全限制

| 项 | 值 |
|---|---|
| follow-up 窗口 | 6 秒 |
| 最大轮数 | 50 |
| 无活动看门狗 | 120 秒 |
| 明确结束语 | 不用了 / 再见 / 晚安 / 够了 等，本地强制结束 |

### 状态

```text
listening → waiting → thinking → speaking → followup
```

WakePanel 会显示：

- 识别中
- 正在思考
- 正在回答
- 继续聊
- 正在判断要不要继续听

---

## 播报打断（barge-in）

TTS 播报期间可以**直接再说一次唤醒词**打断当前回答，助手会立即停播、
中止本轮并重新开麦，无需等长回答播完。

实现要点：

- 常驻 KWS 在助手工作期间挂起并释放麦克风；播报开始 300ms 后，
  `WakeService` 短暂启用第二路 KWS 独占麦克风做插话检测。
- 命中唤醒词后调用 `Assistant.onBargeIn()`，停 TTS → 本轮收尾 → 重新聆听。
- 这条路径**不经过** MainActivity 的 700ms 物理唤醒去重，所以打断不会被吞。
- 回答正文里包含唤醒词（小布 / 小度）时，本次播报不启用检测，避免 TTS 自触发。
- 每轮 say() 退出时会停掉检测并释放麦克风，保证下一轮录音正常开麦。
- 设置项 `voice.bargein`（配置页"播报可打断"），默认开启。
- 插话检测用的 KWS 模型在服务生命周期内**只加载一次**（12MB），换唤醒词或
  服务销毁时才释放；否则每轮播报都要重新读一遍模型，CPU/IO 会出现尖峰。

并发保护：

- `busy / interrupted / restartAfter / resumeAfter` 的复合翻转在 `stateLock` 内完成。
- 每个会话带 `roundId` token：旧轮收尾、异步暂停音乐线程都不能改新一轮的状态。
- 收尾期间进来的新唤醒会置 `restartAfter=true`，由本轮 finish 原子消费后重启一轮。

---

## 失败处理

| 情况 | 行为 |
|---|---|
| ASR 为空 | 提示没听清，结束本轮 |
| ASR `ERR:io` / `ERR:timeout`，本机有网 | 提示"连不上语音服务，检查一下豆包配置" |
| ASR `ERR:io` / `ERR:timeout`，本机无网 | 提示"现在没有网络，云端识别用不了" |
| ASR `ERR:local` | 提示"本地语音模型没准备好，稍后再试" |
| ASR `ERR:srv` | 提示"语音服务出错了，等会儿再试"，恢复 KWS |
| 无可用网络（LLM） | 不发请求，直接提示"现在没有网络，先连上 WiFi" |
| LLM 瞬时失败 | 退避 300 / 600ms 重试，单次请求最多 3 次尝试 |
| LLM 永久性失败 | 不重试，播报具体原因（断网 / 超时 / 密钥 / 余额） |
| LLM 失败后（连续对话） | 保留一次重说机会，不必重新喊唤醒词 |
| 工具 `arguments` 非法 | 按空对象执行并记日志，不再中断整轮 |
| 云端 TTS 一句都没合成出来 | 用系统 TTS 念原文兜底，不出现"思考完就静默" |
| 模型连续调用工具 | 工具循环上限，返回兜底 |
| 长时间无活动 | 看门狗强制收尾 |

### 对话网络（LLM）

请求前先看系统有没有可用网络（`ConnectivityManager`）：确实没网就直接返回，
不再去等 5 秒连接超时。读不到网络状态时按"有网"处理，宁可重试一次也不误杀。

一轮对话（含工具往返、重试）共用 45 秒预算。单次请求的连接/读超时会被剩余预算裁剪，
预算不足 2.5 秒时直接判超时，不再发起新请求——避免"用户已经放弃、助手还在等"。

失败按错误类型分流，只有确定性可恢复的才重试：

| 错误 | 分类 | 播报 |
|---|---|---|
| `UnknownHostException`、无网络 | 不重试 | 没连上网，检查一下 WiFi |
| `SocketTimeoutException`（连接/读超时） | 重试 | 网络有点慢，没能及时收到回答 |
| 其他 `IOException`（连接重置等） | 重试 | 网络断了，再说一次试试 |
| 200 但正文不是合法 JSON（链路被截断） | 重试 | 回答内容没接收完整 |
| 429 | 重试 | 请求太频繁，等几秒再说 |
| 5xx | 重试 | 对话服务出故障了，稍后再试 |
| 401 | 不重试 | 对话密钥不对，去配置页改一下 |
| 402 | 不重试 | 账户余额不足，先充值再用 |
| 403 / 404 / 400 | 不重试 | 接口地址或参数有问题 |
| `SSLException` | 不重试 | 安全连接失败，检查系统时间 |

`decideFollowUp` 跑在并行线程上，单独给 8 秒预算：决策只是补充信息，
网络差时宁可保守收尾，也不要让线程挂着重试。


### 耗时观测

每轮会输出一条分阶段日志，定位"慢在哪一段"：

```text
Assistant: TIMING turn=0 record=...ms
Assistant: TIMING turn=0 asr=...ms
Assistant: TIMING turn=0 llm=...ms
Assistant: TIMING turn=0 tts=...ms total=...ms
Assistant: TIMING turn=0 followupWait=...ms   # 仅模型漏调 set_follow_up 时出现
```

本地识别另有一行，带原文，用来区分「模型认错」和「根本没收到人声」：

```text
LocalAsr: asr local chars=8 audio=1920ms decode=3120ms text=今天天气怎么样
Assistant: weak speech dropped: 2100ms maxPeak=2418
```

云端识别仍然只记长度，不把对话正文写进 logcat。`decode` 与 `audio` 的比值就是
这个模型在当台设备上的 RTF，换模型/换音量时先看这个数。

`tts=` 包含 TTS 合成、播放与文字最短展示时间。

`followupWait` 是 TTS 播完后**额外等待**决策结果的时间：决策请求已经和播报并行发出，
正常情况下接近 0；如果这个值很大，说明决策请求比整段播报还慢，应检查网络或模型响应。
决策超过 4 秒仍未返回时会保守收尾，不再继续开麦。

唤醒率与工具成功率尚未埋点，见 [路线图](roadmap.md)。

### 日志与隐私

- ASR/LLM 正文不再写入 logcat，只记长度、耗时和错误码。
- 每轮原话会写入应用私有目录的 `events.log`，用于偏好蒸馏；
  可在设置里关闭（`voice.eventlog`，配置页"记录对话用于偏好学习"）。
- 工具执行结果仍保留在 logcat，便于排查失败原因。

---

## 相关文档

- [架构](architecture.md)
- [配置](configuration.md)
- [性能](performance.md)
