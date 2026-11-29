package com.onrife.go;

public final class RifeNative {
    static { System.loadLibrary("onrife_sr"); }

    private RifeNative() { }

    public static native String init(String dir, int gpuid, int threads, int profile);

    public static native void setLogPath(String path);

    public static native String reinit(int gpuid, int threads);

    public static native void release();

    public static native byte[] interp(byte[] a0, byte[] a1, int w, int h, float timestep);
}
