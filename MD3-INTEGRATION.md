# MD3Music 接口改造

本文说明如何让檐下（`com.margin.home`）控制本地 fork 的 MD3Music。

本仓库不包含 MD3Music 源码；下面是在 MD3 fork 里需要加的 4 个接入点。

---

## 1. 数据流

```text
檐下 Assistant.java
  │ ContentResolver.query
  ▼
MusicSkillProvider.kt         （exported ContentProvider）
  │ MethodChannel "margin/control"
  ▼
setupMarginControl()           （Dart）
  │
  ├─ KugouProvider.search
  └─ PlayerProvider.play / appendPlaylist
```

整体是**只读查询 + 单次方法调用**：

- 檐下通过 ContentProvider 发一个 JSON
- Provider 把 JSON 通过 MethodChannel 发给 Dart
- Dart 执行搜索/播放/控制
- 结果原样返回给檐下

---

## 2. AndroidManifest.xml

在 `<application>` 内加：

```xml
<provider
    android:name=".MusicSkillProvider"
    android:authorities="${applicationId}.skill"
    android:exported="true" />

<provider
    android:name=".NowPlayingProvider"
    android:authorities="${applicationId}.nowplaying"
    android:exported="true" />
```

`${applicationId}` 在 TV flavor 下是：

```text
com.md3music.md3music.tv
```

所以檐下访问的 URI 是：

```text
content://com.md3music.md3music.tv.skill/...
content://com.md3music.md3music.tv.nowplaying/now
```

如果你换了 applicationId，记得同步改：

- 檐下 `Assistant.java` 里的 `MUSIC_PKG`
- 檐下 `skill()` / `nowPlaying()` 里的 URI
- 本文所有示例

---

## 3. MusicSkillProvider.kt

路径：

```text
android/app/src/main/kotlin/com/md3music/md3music/MusicSkillProvider.kt
```

完整实现：

```kotlin
package com.md3music.md3music

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import io.flutter.plugin.common.MethodChannel

class MusicSkillProvider : ContentProvider() {

    companion object {
        const val AUTHORITY_SUFFIX = ".skill"
        private const val TAG = "MusicSkill"

        @Volatile var channel: MethodChannel? = null
        @Volatile var dartReady: Boolean = false
        @Volatile private var appCtx: Context? = null

        private val queue = ArrayBlockingQueue<String>(1)
        private val main = Handler(Looper.getMainLooper())

        /** 主线程调用 Dart，阻塞等待结果（binder 线程用）。 */
        fun call(json: String, timeoutMs: Long = 45000): String? {
            val ch = awaitChannel(15000) ?: return null
            if (!awaitReady(ch, 8000)) return null
            waitForWarmup()
            return invokeRaw(ch, json, timeoutMs)
        }

        private fun waitForWarmup() {
            try {
                val up = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                val need = 5000L - up
                if (need > 0) {
                    Log.i(TAG, "warmup wait " + need + "ms")
                    Thread.sleep(need)
                }
            } catch (_: Throwable) { }
        }

        private fun invokeRaw(ch: MethodChannel, json: String, waitMs: Long): String? {
            queue.clear()
            main.post {
                ch.invokeMethod("skill", json, object : MethodChannel.Result {
                    override fun success(result: Any?) {
                        queue.offer(result?.toString() ?: "{}")
                    }
                    override fun error(code: String, msg: String?, details: Any?) {
                        queue.offer("{\"ok\":false,\"error\":\"$msg\"}")
                    }
                    override fun notImplemented() {
                        queue.offer("{\"ok\":false,\"error\":\"not ready\"}")
                    }
                })
            }
            return try {
                queue.poll(waitMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                null
            }
        }

        private fun awaitReady(ch: MethodChannel, ms: Long): Boolean {
            val deadline = SystemClock.uptimeMillis() + ms
            while (SystemClock.uptimeMillis() < deadline) {
                val r = invokeRaw(ch, """{"op":"ping"}""", 1200)
                if (r != null && r.contains("\"ok\":true")) return true
                Thread.sleep(200)
            }
            return false
        }

        private fun awaitChannel(ms: Long): MethodChannel? {
            var ch = channel
            if (ch != null) return ch
            val deadline = SystemClock.uptimeMillis() + ms
            var lastLaunch = 0L
            while (SystemClock.uptimeMillis() < deadline) {
                ch = channel
                if (ch != null) return ch
                val now = SystemClock.uptimeMillis()
                if (now - lastLaunch > 4000 || lastLaunch == 0L) {
                    lastLaunch = now
                    launchHost()
                }
                Thread.sleep(120)
            }
            return channel
        }

        /** 冷启动预热：拉起宿主 Activity，带 margin_warm。 */
        private fun launchHost() {
            val ctx = appCtx ?: return
            try {
                val i = Intent(Intent.ACTION_MAIN)
                    .setClassName(ctx.packageName, "com.md3music.md3music.LauncherModernIcon")
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                i.putExtra("margin_warm", true)
                ctx.startActivity(i)
            } catch (t: Throwable) {
                Log.w(TAG, "warm launch failed", t)
            }
        }
    }

    override fun onCreate(): Boolean {
        appCtx = context?.applicationContext
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor {
        val op = uri.lastPathSegment ?: ""
        val q = uri.getQueryParameter("q") ?: ""
        val cmd = uri.getQueryParameter("cmd") ?: ""
        val hash = uri.getQueryParameter("hash") ?: ""
        val limit = uri.getQueryParameter("limit")?.toIntOrNull() ?: 3
        val count = uri.getQueryParameter("count")?.toIntOrNull() ?: 1
        val autoqueue = uri.getQueryParameter("autoqueue")?.toIntOrNull() ?: 0

        val req = if (op == "play" && hash.isNotEmpty()) {
            """{"op":"play","hash":${quote(hash)},"q":"","cmd":"","limit":$limit,"count":$count,"autoqueue":$autoqueue}"""
        } else {
            """{"op":"$op","q":${quote(q)},"cmd":"$cmd","limit":$limit,"count":$count,"autoqueue":$autoqueue}"""
        }

        val res = call(req) ?: """{"ok":false,"error":"skill not ready"}"""
        val c = MatrixCursor(arrayOf("json"))
        c.addRow(arrayOf<Any?>(res))
        return c
    }

    private fun quote(s: String) =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.md3music.skill"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
```

### 冷启动为什么需要预热

Flutter App 被系统回收后：

```text
ContentProvider 先存在
FlutterEngine / Dart handler 还不存在
```

所以 Provider 会：

1. 等 `channel` 最多 15 秒
2. 每 4 秒静默拉起宿主 Activity
3. 通过 `{"op":"ping"}` 等 Dart 的 `ready`
4. 进程启动不足 5 秒时再等稳定，避免和 App 自身恢复播放抢播放器

---

## 4. MainActivity.kt

在 `configureFlutterEngine` 里注册通道：

```kotlin
private var marginChannel: MethodChannel? = null
private var marginReady = false
private var marginPending: String? = null

override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
    super.configureFlutterEngine(flutterEngine)

    marginChannel = MethodChannel(
        flutterEngine.dartExecutor.binaryMessenger,
        "margin/control"
    )
    MusicSkillProvider.channel = marginChannel

    marginChannel?.setMethodCallHandler { call, result ->
        if (call.method == "ready") {
            marginReady = true
            MusicSkillProvider.dartReady = true

            marginPending?.let { q ->
                marginPending = null
                marginChannel?.invokeMethod("searchPlay", q)
            }

            // 冷启动预热完成后退回后台，不盖住檐下桌面
            if (intent?.getBooleanExtra("margin_warm", false) == true) {
                moveTaskToBack(true)
            }
            result.success(null)
        } else {
            result.notImplemented()
        }
    }

    // 冷启动兜底：6 秒后再试一次
    Handler(Looper.getMainLooper()).postDelayed({
        maybeSendMarginQuery(intent)
    }, 6000)
}
```

处理外部 `margin_query`：

```kotlin
private fun maybeSendMarginQuery(intent: Intent?) {
    val q = intent?.getStringExtra("margin_query") ?: return
    if (q.isEmpty()) return
    intent.removeExtra("margin_query")
    if (marginReady) {
        marginChannel?.invokeMethod("searchPlay", q)
    } else {
        marginPending = q
    }
}
```

---

## 5. Dart 侧

### 5.1 入口

`lib/main.dart` 在 Provider 树就绪后调用：

```dart
setupMarginControl(appNavigatorKey);
```

### 5.2 `lib/services/margin_control.dart`

完整文件较长，核心结构：

```dart
import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:provider/provider.dart';

import '../data/models/song.dart';
import '../providers/kugou_provider.dart';
import '../providers/player_provider.dart';
import 'kugou_api/kugou_api_client.dart';

const MethodChannel _channel = MethodChannel('margin/control');
GlobalKey<NavigatorState>? _navKey;
bool _dartReady = false;

void setupMarginControl(GlobalKey<NavigatorState> navigatorKey) {
  _navKey = navigatorKey;

  _channel.setMethodCallHandler((call) async {
    if (call.method == 'skill') {
      return _handleSkill(call.arguments as String?);
    }
    if (call.method == 'searchPlay') {
      // 外部 Activity 带 margin_query 进来
      final q = (call.arguments as String?)?.trim() ?? '';
      if (q.isEmpty) return null;
      return _searchAndPlay(q);
    }
    return null;
  });

  _dartReady = true;
  _channel.invokeMethod('ready');
}
```

### 5.3 `_handleSkill`

```dart
Future<String> _handleSkill(String? raw) async {
  if (raw == null) return '{"ok":false}';

  if (raw.contains('"op":"ping"')) {
    return '{"ok":true,"ready":$_dartReady,"ui":${_navKey?.currentContext != null}}';
  }

  final ctx = _navKey?.currentContext;
  if (ctx == null) return '{"ok":false,"error":"no context"}';

  final req = jsonDecode(raw) as Map<String, dynamic>;
  final op = req['op'] as String? ?? '';
  final q = (req['q'] as String? ?? '').trim();
  final limit = ((req['limit'] as int?) ?? 8).clamp(1, 20);

  final kugou = Provider.of<KugouProvider>(ctx, listen: false);
  final player = Provider.of<PlayerProvider>(ctx, listen: false);

  if (op == 'control') {
    final cmd = req['cmd'] as String? ?? '';
    if (cmd == 'pause') {
      await player.pause();
      return jsonEncode({'ok': true, 'cmd': cmd, 'playing': false});
    }
    if (cmd == 'resume') {
      await _resume(player);
      return jsonEncode({'ok': true, 'cmd': cmd});
    }
    if (cmd == 'play') {
      // 随机放一首新的
      final song = await _dailySong(kugou);
      final playing = await _startPlay(player, song!);
      _ensureAutoQueue(player, '', true);
      return jsonEncode({
        'ok': playing,
        'from': 'daily',
        'title': song.title,
        'playing': playing,
      });
    }
    if (cmd == 'next') await player.next();
    else if (cmd == 'prev') await player.previous();
    return jsonEncode({'ok': true, 'cmd': cmd});
  }

  if (op == 'search') {
    await kugou.search(q);
    final list = kugou.searchResults?.songs ?? const [];
    return jsonEncode({
      'ok': true,
      'results': list.take(limit).map((e) => {
        'title': e.songName,
        'artist': e.artistName,
        'hash': e.hash,
      }).toList(),
    });
  }

  if (op == 'play') {
    final count = ((req['count'] as int?) ?? 1).clamp(1, 12);
    final autoqueue = (req['autoqueue'] as int? ?? 1) == 1;
    final hash = (req['hash'] as String? ?? '').trim();

    final songs = hash.isNotEmpty
        ? [await KugouApiClient().getSongDetail(hash)]
        : await _searchMany(kugou, q, count);

    if (songs.isEmpty || songs.first == null) {
      return '{"ok":false,"error":"no result"}';
    }

    await player.playOnlinePlaylist(songs.whereType<Song>().toList(), 0);
    _ensureAutoQueue(player, q, autoqueue);

    return jsonEncode({
      'ok': true,
      'count': count,
      'title': songs.first!.title,
      'artist': songs.first!.artist,
      'playing': true,
    });
  }

  return '{"ok":false,"error":"unknown op"}';
}
```

### 5.4 自动续歌

MD3 里监听 `PlayerProvider`：

```dart
void _ensureAutoQueue(PlayerProvider player, String seed, bool enabled) {
  if (!enabled) return;
  player.positionNotifier.addListener(() => _maybeAutoQueue(player));
  player.addListener(() => _maybeAutoQueue(player));
}

void _maybeAutoQueue(PlayerProvider player) {
  // 5 秒节流；剩 3 首或当前歌 <60 秒时补
  // 搜索顺序：当前歌手 → 点歌种子 → 时段
  // appendPlaylist(fresh)
}
```

---

## 6. NowPlayingProvider

可选但推荐。檐下用 `nowPlaying()` 读当前播放/暂停状态，避免只靠无障碍/媒体通知。

路径：

```text
android/app/src/main/kotlin/com/md3music/md3music/NowPlayingProvider.kt
```

```kotlin
package com.md3music.md3music

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import java.io.File

class NowPlayingProvider : ContentProvider() {

    companion object {
        const val AUTHORITY_SUFFIX = ".nowplaying"

        private fun snapshotFile(ctx: Context) = File(ctx.filesDir, "now_playing.json")

        fun update(ctx: Context, json: String) {
            runCatching { snapshotFile(ctx).writeText(json) }
        }
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor {
        val json = runCatching {
            context?.let { snapshotFile(it).readText() } ?: ""
        }.getOrDefault("")
        val c = MatrixCursor(arrayOf("json"))
        c.addRow(arrayOf<Any?>(json))
        return c
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.md3music.nowplaying"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
```

Dart 侧推送快照：

```dart
const nowPlayingChannel = MethodChannel('margin/nowplaying');

nowPlayingChannel.invokeMethod('update', jsonEncode({
  'title': song.title,
  'artist': song.artist,
  'album': song.album,
  'playing': playing,
  'position': position.inMilliseconds,
  'duration': duration.inMilliseconds,
  'art': artUrl,
}));
```

MainActivity 接住：

```kotlin
MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "margin/nowplaying")
    .setMethodCallHandler { call, result ->
        if (call.method == "update") {
            (call.arguments as? String)?.let {
                NowPlayingProvider.update(applicationContext, it)
            }
            result.success(null)
        } else {
            result.notImplemented()
        }
    }
```

---

## 7. 檐下侧要改的常量

`marginhome/src/com/margin/home/Assistant.java`：

```java
private static final String MUSIC_PKG = "com.md3music.md3music.tv";
private static final String MUSIC_ACT = "com.md3music.md3music.LauncherModernIcon";
```

`skill()`：

```java
private static String skill(String path) {
    Uri uri = Uri.parse("content://com.md3music.md3music.tv.skill/" + path);
    Cursor c = appContext.getContentResolver()
        .query(uri, new String[]{"json"}, null, null, null);
    if (c == null) return "{\"ok\":false,\"error\":\"provider null\"}";
    try {
        if (c.moveToFirst()) return c.getString(0);
    } finally {
        c.close();
    }
    return "{\"ok\":false}";
}
```

`nowPlaying()`：

```java
Uri uri = Uri.parse("content://com.md3music.md3music.tv.nowplaying/now");
Cursor c = appContext.getContentResolver()
    .query(uri, new String[]{"json"}, null, null, null);
```

---

## 8. JSON 契约

### 请求

```json
{"op":"ping"}
{"op":"search","q":"晴天","limit":8}
{"op":"play","q":"周杰伦","count":6,"autoqueue":1}
{"op":"play","hash":"abc123","count":1,"autoqueue":1}
{"op":"control","cmd":"pause"}
{"op":"control","cmd":"play"}
```

### 响应

`ping`：

```json
{"ok":true,"ready":true,"ui":true}
```

`search`：

```json
{"ok":true,"results":[{"title":"晴天","artist":"周杰伦","hash":"..."}]}
```

`play`：

```json
{"ok":true,"count":6,"title":"晴天","artist":"周杰伦","playing":true}
```

`control`：

```json
{"ok":true,"cmd":"pause","playing":false}
```

失败：

```json
{"ok":false,"error":"no result"}
```

---

## 9. 测试

```bash
ADB=adb

# 探活
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/ping"

# 搜索
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/search?q=%E6%99%B4%E5%A4%A9&limit=3"

# 点歌
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/play?q=%E5%91%A8%E6%9D%B0%E4%BC%A6&count=6&autoqueue=1"

# 暂停 / 继续 / 下一首
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/control?cmd=pause"
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/control?cmd=resume"
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.skill/control?cmd=next"

# 当前播放快照
$ADB shell content query \
  --uri "content://com.md3music.md3music.tv.nowplaying/now"
```

---

## 10. 排错

| 现象 | 检查 |
|---|---|
| `skill not ready` | `MusicSkillProvider.channel` 是否在 `configureFlutterEngine` 里赋值；Dart 是否调用了 `ready` |
| `no context` | `setupMarginControl` 是否在 Provider 树之后调用 |
| `provider null` | Manifest authority 与 `applicationId` 是否一致 |
| `no result` | 搜索接口是否返回；query 是否为空 |
| 播放但无声 | 音频焦点、TTS 占用、冷启动 5 秒预热 |
| 列表不增长 | `autoqueue` 是否为 1；`_ensureAutoQueue` 是否挂上监听 |
| 冷启动慢 | 正常现象，Provider 需要等 Flutter 引擎和 5 秒稳定 |

---

## 11. 安全

Provider `exported=true` 后，同设备其他应用也能查询。

生产环境建议加一层校验，二选一：

### 方案 A：自定义权限

```xml
<permission
    android:name="com.md3music.md3music.permission.CONTROL"
    android:protectionLevel="signature" />

<provider
    android:name=".MusicSkillProvider"
    android:authorities="${applicationId}.skill"
    android:exported="true"
    android:permission="com.md3music.md3music.permission.CONTROL" />
```

檐下申请同一签名权限，或让两个 App 使用同一签名。

### 方案 B：包名校验

在 `query()` 开头检查 `callingPackage`：

```kotlin
if (callingPackage != "com.margin.home") {
    return MatrixCursor(arrayOf("json")).apply {
        addRow(arrayOf<Any?>("""{"ok":false,"error":"forbidden"}"""))
    }
}
```

---

## 12. 最小改动清单

- [ ] AndroidManifest 加两个 provider
- [ ] 加 `MusicSkillProvider.kt`
- [ ] 加 `NowPlayingProvider.kt`
- [ ] MainActivity 注册 `margin/control`，处理 `ready`
- [ ] `main.dart` 调 `setupMarginControl`
- [ ] 加 `margin_control.dart` 的 `skill` handler
- [ ] 可选：加自动续歌
- [ ] 确认 `applicationId` / `MUSIC_PKG` / URI 一致
- [ ] 用 `content query` 跑通 ping/search/play/control
