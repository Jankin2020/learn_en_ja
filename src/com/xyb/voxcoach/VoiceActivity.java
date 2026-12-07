package com.xyb.voxcoach;

import android.app.Activity;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Voice environment: what plays the model voice, what recognizes speech (with the offline model download), tests. */
public class VoiceActivity extends Activity {

    private final Handler h = new Handler();
    private boolean destroyed;
    private Rec rec;
    private Speaker testSpeaker;
    private MediaPlayer player;
    private EditText aKey;
    private TextView asrResult, azResult;
    private EditText azRegion, azKey;
    private ProgressBar dlBar;
    private TextView dlText, dlBtn;
    private boolean wasDownloading;

    private static final String[][] AZ_JA = {
            {"ja-JP-NanamiNeural", "七海 Nanami 女·推荐"}, {"ja-JP-KeitaNeural", "圭太 Keita 男"},
            {"ja-JP-AoiNeural", "碧衣 Aoi 女·活泼"}, {"ja-JP-DaichiNeural", "大智 Daichi 男·沉稳"},
            {"ja-JP-MayuNeural", "真夕 Mayu 女"}, {"ja-JP-NaokiNeural", "直紀 Naoki 男"},
            {"ja-JP-ShioriNeural", "志織 Shiori 女"}, {"ja-JP-MasaruMultilingualNeural", "Masaru 男·多语"}};
    private static final String[][] AZ_EN = {
            {"en-US-AvaMultilingualNeural", "Ava 女·推荐"}, {"en-US-AndrewMultilingualNeural", "Andrew 男"},
            {"en-US-EmmaMultilingualNeural", "Emma 女"}, {"en-US-BrianMultilingualNeural", "Brian 男"},
            {"en-US-JennyNeural", "Jenny 女"}, {"en-US-Ava:DragonHDLatestNeural", "Ava HD 更真人*"}};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        rec = new Rec(this);
        if (!LocalAsr.modelReady(this)) OPEN.add("asr");
    }

    @Override
    protected void onResume() {
        super.onResume();
        LocalAsr.watch(new LocalAsr.Watcher() {
            public void changed() {
                if (destroyed) return;
                if (wasDownloading && !LocalAsr.downloading) { build(); return; } // finished / failed / cancelled
                wasDownloading = LocalAsr.downloading;
                renderDownload();
            }
        });
        wasDownloading = LocalAsr.downloading;
        build();
    }

    /** Sections the user has expanded (kept across rebuilds while the app is running). */
    private static final java.util.Set<String> OPEN = new java.util.HashSet<String>();

    private interface Filler { void fill(LinearLayout box); }

    private void build() {
        if (testSpeaker != null) { testSpeaker.shutdown(); testSpeaker = null; }
        saveKeys(); // keep anything typed into fields before they are rebuilt
        aKey = null;
        azKey = null;
        dlBar = null;
        LinearLayout body = UI.screen(this, "语音环境", null);

        // ---------------- what is in effect right now
        LinearLayout cur = UI.card(this);
        cur.addView(UI.label(this, "当前生效"));
        cur.addView(statusLine("示范发音", ttsSummary()), UI.matchWrap(this, 0, 10, 0, 0));
        cur.addView(statusLine("语音识别", Rec.summary(this)), UI.matchWrap(this, 0, 6, 0, 0));
        LinearLayout tr = UI.hbox(this);
        tr.addView(small("▶ 听英语", new View.OnClickListener() { public void onClick(View v) { trySpeak("en", "Hello! Nice to meet you."); } }), UI.lpw(this, 1, 3));
        tr.addView(small("▶ 听日语", new View.OnClickListener() { public void onClick(View v) { trySpeak("ja", "こんにちは。はじめまして、よろしくお願いします。"); } }), UI.lpw(this, 1, 3));
        tr.addView(small("🎤 测英语", new View.OnClickListener() { public void onClick(View v) { testAsr("en"); } }), UI.lpw(this, 1, 3));
        tr.addView(small("🎤 测日语", new View.OnClickListener() { public void onClick(View v) { testAsr("ja"); } }), UI.lpw(this, 1, 3));
        cur.addView(tr, UI.matchWrap(this, -3, 12, -3, 0));
        asrResult = UI.text(this, "", 13, UI.SUB, false);
        asrResult.setTextIsSelectable(true); // so the diagnostics line can be copied and sent back
        cur.addView(asrResult, UI.matchWrap(this, 0, 4, 0, 0));
        body.addView(cur, UI.matchWrap(this, 0, 4, 0, 16));

        section(body, "asr", "🎤 语音识别", Rec.summary(this), new Filler() { public void fill(LinearLayout box) { fillAsr(box); } });
        section(body, "tts", "🔊 示范发音", ttsSummary(), new Filler() { public void fill(LinearLayout box) { fillTts(box); } });
        section(body, "azure", "🗣 微软 Azure 神经语音", azureSummary(), new Filler() { public void fill(LinearLayout box) { fillAzure(box); } });
        body.addView(UI.text(this, "默认配置不用开代理：示范发音用内置离线音，识别用离线识别。Azure 只在 AI 对话的回复等没有内置录音的内容上需要。",
                12, UI.HINT, false), UI.matchWrap(this, 4, 4, 4, 0));
    }

    // ------------------------------------------------------------------ building blocks

    private View statusLine(String label, String value) {
        LinearLayout r = UI.hbox(this);
        r.addView(UI.text(this, label, 14, UI.SUB, false), new LinearLayout.LayoutParams(UI.dp(this, 80), LinearLayout.LayoutParams.WRAP_CONTENT));
        boolean bad = value.startsWith("❌") || value.contains("未");
        TextView v = UI.text(this, value, 14, bad ? UI.ORANGE : UI.TEXT, true);
        r.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    private TextView small(String label, View.OnClickListener l) {
        TextView b = UI.button(this, label, false);
        b.setTextSize(12);
        b.setPadding(UI.dp(this, 4), UI.dp(this, 9), UI.dp(this, 4), UI.dp(this, 9));
        b.setOnClickListener(l);
        return b;
    }

    /** Collapsible card: header with title + current choice; content filled lazily when opened. */
    private void section(LinearLayout body, final String key, String title, String summary, final Filler filler) {
        final LinearLayout card = UI.card(this);
        card.setPadding(0, 0, 0, 0);
        final LinearLayout head = UI.hbox(this);
        int p = UI.dp(this, 16);
        head.setPadding(p, UI.dp(this, 14), p, UI.dp(this, 14));
        head.setBackground(UI.ripple(this, UI.round(this, UI.CARD, UI.RADIUS)));
        LinearLayout t = UI.vbox(this);
        t.addView(UI.text(this, title, 16, UI.TEXT, true));
        boolean warn = summary.startsWith("❌") || summary.contains("未");
        t.addView(UI.text(this, summary, 13, warn ? UI.ORANGE : UI.SUB, false), UI.matchWrap(this, 0, 3, 0, 0));
        head.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        final TextView arrow = UI.text(this, OPEN.contains(key) ? "⌃" : "⌄", 18, UI.HINT, false);
        head.addView(arrow);
        card.addView(head);
        final LinearLayout box = UI.vbox(this);
        box.setPadding(p, 0, p, p);
        card.addView(box);
        if (OPEN.contains(key)) filler.fill(box);
        else box.setVisibility(View.GONE);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (OPEN.contains(key)) {
                    saveKeys();
                    OPEN.remove(key);
                    build();
                } else {
                    OPEN.add(key);
                    build();
                }
            }
        });
        body.addView(card, UI.matchWrap(this, 0, 0, 0, 12));
    }

    /** Radio-style option row; the selected one is highlighted. */
    private void addRadio(LinearLayout box, String title, String desc, boolean on, View.OnClickListener l) {
        LinearLayout r = UI.hbox(this);
        int p = UI.dp(this, 12);
        r.setPadding(p, UI.dp(this, 12), p, UI.dp(this, 12));
        r.setBackground(UI.ripple(this, on ? UI.roundStroke(this, UI.LIGHT, 12, UI.PRIMARY) : UI.roundStroke(this, UI.CARD, 12, UI.BORDER)));
        TextView mark = UI.text(this, on ? "●" : "○", 16, on ? UI.PRIMARY : UI.HINT, false);
        mark.setGravity(Gravity.CENTER);
        r.addView(mark, new LinearLayout.LayoutParams(UI.dp(this, 26), LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout t = UI.vbox(this);
        t.addView(UI.text(this, title, 15, UI.TEXT, true));
        if (desc.length() > 0) t.addView(UI.text(this, desc, 12, UI.SUB, false), UI.matchWrap(this, 0, 3, 0, 0));
        r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (l != null) r.setOnClickListener(l);
        box.addView(r, UI.matchWrap(this, 0, 4, 0, 4));
    }

    private EditText field(LinearLayout parent, String label, String value) {
        parent.addView(UI.text(this, label, 12, UI.SUB, false), UI.matchWrap(this, 0, 8, 0, 4));
        EditText e = UI.input(this, label);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setText(value);
        parent.addView(e, UI.matchWrap(this, 0, 0, 0, 2));
        return e;
    }

    private void subTitle(LinearLayout box, String s) {
        box.addView(UI.text(this, s, 13, UI.TEXT, true), UI.matchWrap(this, 0, 14, 0, 4));
    }

    // ------------------------------------------------------------------ summaries

    private String ttsSummary() {
        String m = Store.ttsMode(this);
        if ("bundled".equals(m)) return "内置离线音（其余用" + ("azure".equals(Store.ttsFallback(this)) ? " Azure" : "系统引擎") + "）";
        if ("azure".equals(m)) return "微软 Azure · " + Store.azureVoice(this, Store.lang(this));
        String e = Speaker.engine(this);
        return "系统引擎 · " + (e == null ? "系统默认" : e);
    }

    private String azureSummary() {
        if (Store.azureKey(this).length() > 0) return "已配置 · " + Store.azureRegion(this);
        return "未配置（可选）";
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.0f MB", bytes / 1048576.0);
    }

    // ------------------------------------------------------------------ recognition

    private void fillAsr(LinearLayout box) {
        String m = Store.asrMode(this);
        boolean ready = LocalAsr.modelReady(this);
        addRadio(box, "离线识别（推荐）", "手机上运行 SenseVoice 模型，英语、日语都准；下载一次约 " + mb(ModelFetch.totalSize())
                + "，之后不联网、不用代理" + (ready ? "" : "\n未下载时先用系统识别"), "offline".equals(m), asrMode("offline"));

        // download panel
        LinearLayout dl = UI.vbox(this);
        dl.setPadding(UI.dp(this, 38), UI.dp(this, 2), 0, UI.dp(this, 6));
        dlText = UI.text(this, "", 13, UI.SUB, false);
        dl.addView(dlText);
        dlBar = UI.bar(this, 1000, 0, UI.PRIMARY);
        dl.addView(dlBar, UI.matchWrap(this, 0, 6, 0, 0));
        LinearLayout row = UI.hbox(this);
        dlBtn = UI.button(this, "", true);
        dlBtn.setTextSize(13);
        dlBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { downloadClick(); }
        });
        row.addView(dlBtn, UI.lpw(this, 1, 3));
        if (ready && !LocalAsr.downloading) {
            TextView del = UI.button(this, "删除模型", false);
            del.setTextSize(13);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (rec.listening) rec.cancel();
                    LocalAsr.delete(VoiceActivity.this);
                    UI.toast(VoiceActivity.this, "已删除离线识别模型");
                    build();
                }
            });
            row.addView(del, UI.lpw(this, 1, 3));
        }
        dl.addView(row, UI.matchWrap(this, -3, 8, -3, 0));
        box.addView(dl, UI.matchWrap(this, 0, 0, 0, 4));
        renderDownload();

        addRadio(box, "在线识别（硅基流动）", (Store.audioKeyRaw(this).length() > 0 ? "已填 Key" : "需要填 Key")
                + " · 国内直连，按量计费；录音会上传", "cloud".equals(m), asrMode("cloud"));
        if ("cloud".equals(m)) {
            LinearLayout k = UI.vbox(this);
            k.setPadding(UI.dp(this, 38), 0, 0, UI.dp(this, 6));
            aKey = field(k, "硅基流动 API Key（cloud.siliconflow.cn 注册获取）", Store.audioKeyRaw(this));
            aKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            TextView save = UI.button(this, "保存", true);
            save.setTextSize(13);
            save.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { saveKeys(); UI.toast(VoiceActivity.this, "已保存"); build(); }
            });
            k.addView(save, UI.matchWrap(this, 0, 8, 0, 0));
            box.addView(k);
        }
        addRadio(box, "系统识别", "手机自带的识别服务；国行手机自带的通常不认英语 / 日语，需要 Google App 和代理",
                "system".equals(m), asrMode("system"));
    }

    private void renderDownload() {
        if (dlBar == null || destroyed) return;
        long total = ModelFetch.totalSize();
        boolean ready = LocalAsr.modelReady(this);
        if (LocalAsr.downloading) {
            long d = LocalAsr.done;
            dlBar.setVisibility(View.VISIBLE);
            dlBar.setProgress((int) (d * 1000 / total));
            dlText.setTextColor(UI.SUB);
            dlText.setText("下载中 " + mb(d) + " / " + mb(total) + (LocalAsr.host.length() > 0 ? " · " + LocalAsr.host : "")
                    + "\n可以离开这个页面，下载会继续");
            dlBtn.setText("暂停");
        } else if (ready) {
            dlBar.setVisibility(View.GONE);
            boolean lib = LocalAsr.libOk();
            dlText.setTextColor(lib ? UI.GREEN : UI.RED);
            dlText.setText(lib ? "✓ 模型已下载（" + mb(total) + "）" : "模型已下载，但这台手机加载不了离线识别库：" + LocalAsr.libError());
            dlBtn.setText("测一下");
        } else {
            long d = ModelFetch.downloaded(LocalAsr.dir(this));
            dlBar.setVisibility(d > 0 ? View.VISIBLE : View.GONE);
            dlBar.setProgress((int) (d * 1000 / total));
            String err = LocalAsr.error;
            dlText.setTextColor(err.length() > 0 ? UI.RED : UI.SUB);
            dlText.setText(err.length() > 0 ? "❌ " + err + "\n可以点「继续下载」重试，已下载的部分会保留"
                    : d > 0 ? "已下载 " + mb(d) + " / " + mb(total) : "未下载 · 建议连 Wi-Fi 下载");
            dlBtn.setText(d > 0 ? "继续下载" : "下载（" + mb(total) + "）");
        }
    }

    private void downloadClick() {
        if (LocalAsr.downloading) { LocalAsr.cancelDownload(); return; }
        if (LocalAsr.modelReady(this)) { testAsr(Store.lang(this)); return; }
        File dir = LocalAsr.dir(this);
        long free = (dir.getParentFile() != null && dir.getParentFile().exists() ? dir.getParentFile() : getFilesDir()).getUsableSpace();
        if (free < ModelFetch.totalSize() - ModelFetch.downloaded(dir) + 50L * 1048576) {
            UI.toast(this, "手机存储空间不够（还需要约 " + mb(ModelFetch.totalSize() - ModelFetch.downloaded(dir)) + "）");
            return;
        }
        Store.setAsrMode(this, "offline");
        wasDownloading = true;
        LocalAsr.startDownload(this);
        renderDownload();
    }

    private View.OnClickListener asrMode(final String v) {
        return new View.OnClickListener() {
            public void onClick(View view) {
                saveKeys();
                Store.setAsrMode(VoiceActivity.this, v);
                Rec.resetFallback();
                rec.destroy();
                if ("offline".equals(v) && !LocalAsr.modelReady(VoiceActivity.this) && !LocalAsr.downloading)
                    UI.toast(VoiceActivity.this, "点「下载」后就能用离线识别；下载完之前先用系统识别");
                build();
            }
        };
    }

    private void testAsr(final String lang) {
        if (rec.listening) { rec.stop(); return; }
        if (!UI.ensureMic(this)) return;
        saveKeys();
        asrResult.setTextColor(UI.SUB);
        asrResult.setText("ja".equals(lang) ? "请说一句日语，例如「こんにちは」" : "Please say something, e.g. \"Good morning\"");
        rec.start(lang, new Rec.Cb() {
            public void onReady() { asrResult.setText("正在听…（说完停一下，或再点一次结束）"); }
            public void onPartial(String text) { asrResult.setText("“" + text + "”"); }
            public void onRms(float db) { }
            public void onResult(List<String> c, float conf, long dur) {
                asrResult.setTextColor(UI.GREEN);
                asrResult.setText("✅ 识别结果：" + c.get(0) + (c.size() > 1 ? "\n候选：" + c.subList(1, Math.min(4, c.size())) : "")
                        + (conf > 0 ? String.format(Locale.US, "\n置信度 %.2f", conf) : "") + diagLine("", rec.diag()));
            }
            public void onError(String msg) {
                if (msg.length() == 0) return;
                asrResult.setTextColor(UI.RED);
                asrResult.setText("❌ " + msg + diagLine(msg, rec.diag()));
            }
        });
    }

    /** The recognizer's diagnostics line, unless the message already carries it. */
    private static String diagLine(String msg, String d) {
        return d.length() == 0 || msg.contains("诊断") ? "" : "\n诊断：" + d;
    }

    // ------------------------------------------------------------------ model voice

    private void fillTts(LinearLayout box) {
        String m = Store.ttsMode(this);
        addRadio(box, "内置离线音（推荐）", "App 自带 " + AudioBank.assetCount(this) + " 条英/日录音（Azure 神经语音：日语七海、英语 Ava），覆盖内置句子、场景包、五十音、单词；不联网也能播",
                "bundled".equals(m), ttsMode("bundled"));
        addRadio(box, "微软 Azure", azureSummary() + " · 所有内容都用 Azure 现场合成", "azure".equals(m), ttsMode("azure"));
        String e = Speaker.engine(this);
        addRadio(box, "系统引擎", "手机里的语音引擎 · " + (e == null ? "系统默认" : e) + "；国行手机自带引擎一般不会读日语", "system".equals(m), ttsMode("system"));

        if ("bundled".equals(m)) {
            subTitle(box, "没有内置录音的内容（AI 对话回复、AI 出题）用：");
            String f = Store.ttsFallback(this);
            addRadio(box, "系统引擎", "", "system".equals(f), fallback("system"));
            addRadio(box, "微软 Azure", azureSummary(), "azure".equals(f), fallback("azure"));
        }
    }

    private View.OnClickListener ttsMode(final String v) {
        return new View.OnClickListener() {
            public void onClick(View view) {
                Store.setTtsMode(VoiceActivity.this, v);
                if ("azure".equals(v) && Store.azureKey(VoiceActivity.this).length() == 0) {
                    UI.toast(VoiceActivity.this, "已切换。还需要在「微软 Azure」里填 Key");
                    OPEN.add("azure");
                }
                build();
            }
        };
    }

    private View.OnClickListener fallback(final String v) {
        return new View.OnClickListener() {
            public void onClick(View view) {
                Store.setTtsFallback(VoiceActivity.this, v);
                if ("azure".equals(v) && Store.azureKey(VoiceActivity.this).length() == 0) OPEN.add("azure");
                build();
            }
        };
    }

    private void trySpeak(String lang, String text) {
        if (testSpeaker != null) testSpeaker.shutdown();
        testSpeaker = new Speaker(this, lang);
        testSpeaker.speak(text, 1f, null);
    }

    // ------------------------------------------------------------------ Azure

    private void fillAzure(LinearLayout box) {
        box.addView(UI.text(this, "免费档（F0）每月 50 万字符。在 portal.azure.com 创建「语音服务（Speech）」，区域选 Japan East，把「密钥 1」和区域填到这里。"
                + "然后在「示范发音」里选 Azure，或把内置离线音的兜底选为 Azure。", 12, UI.SUB, false), UI.matchWrap(this, 0, 0, 0, 4));
        azRegion = field(box, "区域（如 japaneast / eastasia / eastus）", Store.azureRegion(this));
        azKey = field(box, "Key", Store.azureKey(this));
        azKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        subTitle(box, "日语音色（点一下试听并选用）");
        box.addView(voiceGrid("ja", AZ_JA));
        subTitle(box, "英语音色");
        box.addView(voiceGrid("en", AZ_EN));
        TextView save = UI.button(this, "保存", true);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveKeys(); UI.toast(VoiceActivity.this, "已保存"); build(); } });
        box.addView(save, UI.matchWrap(this, 0, 12, 0, 0));
        azResult = UI.text(this, "", 13, UI.SUB, false);
        box.addView(azResult, UI.matchWrap(this, 0, 6, 0, 0));
    }

    private void saveKeys() {
        if (aKey != null) Store.setAudioKey(this, aKey.getText().toString());
        if (azKey != null) Store.setAzure(this, azKey.getText().toString(), azRegion.getText().toString());
    }

    private View voiceGrid(final String lang, final String[][] voices) {
        final LinearLayout box = UI.vbox(this);
        final List<TextView> chips = new ArrayList<TextView>();
        LinearLayout row = null;
        String cur = Store.azureVoice(this, lang);
        for (int i = 0; i < voices.length; i++) {
            if (i % 2 == 0) { row = UI.hbox(this); box.addView(row, UI.matchWrap(this, -3, 0, -3, 0)); }
            final String id = voices[i][0];
            final TextView c = UI.chip(this, voices[i][1], id.equals(cur));
            c.setTextSize(12);
            chips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Store.setAzureVoice(VoiceActivity.this, lang, id);
                    for (TextView x : chips) UI.setChip(VoiceActivity.this, x, x == c);
                    previewAzure(lang, id);
                }
            });
            row.addView(c, UI.lpw(this, 1, 3));
        }
        return box;
    }

    private void previewAzure(final String lang, final String voice) {
        saveKeys();
        azResult.setTextColor(UI.SUB);
        azResult.setText("正在合成试听…");
        final String text = "ja".equals(lang) ? "こんにちは。一緒に日本語の発音を練習しましょう。" : "Hi! I'm your speaking coach. Let's practice together.";
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                File f = null;
                try { f = CloudAudio.azureTts(VoiceActivity.this, text, lang, 1f, voice); }
                catch (Exception e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
                final String fe = err;
                final File ff = f;
                h.post(new Runnable() {
                    public void run() {
                        if (destroyed || azResult == null) return;
                        if (fe != null || ff == null) {
                            azResult.setTextColor(UI.RED);
                            azResult.setText("❌ " + fe + (voice.contains("DragonHD") ? "\n* HD 音色只在部分区域可用（如 eastus / westeurope / southeastasia）" : ""));
                            return;
                        }
                        azResult.setTextColor(UI.GREEN);
                        azResult.setText("✅ " + voice + ("azure".equals(Store.cloudProvider(VoiceActivity.this)) ? "" : "\n满意的话在「示范发音」里选 Azure，或把内置离线音的兜底选为 Azure"));
                        playFile(ff);
                    }
                });
            }
        }).start();
    }

    private void playFile(File f) {
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            player.start();
        } catch (Exception e) {
            releasePlayer();
            UI.toast(this, "播放失败：" + e.getMessage());
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveKeys();
        LocalAsr.watch(null);
        if (rec.listening) rec.cancel();
        if (testSpeaker != null) testSpeaker.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        rec.destroy();
        releasePlayer();
        if (testSpeaker != null) testSpeaker.shutdown();
    }
}
