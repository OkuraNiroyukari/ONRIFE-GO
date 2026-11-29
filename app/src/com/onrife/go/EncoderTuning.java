package com.onrife.go;

public final class EncoderTuning {
    private EncoderTuning() { }

    private static final double BPP = 0.11;

    public static int bitrate(int w, int h, int fps) {
        if (fps <= 0) fps = 30;
        double bits = (double) w * h * fps * BPP;
        int v = (int) (bits / 1000) * 1000;
        int min = 4_000_000;
        int max = 60_000_000;
        if (v < min) v = min;
        if (v > max) v = max;
        return v;
    }
}
