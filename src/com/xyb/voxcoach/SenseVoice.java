package com.xyb.voxcoach;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult;
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;

import java.io.File;

/**
 * On-device speech recognition with SenseVoice-Small (int8; Chinese, English, Japanese, Korean, Cantonese) through
 * sherpa-onnx. Pure Java (no Android classes) so it also runs in a desktop JVM test.
 *
 * Model files: {@link #MODEL} and {@link #TOKENS} in one directory. Loading takes a few seconds and ~250 MB of RAM,
 * so one instance is kept and reused; recognising a sentence takes well under a second on a phone.
 */
final class SenseVoice {
    static final String MODEL = "model.int8.onnx", TOKENS = "tokens.txt";

    private OfflineRecognizer recognizer;
    private final String dir, lang;

    /**
     * @param lang "en" / "ja" / "zh", or "" for automatic detection. The language is fixed per instance (SenseVoice
     *             reads it from the recognizer config only), so a change of practice language needs a new instance.
     */
    SenseVoice(File dir, String lang, int threads) {
        this.dir = dir.getAbsolutePath();
        this.lang = lang == null ? "" : lang;
        OfflineSenseVoiceModelConfig sv = OfflineSenseVoiceModelConfig.builder()
                .setModel(new File(dir, MODEL).getAbsolutePath())
                .setLanguage(this.lang)
                .setInverseTextNormalization(true)
                .build();
        OfflineModelConfig model = OfflineModelConfig.builder()
                .setSenseVoice(sv)
                .setTokens(new File(dir, TOKENS).getAbsolutePath())
                .setNumThreads(threads)
                .setDebug(false)
                .build();
        OfflineRecognizerConfig cfg = OfflineRecognizerConfig.builder()
                .setFeatureConfig(FeatureConfig.builder().setSampleRate(16000).setFeatureDim(80).build())
                .setOfflineModelConfig(model)
                .setDecodingMethod("greedy_search")
                .build();
        recognizer = new OfflineRecognizer(cfg);
    }

    String dir() { return dir; }
    String lang() { return lang; }

    /** Recognises 16-bit mono PCM; returns the text ("" when nothing was recognised). */
    synchronized String recognize(short[] pcm, int n, int rate) {
        if (recognizer == null) throw new IllegalStateException("released");
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = pcm[i] / 32768f;
        OfflineStream s = recognizer.createStream();
        try {
            s.acceptWaveform(f, rate);
            recognizer.decode(s);
            OfflineRecognizerResult r = recognizer.getResult(s);
            return r.getText() == null ? "" : r.getText().trim();
        } finally {
            s.release();
        }
    }

    synchronized void release() {
        if (recognizer != null) { recognizer.release(); recognizer = null; }
    }
}
