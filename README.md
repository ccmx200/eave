# 檐下 · EAVE

把小度 2S 智能屏（XD-SDD08-2106，MT8167s / Android 8.1 / arm32 / 1280×800 / 已 root）改造成自己的桌面和语音助手。

当前仓库包含：

- **檐下桌面**：自绘时钟、天气、足迹热力图、Quick 栏、播放条、待机/夜间背景
- **檐下 Shell**：系统界面替换/控制中心相关代码
- **小布语音助手**：本地唤醒词 + 云端 ASR / DeepSeek 对话 / TTS，支持连续对话与工具调用
- **构建脚本与文档**：不依赖 Gradle/Android Studio，手工 aapt → javac → dx → zipalign → apksigner 构建

> 音乐 App（MD3Music）不在本仓库内。

## 目录

```text
.
├── build_apk.sh          # 桌面 + 助手构建脚本
├── build_shell.sh        # Shell 构建脚本
├── marginhome/           # 桌面 + 助手（Java 源码）
├── shell/                # 檐下 Shell
├── NEXT-ITERATION-PLAN.md
├── PERFORMANCE-AUDIT.md
├── SHELL-B1.md
└── ...
```

## 构建

依赖：

- JDK 17
- Android SDK build-tools（aapt、dx、zipalign、apksigner）
- Android 8.1 的 `android.jar`
- WSL / Linux 环境

默认按 `$HOME/android-sdk/android-8.1.0` 和 `$HOME/tools/jdk-17*` 查找工具链；如果你的路径不同，改脚本顶部即可。

```bash
# 桌面 App → out/margin-home.apk
bash build_apk.sh

# Shell → shell/out/margin-shell.apk
bash build_shell.sh
```

安装：

```bash
adb install -r out/margin-home.apk
adb install -r shell/out/margin-shell.apk
```

## 设备初始化

```bash
# 设为默认桌面
adb shell cmd package set-home-activity com.margin.home/.MainActivity

# 权限
adb shell appops set com.margin.home GET_USAGE_STATS allow
adb shell appops set com.margin.home SYSTEM_ALERT_WINDOW allow
adb shell appops set com.margin.home PROJECT_MEDIA allow
adb shell settings put secure enabled_accessibility_services com.margin.home/com.margin.home.NavService
adb shell cmd notification allow_listener com.margin.home/com.margin.home.MediaListener
```

## 配置 API Key

仓库**不保存任何 API Key**。首次使用请在小度上打开配置页，填入：

- 豆包：Api Key、TTS 音色、ASR 资源 ID
- DeepSeek：API Key、Base URL
- 和风天气：API Key、Host（留空则用 Open-Meteo）

配置页入口：长按天气卡或城市名 → 二维码 → 手机连同一 Wi-Fi 打开 `http://<设备IP>:8080/`。

Key 只存在设备本机 `margin_api` SharedPreferences，由 `ApiConfig` 统一读取。

## 语音能力

- 本地 KWS 唤醒词：`marginhome/assets/kws/`
- ASR / TTS：豆包
- 对话与工具调用：DeepSeek
- 连续对话：DeepSeek 通过 `set_follow_up` 工具决定是否继续开麦，本地只保留开关和安全上限
- 工具：音乐、天气、时间、音量、导航、提醒、备忘、播报、卡片、记账、睡前定时等

## 文档

- [架构](marginhome/ARCHITECTURE.md)
- [版本记录](marginhome/README.md)
- [下一轮计划](NEXT-ITERATION-PLAN.md)
- [性能审计](PERFORMANCE-AUDIT.md)
- [Shell B1](SHELL-B1.md)

## License

GNU General Public License v3.0，见 [LICENSE](LICENSE)。
