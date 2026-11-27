# 构建

## 依赖

- JDK 17
- Android SDK build-tools：`aapt`、`dx`、`zipalign`、`apksigner`
- Android 8.1 的 `android.jar`
- WSL / Linux 环境

脚本默认查找：

```text
$HOME/android-sdk/android-8.1.0
$HOME/tools/jdk-17*
```

如果路径不同，修改脚本顶部：

```bash
BT="$HOME/android-sdk/android-8.1.0"
JDK=$(ls -d ~/tools/jdk-17*/bin | head -1)
```

---

## 构建桌面 + 助手

```bash
bash build_apk.sh
```

产物：

```text
out/margin-home.apk
```

流程：

```text
aapt package → javac → dx → 合并 dex/jniLibs → zipalign → apksigner
```

KWS 模型与词表用 `-0 onnx -0 txt` 打包为 `STORED`（sherpa-onnx 要从 assets 直接读），
构建脚本会在打包阶段校验 `assets/kws/*.onnx` 与 `tokens.txt` 未被压缩，失败直接中止。
产物可用下面命令复核：

```bash
unzip -v out/margin-home.apk | grep "assets/kws/encoder.onnx"   # 应为 Stored
```

`WakeService` 声明为 `exported="false"`；`TEST_WAKE/TEST_FLOAT/TEST_FILE/TEST_ASR/TEST_CHAT/TEST_DISTILL`
等调试入口只在 `FLAG_DEBUGGABLE` 构建中开放，正式包不可外部调用。

## 构建 Shell

```bash
bash build_shell.sh
```

产物：

```text
shell/out/margin-shell.apk
```

---

## 安装

```bash
adb install -r out/margin-home.apk
adb install -r shell/out/margin-shell.apk
```

## 设备初始化

```bash
# 默认桌面
adb shell cmd package set-home-activity com.margin.home/.MainActivity

# 权限
adb shell appops set com.margin.home GET_USAGE_STATS allow
adb shell appops set com.margin.home SYSTEM_ALERT_WINDOW allow
adb shell appops set com.margin.home PROJECT_MEDIA allow

# 无障碍导航
adb shell settings put secure enabled_accessibility_services \
  com.margin.home/com.margin.home.NavService

# 媒体通知监听
adb shell cmd notification allow_listener \
  com.margin.home/com.margin.home.MediaListener
```

## 开机脚本

`magisk/service.sh` 可以复制到 Magisk 模块目录：

```bash
cp magisk/service.sh /data/adb/modules/eave/service.sh
```

---

## 验证

```bash
# 拉起桌面
adb shell am start -n com.margin.home/.MainActivity

# 看崩溃
adb logcat -b crash -d

# 看助手日志
adb logcat -d | grep -E "Assistant:|WakeService:|CloudTts:|MusicSkill"
```

## 常见问题

| 问题 | 处理 |
|---|---|
| `aapt: not found` | 把 build-tools 加进 `PATH` |
| `dx` 缺失 | 使用 Android 8.1 build-tools；新版可能已移除 dx |
| 签名失败 | 确保 debug.keystore 可写，或自行替换签名配置 |
| 装完不是桌面 | 检查 `set-home-activity` 是否成功 |
| 语音无反应 | 检查麦克风权限、KWS 资源、WakeService 是否前台 |
| 背景不动 | 检查 WakePanel/控制中心是否打开，关闭后恢复 |
