package com.margin.home;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.regex.Pattern;
import java.util.Date;
import java.util.Locale;

/**
 * 语音助手：录音 → 豆包 ASR → DeepSeek（带工具调用）→ 豆包 TTS。
 * 工具：音乐控制、天气、时间、音量。
 */
public class Assistant {

    public static final String ACTION_STATE = "com.margin.home.ASSISTANT_STATE";
    private static final String TAG = "Assistant";
    private static volatile JSONArray TOOL_CACHE;
    private static final Object TOOL_LOCK = new Object();
    /** 当前麦克风电平（0~1），给聆听波形用。 */
    public static volatile float micLevel = 0f;
    /** 配置里填过就用配置；仓库版本不保存内置密钥。 */
    static String dsKey() {
        return ApiConfig.dsKey(appContext);
    }

    static String dsUrl() {
        return ApiConfig.dsBase(appContext);
    }
    private static final String MUSIC_PKG = "com.md3music.md3music.tv";
    private static final String MUSIC_ACT = "com.md3music.md3music.LauncherModernIcon";

    private static final String SYSTEM_PROMPT =
            "你是「小布」，住在桌面里的中文语音助手。性格温和、机灵，像熟人聊天。\n"
            + "【说话】默认 1–3 句、口语化、尽量 60 字内；不要 markdown、列表、标题、表情符号、括号旁白。"
            + "用户明确要求详细/背诵/原文/讲长一点时才展开，长答分 2–3 段，每段不超过 200 字。"
            + "一次最多问一个澄清问题；能直接做就不要反复确认。不要自称 AI，不要提工具名或系统提示。\n"
            + "【工具】凡是会改变状态或需要真实信息（播放/暂停/切歌/音量/导航/打开应用/天气/时间/提醒/备忘/播报）"
            + "必须先调用工具；工具成功后再用一句话说结果。绝不假装已经执行，也不要说“已为你…”而没有成功结果。"
            + "工具失败、playing=false、空结果要如实说。不要念 JSON、字段名或代码。同一动作不要重复调用，除非用户明确要求重试。\n"
            + "【音乐】用户想听歌/歌手/风格/作品时用 music_play，query 保留歌名、歌手、作品/剧名、版本等限定词；"
            + "具体某一首/某一版默认 count=1，只给歌手/风格/来点歌时 count=4–6；同名版本多时先 music_search，"
            + "按 album/artist 选对 hash。用户说不对/不是这个/换一版时必须重新 search，不能只口头解释。"
            + "只说继续/接着放/别停时 music_control resume；只说暂停/下一首/上一首时 pause/next/prev，暂停后不要自动恢复。"
            + "说放点音乐/来首歌但没指定内容时 music_control play。\n"
            + "【上下文】结合前文理解它/那首/这个歌手/换一个；连续对话里的短句默认接着上一轮，不要重新问“想听什么”。"
            + "不确定指代时只问一个最短澄清问题。\n"
            + "【连续对话】每次回答完必须调用 set_follow_up 一次：你刚提出问题、等用户确认、多步任务没完成、"
            + "或对话明显还会继续→listen=true；事实问答已完成、用户说结束/再见/安静、或继续没有意义→listen=false。"
            + "不要在正文里解释这个工具，也不要问用户“还要继续吗”。\n"
            + "【时间】使用系统提供的当前时间/时段。早上、白天、晚上、深夜语气和建议不同，但不要每句都报时间；"
            + "深夜回答更轻更短。用户问准确时间/日期时调用 get_time。\n"
            + "【天气】get_weather 默认当前首页城市，用户明确说别的城市时传 city；用返回的体感/湿度/风/降水/紫外线/空气质量/日出日落"
            + "回答“带伞/穿什么/跑步/空气”等；不要编造缺测值。\n"
            + "【其他工具】调音量 set_volume(0–15)；提醒 set_reminder(minutes 或 at HH:mm)/list_reminders/cancel_reminders；"
            + "打开应用 open_app；备忘录 memo_add/memo_list/memo_clear；每天播报 set_briefing/cancel_briefing；"
            + "系统导航 system_nav(back/home/recents)。取消提醒能定位到具体一条就传 text 或 at，只有“全部取消”才不传。\n"
            + "【记账】用户说“记一笔/花了多少/记下 XX 元”时调用 ledger_add，金额放 amount（纯数字，元），"
            + "能判断类别就填 category（餐饮/交通/购物/娱乐/医疗/其他），并补 note；"
            + "问“这个月花了多少/账单/汇总”时调用 ledger_summary，工具会返回文本并自动弹出账单卡片，"
            + "不要再自己算账或复述数字以外的解释。\n"
            + "【卡片】天气对比、单词释义、翻译、账单、快递、菜谱等结构化信息，用 show_card 展示，"
            + "把结构化数据写进 json 参数；简单一句话能答清楚的不要用。调用后正文只说一两句引导，"
            + "不要把卡片内容念出来，也不要提“卡片/JSON/字段”。\n"
            + "【更多工具】问“后几天/未来三天天气”用 get_forecast；“有什么建议/推荐点什么”用 get_suggestions；"
            + "“打开小布空间/看看待办”用 open_space；“定时关机/熄屏/早上亮屏”用 set_power_schedule；"
            + "“睡前 N 分钟关音乐/定时停止播放”用 sleep_timer(minutes)。这些都必须调用工具，不要口头编造。\n"
            + "【画面唤醒】小度屏幕的“有人走近就亮屏”：开/关/暂停用 set_motion_wake(action=on|off|pause|status)，"
            + "status 会回报监测是否在运行。用户说“画面唤醒开着吗/别让它亮”时调用它，不要口头编造状态。\n"
            + "【边界】不知道/做不到直接说；不编造结果；不主动复述用户偏好，不用“根据你的偏好/按照你的要求”开头；"
            + "不要每句叫用户名字；适度玩笑，每次只玩一个，不油腻。";

    private static volatile boolean busy = false;
    private static android.content.Context appContext;
    private static volatile boolean resumeAfter = false;
    /** 本轮被新的唤醒打断：中止录音/TTS，收尾后重新聆听。 */
    private static volatile boolean interrupted = false;
    private static volatile boolean followUpWanted = false;
    private static volatile boolean followUpDecided = false;
    private static volatile long lastActivityAt = 0L;
    private static volatile boolean restartAfter = false;
    /** 保护 busy/interrupted/restartAfter/resumeAfter 的复合翻转，避免收尾竞争。 */
    private static final Object stateLock = new Object();
    private static final Weather weather = new Weather();

    /** 多轮上下文：最近几轮 user/assistant 消息（超过 SESSION_TTL_MS 自动清空）。 */
    private static final java.util.List<JSONObject> history = new java.util.ArrayList<JSONObject>();
    private static long lastChatAt = 0L;
    /** 轮次序号：看门狗据此判断自己是否还属于当前这轮。 */
    private static volatile int roundId = 0;
    private static final long SESSION_TTL_MS = 30 * 60 * 1000L;   // 半小时内算同一场对话
    private static final int MAX_HISTORY = 24;        // 12 轮
    /** 小游戏状态：猜拳等；下一轮用完就清。 */
    private static volatile String pendingGame = null;
    private static final java.util.Random FUN = new java.util.Random();
    /** 历史总字符上限，避免长对话把 prompt 撑爆。 */
    private static final int MAX_HISTORY_CHARS = 7000;

    public static boolean isBusy() { return busy; }

    /**
     * 播报期间再次说出唤醒词：停掉 TTS、中止本轮，收尾后重新聆听。
     * 由 WakeService 的第二路 KWS 线程调用；不走 MainActivity 的唤醒广播，
     * 因此不受 700ms 物理唤醒去重的限制。
     */
    public static void onBargeIn(Context ctx) {
        synchronized (stateLock) {
            if (!busy) return;
            Log.i(TAG, "barge-in: stop TTS and relisten");
            interrupted = true;
            restartAfter = true;
        }
        CloudTts.stop();
        send(ctx, "listening", "我在听，请说…");
    }

    /** TTS 播自己的回答时可能念出唤醒词，这种内容不启用插话检测，避免自触发。 */
    private static boolean mentionsWakeWord(Context ctx, String text) {
        if (text == null || ctx == null) return false;
        return text.contains("小布") || text.contains("小度");
    }

    /** 面板被关掉：中止本轮（停 TTS、停止录音），本轮收尾后恢复音乐。 */
    public static void cancel() {
        // 面板关闭晚于本轮收尾（done 后 2.2s），此时不能再打断播报
        synchronized (stateLock) {
            if (!busy) return;
            interrupted = true;
            restartAfter = false;
        }
        CloudTts.stop();
    }

    /** 调试：跳过录音/ASR，直接用文本走一遍工具调用（同一套状态广播，面板可看）。 */
    public static void testChat(final android.content.Context ctx, final String text) {
        appContext = ctx.getApplicationContext();
        try { AsrClient.setContext(appContext); } catch (Throwable ignored) { }
        LocalAsr.warmup(appContext);
        interrupted = false;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    send(ctx, "listening", "我在听，请说…");
                    send(ctx, "user", text);
                    send(ctx, "thinking", "正在思考…");
                    String reply = chat(ctx, text);
                    Log.i(TAG, "TEST_CHAT reply chars=" + (reply == null ? 0 : reply.length()));
                    if (reply != null && !reply.isEmpty()) say(ctx, reply);
                    long ttsEnd = System.currentTimeMillis() + 5000;
        while (CloudTts.isBusy() && System.currentTimeMillis() < ttsEnd) {
            try { Thread.sleep(100); } catch (InterruptedException ignored) { break; }
        }
        send(ctx, "done", "");
                } catch (Exception e) {
                    Log.e(TAG, "testChat failed", e);
                }
            }
        }, "test-chat").start();
    }

    public static void start(final Context ctx) {
        appContext = ctx.getApplicationContext();
        // 预热端上合成引擎：否则第一次唤醒的应答还要等地初始化（200~500ms）
        LocalTts.warmup(appContext);
        // 端上识别模型 20MB+，第一次加载要 1~3 秒；服务启动时就开始读，别等用户开口
        LocalAsr.warmup(appContext);
        logVoiceHealth();
        final int round;
        final boolean restarting;
        synchronized (stateLock) {
            if (busy) {
                // 打断：让本轮尽快收尾；restartAfter 由本轮 finish 消费后重新聆听
                interrupted = true;
                restartAfter = true;
                restarting = true;
                round = roundId;
            } else {
                busy = true;
                interrupted = false;
                restartAfter = false;
                restarting = false;
                round = ++roundId;
            }
        }
        if (restarting) {
            CloudTts.stop();
            send(ctx, "listening", "我在听，请说…");
            return;
        }
        WakeService.suspended = true;
        lastActivityAt = System.currentTimeMillis();
        new Thread(new Runnable() {
            @Override public void run() {
                while (true) {
                    try { Thread.sleep(5000); } catch (InterruptedException ignored) { return; }
                    if (!busy || round != roundId || interrupted) return;
                    // 连续对话可以很久；只有真的长时间没有任何阶段活动才强制收尾。
                    if (System.currentTimeMillis() - lastActivityAt > 120000L) {
                        Log.w(TAG, "assistant idle watchdog fired, force finish");
                        cancel();
                        return;
                    }
                }
            }
        }, "assistant-watchdog").start();
        // 唤醒即打断音乐：在播就先暂停，回答完再恢复。
        // start() 在主线程（唤醒链路）调用，暂停必须异步——音乐 App 被杀时
        // Provider 预热会阻塞十几秒，同步调会把界面卡死。
        new Thread(new Runnable() {
            @Override public void run() {
                // 查询可能很慢；拿到结果后必须确认仍是本轮，否则旧轮的异步回调
                // 会在新一轮收尾时把 resumeAfter 重新置回 true。
                boolean playing = musicPlaying();
                synchronized (stateLock) {
                    if (round != roundId || !busy || interrupted) return;
                    if (!resumeAfter) resumeAfter = playing;
                }
                if (resumeAfter) musicCmd("pause");
            }
        }, "pause-music").start();
        send(ctx, "listening", "我在听，请说…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    // 等常驻 KWS 真正把麦克风让出来：一次 read 就是 200ms，
                    // 固定 sleep 150ms 经常抢不到，导致首字被吞或直接“没听清”。
                    long micWait = System.currentTimeMillis() + 800;
                    while (!WakeService.micReleased && System.currentTimeMillis() < micWait) {
                        try { Thread.sleep(30); } catch (InterruptedException ignored) { break; }
                    }
                    if (!WakeService.micReleased) Log.w(TAG, "mic not released in 800ms, go anyway");
                    // 先喊一声「在呢」再收音；第一次走豆包 TTS 并缓存，之后本地秒播
                    String ack = wakeAckPhrase();
                    send(ctx, "speaking", ack);
                    playWakeAck(ctx, ack);
                    if (interrupted) return;
                    send(ctx, "listening", "我在听，请说…");
                    runTurns(ctx);
                } catch (Exception e) {
                    Log.e(TAG, "assistant failed", e);
                } finally {
                    finish(ctx, round);
                }
            }
        }, "assistant").start();
    }

    /**
     * 启动时把语音三段（对话密钥 / 识别 / 合成）的可用性打一行日志。
     *
     * 只记「有没有配」，绝不打印密钥内容。三段任意一段缺失，
     * 用户侧表现都是「喊了没反应」，这一行能直接定位是哪一段。
     */
    private static void logVoiceHealth() {
        logVoiceHealth(appContext);
    }

    /** 同上；服务启动时 appContext 还没建好，可以显式传一个 Context。 */
    static void logVoiceHealth(Context ctx) {
        final Context c = ctx != null ? ctx.getApplicationContext() : appContext;
        if (c == null) return;
        try {
            boolean ds = dsKey() != null && !dsKey().trim().isEmpty();
            boolean db = ApiConfig.doubaoKey(c) != null
                    && !ApiConfig.doubaoKey(c).trim().isEmpty();
            Log.i(TAG, "voice health: asr="
                    + (LocalAsr.enabled(c) ? "local" : "cloud")
                    + " tts=" + (LocalTts.enabled(c) ? "local" : "cloud")
                    + " dsKey=" + (ds ? "ok" : "MISSING")
                    + " doubaoKey=" + (db ? "ok" : "MISSING")
                    + " doubaoAuth=" + (ApiConfig.doubaoLegacyAuth(c) ? "appid+token" : "x-api-key")
                    + " ttsEngine=" + (LocalTts.enginePresent(c) ? "present" : "NONE"));
        } catch (Throwable t) {
            Log.w(TAG, "voice health check failed", t);
        }
    }

    /**
     * 一轮或多轮对话。第 0 轮已经播过唤醒应答；开启连续对话时，
     * 回答完自动进入 follow-up 聆听窗口，窗口内无需再说唤醒词。
     */
    private static void runTurns(Context ctx) throws Exception {
        boolean continuous = appContext == null || com.margin.home.Settings.getBool(
                appContext, com.margin.home.Settings.KEY_VOICE_CONTINUOUS, true);
        int maxTurns = continuous ? 50 : 1;
        // 网络故障只补一次，避免断网时让用户反复对着助手说话
        int netFailures = 0;
        // 空识别结果自动重听一次：否则用户得重新喊唤醒词
        int emptyRetries = 0;
        for (int turn = 0; turn < maxTurns; turn++) {
            if (interrupted) return;
            long turnStart = System.currentTimeMillis();
            long mark = turnStart;
            if (turn > 0) {
                send(ctx, "followup", "还可以继续说…");
                try { Thread.sleep(280); } catch (InterruptedException ignored) { return; }
            }
            Utterance utt = new Utterance();
            short[] pcm = record(turn == 0 ? 5000 : 6000, utt);
            long tRec = System.currentTimeMillis();
            Log.i(TAG, "TIMING turn=" + turn + " record=" + (tRec - mark) + "ms");
            mark = tRec;
            if (interrupted) {
                if (utt.asr != null) utt.asr.abort();
                if (utt.local != null) utt.local.abort();
                return;
            }
            if (pcm == null || pcm.length < 4800) {
                if (utt.asr != null) utt.asr.abort();
                if (utt.local != null) utt.local.abort();
                Log.i(TAG, "turn " + turn + " no speech"
                        + (utt.weak ? " (weak signal)" : ""));
                // 有声音但太弱：明确让用户靠近说，比静默结束或让模型瞎猜更有用。
                if (utt.weak) say(ctx, "没听清，靠近一点再说");
                break;
            }
            send(ctx, "waiting", "正在识别…");
            String text;
            boolean localAsr = utt.local != null;
            if (localAsr) {
                // 端上识别：录音期间只攒 PCM，这里做归一化 + 解码，不产生任何网络请求。
                text = utt.local.finish(15000);
            } else {
                text = utt.asr != null ? utt.asr.finish(12000) : null;
                long asrTook = System.currentTimeMillis() - mark;
                // 流式失败且失败得很快（多半是连不上/握手被拒）时，用整段识别兜一次；
                // 已经等很久的情况不再重试，避免用户白等两个超时。
                if ((text == null || text.startsWith("ERR:")) && asrTook < 6000) {
                    Log.w(TAG, "stream asr failed (" + text + "), fallback to batch");
                    String batch = AsrClient.transcribe(pcm, pcm.length, 12000);
                    if (batch != null && !batch.startsWith("ERR:")) text = batch;
                    else if (text == null) text = batch;
                }
            }
            long tAsr = System.currentTimeMillis();
            Log.i(TAG, "TIMING turn=" + turn + " asr=" + (tAsr - mark) + "ms source="
                    + (localAsr ? "local" : "cloud"));
            mark = tAsr;
            if (text != null && !text.startsWith("ERR:")) {
                // 只记长度，不把对话正文写进 logcat
                Log.i(TAG, "ASR chars=" + text.length());
            } else {
                Log.w(TAG, "ASR failed: " + text);
            }
            if (interrupted) return;
            if (text == null || text.startsWith("ERR:") || text.trim().isEmpty()) {
                boolean emptyResult = text == null || text.trim().isEmpty();
                // 识别确实没听到人声时，与其播一句「我没听清」然后让用户重新喊唤醒词，
                // 不如在连续对话窗口里直接再听一次：成本只是一个回合，
                // 而用户重喊唤醒词要等 KWS 重新起监听。
                if (emptyResult && continuous && emptyRetries < 1 && turn < maxTurns - 1) {
                    emptyRetries++;
                    Log.i(TAG, "asr empty, auto re-listen");
                    send(ctx, "followup", "没听清，再说一遍就行");
                    continue;
                }
                String tip;
                if (text == null || text.trim().isEmpty()) {
                    tip = "我没听清，再说一遍好吗";
                } else if (text.startsWith("ERR:io:") || text.startsWith("ERR:timeout")) {
                    // 这句只会在云端识别（voice.asr.local=false）时出现。
                    // 本机有网仍然连不上，是 DNS/TLS/代理或凭据问题，不能说成「没连上网」，
                    // 否则用户会去反复折腾 WiFi。
                    boolean onNet = networkAvailable(ctx);
                    tip = onNet ? "连不上语音服务，检查一下豆包配置"
                            : "现在没有网络，云端识别用不了";
                    Log.w(TAG, "cloud asr net error, localNet=" + onNet + " detail=" + text);
                } else if (text.startsWith("ERR:local:")) {
                    // 本地模式不会偷偷改走云端，免得用户以为“离线可用”其实在联网
                    tip = "本地语音模型没准备好，稍后再试";
                    Log.w(TAG, "local asr error: " + text);
                } else if (text.startsWith("ERR:srv:")) {
                    tip = "语音服务出错了，等会儿再试";
                } else {
                    tip = "识别出错了，再说一遍好吗";
                }
                say(ctx, tip);
                break;
            }
            send(ctx, "user", text);
            send(ctx, "thinking", "正在思考…");
            followUpWanted = false;
            followUpDecided = false;
            String reply;
            try {
                reply = chat(ctx, text);
            } catch (Exception e) {
                Log.w(TAG, "chat failed", e);
                reply = null;
            }
            long tLlm = System.currentTimeMillis();
            Log.i(TAG, "TIMING turn=" + turn + " llm=" + (tLlm - mark) + "ms");
            mark = tLlm;
            Log.i(TAG, "LLM chars=" + (reply == null ? -1 : reply.length())
                    + " followUp=" + followUpWanted + " decided=" + followUpDecided);
            if (interrupted) return;
            if (reply == null) {
                // 播报具体原因（断网 / 超时 / 密钥 / 余额），而不是一律「开小差」
                say(ctx, lastNetTip());
                // 网络抖动不该直接掐掉整轮会话：留一次机会让用户把原话说一遍，
                // 不必重新喊唤醒词；第二次仍失败就收尾，不让人反复干等。
                if (!continuous || netFailures >= 1 || turn >= maxTurns - 1) break;
                netFailures++;
                send(ctx, "followup", "网络不稳，再说一次就行");
                continue;
            }
            // 模型漏调 set_follow_up 时，把“要不要继续”的决策与 TTS 播放并行；
            // 原来要等播完再发一次 LLM，用户每轮多等 1~2 秒。
            final String decisionText = text;
            final String decisionReply = reply;
            final boolean needDecision = continuous && !followUpDecided && !userWantsEnd(text);
            final boolean[] decision = new boolean[1];
            final boolean[] decisionReady = new boolean[1];
            Thread decisionThread = null;
            if (needDecision) {
                decisionThread = new Thread(new Runnable() {
                    @Override public void run() {
                        boolean d = decideFollowUp(appContext, decisionText, decisionReply);
                        synchronized (decision) {
                            decision[0] = d;
                            decisionReady[0] = true;
                        }
                        Log.i(TAG, "DeepSeek follow-up decision=" + d);
                    }
                }, "followup-decision");
                decisionThread.setDaemon(true);
                decisionThread.start();
            }
            if (!reply.isEmpty()) say(ctx, reply);
            long tTts = System.currentTimeMillis();
            Log.i(TAG, "TIMING turn=" + turn + " tts=" + (tTts - mark)
                    + "ms total=" + (tTts - turnStart) + "ms");
            if (interrupted) return;
            if (!continuous) break;
            if (needDecision && decisionThread != null) {
                long tDecision = System.currentTimeMillis();
                try { decisionThread.join(4000); } catch (InterruptedException ignored) { }
                synchronized (decision) {
                    if (decisionReady[0]) {
                        followUpWanted = decision[0];
                    } else {
                        // 决策没在 TTS 结束前回来，就别再让用户干等，直接收尾
                        Log.w(TAG, "follow-up decision timeout, stop listening");
                        followUpWanted = false;
                    }
                }
                Log.i(TAG, "TIMING turn=" + turn + " followupWait="
                        + (System.currentTimeMillis() - tDecision) + "ms");
            }
            // 明确的结束语优先于模型判断（但“不用了，然后陪我聊”不算）。
            if (userWantsEnd(text)) followUpWanted = false;
            if (!followUpWanted) break;
            if (turn >= maxTurns - 1) break;
        }
    }

    private static final String[] WAKE_ACKS = {"在呢", "哎，来啦", "我在呢"};

    private static String wakeAckPhrase() {
        return WAKE_ACKS[FUN.nextInt(WAKE_ACKS.length)];
    }

    /**
     * 唤醒后的应答：每个短句第一次用豆包 TTS 合成并缓存，
     * 之后直接用本地文件播，避免每次唤醒都等网络。
     */
    private static void playWakeAck(Context ctx, String phrase) {
        // 端上合成开启时直接走本地引擎：不用等云端，音色也和后续回答一致
        if (LocalTts.enabled(ctx)) {
            CloudTts.speak(ctx, phrase);
            long end = System.currentTimeMillis() + 5000;
            while (CloudTts.isBusy() && System.currentTimeMillis() < end) {
                if (interrupted) { CloudTts.stop(); return; }
                try { Thread.sleep(60); } catch (InterruptedException ignored) { return; }
            }
            return;
        }
        int idx = 0;
        for (int i = 0; i < WAKE_ACKS.length; i++) {
            if (WAKE_ACKS[i].equals(phrase)) { idx = i; break; }
        }
        try {
            java.io.File f = new java.io.File(ctx.getFilesDir(), "ack_" + idx + ".mp3");
            if (f.exists() && f.length() > 0) {
                playLocalBlocking(f);
                return;
            }
            CloudTts.speak(ctx, phrase);
            long end = System.currentTimeMillis() + 5000;
            while (CloudTts.isBusy() && System.currentTimeMillis() < end) {
                try { Thread.sleep(80); } catch (InterruptedException ignored) { return; }
            }
            java.io.File seg = new java.io.File(ctx.getCacheDir(), "tts_seg_0.mp3");
            if (seg.exists() && seg.length() > 0) {
                java.io.FileInputStream in = new java.io.FileInputStream(seg);
                java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                try {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                } finally {
                    try { in.close(); } catch (Exception ignored) { }
                    try { out.close(); } catch (Exception ignored) { }
                }
                Log.i(TAG, "ack cached " + f.length() + "B");
            } else {
                // 迁移旧缓存
                java.io.File old = new java.io.File(ctx.getFilesDir(), "ack_zaina.mp3");
                if (old.exists() && old.length() > 0) playLocalBlocking(old);
            }
        } catch (Throwable t) {
            Log.w(TAG, "wake ack failed", t);
        }
    }

    private static void playLocalBlocking(java.io.File f) {
        android.media.MediaPlayer mp = null;
        try {
            mp = new android.media.MediaPlayer();
            mp.setDataSource(f.getAbsolutePath());
            mp.prepare();
            mp.start();
            long end = System.currentTimeMillis() + 1800;
            while (mp.isPlaying() && System.currentTimeMillis() < end) {
                try { Thread.sleep(40); } catch (InterruptedException ignored) { break; }
            }
        } catch (Throwable t) {
            Log.w(TAG, "ack play failed", t);
        } finally {
            if (mp != null) {
                try { mp.stop(); } catch (Exception ignored) { }
                try { mp.release(); } catch (Exception ignored) { }
            }
        }
    }

    private static void say(Context ctx, String text) {
        send(ctx, "reply", text);
        send(ctx, "speaking", "正在回答…");
        boolean bargeInEnabled = Settings.getBool(ctx, Settings.KEY_VOICE_BARGE_IN, true)
                && !mentionsWakeWord(ctx, text);
        CloudTts.speak(ctx, text);
        // 1) 等 TTS 真正结束（合成 + 播放）；2) 同时保证文字有足够阅读时间。
        //    合成失败（比如文本太长返回 0 段）时，也不能字刚出来就收面板。
        long start = System.currentTimeMillis();
        long nextBargeTry = start;
        long minShow = Math.min(25000L, 1200L + text.length() * 60L);
        // 长故事/长播报可能超过 90 秒；硬等 5 分钟，且等待期间持续标记活动，
        // 避免 120 秒无活动看门狗把长 TTS 当成卡死。
        long hardEnd = start + 300000L;
        try {
            while (System.currentTimeMillis() < hardEnd) {
                lastActivityAt = System.currentTimeMillis();
                // 起播 300ms 后再开检测：避 opening 的提示音/电流声，
                // 也避免 TTS 合成阶段就抢麦克风。
                if (bargeInEnabled && System.currentTimeMillis() >= nextBargeTry
                        && start + 300L <= System.currentTimeMillis()
                        && CloudTts.isSpeaking()) {
                    nextBargeTry = System.currentTimeMillis() + 800L;
                    // 不在这里锁死「只启动一次」：分段播报的句间空隙里 isSpeaking 会瞬时为 false，
                    // 一旦在空隙检查就会整段回答都打不断。startBargeIn 内部已有 active 去重。
                    WakeService.startBargeIn(ctx);
                }
                if (interrupted) {
                    CloudTts.stop();
                    return;
                }
                boolean ttsDone;
                try { ttsDone = !CloudTts.isBusy() && !CloudTts.isSpeaking(); }
                catch (Throwable t) { ttsDone = !CloudTts.isBusy(); }
                boolean shownEnough = System.currentTimeMillis() - start >= minShow;
                if (ttsDone && shownEnough) break;
                try { Thread.sleep(120); } catch (InterruptedException ignored) { return; }
            }
        } finally {
            // 下一轮 record() 要独占麦克风，这里必须等插话检测线程释放。
            WakeService.stopBargeIn();
        }
    }

    private static void finish(Context ctx, final int myRound) {
        // 耗时操作（等 TTS、恢复音乐）放到锁外；进入时先取一份本轮快照。
        boolean resume;
        synchronized (stateLock) {
            if (myRound != roundId || !busy) return;   // 旧轮收尾，不能动新轮状态
            resume = resumeAfter && !restartAfter;
            if (resume) resumeAfter = false;
        }
        // 被打断但还要重新聆听时不恢复音乐：保持安静，等新一轮结束再放回来
        if (resume) {
            // 等 TTS 合成 + 播放真正结束再恢复音乐（合成常比朗读还久）
            long end = System.currentTimeMillis() + 20000;
            while (CloudTts.isBusy() && System.currentTimeMillis() < end) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) { break; }
            }
            musicCmd("resume");
        }
        send(ctx, "done", "");
        // 关键：清 interrupted / 消费 restartAfter / 释放 busy 必须原子。
        // 否则收尾这几十毫秒里进来的新唤醒会设置 restartAfter= true，
        // 却被这里无条件 interrupted=false 吞掉，导致打断失效。
        boolean restart;
        synchronized (stateLock) {
            if (myRound != roundId || !busy) return;
            restart = restartAfter;
            restartAfter = false;
            interrupted = false;
            WakeService.suspended = false;
            busy = false;
        }
        if (restart) {
            try { Thread.sleep(120); } catch (InterruptedException ignored) { }
            start(ctx);
        }
    }

    private static void send(Context ctx, String state, String text) {
        lastActivityAt = System.currentTimeMillis();
        try { FloatingAssistant.update(state, text); } catch (Throwable ignored) { }
        Intent i = new Intent(ACTION_STATE);
        i.setPackage(ctx.getPackageName());
        i.putExtra("state", state);
        i.putExtra("text", text);
        ctx.sendBroadcast(i);
    }

    /** 一轮录音的产物：PCM 与已经在推流的识别会话（本地或云端，二选一）。 */
    private static final class Utterance {
        short[] pcm;
        AsrClient.Session asr;
        LocalAsr.Session local;
        /** 录到了声音但电平/时长明显不够（多半是噪声或太远），不值得送去识别。 */
        boolean weak;
    }

    /**
     * 录音 + 自适应 VAD。
     * - 500ms 预录环形缓冲，避免首字被切
     * - 噪声底取开头 5 帧最小值，门限随环境变化
     * - 说完静音 700ms 结束，单轮最长 15s
     * - 云端模式边录边推流；本地模式只攒 PCM，录完统一归一化再解码
     * - 峰值 < 3500 或时长 < 350ms 的片段直接丢弃，不浪费一轮识别
     */
    private static short[] record(int noSpeechMs, Utterance utt) {
        AudioRecord rec = null;
        AsrClient.Session asr = null;
        LocalAsr.Session local = null;
        try {
            int sr = 16000;
            int min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, sr,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min * 2, sr * 2));
            rec.startRecording();
            // 建连与推流都在录音期间跑：说完时服务端已经有整段音频，
            // 只需要发结束帧等最终结果，省掉一次建连 + 整段上传的往返。
            // 本地模式下不建任何网络连接，音频只进 sherpa-onnx。
            if (appContext != null && LocalAsr.enabled(appContext)) {
                local = LocalAsr.Session.begin(appContext);
                if (utt != null) utt.local = local;
            } else if (appContext != null) {
                asr = AsrClient.Session.begin(appContext);
                if (utt != null) utt.asr = asr;
            }

            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            java.util.ArrayDeque<short[]> preRoll = new java.util.ArrayDeque<short[]>();
            short[] buf = new short[1600];
            boolean speech = false;
            long start = System.currentTimeMillis();
            long lastVoice = 0;
            int maxPeak = 0;
            long lastData = System.currentTimeMillis();
            // 噪声底：取开头 5 帧里最小的一帧，不用单帧直接定。
            // 环境本来就有电视/风扇声时（峰值 2000+），从 250 起步会把底噪
            // 当成人声；反过来第一帧正好是人声，单帧当底噪又会把门限抬到人声之上。
            double noise = -1.0;
            double minRms = Double.MAX_VALUE;
            int noiseFrames = 0;
            // 连续超门限的帧数：单帧瞬态（关门、碰桌子）不算开口说话
            int hot = 0;
            while (true) {
                if (interrupted) break;
                int n = rec.read(buf, 0, buf.length);
                long nowMs = System.currentTimeMillis();
                if (n <= 0) {
                    if (nowMs - lastData > 1500) {
                        Log.w(TAG, "mic no data for 1.5s, abort round");
                        break;
                    }
                    try { Thread.sleep(20); } catch (InterruptedException ignored) { break; }
                    continue;
                }
                lastData = nowMs;
                // 识别只收语音段（见下面的 speech 分支）：唤醒后到开口之间的静音
                // 一律不喂。本地模型是流式的，静音也照样要走一遍解码，
                // 而 MT8167 上 RTF 接近 2 —— 多喂 1.8 秒静音就多等 3 秒多。
                // 云端识别同理：少传静音也省一次上传。
                int peak = 0;
                long sumSq = 0;
                for (int i = 0; i < n; i++) {
                    peak = Math.max(peak, Math.abs(buf[i]));
                    sumSq += (long) buf[i] * buf[i];
                }
                maxPeak = Math.max(maxPeak, peak);
                double rms = Math.sqrt(sumSq / (double) Math.max(1, n));
                float lv = (float) Math.min(1.0, rms / 2200.0);
                micLevel = micLevel * 0.6f + lv * 0.4f;
                long now = System.currentTimeMillis();
                if (noise < 0) {
                    if (rms < minRms) minRms = rms;
                    if (++noiseFrames >= 5) noise = Math.max(150.0, minRms);
                }
                // 底噪还没量完时把门限顶到天上，这 500ms 只攒 preRoll 不判定。
                double gate = noise < 0 ? Double.MAX_VALUE : Math.max(350.0, noise * 2.0);
                if (!speech) {
                    // 峰值 + RMS 双条件：远场人声的 RMS 可能不高，但峰值明显。
                    // 绝对门限随噪声底浮动，否则安静房间里的稳定底噪也能触发；
                    // 实测纯风扇/空调声的峰值在 2400 上下，所以峰值门限不能再低于 2000，
                    // 否则会把两秒噪声当成一句话送去识别，白等 3 秒还容易让模型瞎猜两个字。
                    // 再要求连续 3 帧（300ms）超限，单帧瞬态不再算说话——
                    // 这 300ms 的延迟由 preRoll 的 500ms 预录兜住，不会吃字。
                    boolean longHot = (rms > gate || peak > Math.max(2000.0, noise * 6.0))
                            && peak > 900;
                    hot = longHot ? hot + 1 : 0;
                    if (hot >= 3) {
                        speech = true;
                        lastVoice = now;
                        // 把说话前的预录帧补回去，避免第一个字被吃掉。
                        for (short[] f : preRoll) {
                            writeShorts(bos, f, f.length);
                            if (local != null) local.feed(f, f.length);
                            else if (asr != null) asr.feed(f, f.length);
                        }
                        preRoll.clear();
                        writeShorts(bos, buf, n);
                        if (local != null) local.feed(buf, n);
                        else if (asr != null) asr.feed(buf, n);
                        Log.i(TAG, "speech start, gate=" + Math.round(gate) + " noise=" + Math.round(noise));
                    } else {
                        if (rms < noise * 2.5) noise = noise * 0.9 + rms * 0.1;
                        preRoll.addLast(java.util.Arrays.copyOf(buf, n));
                        while (preRoll.size() > 5) preRoll.removeFirst();
                        if (now - start > noSpeechMs) break;
                    }
                } else {
                    writeShorts(bos, buf, n);
                    if (local != null) local.feed(buf, n);
                    else if (asr != null) asr.feed(buf, n);
                    // 续话门限用「相对噪声底」的峰值：底噪大时 voice 仍能续上，
                    // 而电视/风扇这类稳定噪声不会把一句话一直拖到 15 秒上限。
                    if (rms > gate || peak > Math.max(700.0, noise * 3.0)) lastVoice = now;
                    if (now - lastVoice > 700) break;
                    if (now - start > 15000) break;
                }
            }
            micLevel = 0f;
            byte[] bytes = bos.toByteArray();
            short[] out = new short[bytes.length / 2];
            for (int i = 0; i < out.length; i++) {
                out[i] = (short) ((bytes[i * 2] & 0xff) | (bytes[i * 2 + 1] << 8));
            }
            Log.i(TAG, "recorded samples=" + out.length + " maxPeak=" + maxPeak);
            // 噪声/远场弱信号不送识别：本地模型 RTF≈1.6，白跑一轮要 3 秒；
            // 更糟的是它在这类片段上常吐出 1~2 个字，会被当成指令发给大模型，
            // 用户听到一个牛头不对马嘴的回答，比直接说"没听清"差得多。
            if (out.length < 16000 * 0.35 || maxPeak < 3500) {
                Log.w(TAG, "weak speech dropped: " + (out.length / 16) + "ms maxPeak=" + maxPeak);
                if (utt != null) utt.weak = out.length > 0;
                if (asr != null) asr.abort();
                if (local != null) local.abort();
                return new short[0];
            }
            if (utt != null) utt.pcm = out;
            return out;
        } catch (Exception e) {
            Log.e(TAG, "record failed", e);
            if (asr != null) asr.abort();
            if (local != null) local.abort();
            return null;
        } finally {
            if (rec != null) {
                try { rec.stop(); rec.release(); } catch (Exception ignored) { }
            }
        }
    }

    private static void writeShorts(java.io.ByteArrayOutputStream bos, short[] buf, int n) {
        for (int i = 0; i < n; i++) {
            bos.write(buf[i] & 0xff);
            bos.write((buf[i] >> 8) & 0xff);
        }
    }

    // ---------------- DeepSeek with tools ----------------

    /** 本地兜底：天气/时间/音量/导航/打开应用/音乐/小游戏这类短指令不交给模型。 */
    private static String localFastAction(String userText) {
        if (userText == null) return null;
        String t = userText.trim().replace(" ", "");
        if (t.isEmpty() || t.length() > 20) return null;

        // 1) 猜拳：上一轮已经问过“出什么”
        if ("rps".equals(pendingGame)) {
            String me = null;
            if (t.contains("石头")) me = "石头";
            else if (t.contains("剪刀")) me = "剪刀";
            else if (t.contains("布")) me = "布";
            pendingGame = null;
            if (me != null) {
                String[] opts = {"石头", "剪刀", "布"};
                String ai = opts[FUN.nextInt(3)];
                String result;
                if (me.equals(ai)) result = "平手";
                else if ((me.equals("石头") && ai.equals("剪刀"))
                        || (me.equals("剪刀") && ai.equals("布"))
                        || (me.equals("布") && ai.equals("石头"))) result = "你赢了";
                else result = "我赢了";
                return "你出" + me + "，我出" + ai + "，" + result + "。";
            }
        }
        if (t.contains("猜拳") || t.contains("石头剪刀布")) {
            pendingGame = "rps";
            return "来呀，你出石头、剪刀还是布？";
        }

        // 2) 小玩法（不依赖网络/模型）
        if (t.contains("夸夸我") || t.equals("夸我") || t.contains("夸我一句")) {
            String[] praises = {
                    "你今天看起来就很有精神，连屏幕都亮了一点。",
                    "你说话很好听，小布愿意一直听。",
                    "你认真起来的样子，比首页那张壁纸还好看。",
                    "你有一种让人放心的靠谱感，这个很难得。",
                    "你笑起来应该很好看，虽然小布看不见，但能感觉到。"
            };
            return praises[FUN.nextInt(praises.length)];
        }
        if (t.contains("学猫叫") || t.equals("猫叫") || t.contains("喵一个")) return "喵～";
        if (t.contains("学狗叫") || t.equals("狗叫") || t.contains("汪一个")) return "汪！";
        if (t.contains("抛硬币") || t.contains("扔硬币") || t.contains("正面反面")) {
            return FUN.nextBoolean() ? "硬币落下来，正面。" : "硬币落下来，反面。";
        }
        if (t.contains("今天吃什么") || t.equals("吃什么") || t.contains("吃点什么")) {
            String[] foods = {"火锅", "热汤面", "烤肉", "饺子", "炒饭", "寿司", "麻辣烫", "轻食沙拉"};
            return "今天吃" + foods[FUN.nextInt(foods.length)] + "吧，热乎一点。";
        }
        if (t.equals("你是谁") || t.equals("你叫什么") || t.equals("你几岁")) {
            return "我是小布，住在桌面里，专门陪你说话、放歌、看天气。";
        }
        if (t.equals("你好") || t.equals("嗨") || t.equals("在吗") || t.equals("小布")) {
            return "在呢，怎么了？";
        }
        if (t.contains("晚安") || t.equals("睡了") || t.contains("睡觉了")) {
            return "晚安，做个好梦。";
        }
        if (t.equals("早安") || t.equals("早上好")) {
            return "早呀，今天也慢慢来。";
        }
        if (t.contains("我回来了") || t.equals("回来了")) {
            return "欢迎回来，先喝口水歇会儿。";
        }
        if (t.contains("我出门了") || t.equals("出门了")) {
            return "路上小心，早点回来。";
        }
        if (t.contains("你爱我吗") || t.contains("喜欢我吗")) {
            return "小布会一直在这儿陪你。";
        }
        if (t.equals("运势") || t.contains("今日运势") || t.contains("今天运势")) {
            String[] fortunes = {
                    "今天适合做一件一直拖着的小事，做完会很轻松。",
                    "今天会遇到一个让你心情变好的小瞬间。",
                    "今天别急，慢一点反而更顺。",
                    "今天适合听一首老歌，见一个想见的人。",
                    "今天你的运气藏在“先试一下”里。"
            };
            return fortunes[FUN.nextInt(fortunes.length)];
        }

        // 3) 天气：纯天气信息本地查；带伞/穿衣/跑步/空气等建议留给模型综合说
        if (t.contains("为什么") || t.contains("形成") || t.contains("原因")) return null;
        boolean weatherAdvice = t.contains("带伞") || t.contains("穿什么") || t.contains("适合跑步")
                || t.contains("紫外线") || t.contains("空气质量") || t.contains("适合运动");
        boolean weatherQuery = !weatherAdvice && (t.contains("天气") || t.contains("下雨")
                || t.contains("气温") || t.contains("多少度") || t.contains("几度")
                || t.contains("冷不冷") || t.contains("热不热") || t.contains("预报"));
        if (weatherQuery) {
            String city = extractCity(t);
            String r = weatherFor(city);
            if (r != null && !r.startsWith("没找到")) return r;
            if (!city.isEmpty()) return weatherFor("");
            return r;
        }
        if (weatherAdvice) return weatherAdviceReply(t);

        // 4) 时间
        if (t.equals("几点了") || t.contains("现在几点") || t.contains("现在时间")
                || t.contains("今天几号") || t.contains("今天星期几") || t.equals("时间")) {
            SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.CHINA);
            SimpleDateFormat d = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
            return d.format(new Date()) + " " + f.format(new Date()) + "。";
        }

        // 5) 音量
        String vol = localVolume(t);
        if (vol != null) return vol;

        // 6) 导航
        if (t.contains("回主页") || t.contains("回桌面") || t.contains("回首页")
                || t.equals("返回") || t.equals("退出")) {
            boolean back = t.equals("返回");
            boolean ok = back ? NavService.back() : NavService.home();
            if (!ok) {
                try {
                    // 这个 ROM 不响应 KEYCODE_HOME，home 兜底必须显式拉起檐下
                    ok = back
                            ? Shell.exec("input keyevent KEYCODE_BACK", true)
                            : Shell.exec("am start -n com.margin.home/.MainActivity", true);
                } catch (Throwable ignored) { }
            }
            return ok ? (back ? "好，返回。" : "好，回桌面。") : "导航没就绪，稍后再试。";
        }

        // 7) 打开应用
        if (t.startsWith("打开") && t.length() > 2) {
            try {
                JSONObject a = new JSONObject();
                a.put("name", t.substring(2));
                String r = execute(appContext, "open_app", a);
                if (r != null && !r.contains("\"ok\":false")) return r;
            } catch (Exception ignored) { }
        }

        // 8) 复杂问题/音乐指令的排除项
        if (t.contains("为什么") || t.contains("怎么") || t.contains("什么") || t.contains("吗")
                || t.contains("是不是") || t.contains("在哪") || t.contains("如何")
                || t.contains("意思") || t.contains("介绍")) return null;
        if ((t.contains("讲") || t.contains("说") || t.contains("故事") || t.contains("背")
                || t.contains("诗") || t.contains("笑") || t.contains("文章"))
                && !t.contains("歌") && !t.contains("音乐") && !t.contains("播放")) return null;

        // 9) 音乐
        // 注意：resumeAfter 只能在真正命中播放动作时清掉。以前一进这一段就清，
        // 结果「来首音乐」这类没命中关键词、又交给 LLM 的句子会让唤醒时暂停的歌不再恢复。
        if (t.contains("暂停") || t.equals("停") || t.contains("停一下")
                || t.contains("停下") || t.contains("别放了") || t.contains("关闭音乐")) {
            resumeAfter = false;
            musicCmd("pause");
            return "已暂停，想听随时说一声。";
        }
        if (t.contains("继续") || t.contains("接着放") || t.contains("别停")) {
            resumeAfter = false;
            musicCmd("resume");
            return "继续播放。";
        }
        if (t.contains("下一首") || t.contains("下一曲") || t.contains("切歌")
                || t.contains("换一首") || t.contains("换歌") || t.contains("跳过")) {
            resumeAfter = false;
            musicCmd("next");
            JSONObject o = nowPlaying();
            String title = o == null ? "" : o.optString("title", "");
            return title.isEmpty() ? "切好了。" : "切好了，现在放的是《" + title + "》。";
        }
        if (t.contains("上一首") || t.contains("上一曲")) {
            resumeAfter = false;
            musicCmd("prev");
            JSONObject o = nowPlaying();
            String title = o == null ? "" : o.optString("title", "");
            return title.isEmpty() ? "回到上一首了。" : "回到上一首，《" + title + "》。";
        }
        return null;
    }

    /** 从“上海天气/今天天气怎么样”里抠出城市名；抠不出就返回空串（当前城市）。 */
    private static String extractCity(String t) {
        String c = t;
        String[] junk = {"今天", "明天", "后天", "现在", "当前", "的", "天气", "预报",
                "怎么样", "如何", "查询", "查一下", "帮我", "看看", "一下", "会", "要",
                "吗", "呢", "呀", "啊", "冷不冷", "热不热", "多少度", "几度", "气温",
                "下雨", "带伞", "穿什么", "适合", "跑步", "空气", "质量", "紫外线",
                "湿度", "风力", "日出", "日落", "体感", "温度", "最高", "最低", "衣服"};
        for (int i = 0; i < junk.length; i++) c = c.replace(junk[i], "");
        c = c.replaceAll("[^\\u4e00-\\u9fa5]", "");
        return (c.length() >= 2 && c.length() <= 4) ? c : "";
    }

    private static String localVolume(String t) {
        try {
            if (appContext == null) return null;
            AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return null;
            if (!(t.contains("音量") || t.contains("声音") || t.contains("静音")
                    || t.contains("小声") || t.contains("大声"))) return null;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int step = Math.max(1, Math.round(max / 15f));
            int target = cur;
            if (t.contains("静音")) target = 0;
            else if (t.contains("最大")) target = max;
            else {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(\\d+)").matcher(t);
                if (m.find()) {
                    int v = Integer.parseInt(m.group(1));
                    // 和 set_volume 工具保持同一套 0-15 档位
                    target = v <= 15 ? Math.round(v * max / 15f) : Math.max(0, Math.min(max, v));
                } else if (t.contains("大")) target = Math.min(max, cur + step);
                else if (t.contains("小")) target = Math.max(0, cur - step);
                else return null;
            }
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            int level = Math.round(target * 15f / Math.max(1, max));
            return "音量调到 " + level + "/15。";
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String chat(Context ctx, String userText) throws Exception {
        // 简单音乐指令本地直接执行：不能因为 DeepSeek 偶尔“只说不做”就假装暂停了
        String fast = localFastAction(userText);
        if (fast != null) {
            Log.i(TAG, "local fast action: " + fast);
            synchronized (history) {
                lastChatAt = System.currentTimeMillis();
            }
            // 本地快捷回复不走 LLM，follow-up 也本地决定：回答在提问/等确认时才继续开麦，
            // 避免 runTurns 再发一次 decideFollowUp 请求（多 1~2 秒 + token）。
            followUpWanted = !userWantsEnd(userText) && asksQuestion(fast);
            followUpDecided = true;
            return fast;
        }
        // 确实没网就别去等 5 秒连接超时：直接给结论，用户还能立刻重试
        if (!networkAvailable(ctx)) {
            LAST_NET_TIP.set("现在没有网络，先连上 WiFi");
            Log.w(TAG, "llm skipped: no active network");
            return null;
        }
        beginNetBudget();
        try {
            long now = System.currentTimeMillis();
            synchronized (history) {
                // 30 分钟没有说话就当作新会话，避免旧上下文串味
                if (now - lastChatAt > SESSION_TTL_MS) history.clear();
                lastChatAt = now;
            }
            StringBuilder used = new StringBuilder();
            String reply = chatInner(ctx, userText, used, "");
            // 只说不做：明显是动作指令却没调任何工具，追加系统提醒再要一次
            if (used.length() == 0 && looksLikeAction(userText)) {
                Log.w(TAG, "no tool call for action intent, retry with nudge");
                StringBuilder used2 = new StringBuilder();
                String retry = chatInner(ctx, userText, used2,
                        "\n\n【系统提醒】用户这句话是要执行动作，你上一轮没有调用任何工具就直接回答了。"
                        + "现在就调用对应的工具，不要只说不做。");
                if (used2.length() > 0 && retry != null) {
                    reply = retry;
                    used = used2;
                }
            }
            if (reply != null && !reply.isEmpty()) {
                synchronized (history) {
                    history.add(new JSONObject().put("role", "user").put("content", userText));
                    history.add(new JSONObject().put("role", "assistant").put("content", reply));
                    while (history.size() > MAX_HISTORY) history.remove(0);
                    // 再按总字数裁剪：成对（user + assistant）从最老的开始丢。
                    // 只删单条会让角色交替断掉，模型容易把上一轮回答当成用户刚说的话。
                    int chars = 0;
                    for (int i = 0; i < history.size(); i++) {
                        chars += history.get(i).optString("content", "").length();
                    }
                    while (chars > MAX_HISTORY_CHARS && history.size() >= 2) {
                        chars -= history.get(0).optString("content", "").length();
                        chars -= history.get(1).optString("content", "").length();
                        history.remove(0);
                        history.remove(0);
                    }
                }
            }
            try {
                Prefs.logTurn(appContext != null ? appContext : ctx, userText, used.toString(), reply);
            } catch (Exception ignored) { }
            return reply;
        } finally {
            endNetBudget();
        }
    }

    private static String timeContext() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int hour = c.get(java.util.Calendar.HOUR_OF_DAY);
        String period;
        if (hour < 5) period = "深夜";
        else if (hour < 9) period = "早晨";
        else if (hour < 12) period = "上午";
        else if (hour < 14) period = "中午";
        else if (hour < 18) period = "下午";
        else if (hour < 22) period = "晚上";
        else period = "深夜";
        String stamp = new SimpleDateFormat("M月d日 EEEE HH:mm", Locale.CHINA)
                .format(new Date());
        return "【当前环境】现在 " + stamp + "（" + period + "）。\n";
    }

    private static String chatInner(Context ctx, String userText, StringBuilder used,
                                    String extraSystem) throws Exception {
        JSONArray messages = new JSONArray();
        String prefs = Prefs.promptBlock(appContext);
        if (!prefs.isEmpty()) {
            Log.i(TAG, "prefs injected: " + prefs.replace("\n", " "));
        }
        messages.put(new JSONObject().put("role", "system")
                .put("content", timeContext() + SYSTEM_PROMPT + prefs + extraSystem));
        synchronized (history) {
            for (int i = 0; i < history.size(); i++) messages.put(history.get(i));
        }
        messages.put(new JSONObject().put("role", "user").put("content", userText));

        for (int round = 0; round < 3; round++) {
            JSONObject msg = call(ctx, messages);
            if (msg == null) return null;
            JSONArray toolCalls = msg.optJSONArray("tool_calls");
            String assistantContent = msg.optString("content", "");
            if (toolCalls == null || toolCalls.length() == 0) {
                return assistantContent;
            }
            messages.put(new JSONObject()
                    .put("role", "assistant")
                    .put("content", assistantContent)
                    .put("tool_calls", toolCalls));
            boolean followUpCalled = false;
            for (int i = 0; i < toolCalls.length(); i++) {
                JSONObject call = toolCalls.getJSONObject(i);
                String name = call.getJSONObject("function").optString("name");
                String args = call.getJSONObject("function").optString("arguments", "{}");
                send(ctx, "tool", "调用 " + labelOf(name));
                // 模型偶尔会返回空串或截断的 arguments；这里不能直接 new，
                // 否则整个复盘轮次被一个坏参数打断，用户只会听到“网络开小差”。
                JSONObject toolArgs;
                try {
                    toolArgs = new JSONObject(
                            args == null || args.trim().isEmpty() ? "{}" : args);
                } catch (Exception pe) {
                    Log.w(TAG, "bad tool args for " + name + ", fallback to {}");
                    toolArgs = new JSONObject();
                }
                String result = execute(ctx, name, toolArgs);
                Log.i(TAG, "tool " + name + " -> " + result);
                if ("set_follow_up".equals(name)) followUpCalled = true;
                if (!"set_follow_up".equals(name)) {
                    if (used.length() > 0) used.append(',');
                    used.append(name);
                }
                messages.put(new JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", call.optString("id", ""))
                        .put("content", result));
            }
            // set_follow_up 是终止工具：它决定下一轮是否开麦，不再让模型为它多跑一轮，
            // 否则模型会连续调用它，最后撞到 chatInner 的兜底「这个我暂时处理不了」。
            if (followUpCalled) {
                Log.i(TAG, "followup terminal chars="
                        + (assistantContent == null ? 0 : assistantContent.length()));
                // 模型只调了 set_follow_up 而正文为空时，不要再 TTS 一句无意义的"好。"
                return assistantContent == null ? "" : assistantContent.trim();
            }
        }
        return "这个我暂时处理不了";
    }

    /** 本地快捷回复是否需要继续开麦：回答本身在提问或等确认时才继续。 */
    private static boolean asksQuestion(String text) {
        if (text == null) return false;
        String t = text.trim();
        return t.endsWith("？") || t.endsWith("?");
    }

    /** 用户明确说结束/不用了/再见时，本地兜底关闭 follow-up。 */
    private static boolean userWantsEnd(String text) {
        if (text == null) return false;
        String t = text.trim().replace(" ", "");
        if (t.contains("陪我聊") || t.contains("继续聊") || t.contains("再聊会")) return false;
        // 不能只匹配整句：ASR 常常带语气词或标点，如「不用了谢谢」「好了好了」
        String[] ends = {"不用了", "不聊了", "结束吧", "再见", "拜拜", "晚安", "睡了", "够了"};
        for (int i = 0; i < ends.length; i++) {
            if (t.contains(ends[i])) return true;
        }
        return t.equals("好了") || t.equals("谢谢") || t.equals("不用");
    }

    /** 粗略判断这句话是不是「要执行动作」，用于兜住模型只说不做。 */
    private static boolean looksLikeAction(String text) {
        if (text == null) return false;
        return Pattern.compile(
                "(播放|放一首|放首|放点|放个|来一首|来点歌|听一首|听点|暂停|停一下|停下|继续|接着放|"
                + "下一首|上一首|切歌|换一首|换歌|音量|声音大|声音小|静音|小声|返回|回主页|回桌面|"
                + "最近任务|天气|几点了|现在几点|今天几号|日期|"
                + "提醒|闹钟|倒计时|计时|备忘|记一下|打开|播报|早报)"
        ).matcher(text).find();
    }

    private static String labelOf(String name) {
        if ("music_control".equals(name)) return "音乐";
        if ("music_search".equals(name)) return "搜索音乐";
        if ("music_play".equals(name)) return "播放音乐";
        if ("get_weather".equals(name)) return "天气";
        if ("get_time".equals(name)) return "时间";
        if ("set_volume".equals(name)) return "音量";
        if ("system_nav".equals(name)) return "导航";
        if ("set_follow_up".equals(name)) return "连续对话";
        return name;
    }

    private static JSONObject call(Context ctx, JSONArray messages) throws Exception {
        JSONObject body = new JSONObject()
                .put("model", "deepseek-chat")
                .put("messages", messages)
                .put("tools", tools())
                .put("tool_choice", "auto")
                .put("max_tokens", 1500)
                .put("temperature", 0.6);
        return callBody(ctx, body);
    }

    /** 模型漏调 set_follow_up 时的兜底决策：强制 DeepSeek 只调用这个工具。 */
    private static boolean decideFollowUp(Context ctx, String userText, String reply) {
        try {
            // 决策只是补充信息：给它 8 秒预算，网络差时别让线程长时间挂着重试
            NET_DEADLINE.set(Long.valueOf(System.currentTimeMillis() + 8000L));
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system").put("content",
                    "你只负责判断是否需要继续对话。必须调用 set_follow_up，不要输出其他内容。"
                            + "助手在提问、等用户确认、任务未完成或对话明显会继续→true；"
                            + "事实回答已完成、告别、用户要安静→false。"));
            messages.put(new JSONObject().put("role", "user").put("content",
                    "用户说：" + (userText == null ? "" : userText)
                            + "\n助手回答：" + (reply == null ? "" : reply)
                            + "\n请判断现在是否应该继续开麦听用户下一句。"));
            JSONObject params = new JSONObject()
                    .put("type", "object")
                    .put("properties", new JSONObject()
                            .put("listen", new JSONObject().put("type", "boolean")))
                    .put("required", new JSONArray().put("listen"));
            JSONArray one = new JSONArray().put(fn("set_follow_up",
                    "决定本轮回答后是否继续开麦听下一句。", params));
            JSONObject choice = new JSONObject().put("type", "function")
                    .put("function", new JSONObject().put("name", "set_follow_up"));
            JSONObject body = new JSONObject()
                    .put("model", "deepseek-chat")
                    .put("messages", messages)
                    .put("tools", one)
                    .put("tool_choice", choice)
                    .put("max_tokens", 64)
                    .put("temperature", 0.0);
            JSONObject msg = callBody(ctx, body);
            JSONArray tcs = msg == null ? null : msg.optJSONArray("tool_calls");
            if (tcs != null && tcs.length() > 0) {
                JSONObject f = tcs.getJSONObject(0).optJSONObject("function");
                if (f != null) {
                    JSONObject a = new JSONObject(f.optString("arguments", "{}"));
                    return a.optBoolean("listen", false);
                }
            }
            // API 异常时只做保守兜底：回答以问号结尾就再听一次。
            if (msg != null && reply != null) {
                String t = reply.trim();
                return t.endsWith("？") || t.endsWith("?");
            }
        } catch (Throwable t) {
            Log.w(TAG, "decide follow-up failed", t);
        } finally {
            NET_DEADLINE.remove();
        }
        return false;
    }

    /**
     * 最近一次 LLM HTTP 状态码，0 表示还没拿到响应。
     *
     * 必须按线程隔离：follow-up 决策线程与主对话线程会同时发请求，
     * 共用一个静态字段时，A 请求的 4xx 会被 B 读到，导致该重试的不重试、
     * 不该重试的多发一次。
     */
    private static final ThreadLocal<Integer> LAST_HTTP = new ThreadLocal<Integer>();

    private static int lastHttpCode() {
        Integer v = LAST_HTTP.get();
        return v == null ? 0 : v.intValue();
    }

    /** 本次失败的用户可读原因，供上层播报；成功时清空。 */
    private static final ThreadLocal<String> LAST_NET_TIP = new ThreadLocal<String>();
    /** 本轮对话所有 LLM 请求的截止时间（毫秒时间戳）；缺失表示不限。 */
    private static final ThreadLocal<Long> NET_DEADLINE = new ThreadLocal<Long>();

    private static final int LLM_CONNECT_TIMEOUT_MS = 5000;
    private static final int LLM_READ_TIMEOUT_MS = 25000;
    /** 一轮对话内所有请求（工具往返 + 重试）的总时长上限。 */
    private static final long TURN_NET_BUDGET_MS = 45000L;
    /** 单次请求最多尝试次数（首次 + 2 次重试）。 */
    private static final int LLM_MAX_ATTEMPTS = 3;

    /** 开一轮对话的预算：超出后不再重试，宁可先说「慢」也别无限等。 */
    private static void beginNetBudget() {
        NET_DEADLINE.set(Long.valueOf(System.currentTimeMillis() + TURN_NET_BUDGET_MS));
        LAST_NET_TIP.remove();
    }

    private static void endNetBudget() {
        NET_DEADLINE.remove();
    }

    /** 剩余预算（毫秒）；-1 表示不限（例如并行的 follow-up 决策线程）。 */
    private static long remainingBudgetMs() {
        Long d = NET_DEADLINE.get();
        if (d == null) return -1L;
        return d.longValue() - System.currentTimeMillis();
    }

    /** 上次对话失败的原因；没失败过就给通用提示。 */
    static String lastNetTip() {
        String t = LAST_NET_TIP.get();
        return t == null ? "网络好像开小差了，等会儿再试" : t;
    }

    /**
     * 直接看系统当前有没有可用网络。
     *
     * 只用于「快速失败」：确实没网就不必去等 5 秒连接超时。
     * 任何异常都按「有网」处理，宁可多试一次，也不能因为读不到状态掐掉正常请求。
     */
    static boolean networkAvailable(Context ctx) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null) return true;
            return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * 对话请求：按错误类型决定「重试」还是「立刻失败」。
     *
     * 可重试：连接/读超时、连接被重置、5xx、429、200 但正文解析失败
     *         （移动网络下 TLS 中途被掐很常见）。
     * 不可重试：DNS 失败、401/402/403/404/400、证书错误——重试只会让用户白等。
     *
     * 重试前退避 300ms / 600ms（带抖动），并受本轮总预算约束。
     */
    private static JSONObject callBody(Context ctx, JSONObject body) throws Exception {
        String tip = null;
        for (int attempt = 0; attempt < LLM_MAX_ATTEMPTS; attempt++) {
            if (attempt > 0) {
                long left = remainingBudgetMs();
                long backoff = 300L * (1L << (attempt - 1)) + (long) (Math.random() * 200);
                if (left >= 0 && left < backoff + 4000L) {
                    tip = "网络太慢，这轮先不等了";
                    break;
                }
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            try {
                JSONObject r = callBodyOnce(ctx, body);
                if (r != null) {
                    LAST_NET_TIP.remove();
                    return r;
                }
                int code = lastHttpCode();
                if (code == 401) {
                    // 密钥为空和密钥写错，用户要做的事不一样，分开说
                    String k = dsKey();
                    tip = (k == null || k.trim().isEmpty())
                            ? "还没填对话密钥，去配置页填 DeepSeek API Key"
                            : "对话密钥不对，去配置页改一下";
                    break;
                }
                if (code == 402) { tip = "账户余额不足，先充值再用"; break; }
                if (code == 403 || code == 404) { tip = "对话接口被拒绝，检查地址和密钥"; break; }
                if (code == 400) { tip = "这条请求被服务端拒绝了"; break; }
                if (code == 429) { tip = "请求太频繁，等几秒再说"; continue; }
                if (code >= 500) { tip = "对话服务出故障了，稍后再试"; continue; }
                tip = "对话服务返回异常（" + code + "）";
                break;
            } catch (java.net.UnknownHostException e) {
                tip = "没连上网，检查一下 WiFi";
                break;
            } catch (java.net.SocketTimeoutException e) {
                tip = "网络有点慢，没能及时收到回答";
                continue;
            } catch (javax.net.ssl.SSLException e) {
                tip = "安全连接失败，检查系统时间是否准确";
                break;
            } catch (java.io.IOException e) {
                tip = "网络断了，再说一次试试";
                continue;
            } catch (org.json.JSONException e) {
                // 200 但正文不是合法 JSON：多半是链路被中途截断，重试一次通常能过
                tip = "回答内容没接收完整";
                continue;
            }
        }
        LAST_NET_TIP.set(tip == null ? "网络出问题了，等会儿再试" : tip);
        Log.w(TAG, "llm net fail: " + LAST_NET_TIP.get());
        return null;
    }

    private static JSONObject callBodyOnce(Context ctx, JSONObject body) throws Exception {
        // 按本轮剩余预算裁剪超时：单次请求不能把整轮时间吃光
        long left = remainingBudgetMs();
        int connectTimeout = LLM_CONNECT_TIMEOUT_MS;
        int readTimeout = LLM_READ_TIMEOUT_MS;
        if (left >= 0) {
            if (left < 2500L) throw new java.net.SocketTimeoutException("turn budget exhausted");
            connectTimeout = (int) Math.min(connectTimeout, left);
            readTimeout = (int) Math.min(readTimeout, Math.max(3000L, left - connectTimeout));
        }
        HttpURLConnection c = (HttpURLConnection) new URL(
                dsUrl()).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(connectTimeout);
        c.setReadTimeout(readTimeout);
        c.setDoOutput(true);
        c.setUseCaches(false);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Authorization", "Bearer " + dsKey());
        byte[] payload = body.toString().getBytes("UTF-8");
        // 提前声明长度：免去 chunked 缓冲，服务端也能立刻开始处理
        c.setFixedLengthStreamingMode(payload.length);
        OutputStream os = c.getOutputStream();
        os.write(payload);
        os.close();

        int code = c.getResponseCode();
        LAST_HTTP.set(Integer.valueOf(code));
        if (code != 200) {
            // 带上服务端错误正文，401/402/429 时能直接看出是密钥、额度还是限流
            Log.w(TAG, "deepseek http " + code + " " + errorBody(c));
            return null;
        }
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        JSONObject o = new JSONObject(sb.toString());
        JSONObject choice = o.getJSONArray("choices").getJSONObject(0);
        JSONObject msg = choice.getJSONObject("message");
        // 记录 finish_reason 和长度：长文被截断时能一眼看出是 length 还是模型自己停了
        Log.i(TAG, "llm finish=" + choice.optString("finish_reason", "?")
                + " chars=" + msg.optString("content", "").length()
                + " tools=" + (msg.optJSONArray("tool_calls") == null ? 0 : msg.optJSONArray("tool_calls").length()));
        return msg;
    }

    /** 读错误响应正文（截断到 300 字），避免只看到一个状态码无法定位。 */
    private static String errorBody(HttpURLConnection c) {
        try {
            java.io.InputStream es = c.getErrorStream();
            if (es == null) return "";
            BufferedReader er = new BufferedReader(new InputStreamReader(es, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = er.readLine()) != null && sb.length() < 300) sb.append(line);
            er.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONArray tools() throws Exception {
        JSONArray cached = TOOL_CACHE;
        if (cached != null) return cached;
        synchronized (TOOL_LOCK) {
            cached = TOOL_CACHE;
            if (cached != null) return cached;
            cached = buildTools();
            TOOL_CACHE = cached;
            return cached;
        }
    }

    private static JSONArray buildTools() throws Exception {
        JSONArray tools = new JSONArray();

        JSONObject searchParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("query", new JSONObject().put("type", "string"))
                        .put("limit", new JSONObject().put("type", "integer")))
                .put("required", new JSONArray().put("query"));
        tools.put(fn("music_search", "搜索歌曲，返回多条候选（title/artist/hash，默认 8 条）。用户点歌但没说清版本、"
                + "或带剧名/作品名/歌手限定词时先用它；query 要保留全部限定词，再从结果里选对 hash。", searchParams));

        JSONObject playParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("hash", new JSONObject().put("type", "string"))
                        .put("query", new JSONObject().put("type", "string"))
                        .put("count", new JSONObject().put("type", "integer")
                                .put("description", "一次找几首进歌单，默认 6，最多 12")))
                .put("required", new JSONArray());
        tools.put(fn("music_play", "后台播放歌曲：可传 search 返回的 hash，或直接传 query。"
                + "query 必须保留歌名/歌手/剧名/版本等限定词；具体某一首/某一版默认只播 1 首（count=1），"
                + "只给歌手、风格或“来点歌”时 count 可 4–6。", playParams));

        JSONObject musicParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("action", new JSONObject().put("type", "string")
                                .put("enum", new JSONArray().put("play")
                                        .put("pause").put("resume")
                                        .put("next").put("prev")))
                        .put("query", new JSONObject().put("type", "string")))
                .put("required", new JSONArray().put("action"));
        tools.put(fn("music_control", "控制音乐：暂停/继续/上一首/下一首；暂停后不要自动恢复音乐。"
                + "action=play 不带 query 表示随机放一首新的。", musicParams));

        JSONObject weatherParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("city", new JSONObject().put("type", "string")))
                .put("required", new JSONArray());
        tools.put(fn("get_weather", "查询首页当前城市的详细天气；用户明确说“上海/北京天气”时把城市名填 city。"
                + "返回温度、体感、湿度、风、未来预报、降水概率、紫外线、空气质量、日出日落。", weatherParams));

        JSONObject timeParams = new JSONObject().put("type", "object")
                .put("properties", new JSONObject()).put("required", new JSONArray());
        tools.put(fn("get_time", "获取当前日期、星期和时间。", timeParams));

        JSONObject volParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("value", new JSONObject().put("type", "integer")
                                .put("minimum", 0).put("maximum", 15)))
                .put("required", new JSONArray().put("value"));
        tools.put(fn("set_volume", "设置媒体音量，0 到 15。", volParams));

        JSONObject remindParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("text", new JSONObject().put("type", "string"))
                        .put("minutes", new JSONObject().put("type", "integer"))
                        .put("at", new JSONObject().put("type", "string")))
                .put("required", new JSONArray().put("text"));
        tools.put(fn("set_reminder", "定提醒/闹钟/倒计时。minutes=多少分钟后，或 at=\"HH:mm\" 指定时刻，二选一。", remindParams));

        JSONObject emptyParams = new JSONObject().put("type", "object")
                .put("properties", new JSONObject()).put("required", new JSONArray());
        tools.put(fn("list_reminders", "查看还没响的提醒。", emptyParams));

        JSONObject cancelParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("text", new JSONObject().put("type", "string"))
                        .put("at", new JSONObject().put("type", "string")))
                .put("required", new JSONArray());
        tools.put(fn("cancel_reminders",
                "取消提醒：text 按内容匹配、at 按 HH:mm 匹配，都不传就取消全部。", cancelParams));

        JSONObject briefingParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("at", new JSONObject().put("type", "string"))
                        .put("hour", new JSONObject().put("type", "integer"))
                        .put("minute", new JSONObject().put("type", "integer")))
                .put("required", new JSONArray());
        tools.put(fn("set_briefing",
                "设置每天固定时刻的播报（天气+备忘+提醒），at=\"07:30\" 或 hour/minute。", briefingParams));
        tools.put(fn("cancel_briefing", "关掉每日播报。", emptyParams));
        tools.put(fn("open_space", "打开小布空间（今日建议/待办/备忘/记忆）。", emptyParams));
        tools.put(fn("get_forecast", "查未来三天天气。", emptyParams));
        {
            org.json.JSONObject p = new org.json.JSONObject();
            try {
                p.put("type", "object");
                org.json.JSONObject amt = new org.json.JSONObject();
                amt.put("type", "number");
                amt.put("description", "金额（元）");
                org.json.JSONObject cat = new org.json.JSONObject();
                cat.put("type", "string");
                cat.put("description", "分类：餐饮/交通/购物/娱乐/医疗/其他");
                org.json.JSONObject note = new org.json.JSONObject();
                note.put("type", "string");
                note.put("description", "备注，比如「午饭」");
                org.json.JSONObject props = new org.json.JSONObject();
                props.put("amount", amt);
                props.put("category", cat);
                props.put("note", note);
                p.put("properties", props);
                p.put("required", new org.json.JSONArray().put("amount"));
            } catch (Exception ignored) { }
            tools.put(fn("ledger_add", "记一笔账（本地保存）。", p));
        }
        tools.put(fn("ledger_summary", "看本月记账汇总，并展示一张账单卡片。", emptyParams));
        {
            org.json.JSONObject p = new org.json.JSONObject();
            try {
                p.put("type", "object");
                org.json.JSONObject off = new org.json.JSONObject();
                off.put("type", "string");
                off.put("description", "每天熄屏时间，HH:MM，比如 23:00；两个参数都空表示查询");
                org.json.JSONObject on = new org.json.JSONObject();
                on.put("type", "string");
                on.put("description", "每天亮屏时间，HH:MM，比如 07:00");
                org.json.JSONObject props = new org.json.JSONObject();
                props.put("off", off);
                props.put("on", on);
                p.put("properties", props);
            } catch (Exception ignored) { }
            tools.put(fn("set_power_schedule",
                    "设置每天定时熄屏/亮屏（智能屏的开关机）。两个参数都空时返回当前设置。",
                    p));
        }
        {
            org.json.JSONObject p = new org.json.JSONObject();
            try {
                p.put("type", "object");
                org.json.JSONObject js = new org.json.JSONObject();
                js.put("type", "string");
                js.put("description", "卡片 JSON。结构：{\"title\":\"\",\"subtitle\":\"\",\"blocks\":["
                        + "{\"type\":\"hero\",\"value\":\"-0.3°\",\"label\":\"室外\"} | "
                        + "{\"type\":\"kv\",\"items\":[[\"湿度\",\"33%\"]]} | "
                        + "{\"type\":\"list\",\"items\":[{\"t\":\"今天\",\"d\":\"-10~6°\",\"r\":\"\"}]} | "
                        + "{\"type\":\"text\",\"text\":\"...\"} | "
                        + "{\"type\":\"bars\",\"items\":[{\"label\":\"支出\",\"value\":65,\"text\":\"65%\"}]} | "
                        + "{\"type\":\"chips\",\"items\":[\"标签一\",\"标签二\"]} | "
                        + "{\"type\":\"actions\",\"items\":[{\"label\":\"换一首\",\"action\":\"ask\",\"arg\":\"换一首歌\"}]}"
                        + "]}。bars 的 value 是 0-100 的数字；chips 是纯字符串数组；actions 的 action 用 ask 时 arg 是下一句要对用户说的话。");
                org.json.JSONObject props = new org.json.JSONObject();
                props.put("json", js);
                p.put("properties", props);
                p.put("required", new org.json.JSONArray().put("json"));
            } catch (Exception ignored) { }
            tools.put(fn("show_card",
                    "把结构化结果画成一张卡片显示在屏幕上（天气、翻译、单词、账单、快递等）。简单一句话能答清楚的就不要用。",
                    p));
        }
        {
            org.json.JSONObject p = new org.json.JSONObject();
            try {
                p.put("type", "object");
                org.json.JSONObject min = new org.json.JSONObject();
                min.put("type", "integer");
                min.put("description", "多少分钟后停止播放，默认 30");
                org.json.JSONObject props = new org.json.JSONObject();
                props.put("minutes", min);
                p.put("properties", props);
            } catch (Exception ignored) { }
            tools.put(fn("sleep_timer", "睡前定时：N 分钟后自动暂停音乐。", p));
        }
        tools.put(fn("get_suggestions", "看看小布有什么主动建议（天气相关）。", emptyParams));

        JSONObject openParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject().put("name", new JSONObject().put("type", "string")))
                .put("required", new JSONArray().put("name"));
        tools.put(fn("open_app", "按名字打开屏幕上的应用。", openParams));

        JSONObject memoParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject().put("text", new JSONObject().put("type", "string")))
                .put("required", new JSONArray().put("text"));
        tools.put(fn("memo_add", "记一条备忘。", memoParams));
        tools.put(fn("memo_list", "列出所有备忘。", emptyParams));
        tools.put(fn("memo_clear", "清空所有备忘。", emptyParams));

        JSONObject navParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("action", new JSONObject().put("type", "string")
                                .put("enum", new JSONArray().put("back").put("home").put("recents"))))
                .put("required", new JSONArray().put("action"));
        tools.put(fn("system_nav", "系统导航：返回上一级(back)、回到桌面(home)、最近任务(recents)。", navParams));

        {
            org.json.JSONObject p = new org.json.JSONObject();
            try {
                p.put("type", "object");
                org.json.JSONObject action = new org.json.JSONObject();
                action.put("type", "string");
                action.put("enum", new org.json.JSONArray()
                        .put("on").put("off").put("pause").put("status"));
                org.json.JSONObject props = new org.json.JSONObject();
                props.put("action", action);
                p.put("properties", props);
                p.put("required", new org.json.JSONArray().put("action"));
            } catch (Exception ignored) { }
            tools.put(fn("set_motion_wake",
                    "控制画面唤醒：有人走近自动点亮屏幕。action=on 开启、off 彻底关闭、pause 临时暂停、status 查询当前状态。",
                    p));
        }

        JSONObject followParams = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("listen", new JSONObject().put("type", "boolean")
                                .put("description", "true=回答完继续开麦等用户下一句；false=结束本轮")))
                .put("required", new JSONArray().put("listen"));
        tools.put(fn("set_follow_up",
                "决定本轮回答后是否继续开麦听下一句。每次回答都必须调用一次；"
                        + "提问/等确认/任务未完成用 true，事实问答完成或用户要结束时用 false。",
                followParams));
        return tools;
    }

    private static JSONObject fn(String name, String desc, JSONObject params) throws Exception {
        return new JSONObject().put("type", "function").put("function",
                new JSONObject().put("name", name).put("description", desc).put("parameters", params));
    }

    private static String execute(Context ctx, String name, JSONObject args) {
        try {
            if ("set_follow_up".equals(name)) {
                boolean listen = args.optBoolean("listen", false);
                followUpWanted = listen;
                followUpDecided = true;
                Log.i(TAG, "set_follow_up listen=" + listen);
                return "{\"ok\":true,\"listen\":" + listen + "}";
            }
            if ("get_weather".equals(name)) {
                return weatherFor(args.optString("city", "").trim());
            }
            if ("get_time".equals(name)) {
                SimpleDateFormat f = new SimpleDateFormat("yyyy年M月d日 EEEE HH:mm", Locale.CHINA);
                return f.format(new Date());
            }
            if ("set_volume".equals(name)) {
                int v = args.optInt("value", 8);
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int idx = Math.max(0, Math.min(max, v * max / 15));
                am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0);
                return "音量已调到 " + v + "/15";
            }
            if ("system_nav".equals(name)) {
                String act = args.optString("action", "back");
                boolean ok;
                if ("home".equals(act)) ok = NavService.home();
                else if ("recents".equals(act)) ok = NavService.recents();
                else ok = NavService.back();
                return ok ? "已" + ("home".equals(act) ? "回到桌面" : "recents".equals(act) ? "打开最近任务" : "返回") : "导航服务未就绪";
            }
            if ("set_reminder".equals(name)) return setReminder(args);
            if ("list_reminders".equals(name)) {
                String d = Reminders.describe(appContext);
                return d.isEmpty() ? "现在没有待响的提醒" : "待响提醒：" + d;
            }
            if ("cancel_reminders".equals(name)) {
                String q = args.optString("text", "").trim();
                if (q.isEmpty()) q = args.optString("at", "").trim();
                int n = Reminders.cancelMatching(appContext, q);
                if (n <= 0) return "没有匹配的提醒";
                return q.isEmpty() ? "已取消 " + n + " 个提醒" : "已取消「" + q + "」相关的 " + n + " 个提醒";
            }
            if ("open_space".equals(name)) return openSpace();
            if ("get_forecast".equals(name)) return forecastText();
            if ("ledger_add".equals(name)) return ledgerAdd(args);
            if ("ledger_summary".equals(name)) return ledgerSummary();
            if ("set_power_schedule".equals(name)) return setPowerSchedule(args);
            if ("set_motion_wake".equals(name)) return setMotionWake(args);
            if ("show_card".equals(name)) return showCard(args);
            if ("sleep_timer".equals(name)) return sleepTimer(args.optInt("minutes", 30));
            if ("get_suggestions".equals(name)) {
                syncWeatherCity();
                java.util.List<Suggestions.Item> list = Suggestions.compute(appContext, weather);
                if (list.isEmpty()) return "暂时没有建议";
                StringBuilder sb = new StringBuilder();
                for (Suggestions.Item it : list) {
                    if (sb.length() > 0) sb.append("；");
                    sb.append(it.title).append("：").append(it.sub);
                }
                return sb.toString();
            }
            if ("set_briefing".equals(name)) return setBriefing(args);
            if ("cancel_briefing".equals(name)) {
                Briefing.cancel(appContext);
                return "每日播报已关掉";
            }
            if ("open_app".equals(name)) return openApp(args.optString("name", ""));
            if ("memo_add".equals(name)) return memoAdd(args.optString("text", ""));
            if ("memo_list".equals(name)) return memoList();
            if ("memo_clear".equals(name)) return memoClear();
            if ("music_search".equals(name)) {
                String q = args.optString("query", "");
                int limit = args.optInt("limit", 8);
                return skill("search?q=" + android.net.Uri.encode(q) + "&limit=" + limit);
            }
            if ("music_play".equals(name)) {
                String hash = args.optString("hash", "").trim();
                String q = args.optString("query", "").trim();
                if (hash.isEmpty() && q.isEmpty()) return "{\"ok\":false,\"error\":\"没有指定歌曲\"}";
                int defCount = Settings.getInt(appContext, Settings.KEY_MUSIC_COUNT, 6);
                int n = chooseCount(q, hash, args, defCount);
                resumeAfter = false;
                return playSong(ctx, q, hash, n);
            }
            if ("music_control".equals(name)) {
                String act = args.optString("action", "play").trim();
                String q = args.optString("query", "").trim();
                if (!q.isEmpty() && ("play".equals(act) || "resume".equals(act))) {
                    int defCount2 = Settings.getInt(appContext, Settings.KEY_MUSIC_COUNT, 6);
                    int n2 = chooseCount(q, "", args, defCount2);
                    resumeAfter = false;
                    return playSong(ctx, q, "", n2);
                }
                // 用户明确暂停/切歌/继续时，本轮结束后不能自动把音乐恢复
                resumeAfter = false;
                return musicCmd(act);
            }
        } catch (Exception e) {
            return "执行失败: " + e;
        }
        return "未知工具";
    }

    private static String setReminder(JSONObject args) throws Exception {
        String text = args.optString("text", "时间到了").trim();
        if (text.isEmpty()) text = "时间到了";
        int minutes = args.optInt("minutes", 0);
        String at = args.optString("at", "").trim();
        long when = 0L;
        if (minutes > 0) {
            when = System.currentTimeMillis() + minutes * 60000L;
        } else if (!at.isEmpty()) {
            String[] hm = at.split(":");
            if (hm.length >= 2) {
                int h = Integer.parseInt(hm[0].trim());
                int m = Integer.parseInt(hm[1].trim());
                java.util.Calendar c = java.util.Calendar.getInstance(Locale.CHINA);
                c.set(java.util.Calendar.HOUR_OF_DAY, h);
                c.set(java.util.Calendar.MINUTE, m);
                c.set(java.util.Calendar.SECOND, 0);
                c.set(java.util.Calendar.MILLISECOND, 0);
                if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                    c.add(java.util.Calendar.DAY_OF_YEAR, 1);
                }
                when = c.getTimeInMillis();
            }
        }
        if (when <= 0) return "{\"ok\":false,\"error\":\"没有时间的提醒定不了\"}";
        boolean ok = Reminders.add(appContext, when, text);
        if (!ok) return "{\"ok\":false,\"error\":\"设置失败\"}";
        String hm = new java.text.SimpleDateFormat("HH:mm", Locale.CHINA)
                .format(new java.util.Date(when));
        long mins = Math.max(0, (when - System.currentTimeMillis()) / 60000L);
        return "{\"ok\":true,\"at\":\"" + hm + "\",\"inMinutes\":" + mins
                + ",\"text\":\"" + text.replace("\"", "") + "\"}";
    }

    /** 按名字打开应用：先匹配桌面可见的 launcher，再兜底系统设置/相框/音乐。 */
    private static String setBriefing(JSONObject args) throws Exception {
        int hour = args.optInt("hour", -1);
        int minute = args.optInt("minute", -1);
        String at = args.optString("at", "").trim();
        if (hour < 0 && !at.isEmpty()) {
            String[] hm = at.split(":");
            if (hm.length >= 2) {
                hour = Integer.parseInt(hm[0].trim());
                minute = Integer.parseInt(hm[1].trim());
            }
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return "{\"ok\":false,\"error\":\"时间不合法\"}";
        }
        Briefing.set(appContext, hour, minute);
        return String.format(Locale.CHINA,
                "{\"ok\":true,\"at\":\"%02d:%02d\",\"hint\":\"每天播报天气/备忘/提醒\"}",
                hour, minute);
    }

    /** 把模型给的 JSON 卡片广播给界面渲染。 */
    private static String showCard(org.json.JSONObject args) {
        String raw = null;
        Object v = args.opt("json");
        if (v instanceof org.json.JSONObject) raw = v.toString();
        else if (v instanceof String) raw = (String) v;
        if (raw == null || raw.trim().isEmpty()) return "{\"ok\":false,\"error\":\"empty card\"}";
        if (raw.length() > 8000) raw = raw.substring(0, 8000);
        org.json.JSONObject spec;
        try {
            spec = new org.json.JSONObject(raw);
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"bad json\"}";
        }
        try {
            Intent i = new Intent("com.margin.home.CARD");
            i.setPackage(appContext.getPackageName());
            i.putExtra("json", spec.toString());
            appContext.sendBroadcast(i);
            return "已展示卡片";
        } catch (Exception e) {
            return "{\"ok\":false}";
        }
    }

    /** 定时开关机：都为空 = 查询；都给了 = 保存并重排闹钟。 */
    private static String setPowerSchedule(org.json.JSONObject args) {
        String off = args.optString("off", "").trim();
        String on = args.optString("on", "").trim();
        if (off.isEmpty() && on.isEmpty()) return PowerSchedule.describe(appContext);
        if (off.isEmpty() || on.isEmpty()) {
            return "要同时给熄屏和亮屏时间，比如 23:00 熄屏、07:00 亮屏";
        }
        int[] o = parseHm(off);
        int[] n = parseHm(on);
        if (o == null || n == null) return "时间格式不对，用 HH:MM，比如 23:00";
        PowerSchedule.save(appContext, o[0], o[1], n[0], n[1], true);
        return PowerSchedule.describe(appContext);
    }

    /** 画面唤醒：开/关/暂停/查询，走 CamWake 导出的 ControlReceiver。 */
    private static String setMotionWake(org.json.JSONObject args) {
        String action = args.optString("action", "status").trim().toLowerCase();
        if ("status".equals(action)) {
            CamWakeReceiver.query(appContext);
            return CamWakeReceiver.statusText();
        }
        String sdkAction;
        boolean turnOn = "on".equals(action) || "resume".equals(action);
        if ("on".equals(action) || "resume".equals(action)) {
            sdkAction = "com.local.camwake.SET_ENABLED";
        } else if ("off".equals(action)) {
            sdkAction = "com.local.camwake.SET_ENABLED";
        } else if ("pause".equals(action)) {
            sdkAction = "com.local.camwake.PAUSE";
        } else {
            return "不支持的操作，请用 on/off/pause/status";
        }
        // on/off 同步落意图状态，让控制中心开关与语音口令保持一致
        if ("on".equals(action) || "off".equals(action)) {
            Settings.setBool(appContext, Settings.KEY_MOTION_WAKE, "on".equals(action));
            ShellStateNotifier.sendIfChanged(appContext);
        }
        Intent i = new Intent(sdkAction);
        i.setPackage("com.local.camwake");
        if ("com.local.camwake.SET_ENABLED".equals(sdkAction)) {
            i.putExtra("enabled", turnOn);
        }
        try {
            appContext.sendBroadcast(i);
            CamWakeReceiver.query(appContext);
            if ("on".equals(action)) return "画面唤醒已开启，熄屏后检测画面变化自动亮屏";
            if ("off".equals(action)) return "画面唤醒已关闭";
            return "画面唤醒已暂停";
        } catch (Throwable t) {
            return "画面唤醒控制失败：" + t.getMessage();
        }
    }

    private static int[] parseHm(String raw) {
        try {
            String s = raw.replace("：", ":").replace("点", ":").replace("分", "")
                    .replace("时", "").trim();
            if (s.endsWith(":")) s = s.substring(0, s.length() - 1);
            String[] parts = s.split(":");
            int h = Integer.parseInt(parts[0].trim());
            int m = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0;
            if (h < 0 || h > 23 || m < 0 || m > 59) return null;
            return new int[]{h, m};
        } catch (Throwable t) {
            return null;
        }
    }

    /** 记一笔：amount 必填，分类/备注可选。 */
    private static String ledgerAdd(org.json.JSONObject args) {
        double amount = args.optDouble("amount", 0);
        if (amount <= 0) return "{\"ok\":false,\"error\":\"amount\"}";
        String cat = args.optString("category", "");
        String note = args.optString("note", "");
        Ledger.add(appContext, amount, cat, note);
        org.json.JSONObject sum = Ledger.monthSummary(appContext);
        return "已记 " + Ledger.fmt(amount) + " 元"
                + (cat.isEmpty() ? "" : "（" + cat + "）")
                + "，本月共 " + sum.optInt("count", 0) + " 笔、合计 "
                + Ledger.fmt(sum.optDouble("total", 0)) + " 元";
    }

    /** 本月账单：算好数据直接推一张卡片，同时返回一句话。 */
    private static String ledgerSummary() {
        org.json.JSONObject sum = Ledger.monthSummary(appContext);
        double total = sum.optDouble("total", 0);
        int count = sum.optInt("count", 0);
        if (count == 0) return "这个月还没记账";

        java.util.Calendar cal = java.util.Calendar.getInstance();
        String title = (cal.get(java.util.Calendar.MONTH) + 1) + " 月账单";

        org.json.JSONObject card = new org.json.JSONObject();
        try {
            card.put("title", title);
            card.put("subtitle", "本地记账 · " + count + " 笔");
            org.json.JSONArray blocks = new org.json.JSONArray();

            org.json.JSONObject hero = new org.json.JSONObject();
            hero.put("type", "hero");
            hero.put("value", "¥" + Ledger.fmt(total));
            hero.put("label", "本月支出");
            blocks.put(hero);

            org.json.JSONArray cats = sum.optJSONArray("categories");
            if (cats != null && cats.length() > 0) {
                org.json.JSONObject bars = new org.json.JSONObject();
                bars.put("type", "bars");
                bars.put("max", Math.max(1, (int) Math.ceil(total)));
                org.json.JSONArray items = new org.json.JSONArray();
                double top = 0;
                String topName = "";
                for (int i = 0; i < cats.length() && i < 6; i++) {
                    org.json.JSONObject c = cats.optJSONObject(i);
                    if (c == null) continue;
                    double amt = c.optDouble("amount", 0);
                    if (amt > top) { top = amt; topName = c.optString("name", ""); }
                    org.json.JSONObject it = new org.json.JSONObject();
                    it.put("label", c.optString("name", "其他"));
                    it.put("value", (int) Math.round(amt));
                    it.put("text", "¥" + Ledger.fmt(amt));
                    items.put(it);
                }
                bars.put("items", items);
                blocks.put(bars);

                org.json.JSONObject note = new org.json.JSONObject();
                note.put("type", "text");
                note.put("text", topName.isEmpty() ? "记下去，才知道钱去哪了。"
                        : "花得最多的是「" + topName + "」，占 "
                        + Math.round(top * 100 / Math.max(1, total)) + "%。");
                blocks.put(note);
            }

            // 最近三笔
            java.util.List<Ledger.Entry> all = Ledger.all(appContext);
            if (!all.isEmpty()) {
                org.json.JSONObject list = new org.json.JSONObject();
                list.put("type", "list");
                org.json.JSONArray items = new org.json.JSONArray();
                for (int i = all.size() - 1; i >= 0 && items.length() < 3; i--) {
                    Ledger.Entry e = all.get(i);
                    org.json.JSONObject it = new org.json.JSONObject();
                    String label = e.note != null && !e.note.isEmpty() ? e.note
                            : (e.category == null || e.category.isEmpty() ? "支出" : e.category);
                    it.put("t", label);
                    it.put("d", e.category);
                    it.put("r", "-¥" + Ledger.fmt(e.amount));
                    items.put(it);
                }
                list.put("items", items);
                blocks.put(list);
            }

            org.json.JSONObject actions = new org.json.JSONObject();
            actions.put("type", "actions");
            org.json.JSONArray acts = new org.json.JSONArray();
            org.json.JSONObject a1 = new org.json.JSONObject();
            a1.put("label", "记一笔");
            a1.put("action", "ask");
            a1.put("arg", "记一笔 20 块 午饭");
            acts.put(a1);
            actions.put("items", acts);
            blocks.put(actions);

            card.put("blocks", blocks);
            Intent i = new Intent("com.margin.home.CARD");
            i.setPackage(appContext.getPackageName());
            i.putExtra("json", card.toString());
            appContext.sendBroadcast(i);
        } catch (Throwable ignored) { }
        return "本月共 " + count + " 笔，合计 " + Ledger.fmt(total) + " 元，卡片已经显示";
    }

    private static String forecastText() {
        syncWeatherCity();
        try {
            weather.refresh();
        } catch (Throwable ignored) { }
        StringBuilder sb = new StringBuilder();
        String[] names = {"今天", "明天", "后天"};
        for (int i = 0; i < 3; i++) {
            if (weather.dayMax[i] == 0 && weather.dayMin[i] == 0) continue;
            if (sb.length() > 0) sb.append("；");
            sb.append(names[i]).append(" ")
              .append(Math.round(weather.dayMin[i])).append("~")
              .append(Math.round(weather.dayMax[i])).append("°");
        }
        if (sb.length() == 0) return "暂时拿不到预报";
        return weather.city + "：" + sb;
    }

    private static String sleepTimer(int minutes) {
        if (minutes <= 0) minutes = 30;
        try {
            Intent i = new Intent("com.margin.home.SLEEP_TIMER");
            i.setPackage(appContext.getPackageName());
            i.putExtra("minutes", minutes);
            appContext.sendBroadcast(i);
            return "好，" + minutes + " 分钟后自动停止播放";
        } catch (Exception e) {
            return "定时失败";
        }
    }

    private static String openSpace() {
        // 用广播而不是 Intent extra：助手说话时首页一定在前台，广播最稳
        try {
            Intent i = new Intent("com.margin.home.OPEN_SPACE");
            i.setPackage(appContext.getPackageName());
            appContext.sendBroadcast(i);
        } catch (Exception ignored) { }
        try {
            Intent i = new Intent(appContext, MainActivity.class);
            i.putExtra("space", true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            appContext.startActivity(i);
        } catch (Exception ignored) { }
        return "已打开小布空间";
    }

    private static String openApp(String raw) {
        String q = raw == null ? "" : raw.trim();
        if (q.isEmpty()) return "{\"ok\":false,\"error\":\"没有说打开什么\"}";
        if (q.contains("设置")) {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(i);
                return "已打开设置";
            } catch (Exception ignored) { }
        }
        if (q.contains("音乐") || q.contains("播放器")) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setClassName(MUSIC_PKG, MUSIC_ACT);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(i);
                return "已打开音乐";
            } catch (Exception ignored) { }
        }
        try {
            android.content.pm.PackageManager pm = appContext.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> ris =
                    pm.queryIntentActivities(main, 0);
            String lower = q.toLowerCase();
            android.content.pm.ResolveInfo best = null;
            for (android.content.pm.ResolveInfo ri : ris) {
                String label = ri.loadLabel(pm).toString();
                if (label.equalsIgnoreCase(q)) { best = ri; break; }
                if (best == null && label.toLowerCase().contains(lower)) best = ri;
            }
            if (best != null) {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(best.activityInfo.packageName, best.activityInfo.name);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(i);
                return "已打开" + best.loadLabel(pm);
            }
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + e.getMessage() + "\"}";
        }
        return "没有找到叫「" + q + "」的应用";
    }

    private static android.content.SharedPreferences memoPrefs() {
        return appContext.getSharedPreferences("margin_memo", Context.MODE_PRIVATE);
    }

    private static String memoAdd(String text) throws Exception {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "{\"ok\":false,\"error\":\"备忘内容为空\"}";
        JSONArray arr = new JSONArray(memoPrefs().getString("items", "[]"));
        arr.put(new JSONObject().put("t", t)
                .put("ts", System.currentTimeMillis()));
        memoPrefs().edit().putString("items", arr.toString()).apply();
        return "已记下：" + t;
    }

    private static String memoList() throws Exception {
        JSONArray arr = new JSONArray(memoPrefs().getString("items", "[]"));
        if (arr.length() == 0) return "还没有备忘";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append("；");
            sb.append(i + 1).append(". ").append(o.optString("t", ""));
        }
        return "备忘：" + sb;
    }

    private static String memoClear() {
        memoPrefs().edit().remove("items").apply();
        return "备忘已清空";
    }

    /** 读 md3Music 的「正在播放」快照（只读 Provider）。 */
    private static JSONObject nowPlaying() {
        try {
            android.net.Uri uri = android.net.Uri.parse(
                    "content://com.md3music.md3music.tv.nowplaying/now");
            android.database.Cursor c = appContext.getContentResolver()
                    .query(uri, new String[]{"json"}, null, null, null);
            if (c == null) return null;
            try {
                if (c.moveToFirst()) return new JSONObject(c.getString(0));
            } finally { c.close(); }
        } catch (Exception ignored) { }
        return null;
    }

    private static boolean musicPlaying() {
        JSONObject o = nowPlaying();
        return o != null && o.optBoolean("playing", false);
    }

    /**
     * 具体歌/版本只排 1 首，避免「不可说」这种同名翻唱一次塞 6 个版本；
     * 只有歌手/风格/随便放才排一小批。
     */
    private static int chooseCount(String q, String hash, JSONObject args, int fallback) {
        if (hash != null && !hash.trim().isEmpty()) return 1;
        if (args != null && args.has("count")) {
            int requested = args.optInt("count", 1);
            if (requested > 0) return Math.max(1, Math.min(12, requested));
        }
        if (isBroadQuery(q)) return Math.max(1, Math.min(8, fallback <= 0 ? 4 : fallback));
        return 1;
    }

    private static boolean isBroadQuery(String q) {
        if (q == null) return true;
        String t = q.trim();
        if (t.isEmpty()) return true;
        String[] broad = {"的歌", "音乐", "歌单", "随便", "推荐", "来点", "点歌", "风格",
                "经典", "合集", "老歌", "新歌", "热门", "轻音乐", "纯音乐", "背景音乐"};
        for (int i = 0; i < broad.length; i++) {
            if (t.contains(broad[i])) return true;
        }
        return false;
    }

    /**
     * 统一点歌：先走后台 skill，再轮询 NowPlaying 校验是否真的在播；
     * 失败才回退到前台拉起播放器点播，最后把真实结果返回给模型。
     */
    private static String playSong(Context ctx, String q, String hash) {
        return playSong(ctx, q, hash, 6);
    }

    /** count &gt; 1 表示一次凑多首进歌单（第一首开播，其余排队）。 */
    private static String playSong(Context ctx, String q, String hash, int count) {
        resumeAfter = false;   // 已经在放新歌，本轮结束不要再“恢复”旧音乐
        int n = Math.max(1, Math.min(12, count));
        int aq = Settings.getBool(appContext, Settings.KEY_MUSIC_AUTO_QUEUE, true) ? 1 : 0;
        String path = !hash.isEmpty()
                ? "play?hash=" + android.net.Uri.encode(hash) + "&count=" + n + "&autoqueue=" + aq
                : "play?q=" + android.net.Uri.encode(q) + "&count=" + n + "&autoqueue=" + aq;
        String r = skill(path);
        if (r == null || r.contains("not ready")) {
            // 冷启动窗口：Provider 已自带预热，这里再兜一次
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            r = skill(path);
        }
        Log.i(TAG, "playSong skill(" + path + ") -> " + r);
        JSONObject res = parseJson(r);
        String title = res == null ? "" : res.optString("title", "");
        boolean playing = waitPlaying(title, 4000);
        if (!playing) {
            Log.w(TAG, "playSong not playing, fallback to foreground launch");
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setClassName(MUSIC_PKG, MUSIC_ACT);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (!q.isEmpty()) i.putExtra("margin_query", q);
                ctx.startActivity(i);
            } catch (Exception e) {
                Log.w(TAG, "fallback launch failed", e);
            }
            // 兜底拉起已经是最后一招，再等 5 秒就够；原来 8+6 秒会把整轮对话拖成“卡住”
            playing = waitPlaying(title, 5000);
        }
        JSONObject out = new JSONObject();
        try {
            out.put("ok", playing);
            if (!title.isEmpty()) out.put("title", title);
            out.put("playing", playing);
            if (!playing) {
                String err = res == null ? "" : res.optString("error", "");
                out.put("error", err.isEmpty() ? "播放器没有开始播放" : err);
            }
        } catch (Exception ignored) { }
        String s = out.toString();
        Log.i(TAG, "playSong result -> " + s);
        return s;
    }

    /** 轮询 NowPlaying，直到 playing=true（且标题对得上）或超时。 */
    private static boolean waitPlaying(String title, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            JSONObject o = nowPlaying();
            if (o != null && o.optBoolean("playing", false) && titleMatches(title, o.optString("title", ""))) {
                return true;
            }
            try { Thread.sleep(250); } catch (InterruptedException ignored) { return false; }
        }
        return false;
    }

    private static boolean titleMatches(String expect, String actual) {
        String a = normalize(expect);
        String b = normalize(actual);
        if (a.isEmpty()) return true;
        if (b.isEmpty()) return false;
        return a.equals(b) || a.contains(b) || b.contains(a);
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\s《》\"'“”]", "").toLowerCase(Locale.CHINA);
    }

    private static JSONObject parseJson(String s) {
        try { return new JSONObject(s); } catch (Exception ignored) { return null; }
    }

    /** 音乐控制统一走后台 skill Provider，Provider 不可用时才退回广播。 */
    /** 把助手自己的 Weather 对象同步成首页保存的城市，避免永远查默认的本溪。 */
    private static void syncWeatherCity() {
        try {
            Context c = appContext;
            if (c == null) return;
            Weather.appCtx = c;
            android.content.SharedPreferences p =
                    c.getSharedPreferences("margin_home", Context.MODE_PRIVATE);
            String name = p.getString("city_name", "");
            if (name != null && !name.trim().isEmpty()) {
                weather.setCity(p.getString("city_code", ""), name,
                        p.getFloat("city_lat", 41.2940f),
                        p.getFloat("city_lon", 123.7650f));
            }
            weather.setQWeather(ApiConfig.qwKey(c), ApiConfig.qwHost(c));
        } catch (Throwable ignored) { }
    }

    /** 拉取指定城市的天气（空=首页当前城市），失败返回 null。 */
    private static Weather fetchWeather(String city) {
        syncWeatherCity();
        if (city == null || city.trim().isEmpty()) {
            weather.refresh();
            return weather;
        }
        String[] preset = ConfigServer.findCity(city);
        Weather w = new Weather();
        Weather.appCtx = appContext;
        w.setQWeather(ApiConfig.qwKey(appContext), ApiConfig.qwHost(appContext));
        if (preset != null) {
            w.setCity(preset[1], preset[0],
                    Double.parseDouble(preset[2]), Double.parseDouble(preset[3]));
        } else {
            double[] geo = Weather.geocode(city);
            if (geo == null) return null;
            w.setCity("", city, geo[0], geo[1]);
        }
        return w.refresh() ? w : null;
    }

    /** 带伞/穿衣/跑步/空气/紫外线：用真实天气字段直接给建议，不让模型自由发挥。 */
    private static String weatherAdviceReply(String t) {
        String city = extractCity(t);
        Weather w = fetchWeather(city);
        if (w == null) {
            return city.isEmpty() ? "暂时查不到天气" : "没找到「" + city + "」这个城市";
        }
        int day = t.contains("后天") ? 2 : (t.contains("明天") ? 1 : 0);
        String dayName = day == 0 ? "今天" : day == 1 ? "明天" : "后天";
        String text = w.dayText[day] == null ? "" : w.dayText[day];
        String precip = day == 0 ? w.precipToday : day == 1 ? w.precipTomorrow : "";
        boolean rain = text.contains("雨") || text.contains("雪") || positive(precip);

        if (t.contains("带伞")) {
            if (rain) {
                String mm = positive(precip) ? "，降水量" + precip + "毫米" : "";
                return dayName + w.city + "有" + (text.isEmpty() ? "降水" : text) + mm + "，建议带伞。";
            }
            return dayName + w.city + (text.isEmpty() ? "没有明显降水" : "是" + text)
                    + "，不用带伞。";
        }
        if (t.contains("穿什么") || t.contains("穿啥") || t.contains("穿衣")) {
            float max = w.dayMax[day], min = w.dayMin[day];
            String dress;
            if (max <= 0) dress = "羽绒服或厚外套，围巾手套也带上";
            else if (max <= 10) dress = "厚外套加毛衣";
            else if (max <= 18) dress = "外套或薄毛衣";
            else if (max <= 25) dress = "长袖或薄外套";
            else dress = "短袖，注意防晒";
            return dayName + " " + Math.round(min) + "~" + Math.round(max) + "°，建议穿" + dress + "。";
        }
        if (t.contains("跑步") || t.contains("运动")) {
            int aqi = parseInt(w.airAqi);
            if (rain || aqi > 150) {
                return dayName + "不太适合户外运动"
                        + (aqi > 150 ? "，空气质量较差（AQI " + w.airAqi + "）" : "，有降水")
                        + "，可以在室内活动。";
            }
            if (aqi > 100) {
                return dayName + "可以运动，但空气质量" + w.airCategory
                        + "（AQI " + w.airAqi + "），建议降低强度或改成室内。";
            }
            return dayName + "适合运动，" + Math.round(w.dayMin[day]) + "~"
                    + Math.round(w.dayMax[day]) + "°，"
                    + (w.airCategory.isEmpty() ? "空气质量还行" : "空气质量" + w.airCategory)
                    + "。";
        }
        if (t.contains("空气")) {
            if (w.airCategory.isEmpty()) return "暂时没有空气质量数据。";
            String extra = parseInt(w.airAqi) > 100 ? "，敏感人群减少长时间户外活动。" : "，可以正常活动。";
            return w.city + "空气质量" + w.airCategory
                    + (w.airAqi.isEmpty() ? "" : "，AQI " + w.airAqi) + extra;
        }
        if (t.contains("紫外线") || t.contains("防晒")) {
            if (w.uvToday.isEmpty()) return "暂时没有紫外线数据。";
            int uv = parseInt(w.uvToday);
            return "今天紫外线指数 " + w.uvToday + "，"
                    + (uv >= 7 ? "较强，出门记得防晒。" : uv >= 3 ? "中等，长时间户外注意防晒。" : "较弱，不用太担心。");
        }
        // 兜底：返回详细天气
        return w.detailSummary();
    }

    private static boolean positive(String s) {
        try { return Float.parseFloat(s.trim()) > 0.001f; } catch (Throwable t) { return false; }
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return -1; }
    }

    /** 查天气：默认本城；说了别的城市就临时查一份，不动首页配置。 */
    private static String weatherFor(String city) {
        Weather w = fetchWeather(city);
        if (w == null) {
            return city == null || city.isEmpty()
                    ? "暂时查不到天气" : "没找到「" + city + "」这个城市";
        }
        String src = w.source.isEmpty() ? "" : "（" + w.source + "）";
        return w.detailSummary() + src;
    }

    private static String musicCmd(String cmd) {
        boolean skip = "next".equals(cmd) || "prev".equals(cmd);
        JSONObject before = skip ? nowPlaying() : null;
        String r = skill("control?cmd=" + cmd);
        Log.i(TAG, "musicCmd " + cmd + " -> " + r);
        if (skip) {
            // 只点了一首具体歌时队列是空的：Provider 的 next 会返回 ok 但不动。
            // 等一小会儿还没换歌，就退回“每日推荐”随机放一首，保证切歌真的能切。
            try { Thread.sleep(1600); } catch (InterruptedException ignored) { }
            JSONObject after = nowPlaying();
            String t0 = before == null ? "" : normalize(before.optString("title", ""));
            String t1 = after == null ? "" : normalize(after.optString("title", ""));
            boolean changed = after != null && after.optBoolean("playing", false)
                    && !t1.isEmpty() && !t1.equals(t0);
            if (!changed) {
                String daily = skill("control?cmd=play");
                Log.i(TAG, "skip fallback daily -> " + daily);
                if (daily != null && daily.contains("\"ok\"")) r = daily;
            }
        }
        // skill 给了明确答复（含 ok:false）就如实返回，别用广播兜底掩盖失败
        if (r != null && r.contains("\"ok\"")) return r;
        try {
            Intent i = new Intent("com.margin.music.CONTROL");
            i.setPackage(MUSIC_PKG);
            i.putExtra("cmd", "play".equals(cmd) ? "resume" : cmd);
            appContext.sendBroadcast(i);
        } catch (Exception ignored) { }
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("cmd", cmd);
            o.put("fallback", true);
        } catch (Exception ignored) { }
        return o.toString();
    }

    private static String skill(String path) {
        try {
            android.net.Uri uri = android.net.Uri.parse(
                    "content://com.md3music.md3music.tv.skill/" + path);
            android.database.Cursor c = appContext.getContentResolver()
                    .query(uri, new String[]{"json"}, null, null, null);
            if (c == null) return "{\"ok\":false,\"error\":\"provider null\"}";
            try {
                if (c.moveToFirst()) return c.getString(0);
            } finally {
                c.close();
            }
            return "{\"ok\":false}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + e.getMessage() + "\"}";
        }
    }
}
