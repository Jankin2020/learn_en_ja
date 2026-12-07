package com.xyb.voxcoach;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

public class MainActivity extends Activity {

    private int obLevel = 1;
    private String obLang = "en";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UI.ensureMicSilently(this);
    }

    private static boolean packCheckStarted;

    /** Once a day: silently update installed content packs from the subscribed catalog. */
    private void autoUpdatePacks() {
        if (packCheckStarted || !Store.onboarded(this) || !Store.autoUpdatePacks(this)) return;
        if (Store.day(0).equals(Store.lastPackCheck(this))) return;
        packCheckStarted = true;
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final String msg = PackSync.autoUpdate(app);
                if (msg != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        public void run() { UI.toast(app, msg); }
                    });
                }
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        autoUpdatePacks();
        if (!Store.onboarded(this)) buildOnboarding();
        else buildHome();
    }

    // ------------------------------------------------------------------ onboarding

    private void buildOnboarding() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UI.BG);
        final LinearLayout body = UI.vbox(this);
        int p = UI.dp(this, 22);
        body.setPadding(p, UI.dp(this, 48), p, p);
        sv.addView(body);
        setContentView(sv);

        body.addView(UI.text(this, "👋 欢迎使用 VoxCoach", 26, UI.TEXT, true));
        TextView sub = UI.text(this, "你的英语 / 日语 AI 口语陪练：跟读打分、逐词纠音、自适应听力、AI 情景对话。", 15, UI.SUB, false);
        body.addView(sub, UI.matchWrap(this, 0, 8, 0, 24));

        body.addView(UI.text(this, "先练哪门语言？", 17, UI.TEXT, true));
        LinearLayout langRow = UI.hbox(this);
        final TextView en = UI.chip(this, "🇺🇸 English", true);
        final TextView ja = UI.chip(this, "🇯🇵 日本語", false);
        langRow.addView(en, UI.lpw(this, 1, 4));
        langRow.addView(ja, UI.lpw(this, 1, 4));
        body.addView(langRow, UI.matchWrap(this, 0, 8, 0, 20));

        body.addView(UI.text(this, "你现在的水平？", 17, UI.TEXT, true));
        final LinearLayout levels = UI.vbox(this);
        body.addView(levels, UI.matchWrap(this, 0, 8, 0, 20));
        final Runnable[] drawLevels = new Runnable[1];
        drawLevels[0] = new Runnable() {
            public void run() {
                levels.removeAllViews();
                String[] desc = "ja".equals(obLang)
                        ? new String[]{"刚开始学，会五十音", "能进行简单日常对话", "能看懂一般文章、日常交流无压力", "能在工作中使用日语"}
                        : new String[]{"只会简单单词和短句", "能进行基本日常交流", "能聊大部分日常话题", "能在工作中流利使用"};
                for (int i = 1; i <= 4; i++) {
                    final int lv = i;
                    TextView c = UI.chip(MainActivity.this, Content.levelName(obLang, i) + " · " + desc[i - 1], obLevel == i);
                    c.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    c.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) { obLevel = lv; drawLevels[0].run(); }
                    });
                    levels.addView(c, UI.matchWrap(MainActivity.this, 0, 4, 0, 4));
                }
            }
        };
        drawLevels[0].run();
        en.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                obLang = "en"; UI.setChip(MainActivity.this, en, true); UI.setChip(MainActivity.this, ja, false); drawLevels[0].run();
            }
        });
        ja.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                obLang = "ja"; UI.setChip(MainActivity.this, ja, true); UI.setChip(MainActivity.this, en, false); drawLevels[0].run();
            }
        });

        TextView tip = UI.text(this, "之后 App 会根据你每次的发音得分自动升降难度，也可以在设置里手动调整。两门语言可以随时在首页切换。", 13, UI.SUB, false);
        body.addView(tip, UI.matchWrap(this, 0, 4, 0, 20));

        TextView go = UI.button(this, "开始练习", true);
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Store.setLang(MainActivity.this, obLang);
                Store.setLevel(MainActivity.this, obLang, obLevel);
                Store.setOnboarded(MainActivity.this);
                UI.ensureMic(MainActivity.this);
                buildHome();
            }
        });
        body.addView(go, UI.matchWrap(this, 0, 8, 0, 0));
    }

    // ------------------------------------------------------------------ home

    private void buildHome() {
        final String lang = Store.lang(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UI.BG);
        LinearLayout body = UI.vbox(this);
        int p = UI.dp(this, 16);
        body.setPadding(p, UI.dp(this, 20), p, UI.dp(this, 28));
        sv.addView(body);
        setContentView(sv);

        // header: title + settings, language switch
        LinearLayout titleRow = UI.hbox(this);
        titleRow.addView(UI.text(this, "VoxCoach", 26, UI.TEXT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView gear = UI.text(this, "⚙️", 20, UI.TEXT, false);
        gear.setGravity(Gravity.CENTER);
        gear.setBackground(UI.ripple(this, UI.round(this, UI.CARD, 20)));
        gear.setOnClickListener(go(SettingsActivity.class));
        titleRow.addView(gear, new LinearLayout.LayoutParams(UI.dp(this, 40), UI.dp(this, 40)));
        body.addView(titleRow, UI.matchWrap(this, 4, 0, 0, 2));
        body.addView(UI.text(this, "ja".equals(lang) ? "今日も話してみましょう！" : "Let's speak a little today!", 14, UI.SUB, false),
                UI.matchWrap(this, 4, 0, 0, 14));
        LinearLayout seg = UI.segmentTrack(this);
        seg.addView(langPill("🇺🇸 English", "en", lang), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        seg.addView(langPill("🇯🇵 日本語", "ja", lang), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        body.addView(seg, UI.matchWrap(this, 0, 0, 0, 14));

        // today: progress ring + streak / level / speed, then the main action
        int goal = Store.goal(this), today = Store.todayCount(this);
        LinearLayout stats = UI.card(this);
        LinearLayout row = UI.hbox(this);
        row.addView(UI.ring(this, goal == 0 ? 0f : today / (float) goal, Math.min(999, today * 100 / Math.max(1, goal)) + "%",
                today >= goal ? UI.GREEN : UI.PRIMARY), new LinearLayout.LayoutParams(UI.dp(this, 76), UI.dp(this, 76)));
        LinearLayout info = UI.vbox(this);
        LinearLayout tl = UI.hbox(this);
        tl.addView(UI.text(this, "今日练习", 18, UI.TEXT, true));
        TextView badge = UI.text(this, today >= goal ? "已完成" : today > 0 ? "进行中" : "未开始", 11, today >= goal ? UI.GREEN : UI.SUB, false);
        int bp = UI.dp(this, 6);
        badge.setPadding(bp, UI.dp(this, 1), bp, UI.dp(this, 1));
        badge.setBackground(UI.round(this, today >= goal ? 0xFFE3F4E9 : 0xFFEEF0F4, 6));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(UI.dp(this, 8), 0, 0, 0);
        tl.addView(badge, blp);
        info.addView(tl);
        info.addView(UI.text(this, today + " / " + goal + " 题", 14, UI.SUB, false), UI.matchWrap(this, 0, 2, 0, 0));
        info.addView(UI.text(this, "🔥 " + Store.streak(this) + " 天   ·   " + Content.levelName(lang, Store.level(this, lang)).split(" ")[0]
                + "   ·   听力 " + String.format("%.2fx", Store.listenSpeed(this, lang)), 13, UI.SUB, false), UI.matchWrap(this, 0, 6, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ilp.setMargins(UI.dp(this, 16), 0, 0, 0);
        row.addView(info, ilp);
        stats.addView(row);
        int due = Store.dueSentences(this, lang).size();
        TextView cta = UI.button(this, due > 0 ? "开始跟读 · 先复习 " + due + " 句" : "开始跟读", true);
        cta.setOnClickListener(go(due > 0 ? ReviewActivity.class : PracticeActivity.class));
        stats.addView(cta, UI.matchWrap(this, 0, 16, 0, 0));
        body.addView(stats, UI.matchWrap(this, 0, 0, 0, 14));

        // setup hints (at most one)
        if ("offline".equals(Store.asrMode(this)) && !LocalAsr.modelReady(this)) {
            LinearLayout warn = UI.card(this);
            warn.addView(UI.text(this, "🎤 下载离线识别，跟读评分更稳", 15, UI.PRIMARY, true));
            warn.addView(UI.text(this, Rec.available(this)
                            ? "一次下载约 230MB（国内直连），之后识别不用联网、不用代理，也不依赖手机自带的识别服务。点这里下载。"
                            : "跟读评分需要语音识别，这台手机的系统识别不可用。下载离线识别（约 230MB，国内直连）后就能用。点这里下载。",
                    13, UI.SUB, false), UI.matchWrap(this, 0, 6, 0, 0));
            warn.setOnClickListener(go(VoiceActivity.class));
            body.addView(warn, UI.matchWrap(this, 0, 0, 0, 14));
        } else if (!Rec.available(this)) {
            LinearLayout warn = UI.card(this);
            warn.addView(UI.text(this, "⚠️ 语音识别不可用", 15, UI.RED, true));
            warn.addView(UI.text(this, "跟读评分需要语音识别。点这里到「语音环境」下载离线识别。", 13, UI.SUB, false),
                    UI.matchWrap(this, 0, 6, 0, 0));
            warn.setOnClickListener(go(VoiceActivity.class));
            body.addView(warn, UI.matchWrap(this, 0, 0, 0, 14));
        } else if ("ja".equals(lang) && "system".equals(Store.ttsMode(this)) && !Speaker.installed(this, Speaker.GOOGLE_TTS)) {
            LinearLayout warn = UI.card(this);
            warn.addView(UI.text(this, "🔊 日语示范发音可能无法播放", 15, UI.ORANGE, true));
            warn.addView(UI.text(this, "示范发音设成了系统引擎，而国行手机自带引擎一般不支持日语。点这里到「语音环境」切回内置离线音。", 13, UI.SUB, false),
                    UI.matchWrap(this, 0, 6, 0, 0));
            warn.setOnClickListener(go(VoiceActivity.class));
            body.addView(warn, UI.matchWrap(this, 0, 0, 0, 14));
        } else if (!Store.aiReady(this)) {
            LinearLayout hint = UI.card(this);
            hint.addView(UI.text(this, "💡 填入 AI 接口即可解锁：情景对话、AI 发音诊断、按弱项自动出题", 14, UI.TEXT, true));
            hint.addView(UI.text(this, "支持任意 OpenAI 兼容接口：DeepSeek、通义千问、Kimi、智谱、OpenAI…", 13, UI.SUB, false),
                    UI.matchWrap(this, 0, 6, 0, 0));
            hint.setOnClickListener(go(SettingsActivity.class));
            body.addView(hint, UI.matchWrap(this, 0, 0, 0, 14));
        }

        // weak points
        List<String[]> issues = Store.issues(this, lang);
        LinearLayout weak = UI.card(this);
        weak.addView(UI.text(this, "🎯 你的发音重点", 16, UI.TEXT, true));
        if (issues.isEmpty()) {
            weak.addView(UI.text(this, "多练几句后，这里会根据你的识别结果分析出发音弱项（如 L/R、TH、长音、促音），并自动加强相关训练。", 13, UI.SUB, false),
                    UI.matchWrap(this, 0, 6, 0, 0));
        } else {
            LinearLayout chips = UI.hbox(this);
            for (int i = 0; i < Math.min(3, issues.size()); i++) {
                TextView c = UI.chip(this, issues.get(i)[0] + " ×" + issues.get(i)[1], i == 0);
                chips.addView(c, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                ((LinearLayout.LayoutParams) c.getLayoutParams()).setMargins(0, 0, UI.dp(this, 8), 0);
            }
            weak.addView(chips, UI.matchWrap(this, 0, 8, 0, 0));
            weak.addView(UI.text(this, Tips.of(issues.get(0)[0]), 13, UI.SUB, false), UI.matchWrap(this, 0, 8, 0, 0));
        }
        weak.setOnClickListener(go(ReviewActivity.class));
        body.addView(weak, UI.matchWrap(this, 0, 0, 0, 14));

        // practice list
        body.addView(UI.label(this, "练习"), UI.matchWrap(this, 4, 6, 0, 8));
        int weakCount = due;
        addRow(body,
                tile("🎯", "发音跟读", "逐词打分 · 自动纠音", PracticeActivity.class),
                tile("🎧", "听写训练", "语速自适应 " + String.format("%.2fx", Store.listenSpeed(this, lang)), DictationActivity.class));
        addRow(body,
                tile("👂", "听辨训练", "ja".equals(lang) ? "长音 · 促音 · 清浊音" : "L/R · TH · 长短元音", PairsActivity.class),
                tile("💬", "AI 情景对话", "角色扮演 · 实时纠错", ChatActivity.class));
        View review = tile("📚", "弱项复习", weakCount > 0 ? "今天 " + weakCount + " 句到期" : "今天没有到期的句子", ReviewActivity.class);
        if ("ja".equals(lang)) {
            addRow(body, tile("あ", "五十音", "假名表 · 认读 · 听音 · 跟读", KanaActivity.class), review);
            addRow(body, tile("🔊", "语音环境", Rec.summary(this), VoiceActivity.class),
                    tile("⚙️", "设置", Store.aiReady(this) ? "AI 已连接 · " + Store.apiModel(this) : "配置 AI 接口", SettingsActivity.class));
        } else {
            addRow(body, review,
                    tile("⚙️", "设置", Store.aiReady(this) ? "AI 已连接 · " + Store.apiModel(this) : "配置 AI 接口", SettingsActivity.class));
        }

    }

    private TextView langPill(String label, final String code, String current) {
        TextView t = UI.segment(this, label, code.equals(current));
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Store.setLang(MainActivity.this, code);
                buildHome();
            }
        });
        return t;
    }

    /** One practice entry: icon box, title + subtitle, chevron (a white card row, as in Echo-Loop's step list). */
    private View tile(String icon, String title, String sub, Class<?> target) {
        LinearLayout t = UI.hbox(this);
        int p = UI.dp(this, 14);
        t.setPadding(p, p, UI.dp(this, 12), p);
        t.setBackground(UI.ripple(this, UI.round(this, UI.CARD, UI.RADIUS)));
        t.addView(UI.iconBox(this, icon, UI.LIGHT, 44));
        LinearLayout tx = UI.vbox(this);
        tx.addView(UI.text(this, title, 16, UI.TEXT, true));
        tx.addView(UI.text(this, sub, 13, UI.SUB, false), UI.matchWrap(this, 0, 2, 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMargins(UI.dp(this, 14), 0, UI.dp(this, 8), 0);
        t.addView(tx, lp);
        t.addView(UI.text(this, "›", 22, UI.HINT, false));
        t.setOnClickListener(go(target));
        return t;
    }

    private void addRow(LinearLayout body, View a, View b) {
        body.addView(a, UI.matchWrap(this, 0, 0, 0, 10));
        body.addView(b, UI.matchWrap(this, 0, 0, 0, 10));
    }

    private View.OnClickListener go(final Class<?> target) {
        return new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, target)); }
        };
    }
}
