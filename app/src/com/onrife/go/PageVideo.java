package com.onrife.go;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public class PageVideo {
    public final View view;
    private final MainActivity a;
    private final TextView fileText;
    private final TextView outInfo;
    private final TextView scaleVal;
    private final TextView noiseVal;
    private final TextView gpuVal;
    private final TextView statusText;
    private final android.widget.Button start;

    private Uri uri;
    private String name = "";
    private int srcW, srcH, rotation;
    private long durationMs;
    private double srcFps;

    private String scale = "2×";
    private int noise = 0;
    private String gpu = "Vulkan（GPU 加速）";
    private VideoSrTask runningTask;
    private AlertDialog progressDlg;

    public PageVideo(MainActivity a) {
        this.a = a;
        LinearLayout root = Ui.page(a);
        root.addView(Ui.label(a, "视频超分", 22f, Ui.TEXT, true));

        LinearLayout src = Ui.card(a);
        src.addView(Ui.cardTitle(a, "源视频"));
        fileText = Ui.label(a, "尚未选择视频", 12f, Ui.MUTED, false);
        fileText.setPadding(0, 0, 0, Ui.dp(a, 10));
        src.addView(fileText);
        android.widget.Button pick = Ui.secondary(a, "选择视频");
        pick.setOnClickListener(v -> a.pickVideo());
        src.addView(pick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(src);

        LinearLayout set = Ui.card(a);
        set.addView(Ui.cardTitle(a, "超分设置"));
        scaleVal = Ui.fieldValue(a, scale, v -> pickScale());
        Ui.addField(a, set, "放大倍率", scaleVal);
        noiseVal = Ui.fieldValue(a, "T0（不降噪）", v -> pickNoise());
        Ui.addField(a, set, "降噪等级", noiseVal);
        gpuVal = Ui.fieldValue(a, gpu, v -> pickGpu());
        Ui.addField(a, set, "渲染 GPU", gpuVal);
        root.addView(set);

        LinearLayout info = Ui.card(a);
        outInfo = Ui.label(a, "输出：—", 11f, Ui.MUTED, false);
        info.addView(outInfo);
        TextView note = Ui.label(a, "建议先用 ≤30 秒片段试；4× 时输出上限 3840。处理期间请保持屏幕常亮。", 10f, Ui.FAINT, false);
        note.setPadding(0, Ui.dp(a, 6), 0, 0);
        info.addView(note);
        root.addView(info);

        start = Ui.primary(a, "开始超分");
        start.setOnClickListener(v -> start());
        root.addView(start, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusText = Ui.label(a, "尚未运行", 10f, Ui.FAINT, false);
        statusText.setPadding(0, Ui.dp(a, 10), 0, 0);
        root.addView(statusText);

        view = Ui.scroll(a, root);
    }

    public void onPicked(Uri u) {
        uri = u;
        name = PageImage.displayName(a, u);
        srcW = srcH = 0; durationMs = 0; srcFps = 0; rotation = 0;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(a, u);
            srcW = PageVideo.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            srcH = PageVideo.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            durationMs = PageVideo.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            rotation = PageVideo.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            String cf = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
            if (cf != null) srcFps = Double.parseDouble(cf);
        } catch (Throwable ignored) { }
        finally { try { r.release(); } catch (Throwable ignored) { } }

        String info = name;
        if (srcW > 0) info += "\n" + srcW + " × " + srcH + " · " + PageVideo.fmtDur(durationMs);
        else info += "\n（无法读取视频信息）";
        if (srcFps > 0) info += " · " + String.format("%.2f", srcFps) + " fps";
        if (rotation != 0) info += " · 旋转 " + rotation + "°";
        fileText.setText(info);
        fileText.setTextColor(Ui.TEXT);
        updateOut();
    }

    private void updateOut() {
        if (srcW <= 0) { outInfo.setText("输出：—"); return; }
        int k = scale.startsWith("4") ? 4 : 2;
        int ow = srcW * k, oh = srcH * k;
        if (rotation == 90 || rotation == 270) { ow = srcH * k; oh = srcW * k; }
        outInfo.setText("输出：约 " + ow + " × " + oh + " · 原帧率 " + String.format("%.2f", srcFps > 0 ? srcFps : 30) + " fps");
    }

    private void pickScale() {
        String[] items = {"2×", "4×（慢，建议 ≤10 秒）"};
        new AlertDialog.Builder(a).setTitle("放大倍率").setItems(items, (d, w) -> {
            scale = items[w];
            scaleVal.setText(scale);
            updateOut();
        }).show();
    }

    private void pickNoise() {
        String[] items = {"T0（不降噪）", "T1（轻度）", "T2（中等）", "T3（强）"};
        new AlertDialog.Builder(a).setTitle("降噪等级").setItems(items, (d, w) -> {
            noise = w;
            noiseVal.setText(items[w]);
        }).show();
    }

    private void pickGpu() {
        String[] items = {"Vulkan（GPU 加速）", "CPU 安全模式（单线程）", "CPU 全核（多线程）"};
        new AlertDialog.Builder(a).setTitle("渲染 GPU").setItems(items, (d, w) -> {
            gpu = items[w];
            gpuVal.setText(gpu);
        }).show();
    }

    private void start() {
        if (runningTask != null) { Ui.toast(a, "正在处理中"); return; }
        if (uri == null) { Ui.toast(a, "请先选择视频"); return; }
        if (srcW <= 0) { Ui.toast(a, "无法读取视频信息"); return; }
        final int passes = scale.startsWith("4") ? 2 : 1;
        final boolean vulkan = gpu.startsWith("Vulkan");
        final boolean fullCpu = gpu.startsWith("CPU 全核");
        final int threads = vulkan ? 2 : (fullCpu ? Math.max(2, Runtime.getRuntime().availableProcessors()) : 1);

        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        final TextView msg = Ui.label(a, "准备中…", 11f, Ui.MUTED, false);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, Ui.dp(a, 12), pad, 0);
        box.addView(msg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 6));
        blp.topMargin = Ui.dp(a, 12);
        box.addView(bar, blp);

        final VideoSrTask task = new VideoSrTask();
        runningTask = task;
        progressDlg = new AlertDialog.Builder(a)
                .setTitle("正在超分视频")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> task.cancel())
                .create();
        progressDlg.show();
        statusText.setText("开始处理…");

        new Thread(() -> {
            try {
                SrNative.setLogPath(new java.io.File(a.getFilesDir(), "run.log").getAbsolutePath());
                String[] paths = ModelStore.ensure(a, noise);
                int initThreads = threads;
                String st = SrNative.init(paths[0], paths[1], vulkan ? 0 : -1, initThreads);
                if (st == null || !st.startsWith("OK")) throw new Exception("模型加载失败：" + st);
            } catch (Throwable t) {
                a.runOnUiThread(() -> {
                    progressDlg.dismiss();
                    runningTask = null;
                    statusText.setText("失败：" + t.getMessage());
                    new AlertDialog.Builder(a).setTitle("无法开始").setMessage(String.valueOf(t.getMessage())).setPositiveButton("知道了", null).show();
                });
                return;
            }

            task.start(a, uri, passes, noise, vulkan ? 0 : -1, threads, new VideoSrTask.Listener() {
                @Override public void onProgress(int pct, String stage) {
                    a.runOnUiThread(() -> {
                        int v = Math.max(0, Math.min(100, pct));
                        bar.setProgress(v);
                        msg.setText(stage + "  ·  " + v + "%");
                    });
                }

                @Override public void onDone(String path, int w, int h, long ms) {
                    try { SrNative.release(); } catch (Throwable ignored) { }
                    a.runOnUiThread(() -> {
                        progressDlg.dismiss();
                        runningTask = null;
                        statusText.setTextColor(Ui.OK);
                        statusText.setText("完成 " + w + "×" + h + " · " + String.format("%.1f", ms / 1000.0) + "s\n" + path);
                        Ui.toast(a, "视频已保存到相册喵~");
                    });
                }

                @Override public void onError(String message) {
                    try { SrNative.release(); } catch (Throwable ignored) { }
                    a.runOnUiThread(() -> {
                        progressDlg.dismiss();
                        runningTask = null;
                        statusText.setTextColor(Ui.ERR);
                        statusText.setText("失败：" + message);
                        new AlertDialog.Builder(a).setTitle("视频超分失败").setMessage(String.valueOf(message)).setPositiveButton("知道了", null).show();
                    });
                }
            });
        }).start();
    }

    static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return 0; }
    }

    static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Throwable t) { return 0; }
    }

    static String fmtDur(long ms) {
        if (ms <= 0) return "时长未知";
        long s = ms / 1000;
        long m = s / 60;
        s = s % 60;
        return m > 0 ? (m + " 分 " + s + " 秒") : (s + " 秒");
    }
}
