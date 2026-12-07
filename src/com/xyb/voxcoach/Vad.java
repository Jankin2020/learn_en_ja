package com.xyb.voxcoach;

import java.util.Arrays;
import java.util.Locale;

/**
 * Voice-activity detection for the online-recognition recorder (100 ms frames, levels in dBFS).
 * Pure Java so it can be unit-tested on the JVM.
 *
 * Leans towards "record a bit too long rather than cut the speaker off":
 *  - Background noise = 10th percentile of the recent frames judged silent (zero frames excluded). Voiced frames never
 *    enter it, so talking right after the tap cannot raise it.
 *  - Voice threshold = noise + 8 dB, clamped to [-48, -36.5] dBFS. The upper bound keeps quiet speakers detectable
 *    in a noisy room (1.6.2 allowed up to -28 dBFS); before any silent frame was seen the upper bound is used.
 *  - Ending only: a frame within 4 dB of the 10th percentile of all recent frames also counts as a pause (once the
 *    loudest frame is 12 dB above that level), so steady noise above the threshold does not keep the recording
 *    going until the time limit.
 *  - Frames whose samples are all zero (digital silence while the mic starts, or a mic blocked by the system)
 *    are neither voice nor noise; they are counted for the diagnostics.
 */
final class Vad {
    static final double MIN_THR = -48, MAX_THR = -36.5, ABOVE_NOISE = 8, PAUSE_MARGIN = 4, PEAK_OVER_LOW = 12;
    static final int WINDOW = 300;            // 30 s of 100 ms frames
    static final int SKIP = 2;                // tap click / mic warm-up
    static final int START_FRAMES = 2;        // consecutive voiced frames that start the speech
    static final long END_SILENCE_MS = 1400, NO_SPEECH_MS = 8000;

    private final long maxMs;
    private final double[] quiet = new double[WINDOW], all = new double[WINDOW];
    private int quietN, quietPos, allN, allPos;

    private double noise = Double.NaN, allLow = Double.NaN, thr = MAX_THR;
    private double peak = -120;
    private long peakAt = -1;
    private int frames, zeroFrames, heard, voicedFrames, loud;
    private boolean started;
    private long first = -1, lastVoice = -1;

    Vad(long maxMs) { this.maxMs = maxMs; }

    /** dBFS of 16-bit samples; exactly -120 only for digital silence (all samples zero), else at least -119. */
    static double db(short[] buf, int n) {
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
        return sum == 0 ? -120 : Math.max(-119, 10 * Math.log10(sum / n / (32768.0 * 32768.0)));
    }

    /** Feeds one frame recorded at {@code now} ms after the start; returns true when the recording should stop. */
    boolean feed(double db, boolean zero, long now) {
        frames++;
        if (zero) zeroFrames++;
        else if (++heard > SKIP) {
            if (db > peak) { peak = db; peakAt = now; }
            add(all, db, true);
            boolean voiced = db >= thr;
            if (voiced) {
                voicedFrames++;
                if (++loud >= START_FRAMES && !started) { started = true; first = Math.max(0, now - 300); }
            } else {
                loud = 0;
                add(quiet, db, false);
            }
            // Pause = under the threshold, or as low as the steady background of the last frames - the latter only
            // once the loudest sound stands well above that background, so continuous speech is not taken for it.
            boolean pause = !voiced || (allN >= 10 && peak - allLow >= PEAK_OVER_LOW && db < allLow + PAUSE_MARGIN);
            if (started && !pause) lastVoice = now;
        }
        if (started && now - lastVoice > END_SILENCE_MS) return true;
        if (!started && now > NO_SPEECH_MS) return true;
        return now > maxMs;
    }

    /**
     * Call after the last frame. The detector missed it but something clearly louder than the background was
     * recorded: let the recognizer decide instead of throwing the recording away.
     */
    void finish() {
        if (started || heard <= SKIP) return;
        double base = Double.isNaN(noise) ? -65 : Math.max(-65, noise);
        if (peak - base >= ABOVE_NOISE) { started = true; first = 0; lastVoice = peakAt; }
    }

    boolean started() { return started; }
    long first() { return first; }
    long lastVoice() { return lastVoice; }
    double threshold() { return thr; }
    /** True when every frame so far was digital silence: the app gets no signal from the microphone at all. */
    boolean onlyDigitalSilence() { return frames > 0 && heard == 0; }

    /** One-line summary for error messages and the voice-settings test (no audio content). */
    String describe() {
        return String.format(Locale.US, "背景 %s · 门槛 %.0f dB · 最响 %s · 有声 %d/%d 帧 · 无信号 %d 帧",
                Double.isNaN(noise) ? "未知" : String.format(Locale.US, "%.0f dB", noise), thr,
                heard > SKIP ? String.format(Locale.US, "%.0f dB", peak) : "无", voicedFrames, Math.max(0, heard - SKIP), zeroFrames);
    }

    private void add(double[] w, double v, boolean isAll) {
        if (isAll) { w[allPos] = v; allPos = (allPos + 1) % WINDOW; if (allN < WINDOW) allN++; allLow = p10(w, allN); }
        else {
            w[quietPos] = v; quietPos = (quietPos + 1) % WINDOW; if (quietN < WINDOW) quietN++;
            noise = p10(w, quietN);
            thr = Math.max(MIN_THR, Math.min(MAX_THR, noise + ABOVE_NOISE));
        }
    }

    private static double p10(double[] w, int n) {
        double[] s = Arrays.copyOf(w, n);
        Arrays.sort(s);
        return s[(int) ((n - 1) * 0.1)];
    }

    /** Recording limit: about 3x a learner's reading time plus 5 s, 12-30 s; 20 s when the text is unknown. */
    static long maxMs(String text, boolean ja) {
        if (text == null || text.trim().length() == 0) return 20000;
        long expect;
        if (ja) {
            int n = 0;
            for (int i = 0; i < text.length(); i++) if (Character.isLetterOrDigit(text.charAt(i))) n++;
            expect = n * 250L;
        } else {
            expect = text.trim().split("\\s+").length * 400L;
        }
        return Math.max(12000, Math.min(30000, expect * 3 + 5000));
    }
}
