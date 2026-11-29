package com.onrife.go;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    public static final int REQ_IMAGE = 11;
    public static final int REQ_VIDEO = 12;

    private FrameLayout content;
    private final View[] pages = new View[5];
    private final LinearLayout[] tabs = new LinearLayout[5];
    private final TextView[] tabLabels = new TextView[5];
    private final View[] tabBars = new View[5];
    private PageImage pageImage;
    private PageHome pageHome;
    private android.widget.ImageView bgView;
    private PageVideo pageVideo;
    private PageInterp pageInterp;
    private PageSettings pageSettings;

    private static final String[] TAB_NAMES = {"首页", "图片", "视频", "补帧", "设置"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Ui.BG);
        w.setNavigationBarColor(Ui.BG);
        if (Build.VERSION.SDK_INT >= 27) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DeviceProbe.get(this);
        build();
        selectTab(0);
        try {
            KEEP_SEGMENTS = getIntent().getBooleanExtra("keep_segments", false);
            String vu = getIntent().getStringExtra("video_uri");
            if (getIntent().getBooleanExtra("test_asset", false)) {
                java.io.File tf = new java.io.File(getCacheDir(), "test.mp4");
                String tn = getIntent().getStringExtra("test_name");
                if (tn == null) tn = "testclip.mp4";
                java.io.InputStream is = getAssets().open(tn);
                java.io.FileOutputStream fos = new java.io.FileOutputStream(tf);
                byte[] bb = new byte[65536]; int nn;
                while ((nn = is.read(bb)) > 0) fos.write(bb, 0, nn);
                fos.close(); is.close();
                vu = android.net.Uri.fromFile(tf).toString();
                android.util.Log.i("ONRIFE-BOOT", "test asset copied " + tf.length() + " bytes");
            }
            android.util.Log.i("ONRIFE-BOOT", "video_uri=" + vu + " auto=" + getIntent().getBooleanExtra("auto_start", false) + " test=" + getIntent().getBooleanExtra("test_asset", false));
            if (vu != null) {
                selectTab(3);
                pageInterp.onPicked(android.net.Uri.parse(vu));
                int f = getIntent().getIntExtra("factor", 0);
                if (f == 2 || f == 4 || f == 8) pageInterp.setFactor(f);
                String mo = getIntent().getStringExtra("model");
                if (mo != null) pageInterp.setModel(mo);
                int pf = getIntent().getIntExtra("profile", -1);
                if (pf >= 0) pageInterp.setProfile(pf);
                if (getIntent().getBooleanExtra("auto_start", false)) pageInterp.startNow();
            }
        } catch (Throwable t2) {
            android.util.Log.e("ONRIFE-BOOT", "auto start failed", t2);
        }
    }

    private boolean isPortrait() {
        return getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT;
    }

    private void applyBackground() {
        if (bgView == null) return;
        bgView.setImageResource(isPortrait() ? R.drawable.bg_portrait : R.drawable.bg_main);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        applyBackground();
        if (pageSettings != null) pageSettings.updateForOrientation(cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT);
    }

    private void build() {
        android.widget.FrameLayout shell = new android.widget.FrameLayout(this);
        android.widget.ImageView bg = new android.widget.ImageView(this);
        bgView = bg;
        bg.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        bg.setAlpha(0.70f);
        applyBackground();
        shell.addView(bg, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrim = new View(this);
        scrim.setBackgroundColor(0x59FFFFFF);
        shell.addView(scrim, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0x00000000);
        root.setFitsSystemWindows(true);

        content = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(content, clp);

        pageImage = new PageImage(this);
        pageVideo = new PageVideo(this);
        pageInterp = new PageInterp(this);
        pageSettings = new PageSettings(this);
        pageHome = new PageHome(this);
        pages[0] = pageHome.view;
        pages[1] = pageImage.view;
        pages[2] = pageVideo.view;
        pages[3] = pageInterp.view;
        pages[4] = pageSettings.view;
        for (View p : pages) {
            content.addView(p, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            p.setVisibility(View.GONE);
        }

        root.addView(buildTabs());
        shell.addView(root, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(shell);
    }

    private View buildHeader() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setBackgroundColor(Ui.CARD);
        int px = Ui.dp(this, 16), py = Ui.dp(this, 12);
        h.setPadding(px, py, px, py);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        h.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = Ui.dp(this, 10);
        h.addView(col, colLp);

        TextView name = Ui.label(this, "ONRIFE-GO", 18f, Ui.TEXT, true);
        col.addView(name);
        TextView sub = Ui.label(this, "版本 0.2 · 纯本地推理", 10f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        col.addView(sub);

        TextView badge = Ui.label(this, "0.2", 10f, Ui.BLUE, true);
        badge.setBackground(Ui.round(0x142563EB, 8, this));
        badge.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        h.addView(badge);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(h);
        wrap.addView(Ui.divider(this));
        return wrap;
    }

    private View buildTabs() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Ui.CARD);
        wrap.addView(Ui.divider(this));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        for (int i = 0; i < 5; i++) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            final int idx = i;
            item.setOnClickListener(v -> selectTab(idx));

            View indicator = new View(this);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 3));
            indicator.setBackground(Ui.round(0x00000000, 2, this));
            item.addView(indicator, ilp);

            TextView tv = Ui.label(this, TAB_NAMES[i], 12f, Ui.MUTED, false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 4);
            item.addView(tv, tlp);

            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabs[i] = item;
            tabLabels[i] = tv;
            tabBars[i] = indicator;
        }
        wrap.addView(bar);
        return wrap;
    }

    public static boolean KEEP_SEGMENTS = false;
    private int currentTab = 0;

    public void selectTab(int index) {
        final int old = currentTab;
        currentTab = index;
        for (int i = 0; i < 5; i++) {
            tabLabels[i].setTextColor(i == index ? Ui.BLUE : Ui.MUTED);
            tabLabels[i].setTypeface(tabLabels[i].getTypeface(),
                    i == index ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tabBars[i].setBackground(Ui.round(i == index ? Ui.BLUE : 0x00000000, 2, this));
        }
        if (index == 4 && pageSettings != null) pageSettings.refresh();

        final View now = pages[index];
        if (old == index) {
            now.setVisibility(View.VISIBLE);
            return;
        }
        final View prev = pages[old];
        final int dx = Ui.dp(this, 26);
        now.setVisibility(View.VISIBLE);
        now.setAlpha(0f);
        now.setTranslationX(dx);
        now.animate().alpha(1f).translationX(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        if (prev != null && prev != now) {
            prev.animate().alpha(0f).translationX(-dx).setDuration(160)
                    .withEndAction(() -> {
                        prev.setVisibility(View.GONE);
                        prev.setAlpha(1f);
                        prev.setTranslationX(0f);
                    }).start();
        }
    }

    public void pickImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_IMAGE);
    }

    public void pickVideo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_VIDEO);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) { }
        if (requestCode == REQ_IMAGE) pageImage.onPicked(uri);
        else if (requestCode == REQ_VIDEO) {
            if (currentTab == 3) pageInterp.onPicked(uri);
            else pageVideo.onPicked(uri);
        }
    }

    public void showPipelineStub(String feature, String detail) {
        new AlertDialog.Builder(this)
                .setTitle(feature)
                .setMessage(detail + "\n\n当前是 M1 骨架版：界面、设备自检、240fps 双重确认已完成；\n推理引擎（ncnn Vulkan）与视频管线将在 M2–M4 接入。")
                .setPositiveButton("知道了", null)
                .setNeutralButton("看设备自检", (d, w) -> selectTab(4))
                .show();
    }
}
