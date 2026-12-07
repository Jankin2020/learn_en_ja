package com.xyb.voxcoach;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Tiny programmatic UI kit (no XML layouts).
 * Look (1.8): calm and flat, after Echo-Loop's light theme - pale grey-blue page, white borderless cards with 16dp
 * corners, one muted steel-blue accent for primary actions and progress, pill-shaped buttons, few colours otherwise.
 */
public final class UI {
    public static final int PRIMARY = 0xFF3B6494;
    public static final int PRIMARY_DARK = 0xFF2C4C73;
    public static final int ACCENT = 0xFF5C87D2;
    public static final int BG = 0xFFF5F6FA;
    public static final int CARD = 0xFFFFFFFF;
    public static final int TEXT = 0xFF1F2329;
    public static final int SUB = 0xFF6B7280;
    public static final int HINT = 0xFF9CA3AF;
    public static final int GREEN = 0xFF2E9E5B;
    public static final int ORANGE = 0xFFD9822B;
    public static final int RED = 0xFFE5484D;
    /** soft tint of PRIMARY: secondary buttons, selected rows, icon backgrounds */
    public static final int LIGHT = 0xFFE3EBF7;
    public static final int BORDER = 0xFFE5E7EB;
    /** unfilled part of progress bars / rings */
    public static final int TRACK = 0xFFE5E7EB;
    public static final float RADIUS = 16;

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(Context c, int color, float radiusDp, int stroke) {
        GradientDrawable g = round(c, color, radiusDp);
        g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static Drawable ripple(Context c, Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), content, null);
    }

    public static GradientDrawable gradient(Context c, int a, int b, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpw(Context c, float weight, float marginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        int m = dp(c, marginDp);
        p.setMargins(m, m, m, m);
        return p;
    }

    public static LinearLayout.LayoutParams matchWrap(Context c, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(round(c, CARD, RADIUS));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Section heading inside a card or above a group of cards. */
    public static TextView label(Context c, String s) {
        return text(c, s, 16, TEXT, true);
    }

    /** Pill button: primary = filled accent, otherwise soft-tinted with accent text. */
    public static TextView button(Context c, String label, boolean primary) {
        TextView b = text(c, label, 15, primary ? Color.WHITE : PRIMARY, true);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 16), pv = dp(c, 12);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(ripple(c, primary ? round(c, PRIMARY, 24) : round(c, LIGHT, 24)));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Rounded square with an emoji icon on a soft background (list rows, tiles). */
    public static TextView iconBox(Context c, String icon, int bg, float sizeDp) {
        TextView t = text(c, icon, sizeDp * 0.45f, TEXT, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(c, bg, sizeDp * 0.3f));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return t;
    }

    /** Circular progress ring with a percentage (or any short text) in the middle. */
    public static View ring(final Context c, final float fraction, final String center, final int color) {
        View v = new View(c) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r = new android.graphics.RectF();

            @Override
            protected void onDraw(android.graphics.Canvas cv) {
                float w = getWidth(), h = getHeight(), sw = dp(c, 6);
                float d = Math.min(w, h) - sw;
                r.set((w - d) / 2, (h - d) / 2, (w + d) / 2, (h + d) / 2);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                p.setColor(TRACK);
                cv.drawArc(r, 0, 360, false, p);
                p.setColor(color);
                float f = Math.max(0f, Math.min(1f, fraction));
                if (f > 0) cv.drawArc(r, -90, Math.max(4f, 360f * f), false, p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setTextAlign(android.graphics.Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, center.length() > 4 ? 14 : 17, c.getResources().getDisplayMetrics()));
                p.setColor(color);
                android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
                cv.drawText(center, w / 2, h / 2 - (fm.ascent + fm.descent) / 2, p);
            }
        };
        return v;
    }

    public static TextView chip(Context c, String label, boolean on) {
        TextView b = text(c, label, 14, on ? Color.WHITE : TEXT, on);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 14), pv = dp(c, 8);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(ripple(c, on ? round(c, PRIMARY, 20) : roundStroke(c, CARD, 20, BORDER)));
        b.setClickable(true);
        return b;
    }

    /** Segmented control item (e.g. the language switch): selected = white raised segment on a grey track. */
    public static TextView segment(Context c, String label, boolean on) {
        TextView t = text(c, label, 14, on ? PRIMARY : SUB, on);
        t.setGravity(Gravity.CENTER);
        int pv = dp(c, 8);
        t.setPadding(0, pv, 0, pv);
        t.setBackground(on ? round(c, CARD, 10) : null);
        t.setClickable(true);
        return t;
    }

    /** The grey track that holds {@link #segment}s. */
    public static LinearLayout segmentTrack(Context c) {
        LinearLayout l = hbox(c);
        l.setBackground(round(c, 0xFFE9ECF2, 12));
        int p = dp(c, 3);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static void setChip(Context c, TextView b, boolean on) {
        b.setTextColor(on ? Color.WHITE : TEXT);
        b.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        b.setBackground(ripple(c, on ? round(c, PRIMARY, 20) : roundStroke(c, CARD, 20, BORDER)));
    }

    public static EditText input(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(TEXT);
        e.setHintTextColor(HINT);
        e.setBackground(roundStroke(c, 0xFFF9FAFB, 12, BORDER));
        int p = dp(c, 12);
        e.setPadding(p, p, p, p);
        return e;
    }

    public static ProgressBar bar(Context c, int max, int value, int color) {
        ProgressBar pb = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(max);
        pb.setProgress(value);
        pb.setProgressTintList(ColorStateList.valueOf(color));
        pb.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK));
        return pb;
    }

    public static int scoreColor(int s) {
        if (s >= 85) return GREEN;
        if (s >= 65) return ORANGE;
        return RED;
    }

    public static String scoreWord(int s) {
        if (s >= 95) return "完美！";
        if (s >= 85) return "很棒！";
        if (s >= 70) return "不错，继续加油";
        if (s >= 55) return "还差一点";
        return "再试一次";
    }

    /** Standard screen: top bar (back, centred title, optional action) + scrolling body. Returns the body container. */
    public static LinearLayout screen(final Activity a, String title, View right) {
        LinearLayout root = vbox(a);
        root.setBackgroundColor(BG);
        LinearLayout bar = hbox(a);
        bar.setPadding(dp(a, 4), dp(a, 6), dp(a, 12), dp(a, 6));
        bar.setMinimumHeight(dp(a, 52));
        TextView back = text(a, "‹", 32, TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setPadding(0, 0, 0, dp(a, 4));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { a.finish(); }
        });
        bar.addView(back, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
        TextView t = text(a, title, 18, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (right != null) {
            right.setMinimumWidth(dp(a, 32));
            bar.addView(right);
        } else {
            bar.addView(new View(a), new LinearLayout.LayoutParams(dp(a, 32), 1));
        }
        root.addView(bar, matchWrap(a, 0, 0, 0, 0));

        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        LinearLayout body = vbox(a);
        int bp = dp(a, 16);
        body.setPadding(bp, dp(a, 4), bp, dp(a, 24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        a.setContentView(root);
        return body;
    }

    /** Returns true if mic permission is granted; otherwise requests it. */
    public static boolean ensureMic(Activity a) {
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
        a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 7);
        toast(a, "需要麦克风权限才能评测发音");
        return false;
    }

    public static void ensureMicSilently(Activity a) {
        if (!Store.onboarded(a)) return;
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 7);
    }

    /** Big round mic button (solid accent circle). */
    public static TextView micButton(Context c, float sizeDp) {
        TextView m = text(c, "🎤", sizeDp * 0.36f, Color.WHITE, false);
        m.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(PRIMARY);
        g.setShape(GradientDrawable.OVAL);
        m.setBackground(ripple(c, g));
        m.setElevation(dp(c, 3));
        m.setClickable(true);
        return m;
    }

    public static void micActive(Context c, TextView m, boolean active) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(active ? RED : PRIMARY);
        g.setShape(GradientDrawable.OVAL);
        m.setBackground(ripple(c, g));
        m.setText(active ? "■" : "🎤");
        if (!active) { m.setScaleX(1f); m.setScaleY(1f); }
    }

    public static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }

    public static View space(Context c, float h) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, h)));
        return v;
    }
}
