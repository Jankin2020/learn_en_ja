package com.xyb.voxcoach;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Speech recognition returning N-best + confidence + speech duration. Must be used on the main thread.
 * Three back ends (Store.asrMode): on-device SenseVoice (LocalAsr, default once its model is downloaded), an online
 * /audio/transcriptions API, or Android's SpeechRecognizer (services tried in turn when one cannot do the language).
 * The first two record the microphone themselves (Vad decides when the learner has finished) and keep the take.
 */
public class Rec implements RecognitionListener {

    public interface Cb {
        void onReady();
        void onPartial(String text);
        void onRms(float db);
        void onResult(List<String> candidates, float confidence, long durationMs);
        void onError(String message);
    }

    private final Context ctx;
    private SpeechRecognizer sr;
    private Cb cb;
    private long tBegin, tEnd;
    public boolean listening;

    public Rec(Context c) { ctx = c; }

    /** The back end that will actually be used: "offline", "cloud" or "system". */
    public static String effectiveMode(Context c) {
        String m = Store.asrMode(c);
        if ("offline".equals(m)) return LocalAsr.ready(c) ? "offline" : "system";
        return m;
    }

    public static boolean available(Context c) {
        String m = effectiveMode(c);
        if ("offline".equals(m)) return true;
        if ("cloud".equals(m)) return Store.audioReady(c);
        return SpeechRecognizer.isRecognitionAvailable(c) || LocalAsr.ready(c) || cloudConfigured(c);
    }

    /** Short description of the recognizer in use, for settings / home. */
    public static String summary(Context c) {
        String m = effectiveMode(c);
        if ("offline".equals(m)) return "离线识别（SenseVoice）";
        if ("cloud".equals(m)) return Store.audioReady(c) ? "在线识别" : "在线识别 · 未填 Key";
        if (!SpeechRecognizer.isRecognitionAvailable(c)) return "❌ 不可用";
        return "offline".equals(Store.asrMode(c)) ? "系统识别（离线识别未下载）" : "系统识别";
    }

    /** Starts loading the on-device model in the background when it is going to be used (the first load takes seconds). */
    public static void prepare(Context c, String lang) {
        if ("offline".equals(effectiveMode(c))) LocalAsr.warmUp(c, lang);
    }

    private static final String[] PREFERRED = {"com.google.android.googlequicksearchbox", "com.google.android.tts"};

    /** All installed recognition services as {flattenedComponent, label}. */
    public static List<String[]> services(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        List<ResolveInfo> l = c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        if (l == null) return out;
        for (ResolveInfo ri : l) {
            if (ri.serviceInfo == null) continue;
            ComponentName cn = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
            CharSequence label = ri.loadLabel(c.getPackageManager());
            out.add(new String[]{cn.flattenToString(), (label == null ? ri.serviceInfo.packageName : label.toString()) + "\n" + ri.serviceInfo.packageName});
        }
        return out;
    }

    // services that failed this app run (language missing, cannot bind, no network) - skipped by the auto picker
    private static final java.util.Set<String> SKIP = new java.util.HashSet<String>();

    public static void resetFallback() { synchronized (SKIP) { SKIP.clear(); } }

    /** Auto-mode candidates for a language, best first: last working one, Google services, then the rest. */
    static List<String> candidates(Context c, String lang) {
        List<String> all = new ArrayList<String>();
        for (String[] s : services(c)) all.add(s[0]);
        List<String> out = new ArrayList<String>();
        String ok = Store.asrOk(c, lang);
        if (all.contains(ok)) out.add(ok);
        for (String pkg : PREFERRED) {
            for (String f : all) {
                ComponentName cn = ComponentName.unflattenFromString(f);
                if (cn != null && pkg.equals(cn.getPackageName()) && !out.contains(f)) out.add(f);
            }
        }
        for (String f : all) if (!out.contains(f)) out.add(f);
        synchronized (SKIP) {
            List<String> res = new ArrayList<String>();
            for (String f : out) if (!SKIP.contains(lang + "|" + f)) res.add(f);
            return res;
        }
    }

    /** The best candidate, else null (system default). */
    public static ComponentName pickService(Context c) { return pickService(c, Store.lang(c)); }

    public static ComponentName pickService(Context c, String lang) {
        List<String> cand = candidates(c, lang);
        return cand.isEmpty() ? null : ComponentName.unflattenFromString(cand.get(0));
    }

    private String curLang = "en", curService = "";
    private int switches;
    private boolean gotReady, recording; // recording: this app records the mic itself (offline / cloud)
    private float maxRms; // loudest onRmsChanged value of the current system session (Android scale, speech is ~6-10)
    private Intent lastIntent;

    private static boolean cloudConfigured(Context c) { return Store.audioKeyRaw(c).length() > 0; }

    private long cloudMaxMs = 20000;
    private volatile String diag = "";
    private volatile java.io.File lastTake;

    /** One line describing how the last session went (recognizer, levels); for error messages and the voice-settings test. */
    public String diag() { return diag; }

    /** WAV of the last offline / online recognition attempt, or null (system recognizers do not hand out the audio). */
    public java.io.File lastTake() { return lastTake; }

    public void start(String lang, Cb cb) { start(lang, null, cb); }

    /** @param expectText the text the user is going to read, if known: scales the online-recording time limit. */
    public void start(String lang, String expectText, Cb cb) {
        this.cb = cb;
        this.curLang = lang;
        switches = 0;
        diag = "";
        lastTake = null;
        cloudMaxMs = Vad.maxMs(expectText, "ja".equals(lang));
        String m = effectiveMode(ctx);
        if ("offline".equals(m)) { startRecord(lang, true); return; }
        if ("cloud".equals(m)) { startRecord(lang, false); return; }
        startSystem();
    }

    private void startSystem() {
        String lang = curLang;
        recording = false;
        gotReady = false;
        maxRms = -100f;
        if (sr == null) {
            ComponentName cn = pickService(ctx, lang);
            if (cn == null && !services(ctx).isEmpty()) {
                // every installed service already failed for this language
                noRecognizer(SpeechRecognizer.ERROR_CLIENT);
                return;
            }
            curService = cn == null ? "" : cn.flattenToString();
            try {
                sr = cn == null ? SpeechRecognizer.createSpeechRecognizer(ctx) : SpeechRecognizer.createSpeechRecognizer(ctx, cn);
                sr.setRecognitionListener(this);
            } catch (Exception e) {
                sr = null;
                if (cb != null) cb.onError("无法创建语音识别：" + e.getMessage());
                return;
            }
        }
        String tag = "ja".equals(lang) ? "ja-JP" : "en-US";
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag);
        i.putExtra("android.speech.extra.ONLY_RETURN_LANGUAGE_PREFERENCE", true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        tBegin = 0;
        tEnd = 0;
        listening = true;
        lastIntent = i;
        try {
            sr.startListening(i);
        } catch (Exception e) {
            listening = false;
            destroy();
            if (cb != null) cb.onError("无法启动语音识别：" + e.getMessage());
        }
    }

    public void stop() {
        if (recording) { stopRequested = true; return; }
        if (sr != null && listening) sr.stopListening();
    }

    /** Cancels an active session; SpeechRecognizer sends no callback after cancel(), so notify the UI ourselves. */
    public void cancel() {
        boolean was = listening;
        listening = false;
        cloudSession++; // invalidates any running cloud recording/upload
        if (sr != null) { try { sr.cancel(); } catch (Exception ignored) { } }
        if (was && cb != null) cb.onError("");
    }

    public void destroy() {
        cloudSession++;
        listening = false;
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) { }
            sr = null;
        }
    }

    @Override public void onReadyForSpeech(Bundle params) { gotReady = true; if (cb != null) cb.onReady(); }
    @Override public void onBeginningOfSpeech() { tBegin = SystemClock.elapsedRealtime(); }
    @Override public void onRmsChanged(float rmsdB) { if (rmsdB > maxRms) maxRms = rmsdB; if (cb != null) cb.onRms(rmsdB); }
    @Override public void onBufferReceived(byte[] buffer) { }
    @Override public void onEndOfSpeech() { tEnd = SystemClock.elapsedRealtime(); }
    @Override public void onEvent(int eventType, Bundle params) { }

    @Override
    public void onPartialResults(Bundle b) {
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (!listening) return;
        if (cb != null && r != null && !r.isEmpty() && r.get(0) != null && r.get(0).length() > 0) cb.onPartial(r.get(0));
    }

    @Override
    public void onResults(Bundle b) {
        if (!listening) return; // stale (after cancel) or duplicate terminal callback
        listening = false;
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        float[] conf = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
        if (r == null) r = new ArrayList<String>();
        long dur = (tBegin > 0 && tEnd > tBegin) ? tEnd - tBegin : 0;
        diag = systemDiag(-1);
        if (!r.isEmpty()) Store.setAsrOk(ctx, curLang, curService); // remember the service that works
        if (cb != null) {
            if (r.isEmpty()) cb.onError("没有听清，请靠近麦克风再说一次");
            else cb.onResult(r, conf != null && conf.length > 0 ? conf[0] : 0f, dur);
        }
    }

    @Override
    public void onError(int error) {
        boolean was = listening;
        listening = false;
        if (!was) return; // e.g. ERROR_CLIENT after our cancel(), or Google's spurious error after onResults
        diag = systemDiag(error);

        // Service-level failures: language not supported / model not downloaded / cannot bind / no network to the service.
        boolean langIssue = error == 12 || error == 13 || error == 14;
        boolean bindIssue = (error == SpeechRecognizer.ERROR_CLIENT || error == 11) && !gotReady;
        boolean netIssue = error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                || error == SpeechRecognizer.ERROR_SERVER;
        // "No speech" although the mic clearly heard a voice and the service never even reported the start of speech:
        // typical of a built-in Chinese-only recognizer (e.g. on MIUI / HyperOS) fed English or Japanese.
        // Treated as a service problem only when there is something else to switch to.
        boolean deaf = error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT && tBegin == 0 && maxRms >= 6f;
        if (deaf) {
            boolean other;
            synchronized (SKIP) { SKIP.add(curLang + "|" + curService); }
            other = !candidates(ctx, curLang).isEmpty() || LocalAsr.ready(ctx) || cloudConfigured(ctx);
            if (!other) synchronized (SKIP) { SKIP.remove(curLang + "|" + curService); }
            else langIssue = true;
        }
        if (langIssue || bindIssue || netIssue) {
            if (error == 13) tryModelDownload();
            destroy();
            synchronized (SKIP) { SKIP.add(curLang + "|" + curService); }
            if (switches < 5 && !candidates(ctx, curLang).isEmpty()) {
                switches++;
                if (cb != null) cb.onPartial("（这个识别服务不可用，正在换一个…）");
                startSystem();
                return;
            }
            noRecognizer(error);
            return;
        }

        String msg;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH: msg = "没有听清，请再说一次（可以稍微大声、清楚一些）"; break;
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                msg = deaf ? "麦克风收到了声音，但识别服务没有反应：它可能不支持" + ("ja".equals(curLang) ? "日语" : "英语")
                        + "。可到 设置 → 语音环境 下载离线识别"
                        : "没有检测到声音：等界面提示可以开始说之后再开口";
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: msg = "没有麦克风权限，请在系统设置里允许"; break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: msg = "识别器忙，请稍后再试"; destroy(); break;
            case SpeechRecognizer.ERROR_AUDIO: msg = "录音出错，麦克风可能被其他应用占用"; break;
            case 10: msg = "识别请求太频繁，请稍等几秒再试"; break;
            case SpeechRecognizer.ERROR_CLIENT:
            case 11: msg = "语音识别服务中断了，请再试一次"; destroy(); break;
            default: msg = "语音识别出错（代码 " + error + "）"; destroy();
        }
        if (cb != null) cb.onError(msg);
    }

    private String systemDiag(int error) {
        ComponentName cn = curService.length() == 0 ? null : ComponentName.unflattenFromString(curService);
        return "系统识别 " + (cn == null ? "（系统默认）" : cn.getPackageName())
                + (maxRms <= -100f ? " · 音量峰值 无" : String.format(java.util.Locale.US, " · 音量峰值 %.1f", maxRms))
                + " · 听到开口：" + (tBegin > 0 ? "是" : "否")
                + (error >= 0 ? " · 错误码 " + error : "");
    }

    /** No usable system recognizer: fall back to offline / cloud ASR when possible, otherwise explain what to do. */
    private void noRecognizer(int error) {
        if (LocalAsr.ready(ctx)) {
            if (cb != null) cb.onPartial("（改用离线识别…）");
            startRecord(curLang, true);
            return;
        }
        if (cloudConfigured(ctx)) {
            if (cb != null) cb.onPartial("（改用在线识别…）");
            startRecord(curLang, false);
            return;
        }
        String l = "ja".equals(curLang) ? "日语" : "英语";
        String msg;
        if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER)
            msg = "语音识别连不上服务器（Google 识别需要代理）。";
        else
            msg = "手机上的语音识别服务不支持" + l + "，或还没下载" + l + "离线识别包（错误码 " + error + "）。";
        msg += "\n推荐：设置 → 语音环境 → 下载「离线识别」（约 230MB，一次下载，之后不用联网、不用代理）。";
        if (cb != null) cb.onError(msg);
    }

    /** Android 13+: ask an on-device recognizer to download the missing language model (best effort, via reflection). */
    private void tryModelDownload() {
        if (sr == null || lastIntent == null || android.os.Build.VERSION.SDK_INT < 33) return;
        try {
            java.lang.reflect.Method m = SpeechRecognizer.class.getMethod("triggerModelDownload", Intent.class);
            m.invoke(sr, lastIntent);
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ own recording + offline SenseVoice / online API

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile int cloudSession = 0;
    private volatile boolean stopRequested;
    private static final Object MIC_LOCK = new Object();

    private void startRecord(final String lang, final boolean offline) {
        if (!offline && !Store.audioReady(ctx)) {
            if (cb != null) cb.onError("在线识别未配置：设置 → 语音环境 → 在线识别，填 Key");
            return;
        }
        if (offline) LocalAsr.warmUp(ctx, lang); // load the model while the learner speaks
        final String label = offline ? "离线识别" : "在线识别";
        final int my = ++cloudSession;
        stopRequested = false;
        listening = true;
        recording = true;
        final Cb callback = cb;
        final Vad vad = new Vad(cloudMaxMs);
        new Thread(new Runnable() {
            public void run() {
                final int rate = 16000;
                ByteArrayOutputStream pcm = new ByteArrayOutputStream();
                String err = null;
                synchronized (MIC_LOCK) { // a previous (cancelled) session may still be releasing the mic
                    if (my != cloudSession) return;
                    AudioRecord ar = null;
                    try {
                        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                        ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate));
                        if (ar.getState() != AudioRecord.STATE_INITIALIZED) throw new Exception("麦克风初始化失败");
                        ar.startRecording();
                        if (ar.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new Exception("麦克风可能被其他应用占用");
                        post(my, new Runnable() { public void run() { if (callback != null) callback.onReady(); } });
                        short[] buf = new short[rate / 10]; // 100 ms frames
                        long t0 = SystemClock.elapsedRealtime();
                        int reads0 = 0;
                        while (my == cloudSession) {
                            int n = ar.read(buf, 0, buf.length);
                            long now = SystemClock.elapsedRealtime() - t0;
                            if (n < 0) throw new Exception("读取麦克风出错（" + n + "）");
                            if (n == 0) {
                                reads0++;
                                if (stopRequested || now > cloudMaxMs) break;
                                continue;
                            }
                            for (int i = 0; i < n; i++) { pcm.write(buf[i] & 0xff); pcm.write((buf[i] >> 8) & 0xff); }
                            double db = Vad.db(buf, n);
                            final float level = (float) ((Math.max(db, -80) + 55) / 4.0);
                            post(my, new Runnable() { public void run() { if (callback != null) callback.onRms(level); } });
                            if (vad.feed(db, db <= -120, now) || stopRequested) break;
                        }
                        vad.finish();
                        diag = label + " · " + vad.describe() + (reads0 > 0 ? " · 空读 " + reads0 + " 次" : "");
                    } catch (Exception e) {
                        err = "录音失败：" + e.getMessage();
                    } finally {
                        if (ar != null) { try { ar.stop(); } catch (Exception ignored) { } try { ar.release(); } catch (Exception ignored) { } }
                    }
                }
                if (my != cloudSession) return;
                if (err == null && vad.onlyDigitalSilence())
                    err = "麦克风没有任何信号：可能被其他应用占用，或被系统的隐私设置禁用了麦克风\n（诊断：" + diag + "）";
                else if (err == null && !vad.started())
                    err = "没有检测到声音：请确认麦克风没被遮住，点麦克风后直接开口\n（诊断：" + diag + "）";
                if (err != null) { final String fe = err; finishErr(my, callback, fe); return; }
                post(my, new Runnable() { public void run() { if (callback != null) callback.onPartial("（识别中…）"); } });
                final long dur = Math.max(0, vad.lastVoice() - vad.first());
                byte[] wav = CloudAudio.wav(pcm.toByteArray(), rate);
                // keep the take so the learner can listen to themselves (one file, overwritten each time)
                java.io.File take = new java.io.File(ctx.getCacheDir(), "last_take.wav");
                java.io.FileOutputStream fo = null;
                try { fo = new java.io.FileOutputStream(take); fo.write(wav); if (my == cloudSession) lastTake = take; }
                catch (Exception ignored) { }
                finally { if (fo != null) try { fo.close(); } catch (Exception ignored) { } }
                try {
                    final String text;
                    if (offline) {
                        byte[] b = pcm.toByteArray();
                        short[] s = new short[b.length / 2];
                        for (int i = 0; i < s.length; i++) s[i] = (short) ((b[2 * i] & 0xff) | (b[2 * i + 1] << 8));
                        text = LocalAsr.get(ctx, lang).recognize(s, s.length, rate);
                    } else {
                        text = CloudAudio.transcribe(ctx, wav, lang);
                    }
                    post(my, new Runnable() {
                        public void run() {
                            listening = false;
                            if (callback == null) return;
                            if (text.length() == 0) callback.onError("没有听清，请再说一次");
                            else { List<String> l = new ArrayList<String>(); l.add(text); callback.onResult(l, 0f, dur); }
                        }
                    });
                } catch (Throwable e) {
                    finishErr(my, callback, (offline ? "离线识别出错：" : "") + (e.getMessage() == null ? e.toString() : e.getMessage()));
                }
            }
        }).start();
    }

    private void finishErr(final int my, final Cb callback, final String msg) {
        post(my, new Runnable() {
            public void run() {
                listening = false;
                if (callback != null) callback.onError(msg == null ? "识别失败" : msg);
            }
        });
    }

    private void post(final int my, final Runnable r) {
        main.post(new Runnable() { public void run() { if (my == cloudSession) r.run(); } });
    }
}
