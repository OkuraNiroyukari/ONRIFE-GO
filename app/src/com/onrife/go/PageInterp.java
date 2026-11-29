package com.onrife.go;

import android.app.AlertDialog;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class PageInterp {
    public final View view;
    private final MainActivity a;
    private final TextView fileText;
    private final TextView factorVal;
    private final TextView modelVal;
    private final TextView qualityVal;
    private final TextView renderVal;
    private final TextView outInfo;
    private final TextView statusText;
    private final TextView queueText;

    private Uri uri;
    private String name = "";
    private int srcW, srcH, rotation;
    private long durationMs;
    private double srcFps;

    private int factor = 2;
    private String modelName = "v4.6（默认）";
    private String quality = "均衡（720p 整帧 + fp16）";
    private int profile = 1;
    private String render = "Vulkan（GPU）";

    private final List<Job> queue = new ArrayList<>();
    private boolean runningQueue = false;
    private VideoInterpTask running;
    private AlertDialog dlg;

    private static class Job {
        Uri uri;
        String name;
        int factor;
        String model;
        int profile;
        String render;
    }

    public PageInterp(MainActivity a) {
        this.a = a;
        LinearLayout root = Ui.page(a);
        root.addView(Ui.label(a, "视频补帧", 22f, Ui.TEXT, true));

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
        set.addView(Ui.cardTitle(a, "补帧设置"));
        factorVal = Ui.fieldValue(a, "2×", v -> pickFactor());
        Ui.addField(a, set, "帧率倍数", factorVal);
        modelVal = Ui.fieldValue(a, modelName, v -> pickModel());
        Ui.addField(a, set, "补帧模型", modelVal);
        qualityVal = Ui.fieldValue(a, quality, v -> pickQuality());
        Ui.addField(a, set, "质量档", qualityVal);
        renderVal = Ui.fieldValue(a, render, v -> pickRender());
        Ui.addField(a, set, "渲染方式", renderVal);
        root.addView(set);

        LinearLayout info = Ui.card(a);
        outInfo = Ui.label(a, "输出：—", 11f, Ui.MUTED, false);
        info.addView(outInfo);
        TextView note = Ui.label(a, "本版支持 240fps 上限；长视频按 300 帧分段，可断点续跑。", 10f, Ui.FAINT, false);
        note.setPadding(0, Ui.dp(a, 6), 0, 0);
        info.addView(note);
        root.addView(info);

        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.Button start = Ui.primary(a, "开始补帧");
        start.setOnClickListener(v -> startCurrent());
        acts.addView(start, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Button add = Ui.secondary(a, "加入队列");
        add.setOnClickListener(v -> addToQueue());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        alp.leftMargin = Ui.dp(a, 8);
        acts.addView(add, alp);
        root.addView(acts);

        statusText = Ui.label(a, "尚未运行", 10f, Ui.FAINT, false);
        statusText.setPadding(0, Ui.dp(a, 10), 0, 0);
        root.addView(statusText);

        LinearLayout qcard = Ui.card(a);
        LinearLayout qhead = new LinearLayout(a);
        qhead.setOrientation(LinearLayout.HORIZONTAL);
        qhead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView qt = Ui.cardTitle(a, "任务队列");
        qhead.addView(qt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Button runQ = Ui.secondary(a, "开始队列");
        runQ.setOnClickListener(v -> runQueue());
        qhead.addView(runQ);
        android.widget.Button clearQ = Ui.secondary(a, "清空");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(a, 8);
        clearQ.setOnClickListener(v -> {
            if (running != null) Ui.toast(a, "请先取消当前任务");
            else { queue.clear(); updateQueue(); Ui.toast(a, "队列已清空"); }
        });
        qhead.addView(clearQ, clp);
        qcard.addView(qhead);

        queueText = Ui.label(a, "队列为空", 10f, Ui.MUTED, false);
        queueText.setLineSpacing(Ui.dp(a, 3), 1f);
        qcard.addView(queueText);
        root.addView(qcard);

        view = Ui.scroll(a, root);
        updateQueue();
    }

    public void onPicked(Uri u) {
        uri = u;
        name = PageImage.displayName(a, u);
        srcW = srcH = 0; durationMs = 0; srcFps = 0; rotation = 0;
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(a, u);
            srcW = PageVideo.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            srcH = PageVideo.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            durationMs = PageVideo.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
            rotation = PageVideo.parseInt(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            String cf = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
            if (cf != null) srcFps = Double.parseDouble(cf);
        } catch (Throwable ignored) { }
        finally { try { r.release(); } catch (Throwable ignored) { } }

        String info = name;
        if (srcW > 0) info += "\n" + srcW + " × " + srcH + " · " + PageVideo.fmtDur(durationMs);
        else info += "\n（无法读取视频信息）";
        if (srcFps > 0) info += " · " + String.format("%.2f", srcFps) + " fps";
        fileText.setText(info);
        fileText.setTextColor(Ui.TEXT);
        updateOut();
    }

    public void setFactor(int f) { factor = f; factorVal.setText(f + "×"); updateOut(); }

    public void setModel(String m) { modelName = m; modelVal.setText(m); }

    public void setProfile(int p) {
        profile = Math.max(0, Math.min(2, p));
        quality = profile == 0 ? "高质量（整帧 + fp16）" : (profile == 1 ? "均衡（720p 整帧 + fp16）" : "省电（分块 + 关闭 fp16）");
        qualityVal.setText(quality);
    }

    private void updateOut() {
        if (srcW <= 0) { outInfo.setText("输出：—"); return; }
        double inFps = srcFps > 0 ? srcFps : 30;
        int outFps = (int) Math.round(inFps * factor);
        outInfo.setText("输出：约 " + srcW + " × " + srcH + " · " + outFps + " fps（源 " + String.format("%.2f", inFps) + " fps × " + factor + "）");
    }

    private void pickFactor() {
        String[] items = {"2×", "4×（较慢）", "8×（很慢）"};
        new AlertDialog.Builder(a).setTitle("帧率倍数").setItems(items, (d, w) -> {
            factor = (int) Math.pow(2, w + 1);
            factorVal.setText(factor + "×");
            updateOut();
        }).show();
    }

    private java.util.List<String> modelChoices() {
        java.util.List<String> items = new java.util.ArrayList<>();
        items.add("v4.6（默认）");
        items.add("v4（轻量）");
        items.add("anime（动画向）");
        java.io.File[] dirs = a.getFilesDir().listFiles();
        if (dirs != null) {
            for (java.io.File d : dirs) {
                if (!d.isDirectory()) continue;
                String n = d.getName();
                if (n.equals("rife") || n.equals("rife_v4") || n.equals("rife_anime")) continue;
                if (n.startsWith("rife") && new java.io.File(d, "flownet.param").exists()) items.add("导入：" + n);
            }
        }
        return items;
    }

    private String modelAssetOrDir() {
        if (modelName.startsWith("anime")) return "rife_anime";
        if (modelName.startsWith("v4（")) return "rife_v4";
        if (modelName.startsWith("导入：")) return modelName.substring(3);
        return "rife";
    }

    private void pickModel() {
        final java.util.List<String> items = modelChoices();
        new AlertDialog.Builder(a).setTitle("补帧模型").setItems(items.toArray(new String[0]), (d, w) -> {
            modelName = items.get(w);
            modelVal.setText(modelName);
        }).show();
    }

    private void pickQuality() {
        String[] items = {"高质量（整帧 + fp16）", "均衡（720p 整帧 + fp16）", "省电（分块 + 关闭 fp16）"};
        new AlertDialog.Builder(a).setTitle("质量档").setItems(items, (d, w) -> {
            profile = w;
            quality = items[w];
            qualityVal.setText(quality);
        }).show();
    }

    private void pickRender() {
        String[] items = {"Vulkan（GPU）", "CPU（慢，兼容）"};
        new AlertDialog.Builder(a).setTitle("渲染方式").setItems(items, (d, w) -> {
            render = items[w];
            renderVal.setText(render);
        }).show();
    }

    private Job snapshot() {
        Job j = new Job();
        j.uri = uri;
        j.name = name;
        j.factor = factor;
        j.model = modelName;
        j.profile = profile;
        j.render = render;
        return j;
    }

    private void addToQueue() {
        if (uri == null || srcW <= 0) { Ui.toast(a, "请先选择视频"); return; }
        queue.add(snapshot());
        updateQueue();
        Ui.toast(a, "已加入队列（" + queue.size() + " 个任务）");
    }

    private void updateQueue() {
        StringBuilder sb = new StringBuilder();
        if (queue.isEmpty()) sb.append("队列为空");
        for (int i = 0; i < queue.size(); i++) {
            Job j = queue.get(i);
            sb.append(i + 1).append(". ").append(j.name)
                    .append(" · ").append(j.factor).append("× · ").append(j.model).append("\n");
        }
        queueText.setText(sb.toString().trim());
    }

    private void runQueue() {
        if (runningQueue) { Ui.toast(a, "队列正在运行"); return; }
        if (queue.isEmpty()) { Ui.toast(a, "队列为空"); return; }
        runningQueue = true;
        nextInQueue();
    }

    private void nextInQueue() {
        if (!runningQueue) return;
        if (queue.isEmpty()) {
            runningQueue = false;
            updateQueue();
            statusText.setText("队列已完成");
            Ui.toast(a, "队列全部完成");
            return;
        }
        Job job = queue.remove(0);
        updateQueue();
        statusText.setText("队列：" + job.name);
        startJob(job, this::nextInQueue);
    }

    private void startCurrent() {
        if (running != null) { Ui.toast(a, "正在处理中"); return; }
        if (uri == null || srcW <= 0) { Ui.toast(a, "请先选择视频"); return; }
        startJob(snapshot(), null);
    }

    private void startJob(final Job job, final Runnable onFinish) {
        double inFps = srcFps > 0 ? srcFps : 30;
        final int outFps = (int) Math.round(inFps * job.factor);
        if (outFps > 240) { Ui.toast(a, "呜…输出超过 240fps 啦，先降低倍数喵"); if (onFinish != null) onFinish.run(); return; }
        if (outFps >= 240) {
            new AlertDialog.Builder(a)
                    .setTitle("喵？真的要跑 240fps 吗")
                    .setMessage("输出大约 " + outFps + " fps 喵～\n\n"
                            + "渲染会跑很久很久，设备会变得好烫好烫，有些播放器还会不认这个帧率喵…\n\n"
                            + "真的要开始吗？")
                    .setNegativeButton("算了喵", (d, w) -> { if (onFinish != null) onFinish.run(); })
                    .setPositiveButton("继续喵", (d, w) -> a.getWindow().getDecorView().postDelayed(
                            () -> confirm240Again(job, outFps, onFinish), 400))
                    .show();
            return;
        }
        startJobConfirmed(job, outFps, onFinish);
    }

    private void confirm240Again(final Job job, final int outFps, final Runnable onFinish) {
        new AlertDialog.Builder(a)
                .setTitle("再确认一次喵！！")
                .setMessage("240fps 已经是这台设备的极限啦喵！\n\n"
                        + "耗时可能是 60fps 的四倍以上，设备会烫到可以煎蛋喵～\n\n"
                        + "手机/平板坏了不要找我喵！！\n\n"
                        + "真的真的要开始吗？")
                .setNegativeButton("算了算了喵", (d, w) -> { if (onFinish != null) onFinish.run(); })
                .setPositiveButton("冲喵！", (d, w) -> startJobConfirmed(job, outFps, onFinish))
                .show();
    }

    private void startJobConfirmed(final Job job, final int outFps, final Runnable onFinish) {
        final double inFps = srcFps > 0 ? srcFps : 30;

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

        final VideoInterpTask task = new VideoInterpTask();
        task.setGpu(job.render.startsWith("Vulkan") ? 0 : -1);
        running = task;
        dlg = new AlertDialog.Builder(a)
                .setTitle("正在补帧")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> task.cancel())
                .create();
        dlg.show();
        statusText.setText("开始处理 " + job.name);

        new Thread(() -> {
            try {
                RifeNative.setLogPath(new java.io.File(a.getFilesDir(), "run.log").getAbsolutePath());
                String dir;
                if (job.model.startsWith("导入：")) {
                    dir = new java.io.File(a.getFilesDir(), job.model.substring(3)).getAbsolutePath();
                } else {
                    String assetDir = job.model.startsWith("anime") ? "rife_anime" : (job.model.startsWith("v4（") ? "rife_v4" : "rife");
                    dir = ModelStore.ensureRifeModel(a, assetDir);
                }
                int gpu = job.render.startsWith("Vulkan") ? 0 : -1;
                int threads = gpu >= 0 ? 2 : Math.max(2, Runtime.getRuntime().availableProcessors());
                String st = RifeNative.init(dir, gpu, threads, job.profile);
                if ((st == null || !st.startsWith("OK")) && gpu >= 0) st = RifeNative.init(dir, -1, threads, job.profile);
                if (st == null || !st.startsWith("OK")) throw new Exception("RIFE 模型加载失败：" + st);
                task.start(a, job.uri, job.factor, threads, MainActivity.KEEP_SEGMENTS, new VideoInterpTask.Listener() {
                    @Override public void onProgress(int pct, String stage) {
                        a.runOnUiThread(() -> {
                            int v = Math.max(0, Math.min(100, pct));
                            bar.setProgress(v);
                            msg.setText(stage + "  ·  " + v + "%");
                        });
                    }

                    @Override public void onDone(String path, int w, int h, int fps, long ms) {
                        try { RifeNative.release(); } catch (Throwable ignored) { }
                        a.runOnUiThread(() -> {
                            dlg.dismiss();
                            running = null;
                            statusText.setTextColor(Ui.OK);
                            statusText.setText("完成 " + w + "×" + h + " @" + fps + "fps · " + String.format("%.1f", ms / 1000.0) + "s\n" + path);
                            Ui.toast(a, "已保存到相册");
                            if (onFinish != null) onFinish.run();
                        });
                    }

                    @Override public void onError(String message) {
                        try { RifeNative.release(); } catch (Throwable ignored) { }
                        a.runOnUiThread(() -> {
                            dlg.dismiss();
                            running = null;
                            statusText.setTextColor(Ui.ERR);
                            statusText.setText("失败：" + message);
                            if (onFinish != null) onFinish.run();
                        });
                    }
                });
            } catch (Throwable t) {
                a.runOnUiThread(() -> {
                    dlg.dismiss();
                    running = null;
                    statusText.setTextColor(Ui.ERR);
                    statusText.setText("失败：" + t.getMessage());
                    if (onFinish != null) onFinish.run();
                });
            }
        }).start();
    }

    public void startNow() {
        addToQueue();
        runQueue();
    }
}
