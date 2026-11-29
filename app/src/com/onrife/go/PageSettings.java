package com.onrife.go;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

public class PageSettings {
    public final View view;
    private final MainActivity a;
    private final TextView encoders;
    private final TextView diagLog;
    private final LinearLayout deviceBox;
    private final LinearLayout gpuBox;
    private final LinearLayout content;
    private LinearLayout menu;
    private TextView headTitle;
    private boolean portrait = false;
    private final List<View> panes = new ArrayList<>();
    private final List<TextView> menuLabels = new ArrayList<>();
    private int current = 0;

    private android.widget.Button probeBtn;
    private android.widget.Button cpuBtn;
    private android.widget.Button vkBtn;

    private final TextView[] deviceValues = new TextView[7];
    private TextView vulkanVal;
    private TextView glesVal;
    private TextView capLine;

    public PageSettings(MainActivity a) {
        this.a = a;

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 18), 0);

        LinearLayout menu = new LinearLayout(a);
        this.menu = menu;
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 16), 0);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(Ui.dp(a, 210), ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(menu, mlp);

        TextView head = Ui.label(a, "ONRIFE-GO 设置", 18f, Ui.TEXT, true);
        head.setSingleLine(true);
        headTitle = head;
        portrait = a.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        if (portrait) head.setTextSize(15f);
        head.setPadding(0, 0, 0, Ui.dp(a, 18));
        menu.addView(head);

        String[] items = {"设备配置", "图形与推理后端", "硬件编码能力", "原生库自检", "关于"};
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView tv = Ui.label(a, items[i], 17f, Ui.MUTED, false);
            tv.setPadding(Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12));
            tv.setOnClickListener(v -> show(idx));
            menu.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            menuLabels.add(tv);
        }

        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, Ui.dp(a, 56), 0, Ui.dp(a, 24));
        sv.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        deviceBox = new LinearLayout(a);
        deviceBox.setOrientation(LinearLayout.VERTICAL);
        String[] keys = {"机型", "系统", "SoC", "CORE", "内存", "可用存储", "屏幕"};
        for (int i = 0; i < keys.length; i++) {
            deviceBox.addView(row(keys[i], "—", i));
        }
        panes.add(wrap("设备配置", deviceBox));

        gpuBox = new LinearLayout(a);
        gpuBox.setOrientation(LinearLayout.VERTICAL);
        vulkanVal = addRow(gpuBox, "Vulkan");
        glesVal = addRow(gpuBox, "OpenGL ES");
        capLine = Ui.label(a, "", 10f, Ui.FAINT, false);
        capLine.setPadding(0, Ui.dp(a, 8), 0, 0);
        gpuBox.addView(capLine);
        panes.add(wrap("图形与推理后端", gpuBox));

        encoders = Ui.label(a, "检测中…", 12f, Ui.TEXT, false);
        encoders.setLineSpacing(Ui.dp(a, 3), 1f);
        LinearLayout encBox = new LinearLayout(a);
        encBox.setOrientation(LinearLayout.VERTICAL);
        encBox.addView(encoders);
        TextView encNote = Ui.label(a, "以上为 MediaCodec 上报的上限；实际可用帧率受温度与码率影响。", 10f, Ui.FAINT, false);
        encNote.setPadding(0, Ui.dp(a, 10), 0, 0);
        encBox.addView(encNote);
        panes.add(wrap("硬件编码能力", encBox));

        LinearLayout diag = new LinearLayout(a);
        diag.setOrientation(LinearLayout.VERTICAL);
        diagLog = Ui.label(a, "", 10f, Ui.MUTED, false);
        diagLog.setLineSpacing(Ui.dp(a, 2), 1f);
        diag.addView(diagLog);

        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btnRow.setLayoutParams(blp);
        probeBtn = Ui.secondary(a, "环境检测");
        cpuBtn = Ui.secondary(a, "CPU 测试");
        vkBtn = Ui.secondary(a, "Vulkan 测试");
        btnRow.addView(probeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams one2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        one2.leftMargin = Ui.dp(a, 6);
        btnRow.addView(cpuBtn, one2);
        LinearLayout.LayoutParams one3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        one3.leftMargin = Ui.dp(a, 6);
        btnRow.addView(vkBtn, one3);
        diag.addView(btnRow);

        LinearLayout btnRow2 = new LinearLayout(a);
        btnRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.topMargin = Ui.dp(a, 6);
        btnRow2.setLayoutParams(blp2);
        android.widget.Button smokeBtn = Ui.secondary(a, "Net 冒烟");
        android.widget.Button fullCpuBtn = Ui.secondary(a, "CPU 全核");
        btnRow2.addView(smokeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams fclp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fclp.leftMargin = Ui.dp(a, 6);
        btnRow2.addView(fullCpuBtn, fclp);
        diag.addView(btnRow2);

        LinearLayout btnRow3 = new LinearLayout(a);
        btnRow3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp3.topMargin = Ui.dp(a, 6);
        btnRow3.setLayoutParams(blp3);
        android.widget.Button shareBtn = Ui.secondary(a, "查看日志");
        android.widget.Button exportBtn = Ui.secondary(a, "导出日志");
        btnRow3.addView(shareBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elp.leftMargin = Ui.dp(a, 6);
        btnRow3.addView(exportBtn, elp);
        diag.addView(btnRow3);

        android.widget.Button clearBtn = Ui.secondary(a, "清空日志");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(a, 6);
        diag.addView(clearBtn, clp);

        android.widget.Button rebuildBtn = Ui.secondary(a, "重建模型缓存");
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(a, 6);
        diag.addView(rebuildBtn, rlp);

        android.widget.Button rifeBtn = Ui.secondary(a, "补帧自检（GPU / CPU）");
        LinearLayout.LayoutParams rflp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rflp2.topMargin = Ui.dp(a, 6);
        diag.addView(rifeBtn, rflp2);
        rifeBtn.setOnClickListener(v -> selfTestRife());

        android.widget.Button refresh = Ui.secondary(a, "重新检测设备信息");
        LinearLayout.LayoutParams rflp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rflp.topMargin = Ui.dp(a, 14);
        diag.addView(refresh, rflp);
        panes.add(wrap("原生库自检", diag));

        probeBtn.setOnClickListener(v -> runTest(0));
        cpuBtn.setOnClickListener(v -> runTest(1));
        vkBtn.setOnClickListener(v -> runTest(2));
        smokeBtn.setOnClickListener(v -> runTest(3));
        fullCpuBtn.setOnClickListener(v -> runTest(4));
        shareBtn.setOnClickListener(v -> shareLog());
        exportBtn.setOnClickListener(v -> exportLog());
        clearBtn.setOnClickListener(v -> {
            try { new FileOutputStream(logFile()).close(); } catch (Throwable ignored) { }
            diagLog.setText("（日志已清空）");
        });
        rebuildBtn.setOnClickListener(v -> {
            ModelStore.clear(a);
            Ui.toast(a, "已删除模型缓存，下次运行会重新校验并复制");
        });
        refresh.setOnClickListener(v -> {
            DeviceProbe.get(a).refresh(a);
            refresh();
            Ui.toast(a, "已重新检测");
        });

        panes.add(wrap("关于", buildAbout()));

        for (View p : panes) {
            content.addView(p, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        view = root;
        updateForOrientation(portrait);
        show(0);
    }

    public void updateForOrientation(boolean portrait) {
        this.portrait = portrait;
        if (menu == null) return;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) menu.getLayoutParams();
        if (lp != null) {
            lp.width = Ui.dp(a, portrait ? 132 : 210);
            menu.setLayoutParams(lp);
        }
        if (headTitle != null) {
            headTitle.setTextSize(portrait ? 15f : 18f);
            headTitle.setSingleLine(false);
            headTitle.setMaxLines(2);
            headTitle.setText(portrait ? "ONRIFE-GO\n设置" : "ONRIFE-GO 设置");
        }
        for (TextView tv : menuLabels) {
            tv.setTextSize(portrait ? 14f : 17f);
            tv.setPadding(Ui.dp(a, portrait ? 4 : 10), Ui.dp(a, 12), Ui.dp(a, 4), Ui.dp(a, 12));
        }
    }

    private View wrap(String title, View body) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 8));
        LinearLayout card = Ui.card(a);
        card.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 18));
        TextView t = Ui.label(a, title, 18f, Ui.TEXT, true);
        t.setPadding(0, 0, 0, Ui.dp(a, 12));
        card.addView(t);
        card.addView(body);
        box.addView(card);
        return box;
    }

    private View buildAbout() {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 20));

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(a);
        icon.setImageResource(R.mipmap.ic_launcher);
        top.addView(icon, new LinearLayout.LayoutParams(Ui.dp(a, 96), Ui.dp(a, 96)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = Ui.dp(a, 18);
        TextView name = Ui.label(a, "ONRIFE-GO", 34f, Ui.TEXT, true);
        col.addView(name);
        TextView ver = Ui.label(a, "版本 0.2.5    by 北原李依", 14f, Ui.MUTED, false);
        ver.setPadding(0, Ui.dp(a, 4), 0, 0);
        col.addView(ver);
        top.addView(col, colLp);
        card.addView(top);

        TextView desc = Ui.label(a, "ONRIFE-GO 是一款非商业图片 / 视频超分软件\n使用 C++ / Java 开发", 14f, Ui.TEXT, false);
        desc.setPadding(0, Ui.dp(a, 18), 0, 0);
        desc.setLineSpacing(Ui.dp(a, 4), 1f);
        card.addView(desc);

        TextView qq = Ui.label(a, "作者 QQ：1437933815", 14f, Ui.TEXT, false);
        qq.setPadding(0, Ui.dp(a, 14), 0, 0);
        card.addView(qq);

        TextView site = Ui.label(a, "官网 Beiyuannet.top", 14f, Ui.TEXT, false);
        site.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(site);

        LinearLayout box = new LinearLayout(a);
        box.addView(card);
        return box;
    }

    private TextView addRow(LinearLayout parent, String key) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        TextView k = Ui.label(a, key, 13f, Ui.MUTED, false);
        row.addView(k, new LinearLayout.LayoutParams(Ui.dp(a, 96), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.label(a, "—", 13f, Ui.TEXT, false);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row);
        return v;
    }

    private View row(String key, String value, int idx) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        TextView k = Ui.label(a, key, 13f, Ui.MUTED, false);
        row.addView(k, new LinearLayout.LayoutParams(Ui.dp(a, 96), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.label(a, value, 13f, Ui.TEXT, false);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (idx >= 0 && idx < deviceValues.length) deviceValues[idx] = v;
        return row;
    }

    private void show(int idx) {
        current = idx;
        for (int i = 0; i < panes.size(); i++) {
            panes.get(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
            panes.get(i).setAlpha(1f);
            panes.get(i).setTranslationY(0f);
            menuLabels.get(i).setTextColor(i == idx ? Ui.BLUE : Ui.MUTED);
            menuLabels.get(i).setTypeface(menuLabels.get(i).getTypeface(),
                    i == idx ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        View p = panes.get(idx);
        p.setAlpha(0f);
        p.setTranslationY(Ui.dp(a, 16));
        p.animate().alpha(1f).translationY(0f).setDuration(190)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        if (idx == 0 || idx == 1 || idx == 2) refresh();
    }

    public void refresh() {
        DeviceProbe d = DeviceProbe.get(a);
        if (deviceValues[0] != null) {
            deviceValues[0].setText(Build.MANUFACTURER + " " + Build.MODEL);
            deviceValues[1].setText(Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT);
            deviceValues[2].setText(d.socText);
            deviceValues[3].setText(d.cores + " 核");
            deviceValues[4].setText(Ui.bytes(d.ramBytes));
            deviceValues[5].setText(Ui.bytes(d.storageFree) + " 可用");
            deviceValues[6].setText(d.screenW + " × " + d.screenH);
        }
        if (vulkanVal != null) {
            vulkanVal.setText(d.vulkanText);
            vulkanVal.setTextColor(d.vulkanSupported ? Ui.OK : Ui.WARN);
            glesVal.setText("OpenGL ES " + d.glesText);
            capLine.setText(d.capabilityLine());
        }
        encoders.setText(d.encoders.isEmpty() ? "未发现 HEVC / H.264 编码器" : d.encoderSummary()
                + "\n4K 240fps：" + (d.canEncode4k240() ? "支持" : "不支持")
                + "\n1080p 240fps：" + (d.canEncode1080p240() ? "支持" : "不支持"));
    }

    private void setButtons(boolean enabled) {
        if (probeBtn != null) probeBtn.setEnabled(enabled);
        if (cpuBtn != null) cpuBtn.setEnabled(enabled);
        if (vkBtn != null) vkBtn.setEnabled(enabled);
    }

    private File logFile() {
        return new File(a.getFilesDir(), "selfcheck.txt");
    }

    private void appendLog(String s) {
        try {
            FileOutputStream fos = new FileOutputStream(logFile(), true);
            fos.write(s.getBytes("UTF-8"));
            fos.flush();
            fos.getFD().sync();
            fos.close();
        } catch (Throwable ignored) { }
    }

    private String readLog() {
        try {
            FileInputStream fis = new FileInputStream(logFile());
            byte[] b = new byte[(int) logFile().length()];
            int n = fis.read(b);
            fis.close();
            return new String(b, 0, Math.max(0, n), "UTF-8");
        } catch (Throwable t) {
            return "（暂无日志）";
        }
    }

    private String collectLog() {
        String text = readLog();
        try {
            File run = new File(a.getFilesDir(), "run.log");
            if (run.exists()) {
                FileInputStream fis = new FileInputStream(run);
                byte[] b = new byte[(int) run.length()];
                int n = fis.read(b);
                fis.close();
                text += "\n\n---- run.log ----\n" + new String(b, 0, Math.max(0, n), "UTF-8");
            }
        } catch (Throwable ignored) { }
        return text;
    }

    private void shareLog() {
        final String text = collectLog();
        TextView tv = Ui.label(a, text, 9f, Ui.TEXT, false);
        tv.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        int pad = Ui.dp(a, 14);
        sv.setPadding(pad, pad, pad, pad);
        sv.addView(tv);
        new AlertDialog.Builder(a)
                .setTitle("运行日志")
                .setView(sv)
                .setPositiveButton("复制全部", (d, w) -> {
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("ONRIFE log", text));
                        Ui.toast(a, "已复制到剪贴板");
                    } catch (Throwable t) { Ui.toast(a, "复制失败"); }
                })
                .setNeutralButton("分享", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, "ONRIFE-GO 日志");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    try { a.startActivity(Intent.createChooser(i, "分享日志")); } catch (Throwable t) { Ui.toast(a, "无法分享"); }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void selfTestRife() {
        appendLog("== RIFE self test " + new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date()) + " ==\\n");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            try {
                String dir = ModelStore.ensureRife(a);
                RifeNative.setLogPath(logFile().getAbsolutePath());
                int w = 256, h = 256;
                byte[] f0 = new byte[w * h * 3];
                byte[] f1 = new byte[w * h * 3];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int i = (y * w + x) * 3;
                        f0[i] = (byte) (x & 0xff); f0[i + 1] = (byte) (y & 0xff); f0[i + 2] = 64;
                        f1[i] = (byte) ((x + 8) & 0xff); f1[i + 1] = (byte) (y & 0xff); f1[i + 2] = 64;
                    }
                }
                for (int gpu : new int[]{0, -1}) {
                    long t0 = System.currentTimeMillis();
                    int threads = gpu >= 0 ? 2 : Math.max(2, Runtime.getRuntime().availableProcessors());
                    String st = RifeNative.init(dir, gpu, threads, 1);
                    sb.append("gpu=").append(gpu).append(" init=").append(st).append("\\n");
                    if (st != null && st.startsWith("OK")) {
                        byte[] out = RifeNative.interp(f0, f1, w, h, 0.5f);
                        sb.append("  interp=").append(out == null ? "null" : (out.length + " bytes"))
                                .append(" · ").append(System.currentTimeMillis() - t0).append("ms\\n");
                    }
                    RifeNative.release();
                }
            } catch (Throwable t) {
                sb.append("EX ").append(t).append("\\n");
                sb.append(android.util.Log.getStackTraceString(t));
            }
            appendLog(sb.toString());
            final String text = readLog();
            a.runOnUiThread(() -> diagLog.setText(text));
        }).start();
    }

    private void exportLog() {
        String text = collectLog();
        try {
            String name = "ONRIFE-log-" + new java.text.SimpleDateFormat("MMdd-HHmm").format(new java.util.Date()) + ".txt";
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/ONRIFE");
                android.net.Uri u = a.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u == null) throw new Exception("无法创建文件");
                java.io.OutputStream os = a.getContentResolver().openOutputStream(u);
                os.write(text.getBytes("UTF-8"));
                os.flush(); os.close();
                Ui.toast(a, "已导出到 下载/ONRIFE/" + name);
            } else {
                File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "ONRIFE");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, name);
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(text.getBytes("UTF-8"));
                fos.close();
                Ui.toast(a, "已导出到 " + out.getAbsolutePath());
            }
        } catch (Throwable t) {
            Ui.toast(a, "导出失败：" + t.getMessage());
        }
    }

    private void runTest(int mode) {
        String step = mode == 0 ? "PROBE" : (mode == 1 ? "CPU-1T" : (mode == 2 ? "VULKAN" : (mode == 3 ? "SMOKE" : "CPU-ALL")));
        appendLog("== " + step + " start " + new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date()) + " ==\n");
        diagLog.setText(readLog());
        setButtons(false);
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            try {
                SrNative.setLogPath(logFile().getAbsolutePath());
                if (mode == 0) {
                    sb.append("probe: ").append(SrNative.probe()).append("\n");
                } else if (mode == 3) {
                    sb.append("smoke: ").append(SrNative.smoke()).append("\n");
                } else {
                    String[] paths = ModelStore.ensure(a, 0);
                    sb.append("models: ").append(new File(paths[0]).length()).append(" / ")
                            .append(new File(paths[1]).length()).append(" bytes\n");
                    sb.append("calling init…\n");
                    appendLog(sb.toString());
                    int threads = mode == 1 ? 1 : (mode == 4 ? Math.max(2, Runtime.getRuntime().availableProcessors()) : 2);
                    String st = SrNative.init(paths[0], paths[1], mode == 2 ? 0 : -1, threads);
                    sb.append("init: ").append(st).append("\n");
                    appendLog(sb.toString());
                    if (st != null && st.startsWith("OK")) {
                        int[] px = new int[64 * 64];
                        for (int i = 0; i < px.length; i++) px[i] = 0xFF3366CC;
                        long t0 = System.currentTimeMillis();
                        byte[] r = SrNative.upscale(px, 64, 64, 64, null);
                        sb.append("upscale: ").append(r == null ? "null" : (r.length + " bytes"))
                                .append(" · ").append(System.currentTimeMillis() - t0).append("ms\n");
                    }
                    SrNative.release();
                }
            } catch (Throwable t) {
                sb.append("EX: ").append(t.getClass().getSimpleName()).append(" ").append(t.getMessage()).append("\n");
                sb.append(android.util.Log.getStackTraceString(t)).append("\n");
            }
            sb.append("== " + step + " end ==\n");
            appendLog(sb.toString());
            final String text = readLog();
            a.runOnUiThread(() -> { diagLog.setText(text); setButtons(true); });
        }).start();
    }
}
