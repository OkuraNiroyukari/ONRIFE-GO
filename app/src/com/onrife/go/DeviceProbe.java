package com.onrife.go;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.StatFs;
import android.util.DisplayMetrics;

import java.util.ArrayList;
import java.util.List;

public final class DeviceProbe {
    public static class Enc {
        public String mime = "";
        public String codec = "";
        public int maxW;
        public int maxH;
        public double fps4k;
        public double fps1080;
        public boolean supports4k;
        public boolean supports4k120;
        public boolean supports1080p240;
    }

    public boolean vulkanSupported;
    public int vulkanRaw;
    public String vulkanText = "未检测";
    public String glesText = "—";
    public String socText = "—";
    public int cores;
    public long ramBytes;
    public long storageFree;
    public int screenW;
    public int screenH;
    public final List<Enc> encoders = new ArrayList<>();

    private static DeviceProbe cached;

    public static synchronized DeviceProbe get(Context ctx) {
        if (cached == null) {
            cached = new DeviceProbe();
            cached.probe(ctx.getApplicationContext());
        }
        return cached;
    }

    public void refresh(Context ctx) {
        encoders.clear();
        probe(ctx.getApplicationContext());
    }

    private void probe(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        FeatureInfo[] features = pm.getSystemAvailableFeatures();
        if (features != null) {
            for (FeatureInfo fi : features) {
                if (fi.name != null && fi.name.equals(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
                    vulkanSupported = true;
                    vulkanRaw = fi.version;
                }
            }
        }
        if (vulkanSupported) {
            int major = (vulkanRaw >> 22) & 0x7F;
            int minor = (vulkanRaw >> 12) & 0x3FF;
            int patch = vulkanRaw & 0xFFF;
            vulkanText = "支持 · Vulkan " + major + "." + minor + "." + patch;
        } else {
            vulkanText = "不支持（将回退 CPU，极慢）";
        }

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            glesText = am.getDeviceConfigurationInfo().getGlEsVersion();
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            ramBytes = mi.totalMem;
        }
        cores = Runtime.getRuntime().availableProcessors();
        if (Build.VERSION.SDK_INT >= 31) socText = Build.SOC_MODEL;
        else socText = Build.HARDWARE;

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        try {
            StatFs sf = new StatFs(ctx.getFilesDir().getAbsolutePath());
            storageFree = sf.getAvailableBytes();
        } catch (Throwable ignored) { }

        probeEncoders();
    }

    private void probeEncoders() {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!"video/hevc".equals(type) && !"video/avc".equals(type)) continue;
                    MediaCodecInfo.CodecCapabilities caps;
                    try { caps = info.getCapabilitiesForType(type); } catch (Throwable t) { continue; }
                    MediaCodecInfo.VideoCapabilities vc = caps.getVideoCapabilities();
                    if (vc == null) continue;

                    Enc e = new Enc();
                    e.mime = type;
                    e.codec = info.getName();
                    e.maxW = vc.getSupportedWidths().getUpper();
                    e.maxH = vc.getSupportedHeights().getUpper();
                    e.supports4k = vc.isSizeSupported(3840, 2160);
                    try {
                        if (e.supports4k) e.fps4k = vc.getSupportedFrameRatesFor(3840, 2160).getUpper();
                    } catch (Throwable ignored) { }
                    try {
                        if (vc.isSizeSupported(1920, 1080)) e.fps1080 = vc.getSupportedFrameRatesFor(1920, 1080).getUpper();
                    } catch (Throwable ignored) { }
                    e.supports4k120 = e.supports4k && e.fps4k >= 119;
                    e.supports1080p240 = e.fps1080 >= 239;

                    Enc exist = find(type);
                    if (exist == null) encoders.add(e);
                    else if (e.fps4k > exist.fps4k || e.fps1080 > exist.fps1080) {
                        encoders.remove(exist);
                        encoders.add(e);
                    }
                }
            }
        } catch (Throwable ignored) { }
    }

    private Enc find(String mime) {
        for (Enc e : encoders) if (e.mime.equals(mime)) return e;
        return null;
    }

    public Enc hevc() { return find("video/hevc"); }

    public Enc avc() { return find("video/avc"); }

    public String encoderSummary() {
        StringBuilder sb = new StringBuilder();
        for (Enc e : encoders) {
            sb.append(e.mime.equals("video/hevc") ? "HEVC" : "H.264");
            sb.append("  ·  ").append(e.maxW).append("×").append(e.maxH);
            if (e.supports4k) sb.append("  ·  4K 最高 ").append((int) e.fps4k).append(" fps");
            else sb.append("  ·  不支持 4K");
            if (e.fps1080 > 0) sb.append("  ·  1080p 最高 ").append((int) e.fps1080).append(" fps");
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    public boolean canEncode4k240() {
        Enc h = hevc();
        if (h != null && h.supports4k && h.fps4k >= 239) return true;
        Enc a = avc();
        return a != null && a.supports4k && a.fps4k >= 239;
    }

    public boolean canEncode1080p240() {
        Enc h = hevc();
        if (h != null && h.supports1080p240) return true;
        Enc a = avc();
        return a != null && a.supports1080p240;
    }

    public String capabilityLine() {
        String s = "Vulkan " + (vulkanSupported ? "可用" : "不可用");
        s += " · " + cores + " 核 · " + Ui.bytes(ramBytes) + " RAM";
        Enc h = hevc();
        if (h != null && h.supports4k) s += " · 4K 编码上限 " + (int) h.fps4k + "fps";
        return s;
    }
}
