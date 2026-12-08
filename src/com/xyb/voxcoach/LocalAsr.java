package com.xyb.voxcoach;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * On-device recognition (SenseVoice through sherpa-onnx): model download state and the shared recognizer.
 *
 * The model (~230 MB, {@link ModelFetch}) is downloaded once into filesDir; the native libraries ship in the APK
 * (arm64-v8a only, see build.sh; other ABIs get libOk() == false). One recognizer is kept (it needs a few seconds and ~250 MB of RAM to load) and rebuilt
 * when the practice language changes, because SenseVoice takes the language from its config only.
 */
final class LocalAsr {

    private LocalAsr() { }

    static File dir(Context c) { return new File(new File(c.getFilesDir(), "asr"), ModelFetch.DIR); }

    private static Boolean lib;
    private static String libError = "";

    /** True if the native libraries load on this phone (false e.g. on x86 without a matching library). */
    static synchronized boolean libOk() {
        if (lib == null) {
            try {
                System.loadLibrary("onnxruntime");
                System.loadLibrary("sherpa-onnx-jni");
                lib = true;
            } catch (Throwable t) {
                lib = false;
                libError = String.valueOf(t.getMessage());
            }
        }
        return lib;
    }

    static String libError() { return libError; }

    static boolean modelReady(Context c) { return ModelFetch.ready(dir(c)); }

    /** Model downloaded and libraries loadable: offline recognition can be used. */
    static boolean ready(Context c) { return modelReady(c) && libOk(); }

    // ------------------------------------------------------------------ recognizer

    private static SenseVoice cur;
    private static final Object LOCK = new Object();

    /** Blocking: returns the recognizer for a language, loading it (a few seconds) when needed. */
    static SenseVoice get(Context c, String lang) {
        synchronized (LOCK) {
            String l = "ja".equals(lang) ? "ja" : "en";
            if (cur != null && cur.lang().equals(l)) return cur;
            if (cur != null) { cur.release(); cur = null; }
            if (!libOk()) throw new IllegalStateException("离线识别库加载失败：" + libError);
            int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
            cur = new SenseVoice(dir(c.getApplicationContext()), l, threads);
            return cur;
        }
    }

    /** Loads the recognizer in the background so the first recording is not delayed. */
    static void warmUp(final Context c, final String lang) {
        if (!ready(c)) return;
        new Thread(new Runnable() {
            public void run() {
                try { get(c, lang); } catch (Throwable ignored) { }
            }
        }).start();
    }

    static void release() {
        synchronized (LOCK) {
            if (cur != null) { cur.release(); cur = null; }
        }
    }

    // ------------------------------------------------------------------ download (state survives the voice page)

    interface Watcher { void changed(); }

    static volatile boolean downloading;
    static volatile long done, total = ModelFetch.totalSize();
    static volatile String host = "", error = "";
    private static volatile boolean cancel;
    private static Watcher watcher;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The single UI (the voice page) that shows the download; called on the main thread. */
    static void watch(Watcher w) { watcher = w; }

    private static void notifyUi() {
        MAIN.post(new Runnable() {
            public void run() { if (watcher != null) watcher.changed(); }
        });
    }

    static void startDownload(final Context ctx) {
        if (downloading) return;
        final Context c = ctx.getApplicationContext();
        downloading = true;
        cancel = false;
        error = "";
        done = ModelFetch.downloaded(dir(c));
        notifyUi();
        new Thread(new Runnable() {
            public void run() {
                try {
                    ModelFetch.fetch(dir(c), new ModelFetch.Listener() {
                        long shown;
                        public void progress(long d, long t, String h) {
                            done = d;
                            total = t;
                            host = h;
                            long now = System.currentTimeMillis();
                            if (now - shown > 500) { shown = now; notifyUi(); }
                        }
                        public boolean cancelled() { return cancel; }
                    });
                    if (!libOk()) error = "模型已下载，但这台手机加载不了离线识别库（" + libError + "）";
                } catch (ModelFetch.Cancelled e) {
                    error = "";
                } catch (Throwable e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                }
                downloading = false;
                notifyUi();
            }
        }).start();
    }

    static void cancelDownload() { cancel = true; }

    static void delete(Context c) {
        release();
        ModelFetch.delete(dir(c));
        done = 0;
    }
}
