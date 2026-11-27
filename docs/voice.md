# 语音

## 链路

```text
KWS 唤醒
→ 暂停音乐
→ 提示音
→ 录音 + VAD
→ 豆包 ASR
→ DeepSeek + 工具调用
→ 豆包 TTS
→ 连续对话 / 恢复 KWS
```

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
| 预录缓冲 | 300ms |
| 噪声门限 | 自适应噪声底 |
| 结束静音 | 700ms |
| 单轮最长 | 15s |
| 无语音超时 | 5s |

设计目标：

- 首字不被切
- 环境噪音下不误触发
- 说完很快结束，不长时间挂麦

---

## ASR / TTS

- ASR：豆包 SeedASR（WebSocket）
- TTS：豆包 SeedTTS（按句流式合成）
- 长回答 TTS 会持续很久，本地等待必须等真正的播放结束

### TTS 等待

`say()` 会等：

```text
CloudTts.isBusy() == false
且
CloudTts.isSpeaking() == false
```

硬上限 5 分钟。等待期间持续刷新活动时间，避免 120 秒看门狗误判。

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

## 失败处理

| 情况 | 行为 |
|---|---|
| ASR 为空 | 提示没听清，结束或重试 |
| 网络失败 | 返回错误提示，恢复 KWS |
| TTS 失败 | 文字照常显示，不阻塞下一轮 |
| 模型连续调用工具 | 工具循环上限，返回兜底 |
| 长时间无活动 | 看门狗强制收尾 |

---

## 相关文档

- [架构](architecture.md)
- [配置](configuration.md)
- [性能](performance.md)
