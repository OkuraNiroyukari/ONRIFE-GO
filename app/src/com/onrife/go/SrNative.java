package com.onrife.go;

public final class SrNative {
    static {
        System.loadLibrary("onrife_sr");
    }

    public interface Progress {
        void onProgress(int pct);
    }

    private SrNative() { }

    public static native String probe();

    public static native void setLogPath(String path);

    public static native String smoke();

    public static native String init(String paramPath, String modelPath, int gpu, int threads);

    public static native boolean isGpu();

    public static native byte[] upscale(int[] argb, int w, int h, int tile, Progress cb);

    public static native void release();
}
