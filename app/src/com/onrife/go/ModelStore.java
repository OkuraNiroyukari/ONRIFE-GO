package com.onrife.go;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;

public final class ModelStore {
    private ModelStore() { }

    private static final long PARAM_SIZE = 7310L;
    private static final String PARAM_MD5 = "8751B7AC6CD90AD442A981C19E37EEC5";
    private static final long BIN_SIZE = 2776400L;
    private static final String[] BIN_MD5 = {
            "5B30AB46C338EB55777099A1BDDEDFAC",
            "D0ED40C587453999B308D7B4AF9E56F5",
            "5F8E0757C46F2F10C4B8B7B0E0991A47",
            "7517DE544ACE54DBD4A70BC824115DA0"
    };

    public static String[] ensure(Context c, int noise) throws Exception {
        if (noise < 0 || noise > 3) noise = 0;
        File dir = new File(c.getFilesDir(), "models");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建模型目录");
        String base = "noise" + noise + "_scale2.0x_model";
        File param = new File(dir, base + ".param");
        File bin = new File(dir, base + ".bin");
        copyExact(c, "models/waifu2x/" + base + ".param", param, PARAM_SIZE, PARAM_MD5);
        copyExact(c, "models/waifu2x/" + base + ".bin", bin, BIN_SIZE, BIN_MD5[noise]);
        return new String[]{param.getAbsolutePath(), bin.getAbsolutePath()};
    }

    private static void copyExact(Context c, String asset, File dst, long expected, String md5) throws Exception {
        if (dst.exists() && dst.length() == expected && md5.equals(md5Of(dst))) return;
        File tmp = new File(dst.getAbsolutePath() + ".tmp");
        if (tmp.exists() && !tmp.delete()) throw new Exception("无法清理临时文件：" + tmp.getName());
        InputStream is = c.getAssets().open(asset);
        FileOutputStream fos = new FileOutputStream(tmp);
        byte[] buf = new byte[131072];
        int n;
        long total = 0;
        while ((n = is.read(buf)) > 0) {
            fos.write(buf, 0, n);
            total += n;
        }
        fos.flush();
        fos.getFD().sync();
        fos.close();
        is.close();
        if (total != expected) {
            tmp.delete();
            throw new Exception("模型写入不完整：" + dst.getName() + " " + total + "/" + expected);
        }
        String got = md5Of(tmp);
        if (!md5.equals(got)) {
            tmp.delete();
            throw new Exception("模型校验失败：" + dst.getName() + " md5=" + got);
        }
        if (dst.exists() && !dst.delete()) throw new Exception("无法替换旧模型：" + dst.getName());
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            throw new Exception("模型改名失败：" + dst.getName());
        }
    }

    private static String md5Of(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[131072];
            int n;
            while ((n = fis.read(buf)) > 0) md.update(buf, 0, n);
            fis.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static final long RIFE_PARAM = 16749L;
    private static final String RIFE_PARAM_MD5 = "83E482198A3A05E9AAA7DF8EEBDF9894";
    private static final long RIFE_BIN = 10614320L;
    private static final String RIFE_BIN_MD5 = "7CCD6811888DD3E84CE3BAEDB6C45BEE";

    public static String ensureRife(Context c) throws Exception {
        File dir = new File(c.getFilesDir(), "rife");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建 RIFE 模型目录");
        copyExact(c, "rife/flownet.param", new File(dir, "flownet.param"), RIFE_PARAM, RIFE_PARAM_MD5);
        copyExact(c, "rife/flownet.bin", new File(dir, "flownet.bin"), RIFE_BIN, RIFE_BIN_MD5);
        return dir.getAbsolutePath();
    }

    public static String ensureRifeModel(Context c, String assetDir) throws Exception {
        File dir = new File(c.getFilesDir(), assetDir);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建模型目录");
        String[] names = c.getAssets().list(assetDir);
        if (names == null || names.length == 0) throw new Exception("模型资源缺失：" + assetDir);
        for (String n : names) {
            File dst = new File(dir, n);
            InputStream is = c.getAssets().open(assetDir + "/" + n);
            File tmp = new File(dst.getAbsolutePath() + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            byte[] buf = new byte[262144];
            int r; long total = 0;
            while ((r = is.read(buf)) > 0) { fos.write(buf, 0, r); total += r; }
            fos.flush(); fos.getFD().sync(); fos.close(); is.close();
            if (dst.exists() && dst.length() == total) { tmp.delete(); continue; }
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) { tmp.delete(); throw new Exception("模型改名失败：" + n); }
        }
        return dir.getAbsolutePath();
    }

    public static void clear(Context c) {
        File dir = new File(c.getFilesDir(), "models");
        if (dir.exists()) {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        }
    }
}
