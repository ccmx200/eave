# 配置

仓库不保存任何 API Key。所有密钥都写在设备本机，由 `ApiConfig` 统一读取。

## 扫码配置页

入口：

```text
长按天气卡 / 城市名 → 二维码
→ 手机连同一 Wi-Fi
→ http://<设备IP>:8080/
```

配置页可以修改：

### 豆包

| 字段 | 说明 |
|---|---|
| Api Key | ASR + TTS 共用 |
| TTS 音色 | 例如 `zh_female_vv_uranus_bigtts` |
| TTS 资源 | 例如 `seed-tts-2.0` |
| ASR 资源 | 例如 `volc.seedasr.sauc.duration` |

### DeepSeek

| 字段 | 说明 |
|---|---|
| API Key | `sk-...` |
| Base URL | 默认 `https://api.deepseek.com` |

### 和风天气

| 字段 | 说明 |
|---|---|
| API Key | 和风天气 Key |
| Host | 和风 API Host |
| JWT 配置 | 使用 Ed25519 时填写 |

留空时天气回退到 Open-Meteo。

### 其他设置

| 设置 | 说明 |
|---|---|
| 唤醒词 | 小布 / 小布小布 / 你好小布 等 |
| 连续对话 | 是否允许回答后继续开麦 |
| 背景模式 | 暖雾 / 汇流 / 暖光 / 纸尘 / 星空 / 红色流动 / 关闭 |
| 背景强度 | 动态背景强度 |
| 夜航模式 | 自动（按时段）/ 日间（不自动切）/ 夜间（强制星空）；Shell 控制中心同步跟随 |
| 夜航时段 | 默认 22:00–07:00，与「夜间音量」共用同一组起止时间 |
| 自动续歌 | 音乐队列快结束时补歌 |
| 音乐数量 | 一次点歌入队数量 |

---

## 设置存储

| 内容 | 位置 |
|---|---|
| 通用设置 | `SharedPreferences` |
| API Key | `SharedPreferences`：`margin_api` |
| 提醒/备忘/账本 | 本地 |
| 天气缓存 | 内存 + 本地 |
| MD3 播放快照 | MD3 `filesDir/now_playing.json` |

---

## 安全

- 不要把 Key 提交进仓库
- `.gitignore` 已排除 `local.properties`、keystore、APK、构建产物
- 扫码配置页建议只在家庭内网使用
- 如果暴露到公网，必须加访问控制

## 相关文档

- [语音](voice.md)
- [MD3 接入](md3-integration.md)
