# 路线图

## 当前状态

已完成：

- 桌面：时钟、天气、Footprint、Quick、Now、扫码配置页
- 夜航：星空、红色流动、冲击波、夜间自动切换
- 语音：本地 KWS、豆包 ASR/TTS、DeepSeek 工具调用
- 连续对话：DeepSeek `set_follow_up` 决定是否继续
- 天气图标：统一矢量图标
- Shell：独立进程控制中心 + 边缘手势 + 夜间主题同步
- MD3 接口：ContentProvider + MethodChannel、自动续歌

## 画面唤醒联动（CamWake）

- `CamWakeReceiver` 接收 com.local.camwake 的 `action.EVENT`：WAKE 清待机遮罩，
  SLEEP_REQUESTED 进入待机遮罩，STATUS 缓存状态供语音查询。
- Assistant 工具 `set_motion_wake(action=on|off|pause|status)` 控制画面唤醒，
  通过显式广播调用 CamWake 的 ControlReceiver / QUERY_STATUS。
- 两端签名不同，跨应用通信只靠 `setPackage` 定向广播，不依赖共享权限。
- 待机自动联动：进入待机（enterAmbient）即发 `REQUEST_MONITOR` 请 CamWake 亮屏监测
  （动态背景已暂停、帧差干净），退出待机/唤醒即回收；受总开关 KEY_MOTION_WAKE 守卫。
- 定时熄屏仲裁：ScheduleReceiver 熄屏前 PAUSE、定时亮屏后 RESUME，避免计划熄屏被画面唤醒。
- Shell 控制中心"画面唤醒"磁贴：桌面落 KEY_MOTION_WAKE 意图状态并转发 SET_ENABLED，
  快照经 ShellStateNotifier（camwake 字段）回传 Shell 渲染。

## 已知限制

| 项 | 说明 |
|---|---|
| 自动续歌比例 | 目前优先同歌手，时段只作兜底；70/30 探索比例还没完全实现 |
| 夜间卡片 | 桌面与 Shell 已统一深色语义色；仍需真机长时间观察对比度 |
| CPU | 星空/红流约 47–48%，长时间功耗还没复测 |
| 语音 | 真实麦克风/连续对话需要在实际环境验证 |
| MD3 | 不在本仓库，需要按文档在本地 fork 接入 |

## 下一步

1. 自动续歌：同歌手 70% + 探索 30%，按时段调整
2. 夜间：真机复核 Shell 控制中心与桌面的切换时机和对比度
3. 性能：10 分钟常亮、发热、内存增长
4. 语音：已有分阶段耗时日志（record/asr/llm/tts/followupDecision）；还缺唤醒率、工具成功率统计
5. 音乐：队列可视化、换版本、最近播放
6. 文档：每次大改动同步更新 `docs/`
