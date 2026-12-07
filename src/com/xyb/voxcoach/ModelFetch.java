package com.xyb.voxcoach;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Downloads the offline speech-recognition model (SenseVoice-Small int8, 2024-07-17 export, ~230 MB) into a directory.
 * Pure Java (no Android classes), so it also runs in a desktop JVM test.
 *
 * - Several mirrors serve byte-identical files (checked by SHA-256), so a partial download ({@code <file>.part}) is
 *   resumed with an HTTP Range request from whichever mirror is used next, also after the app was closed.
 * - A mirror that fails, or stays slower than {@link #SLOW_BPS} for {@link #SLOW_WINDOW_MS}, is left for the next one;
 *   ModelScope first (fast and direct from mainland China), Hugging Face last.
 * - A file is renamed to its final name only after its size and SHA-256 match, so an existing file with the right size
 *   is a verified one ({@link #ready}).
 */
final class ModelFetch {

    static final String DIR = "sensevoice-2024-07-17";

    static final String[] FILES = {SenseVoice.TOKENS, SenseVoice.MODEL};
    static final long[] SIZES = {315894L, 239233841L};
    static final String[] SHA256 = {
            "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
            "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"};

    static final String[] MIRRORS = {
            "https://www.modelscope.cn/models/pengzhendong/sherpa-onnx-sense-voice-zh-en-ja-ko-yue/resolve/master/",
            "https://www.modelscope.cn/models/chriscrs/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17/resolve/master/",
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/",
            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/"};

    static final long SLOW_BPS = 150 * 1024;
    static final long SLOW_WINDOW_MS = 20000;

    interface Listener {
        /** @param done bytes of all files so far, @param total bytes of all files, @param mirror host in use */
        void progress(long done, long total, String mirror);
        boolean cancelled();
    }

    static long totalSize() {
        long t = 0;
        for (long s : SIZES) t += s;
        return t;
    }

    static boolean ready(File dir) {
        for (int i = 0; i < FILES.length; i++) {
            File f = new File(dir, FILES[i]);
            if (!f.isFile() || f.length() != SIZES[i]) return false;
        }
        return true;
    }

    /** Bytes already on disk (complete files plus partial downloads), for showing progress before a download starts. */
    static long downloaded(File dir) {
        long d = 0;
        for (int i = 0; i < FILES.length; i++) {
            File f = new File(dir, FILES[i]);
            if (f.isFile() && f.length() == SIZES[i]) { d += SIZES[i]; continue; }
            File p = new File(dir, FILES[i] + ".part");
            if (p.isFile()) d += Math.min(p.length(), SIZES[i]);
        }
        return d;
    }

    static void delete(File dir) {
        File[] l = dir.listFiles();
        if (l != null) for (File f : l) f.delete();
        dir.delete();
    }

    static final class Cancelled extends IOException {
        Cancelled() { super("已取消"); }
    }

    private static final class Slow extends IOException {
        Slow() { super("slow"); }
    }

    /** Downloads whatever is missing. Blocking; throws {@link Cancelled} when the listener asks to stop. */
    static void fetch(File dir, Listener l) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建目录 " + dir);
        String lastError = null;
        int mirror = 0;
        for (int i = 0; i < FILES.length; i++) {
            File out = new File(dir, FILES[i]);
            if (out.isFile() && out.length() == SIZES[i]) continue;
            out.delete();
            File part = new File(dir, FILES[i] + ".part");
            boolean[] slow = new boolean[MIRRORS.length];
            int failures = 0;
            while (true) {
                if (l.cancelled()) throw new Cancelled();
                if (part.length() > SIZES[i]) part.delete();
                if (part.length() == SIZES[i]) {
                    if (SHA256[i].equals(sha256(part))) {
                        if (!part.renameTo(out)) throw new IOException("无法保存 " + out);
                        break;
                    }
                    part.delete(); // corrupt: start over from another mirror
                    lastError = "校验失败（" + host(MIRRORS[mirror]) + "）";
                    mirror = (mirror + 1) % MIRRORS.length;
                    if (++failures > 2 * MIRRORS.length) throw new IOException("下载失败：" + lastError);
                    continue;
                }
                boolean checkSpeed = false;
                for (int m = 0; m < MIRRORS.length; m++) if (!slow[m]) { checkSpeed = true; break; }
                long before = part.length();
                try {
                    get(MIRRORS[mirror] + FILES[i], part, SIZES[i], i, checkSpeed && !slow[mirror], l, host(MIRRORS[mirror]));
                } catch (Cancelled e) {
                    throw e;
                } catch (Slow e) {
                    slow[mirror] = true;
                    mirror = (mirror + 1) % MIRRORS.length;
                } catch (Exception e) {
                    lastError = host(MIRRORS[mirror]) + "：" + (e.getMessage() == null ? e.toString() : e.getMessage());
                    // a connection that dropped after making progress is retried on the same mirror
                    if (part.length() <= before) {
                        mirror = (mirror + 1) % MIRRORS.length;
                        if (++failures > 2 * MIRRORS.length) throw new IOException("下载失败：" + lastError);
                    }
                }
            }
        }
        l.progress(totalSize(), totalSize(), "");
    }

    private static void get(String url, File part, long size, int index, boolean checkSpeed, Listener l, String host)
            throws Exception {
        long have = part.length();
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "VoxCoach");
        con.setRequestProperty("Accept-Encoding", "identity");
        if (have > 0) con.setRequestProperty("Range", "bytes=" + have + "-");
        InputStream in = null;
        FileOutputStream out = null;
        try {
            int code = con.getResponseCode();
            boolean append;
            if (code == 206) append = true;
            else if (code == 200) append = false; // Range ignored: start over
            else if (code == 416 && have > 0) { part.delete(); return; }
            else throw new IOException("HTTP " + code);
            if (!append) have = 0;
            in = con.getInputStream();
            out = new FileOutputStream(part, append);
            byte[] buf = new byte[64 * 1024];
            long base = 0; // bytes of the files before this one
            for (int k = 0; k < index; k++) base += SIZES[k];
            long winStart = System.currentTimeMillis(), winBytes = 0, lastShown = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (l.cancelled()) throw new Cancelled();
                if (have + n > size) throw new IOException("文件比预期的大");
                out.write(buf, 0, n);
                have += n;
                winBytes += n;
                long now = System.currentTimeMillis();
                if (now - lastShown > 300) { lastShown = now; l.progress(base + have, totalSize(), host); }
                if (now - winStart >= SLOW_WINDOW_MS) {
                    if (checkSpeed && winBytes * 1000 / (now - winStart) < SLOW_BPS) throw new Slow();
                    winStart = now;
                    winBytes = 0;
                }
            }
            l.progress(base + have, totalSize(), host);
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            con.disconnect();
        }
    }

    static String host(String url) {
        try { return new URL(url).getHost(); } catch (Exception e) { return url; }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        StringBuilder b = new StringBuilder();
        for (byte x : md.digest()) b.append(String.format("%02x", x));
        return b.toString();
    }
}
