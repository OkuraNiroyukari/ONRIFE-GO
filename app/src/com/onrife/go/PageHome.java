package com.onrife.go;

import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class PageHome {
    public final View view;
    private final MainActivity a;
    private final LinearLayout recentRow;
    private final java.util.Set<String> hidden = new java.util.HashSet<>();

    private static class Item {
        Uri uri;
        String name;
        boolean video;
        long date;
    }

    public PageHome(MainActivity a) {
        this.a = a;
        LinearLayout root = Ui.page(a);

        TextView title = Ui.label(a, "欢迎使用 ONRIFE-GO", 30f, Ui.TEXT, true);
        title.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 22));
        root.addView(title);

        root.addView(Ui.label(a, "最近任务", 24f, Ui.TEXT, true));

        recentRow = new LinearLayout(a);
        recentRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 152));
        rlp.topMargin = Ui.dp(a, 12);
        recentRow.setLayoutParams(rlp);
        root.addView(recentRow);

        TextView go = Ui.label(a, "开始今天的任务吧！", 22f, Ui.TEXT, true);
        go.setPadding(0, Ui.dp(a, 34), 0, Ui.dp(a, 10));
        root.addView(go);

        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(link(a, "视频超分", 2));
        actions.addView(link(a, "视频补帧", 3));
        actions.addView(link(a, "图片超分", 1));
        root.addView(actions);

        view = Ui.scroll(a, root);
        loadHidden();
        refresh();
    }

    private void loadHidden() {
        try {
            String s = a.getSharedPreferences("onrife", 0).getString("hidden_tasks", "");
            hidden.clear();
            for (String x : s.split("\\n")) if (!x.isEmpty()) hidden.add(x);
        } catch (Throwable ignored) { }
    }

    private void saveHidden() {
        try {
            StringBuilder sb = new StringBuilder();
            for (String x : hidden) sb.append(x).append("\n");
            a.getSharedPreferences("onrife", 0).edit().putString("hidden_tasks", sb.toString()).apply();
        } catch (Throwable ignored) { }
    }

    public void refresh() {
        recentRow.removeAllViews();
        List<Item> items = query(4);
        if (items.isEmpty()) {
            TextView empty = Ui.label(a, "最近没有执行过的任务", 13f, Ui.MUTED, false);
            recentRow.addView(empty);
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                        Ui.dp(a, 16), ViewGroup.LayoutParams.WRAP_CONTENT);
                recentRow.addView(new View(a), gap);
            }
            recentRow.addView(tile(items.get(i)));
        }
    }

    private List<Item> query(int limit) {
        List<Item> out = new ArrayList<>();
        collect(out, MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DATE_ADDED, true);
        collect(out, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED, false);
        out.sort((x, y) -> Long.compare(y.date, x.date));
        if (out.size() > limit) out = new ArrayList<>(out.subList(0, limit));
        return out;
    }

    private void collect(List<Item> out, Uri base, String idCol, String nameCol, String dateCol, boolean video) {
        Cursor c = null;
        try {
            c = a.getContentResolver().query(base,
                    new String[]{idCol, nameCol, dateCol},
                    nameCol + " LIKE ?", new String[]{"ONRIFE%"}, dateCol + " DESC");
            if (c == null) return;
            while (c.moveToNext() && out.size() < 8) {
                Item it = new Item();
                it.uri = ContentUris.withAppendedId(base, c.getLong(0));
                it.name = c.getString(1);
                it.date = c.getLong(2);
                it.video = video;
                if (it.name != null && !hidden.contains(it.name)) out.add(it);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private View tile(final Item it) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 118), Ui.dp(a, 152)));

        ImageView thumb = new ImageView(a);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(Ui.round(0xFF111318, 6, a));
        Bitmap bmp = loadThumb(it.uri);
        if (bmp != null) thumb.setImageBitmap(bmp);
        col.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(a, 118), Ui.dp(a, 118)));

        TextView cap = Ui.label(a, it.name, 8.5f, Ui.MUTED, false);
        cap.setMaxLines(2);
        cap.setEllipsize(null);
        cap.setPadding(0, Ui.dp(a, 8), 0, 0);
        col.addView(cap);

        col.setOnClickListener(v -> open(it));
        col.setOnLongClickListener(v -> { confirmDelete(it); return true; });
        return col;
    }

    private View placeholder(String name) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 118), Ui.dp(a, 152)));

        View thumb = new View(a);
        thumb.setBackground(Ui.round(0xFF111318, 6, a));
        col.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(a, 118), Ui.dp(a, 118)));

        TextView cap = Ui.label(a, name, 9f, Ui.MUTED, false);
        cap.setSingleLine(true);
        cap.setPadding(0, Ui.dp(a, 8), 0, 0);
        col.addView(cap);
        return col;
    }

    private Bitmap loadThumb(Uri uri) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                return a.getContentResolver().loadThumbnail(uri, new android.util.Size(256, 256), null);
            }
        } catch (Throwable ignored) { }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            java.io.InputStream is = a.getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(is, null, o);
            if (is != null) is.close();
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void open(Item it) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(it.uri, it.video ? "video/*" : "image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(i);
        } catch (Throwable t) {
            Ui.toast(a, "没有可打开该文件的应用");
        }
    }

    private void confirmDelete(final Item it) {
        new AlertDialog.Builder(a)
                .setTitle("删除任务结果")
                .setMessage(it.name)
                .setNeutralButton("在首页删除", (d, w) -> {
                    hidden.add(it.name);
                    saveHidden();
                    refresh();
                    Ui.toast(a, "已从首页移除（相册文件保留）");
                })
                .setPositiveButton("从相册删除", (d, w) -> {
                    try {
                        a.getContentResolver().delete(it.uri, null, null);
                        Ui.toast(a, "已从相册删除");
                    } catch (Throwable t) {
                        Ui.toast(a, "删除失败：" + t.getMessage());
                    }
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private TextView link(final MainActivity a, String text, final int tab) {
        TextView tv = Ui.label(a, text, 15f, 0xFFFFFFFF, false);
        tv.setGravity(android.view.Gravity.CENTER);
        tv.setBackground(Ui.round(Ui.BLUE, 10, a));
        int px = Ui.dp(a, 20), py = Ui.dp(a, 11);
        tv.setPadding(px, py, px, py);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(a, 12);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v -> a.selectTab(tab));
        return tv;
    }
}
