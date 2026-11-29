package com.onrife.go;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class Ui {
    public static final int BG = 0xFFF4F6FB;
    public static final int CARD = 0xE8FFFFFF;
    public static final int BORDER = 0xFFE0E7F2;
    public static final int TEXT = 0xFF182034;
    public static final int MUTED = 0xFF5D6880;
    public static final int FAINT = 0xFF8A94A8;
    public static final int BLUE = 0xFF2563EB;
    public static final int BLUE2 = 0xFF3B82F6;
    public static final int FIELD = 0xFFF7F9FD;
    public static final int OK = 0xFF15803D;
    public static final int WARN = 0xFFB45309;
    public static final int ERR = 0xFFDC2626;

    private Ui() { }

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(int color, int radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(int color, int strokeColor, int radiusDp, Context c) {
        GradientDrawable g = round(color, radiusDp, c);
        g.setStroke(dp(c, 1), strokeColor);
        return g;
    }

    public static GradientDrawable gradBlue(Context c, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{BLUE, BLUE2});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static TextView label(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static TextView cardTitle(Context c, String text) {
        TextView t = label(c, text, 15f, TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        t.setLayoutParams(lp);
        return t;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(roundStroke(CARD, BORDER, 14, c));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        l.setLayoutParams(lp);
        return l;
    }

    public static TextView fieldValue(Context c, String text, View.OnClickListener click) {
        TextView t = label(c, text, 14f, TEXT, false);
        t.setBackground(roundStroke(FIELD, BORDER, 10, c));
        int px = dp(c, 12), py = dp(c, 12);
        t.setPadding(px, py, px, py);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (click != null) {
            t.setClickable(true);
            t.setOnClickListener(click);
        }
        return t;
    }

    public static void addField(Context c, LinearLayout card, String caption, TextView value) {
        TextView cap = label(c, caption, 12f, MUTED, false);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = dp(c, 4);
        card.addView(cap, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(c, 6);
        card.addView(value, lp2);
    }

    public static Button primary(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15f);
        b.setTextColor(Color.WHITE);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setBackground(ripple(gradBlue(c, 10), c));
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setPadding(0, dp(c, 14), 0, dp(c, 14));
        b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(0f);
        return b;
    }

    public static Button secondary(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14f);
        b.setTextColor(TEXT);
        b.setBackground(ripple(roundStroke(CARD, BORDER, 10, c), c));
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setPadding(0, dp(c, 12), 0, dp(c, 12));
        b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(0f);
        return b;
    }

    public static RippleDrawable ripple(GradientDrawable base, Context c) {
        RippleDrawable r = new RippleDrawable(ColorStateList.valueOf(0x332563EB), base, null);
        return r;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    public static LinearLayout page(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(0x00000000);
        int p = dp(c, 16);
        l.setPadding(p, p, p, dp(c, 24));
        return l;
    }

    public static ScrollView scroll(Context c, View content) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setBackgroundColor(0x00000000);
        s.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    public static TextView pageTitle(Context c, String title, String sub) {
        TextView t = label(c, title, 22f, TEXT, true);
        t.setPadding(0, dp(c, 2), 0, 0);
        return t;
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static String bytes(long b) {
        if (b >= 1024L * 1024L * 1024L) return String.format("%.2f GB", b / 1073741824.0);
        if (b >= 1024L * 1024L) return String.format("%.1f MB", b / 1048576.0);
        if (b >= 1024L) return String.format("%.0f KB", b / 1024.0);
        return b + " B";
    }
}
