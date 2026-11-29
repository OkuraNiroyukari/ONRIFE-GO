package com.onrife.go;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class PageImage {
    public final View view;
    private final MainActivity a;
    private final TextView fileText;
    private final TextView outInfo;
    private final TextView engineVal;
    private final TextView scaleVal;
    private final TextView fmtVal;
    private final TextView gpuVal;
    private final TextView denoiseVal;
    private final TextView statusText;
    private final ImageView preview;
    private final android.widget.Button start;

    private Uri uri;
    private String name = "";
    private int srcW, srcH;

    private String engine = "waifu2x · cunet";
    private String scale = "4×";
    private String format = "PNG";
    private String gpu = "Vulkan（GPU 加速）";
    private int denoise = 1;
    private boolean running;

    public PageImage(MainActivity a) {
        this.a = a;
        LinearLayout root = Ui.page(a);
        root.addView(Ui.label(a, "图片超分", 22f, Ui.TEXT, true));

        LinearLayout src = Ui.card(a);
        src.addView(Ui.cardTitle(a, "源图片"));
        fileText = Ui.label(a, "尚未选择图片", 12f, Ui.MUTED, false);
        fileText.setPadding(0, 0, 0, Ui.dp(a, 10));
        src.addView(fileText);
        android.widget.Button pick = Ui.secondary(a, "选择图片");
        pick.setOnClickListener(v -> a.pickImage());
        src.addView(pick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(src);

        LinearLayout set = Ui.card(a);
        set.addView(Ui.cardTitle(a, "超分设置"));
        engineVal = Ui.fieldValue(a, engine, v -> pickEngine());
        Ui.addField(a, set, "引擎", engineVal);
        scaleVal = Ui.fieldValue(a, scale, v -> pickScale());
        Ui.addField(a, set, "放大倍率", scaleVal);
        fmtVal = Ui.fieldValue(a, format, v -> pickFormat());
        Ui.addField(a, set, "输出格式", fmtVal);
        denoiseVal = Ui.fieldValue(a, "T" + denoise + "（轻度降噪）", v -> pickDenoise());
        Ui.addField(a, set, "降噪等级", denoiseVal);
        gpuVal = Ui.fieldValue(a, gpu, v -> pickGpu());
        Ui.addField(a, set, "渲染 GPU", gpuVal);
        root.addView(set);

        LinearLayout info = Ui.card(a);
        outInfo = Ui.label(a, "输出尺寸：—", 11f, Ui.MUTED, false);
        info.addView(outInfo);
        TextView note = Ui.label(a, "输入长边会按倍率自动限制，保证输出不超过 4096，避免手机内存不足。", 10f, Ui.FAINT, false);
        note.setPadding(0, Ui.dp(a, 6), 0, 0);
        info.addView(note);
        root.addView(info);

        LinearLayout result = Ui.card(a);
        result.addView(Ui.cardTitle(a, "结果预览"));
        preview = new ImageView(a);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackground(Ui.round(Ui.FIELD, 10, a));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 220));
        result.addView(preview, plp);
        statusText = Ui.label(a, "尚未运行", 10f, Ui.FAINT, false);
        statusText.setPadding(0, Ui.dp(a, 8), 0, 0);
        result.addView(statusText);
        root.addView(result);

        start = Ui.primary(a, "开始超分");
        start.setOnClickListener(v -> start());
        root.addView(start, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tip = Ui.label(a, "", 10f, Ui.FAINT, false);
        tip.setPadding(0, Ui.dp(a, 10), 0, 0);
        root.addView(tip);

        view = Ui.scroll(a, root);
    }

    public void onPicked(Uri u) {
        uri = u;
        name = displayName(a, u);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream is = null;
        try {
            is = a.getContentResolver().openInputStream(u);
            BitmapFactory.decodeStream(is, null, o);
        } catch (Throwable ignored) { }
        finally { if (is != null) try { is.close(); } catch (Throwable ignored) { } }
        srcW = o.outWidth;
        srcH = o.outHeight;
        if (srcW > 0) {
            fileText.setText(name + "\n" + srcW + " × " + srcH + " 像素");
            fileText.setTextColor(Ui.TEXT);
        } else {
            fileText.setText(name + "\n（无法读取尺寸）");
        }
        updateOut();
    }

    private void updateOut() {
        if (srcW <= 0) { outInfo.setText("输出尺寸：—"); return; }
        int k = scaleK();
        int w = srcW * k, h = srcH * k;
        if (scale.contains("4K")) {
            double f = 3840.0 / Math.max(w, h);
            w = (int) Math.round(w * f);
            h = (int) Math.round(h * f);
        }
        if (Math.max(w, h) > 4096) {
            double f = 4096.0 / Math.max(w, h);
            w = (int) Math.round(w * f);
            h = (int) Math.round(h * f);
        }
        outInfo.setText("输出尺寸：约 " + w + " × " + h + "（" + (scale.contains("4K") ? "长边 3840" : k + "×") + "）");
    }

    private int scaleK() {
        if (scale.startsWith("2")) return 2;
        if (scale.startsWith("8")) return 8;
        if (scale.startsWith("4K")) return 4;
        return 4;
    }

    private void pickEngine() {
        new AlertDialog.Builder(a).setTitle("超分引擎")
                .setItems(new String[]{"waifu2x · cunet（动漫/插画）", "Real-ESRGAN（M2.5 接入）"}, (d, w) -> {
                    if (w == 1) { Ui.toast(a, "Real-ESRGAN 将在 M2.5 接入"); return; }
                    engine = "waifu2x · cunet";
                    engineVal.setText(engine);
                }).show();
    }

    private void pickScale() {
        String[] items = {"2×", "4×", "8×", "长边 → 4K"};
        new AlertDialog.Builder(a).setTitle("放大倍率").setItems(items, (d, w) -> {
            scale = items[w];
            scaleVal.setText(scale);
            updateOut();
        }).show();
    }

    private void pickFormat() {
        String[] items = {"PNG", "JPG"};
        new AlertDialog.Builder(a).setTitle("输出格式").setItems(items, (d, w) -> {
            format = items[w];
            fmtVal.setText(format);
        }).show();
    }

    private void pickDenoise() {
        String[] items = {"T0（不降噪）", "T1（轻度）", "T2（中等）", "T3（强）"};
        new AlertDialog.Builder(a).setTitle("降噪等级").setItems(items, (d, w) -> {
            denoise = w;
            denoiseVal.setText("T" + denoise + "（" + (w == 0 ? "不降噪" : w == 1 ? "轻度" : w == 2 ? "中等" : "强") + "）");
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
        if (running) { Ui.toast(a, "正在处理，请稍候"); return; }
        if (uri == null) { Ui.toast(a, "请先选择图片"); return; }

        try {
            Class.forName("com.onrife.go.SrNative");
        } catch (Throwable t) {
            statusText.setTextColor(Ui.ERR);
            statusText.setText("原生库加载失败：" + t);
            new AlertDialog.Builder(a).setTitle("原生库加载失败")
                    .setMessage("libonrife_sr.so 无法加载：\n" + t + "\n\n请把这个提示截图发我。")
                    .setPositiveButton("知道了", null).show();
            return;
        }

        final int passes = passesFor(scale);
        final int maxInput = Math.max(256, 4096 >> passes);
        final boolean vulkan = gpu.startsWith("Vulkan");
        final boolean fullCpu = gpu.startsWith("CPU 全核");
        final boolean to4k = scale.contains("4K");

        Bitmap src;
        try {
            src = decodeCapped(uri, maxInput);
        } catch (Throwable t) {
            Ui.toast(a, "解码失败：" + t.getMessage());
            return;
        }
        if (src == null) { Ui.toast(a, "无法解码这张图片"); return; }

        final int sw = src.getWidth(), sh = src.getHeight();
        final int[] px = new int[sw * sh];
        src.getPixels(px, 0, sw, 0, 0, sw, sh);
        final String baseName = stripExt(name);
        final String fmt = format;
        final int noise = denoise;

        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        final TextView msg = Ui.label(a, "准备模型…", 11f, Ui.MUTED, false);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, Ui.dp(a, 12), pad, 0);
        box.addView(msg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 6));
        blp.topMargin = Ui.dp(a, 12);
        box.addView(bar, blp);
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("正在超分")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("隐藏", null)
                .create();

        running = true;
        start.setEnabled(false);
        dlg.show();

        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            Bitmap result = null;
            String err = null;
            try {
                SrNative.setLogPath(new java.io.File(a.getFilesDir(), "run.log").getAbsolutePath());
                appendRunLog("\n== run " + new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date())
                        + " | src=" + sw + "x" + sh + " | noise=T" + noise + " | passes=" + passes
                        + " | gpu=" + (vulkan ? "vk" : "cpu") + " ==");
                String[] paths = ModelStore.ensure(a, noise);
                int threads = vulkan ? 2 : (fullCpu ? Math.max(2, Runtime.getRuntime().availableProcessors()) : 1);
                String st = SrNative.init(paths[0], paths[1], vulkan ? 0 : -1, threads);
                if (st == null || !st.startsWith("OK"))
                    throw new IllegalStateException("模型加载失败：" + st);

                int w = sw, h = sh;
                int[] cur = px;
                for (int p = 0; p < passes; p++) {
                    appendRunLog("pass " + (p + 1) + "/" + passes + " start " + w + "x" + h
                            + " heap=" + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576 + "MB"
                            + " native=" + android.os.Debug.getNativeHeapAllocatedSize() / 1048576 + "MB");
                    final int pass = p;
                    byte[] rgba = SrNative.upscale(cur, w, h, 256, pct -> {
                        final int overall = (int) ((pass * 100 + pct) / (double) passes);
                        a.runOnUiThread(() -> { bar.setProgress(overall); msg.setText("第 " + (pass + 1) + "/" + passes + " 轮 · " + pct + "%"); });
                    });
                    if (rgba == null) throw new IllegalStateException("推理失败（显存/内存不足）");
                    appendRunLog("pass " + (p + 1) + " done out=" + (w * 2) + "x" + (h * 2)
                            + " native=" + android.os.Debug.getNativeHeapAllocatedSize() / 1048576 + "MB");
                    w *= 2; h *= 2;
                    if (p == passes - 1) {
                        result = bitmapFromRGBA(rgba, w, h);
                    } else {
                        cur = rgbaToArgb(rgba, w, h);
                        rgba = null;
                        System.gc();
                    }
                }
                SrNative.release();

                if (result != null) {
                    int longEdge = Math.max(result.getWidth(), result.getHeight());
                    int target = to4k ? 3840 : 4096;
                    if (longEdge > target) {
                        double f = target / (double) longEdge;
                        result = Bitmap.createScaledBitmap(result,
                                (int) Math.round(result.getWidth() * f),
                                (int) Math.round(result.getHeight() * f), true);
                    }
                }
            } catch (Throwable t) {
                err = t.getMessage();
                SrNative.release();
            }

            final Bitmap out = result;
            final String error = err;
            final long ms = System.currentTimeMillis() - t0;
            a.runOnUiThread(() -> {
                running = false;
                start.setEnabled(true);
                dlg.dismiss();
                if (error != null || out == null) {
                    String errMsg = error == null ? "未知错误" : error;
                    statusText.setText("失败：" + errMsg);
                    statusText.setTextColor(Ui.ERR);
                    String logPath = "";
                    try {
                        java.io.File f = new java.io.File(a.getFilesDir(), "last_error.txt");
                        java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
                        fos.write((errMsg + "\n\n" + android.util.Log.getStackTraceString(new Throwable())).getBytes("UTF-8"));
                        fos.close();
                        logPath = f.getAbsolutePath();
                    } catch (Throwable ignored) { }
                    new AlertDialog.Builder(a).setTitle("超分失败")
                            .setMessage(errMsg + (logPath.length() > 0 ? "\n\n日志：" + logPath : ""))
                            .setPositiveButton("知道了", null).show();
                    return;
                }
                preview.setImageBitmap(out);
                String path = save(out, baseName, fmt);
                String gpuText = vulkan ? (SrNative.isGpu() ? "Vulkan" : "CPU 回退") : "CPU";
                statusText.setTextColor(Ui.MUTED);
                statusText.setText(out.getWidth() + " × " + out.getHeight() + " · " + gpuText + " · "
                        + String.format("%.1f", ms / 1000.0) + "s" + (path != null ? "\n已保存：" + path : "\n保存失败"));
            });
        }).start();
    }

    private void appendRunLog(String s) {
        try {
            java.io.FileOutputStream fos = new java.io.FileOutputStream(new java.io.File(a.getFilesDir(), "run.log"), true);
            fos.write(s.getBytes("UTF-8"));
            fos.flush();
            fos.getFD().sync();
            fos.close();
        } catch (Throwable ignored) { }
    }

    private static int passesFor(String scale) {
        if (scale.startsWith("2")) return 1;
        if (scale.startsWith("8")) return 3;
        return 2;
    }

    private Bitmap decodeCapped(Uri u, int maxLong) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream is = a.getContentResolver().openInputStream(u);
        BitmapFactory.decodeStream(is, null, o);
        is.close();
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > maxLong) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.ARGB_8888;
        is = a.getContentResolver().openInputStream(u);
        Bitmap bmp = BitmapFactory.decodeStream(is, null, d);
        is.close();
        return bmp;
    }

    private static int[] rgbaToArgb(byte[] rgba, int w, int h) {
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int r = rgba[i * 4] & 0xff;
            int g = rgba[i * 4 + 1] & 0xff;
            int b = rgba[i * 4 + 2] & 0xff;
            out[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static Bitmap bitmapFromRGBA(byte[] rgba, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rgba));
        return bmp;
    }

    private String save(Bitmap bmp, String baseName, String fmt) {
        boolean png = !"JPG".equals(fmt);
        String ext = png ? ".png" : ".jpg";
        String fileName = baseName + "_ONRIFE_4x" + ext;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
                v.put(MediaStore.Images.Media.MIME_TYPE, png ? "image/png" : "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ONRIFE");
                Uri out = a.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (out == null) return null;
                OutputStream os = a.getContentResolver().openOutputStream(out);
                bmp.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 95, os);
                os.close();
                return "Pictures/ONRIFE/" + fileName;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "ONRIFE");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, fileName);
                FileOutputStream fos = new FileOutputStream(f);
                bmp.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 95, fos);
                fos.close();
                return f.getAbsolutePath();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    static String displayName(Context c, Uri uri) {
        String name = "未知文件";
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null && cur.moveToFirst()) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = cur.getString(idx);
            }
        } catch (Throwable ignored) { }
        finally { if (cur != null) cur.close(); }
        return name;
    }
}
