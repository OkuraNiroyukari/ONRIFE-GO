package com.onrife.go;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class VideoInterpTask {
    public interface Listener {
        void onProgress(int pct, String stage);
        void onDone(String path, int width, int height, int fps, long ms);
        void onError(String msg);
    }

    private static final int SEG_SRC_FRAMES = 300;

    private int runGpu = -1;
    private int runThreads = 2;
    public void setGpu(int gpu) { runGpu = gpu; }

    private byte[] prevSig;
    private static final double SCENE_CUT_DIFF = 28.0;

    private volatile boolean cancelled;
    private final List<MediaCodec> codecs = new ArrayList<>();

    public void cancel() { cancelled = true; }

    private void closeAll() {
        for (MediaCodec c : codecs) {
            try { c.stop(); } catch (Throwable ignored) { }
            try { c.release(); } catch (Throwable ignored) { }
        }
        codecs.clear();
    }

    private static class Seg {
        MediaCodec enc;
        MediaMuxer mux;
        File file;
        int track = -1;
        boolean started = false;
        long srcFrames = 0;
        MediaFormat format;
    }

    public void start(final Context ctx, final Uri uri, final int factor, final int threads, final Listener l) {
        start(ctx, uri, factor, threads, false, l);
    }

    public void start(final Context ctx, final Uri uri, final int factor, final int threads,
                      final boolean keepSegments, final Listener l) {
        android.os.PowerManager.WakeLock wl = null;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ONRIFE:interp");
            wl.acquire(6 * 60 * 60 * 1000L);
        } catch (Throwable ignored) { }
        final android.os.PowerManager.WakeLock wakeLock = wl;

        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            MediaExtractor ex = new MediaExtractor();
            MediaMuxer outMux = null;
            ParcelFileDescriptor outPfd = null;
            File outFile = null;
            Uri outUri = null;
            final List<File> segFiles = new ArrayList<>();
            try {
                ex.setDataSource(ctx, uri, null);
                int vTrack = -1, aTrack = -1;
                MediaFormat vFmt = null, aFmt = null;
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat f = ex.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime == null) continue;
                    if (mime.startsWith("video/") && vTrack < 0) { vTrack = i; vFmt = f; }
                    if (mime.startsWith("audio/") && aTrack < 0) { aTrack = i; aFmt = f; }
                }
                if (vTrack < 0 || vFmt == null) throw new Exception("找不到视频轨道");
                ex.selectTrack(vTrack);

                int srcW = vFmt.getInteger(MediaFormat.KEY_WIDTH);
                int srcH = vFmt.getInteger(MediaFormat.KEY_HEIGHT);
                int rotation = 0;
                double fps = 30;
                long durationUs = vFmt.containsKey(MediaFormat.KEY_DURATION) ? vFmt.getLong(MediaFormat.KEY_DURATION) : 0;
                MediaMetadataRetriever mr = new MediaMetadataRetriever();
                try {
                    if ("file".equals(uri.getScheme()) && uri.getPath() != null) mr.setDataSource(uri.getPath());
                    else mr.setDataSource(ctx, uri);
                    String r = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                    if (r != null) rotation = Integer.parseInt(r);
                    String cf = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                    if (cf != null) fps = Double.parseDouble(cf);
                    if (durationUs <= 0) {
                        String dm = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                        if (dm != null) durationUs = Long.parseLong(dm) * 1000L;
                    }
                } catch (Throwable ignored) { }
                finally { try { mr.release(); } catch (Throwable ignored) { } }
                if (fps <= 0) fps = 30;

                int outW = srcW, outH = srcH;
                if (rotation == 90 || rotation == 270) { int t2 = outW; outW = outH; outH = t2; }
                outW &= ~1; outH &= ~1;
                final int fOutW = outW, fOutH = outH;
                final int outFps = (int) Math.round(fps * factor);

                l.onProgress(1, "准备编码器 " + outW + "×" + outH + " @ " + outFps + "fps");

                String name = "ONRIFE_ITP_" + System.currentTimeMillis() + "_" + outFps + "fps.mp4";
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ONRIFE");
                    outUri = ctx.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (outUri == null) throw new Exception("无法创建输出文件");
                    outPfd = ctx.getContentResolver().openFileDescriptor(outUri, "rw");
                } else {
                    File dir = new File(ctx.getExternalFilesDir(null), "ONRIFE");
                    if (!dir.exists()) dir.mkdirs();
                    outFile = new File(dir, name);
                }

                MediaCodec dec = MediaCodec.createDecoderByType(vFmt.getString(MediaFormat.KEY_MIME));
                codecs.add(dec);
                dec.configure(vFmt, null, null, 0);
                dec.start();

                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                boolean inputDone = false, outputDone = false;
                long totalFrames = durationUs > 0 ? Math.max(1, (long) (durationUs / 1e6 * fps)) : 0;
                long lastPct = -1;
                int[] prevPx = null;
                byte[] prevRgb = null;
                int curW = 0, curH = 0;
                int[] curPx = null;
                long frameIndex = 0;
                long[] outFrame = {0};
                long firstPtsUs = -1, prevPtsUs = -1, lastPtsUs = -1;
                int segIdx = 0;

                android.content.SharedPreferences sp = ctx.getSharedPreferences("onrife_itp", 0);
                long resumeFrames = 0;
                if (sp.getString("uri", "").equals(uri.toString()) && sp.getInt("factor", 0) == factor) {
                    String[] saved = sp.getString("segs", "").split("\\|");
                    for (String p : saved) {
                        if (p != null && p.length() > 3) {
                            File sf = new File(p);
                            if (sf.exists() && sf.length() > 1024) segFiles.add(sf);
                        }
                    }
                    if (!segFiles.isEmpty()) {
                        resumeFrames = sp.getLong("frames", 0);
                        segIdx = segFiles.size();
                        outFrame[0] = resumeFrames * factor;
                    }
                }
                android.util.Log.i("ONRIFE-ITP", "resume frames=" + resumeFrames + " segs=" + segFiles.size());
                Seg seg = openSeg(ctx, segIdx, outW, outH, outFps, segFiles);

                while (!outputDone && !cancelled) {
                    if (!inputDone) {
                        int inIdx = dec.dequeueInputBuffer(10000);
                        if (inIdx >= 0) {
                            ByteBuffer buf = dec.getInputBuffer(inIdx);
                            int size = ex.readSampleData(buf, 0);
                            if (size < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                dec.queueInputBuffer(inIdx, 0, size, ex.getSampleTime(), 0);
                                ex.advance();
                            }
                        }
                    }

                    int outIdx = dec.dequeueOutputBuffer(info, 10000);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
                    if (outIdx < 0) continue;

                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;

                    if (info.size > 0) {
                        Image img = dec.getOutputImage(outIdx);
                        if (img != null) {
                            int w = img.getWidth(), h = img.getHeight();
                            if (curPx == null || curW != w || curH != h) {
                                curPx = new int[w * h];
                                curW = w; curH = h;
                            }
                            yuvToArgb(img, curPx, w, h);
                            byte[] curRgb = argbToRgb(curPx, w, h);

                            long rawPts = info.presentationTimeUs;
                            if (firstPtsUs < 0) firstPtsUs = rawPts;
                            long curPts = Math.max(0, rawPts - firstPtsUs);
                            if (prevPx != null && frameIndex >= resumeFrames) {
                                encode(seg, prevPx, curW, curH, rotation, outW, outH, outFps, outFrame, info,
                                        prevPtsUs >= 0 ? prevPtsUs : curPts);
                                boolean cut = isSceneCut(curPx, curW, curH);
                                if (cut) android.util.Log.i("ONRIFE-ITP", "scene cut at frame " + frameIndex);
                                for (int k = 1; k < factor && !cancelled && !cut && frameIndex >= resumeFrames; k++) {
                                    byte[] mid = RifeNative.interp(prevRgb, curRgb, curW, curH, (float) k / factor);
                                    if (mid == null) throw new Exception("补帧失败（RIFE 返回空）");
                                    long midPts = prevPtsUs + (curPts - prevPtsUs) * k / factor;
                                    encode(seg, rgbToArgb(mid, curW, curH), curW, curH, rotation, outW, outH, outFps, outFrame, info, midPts);
                                }
                                seg.srcFrames++;
                            }
                            prevPx = curPx;
                            prevRgb = curRgb;
                            prevPtsUs = curPts;
                            lastPtsUs = curPts;
                            frameIndex++;
                            if (frameIndex % 300 == 0 && !cancelled) RifeNative.reinit(runGpu, runThreads);
                            if (totalFrames > 0) {
                                long pct = 3 + frameIndex * 85 / totalFrames;
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    l.onProgress((int) pct, "第 " + frameIndex + "/" + totalFrames + " 帧 · 补帧 ×" + factor);
                                }
                            }
                            if (seg.srcFrames >= SEG_SRC_FRAMES) {
                                finishSeg(seg, info);
                                StringBuilder sb = new StringBuilder();
                                for (File sf2 : segFiles) { if (sb.length() > 0) sb.append("|"); sb.append(sf2.getAbsolutePath()); }
                                sp.edit().putString("uri", uri.toString()).putInt("factor", factor)
                                        .putLong("frames", frameIndex).putString("segs", sb.toString()).apply();
                                l.onProgress((int) Math.min(90, 3 + frameIndex * 85 / Math.max(1, totalFrames)),
                                        "第 " + (segIdx + 1) + " 段完成");
                                seg = openSeg(ctx, ++segIdx, outW, outH, outFps, segFiles);
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false);
                    } else {
                        dec.releaseOutputBuffer(outIdx, false);
                    }
                }

                if (prevPx != null && !cancelled) {
                    encode(seg, prevPx, curW, curH, rotation, outW, outH, outFps, outFrame, info, lastPtsUs);
                    seg.srcFrames++;
                }
                finishSeg(seg, info);
                ex.release();
                closeAll();

                if (cancelled) throw new Exception("已取消");
                if (frameIndex == 0) throw new Exception("没有解码到任何视频帧");
                if (segFiles.isEmpty()) throw new Exception("没有生成任何片段");

                l.onProgress(91, "合并 " + segFiles.size() + " 段");
                if (outPfd == null && outFile != null) {
                    outPfd = ParcelFileDescriptor.open(outFile,
                            ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
                }
                outMux = new MediaMuxer(outPfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                mergeSegments(ctx, segFiles, outMux, uri, aTrack, aFmt, fOutW, fOutH, outFps, keepSegments);

                l.onProgress(98, "封装中");
                outMux.stop();
                outMux.release();
                outMux = null;
                try { if (outPfd != null) outPfd.close(); } catch (Throwable ignored) { }
                for (File f : segFiles) f.delete();
                sp.edit().clear().apply();
                try { if (wakeLock != null) wakeLock.release(); } catch (Throwable ignored) { }

                String path = outUri != null ? "Movies/ONRIFE/" + name : outFile.getAbsolutePath();
                l.onDone(path, outW, outH, outFps, System.currentTimeMillis() - t0);
            } catch (Throwable t) {
                try { if (outMux != null) { outMux.stop(); outMux.release(); } } catch (Throwable ignored) { }
                try { ex.release(); } catch (Throwable ignored) { }
                try { if (outPfd != null) outPfd.close(); } catch (Throwable ignored) { }
                if (outUri != null) { try { ctx.getContentResolver().delete(outUri, null, null); } catch (Throwable ignored) { } }
                if (outFile != null) { try { outFile.delete(); } catch (Throwable ignored) { } }
                for (File f : segFiles) f.delete();
                closeAll();
                try { if (wakeLock != null) wakeLock.release(); } catch (Throwable ignored) { }
                l.onError(t.getMessage() == null ? t.toString() : t.getMessage());
            }
        }).start();
    }

    private boolean isSceneCut(int[] px, int w, int h) {
        final int SW = 32, SH = 18;
        byte[] sig = new byte[SW * SH];
        for (int sy = 0; sy < SH; sy++) {
            int y0 = sy * h / SH, y1 = Math.max(y0 + 1, (sy + 1) * h / SH);
            for (int sx = 0; sx < SW; sx++) {
                int x0 = sx * w / SW, x1 = Math.max(x0 + 1, (sx + 1) * w / SW);
                long sum = 0; int n = 0;
                for (int y = y0; y < y1; y += 2) {
                    for (int x = x0; x < x1; x += 2) {
                        int c = px[y * w + x];
                        int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
                        sum += (r * 30 + g * 59 + b * 11) / 100;
                        n++;
                    }
                }
                sig[sy * SW + sx] = (byte) (n > 0 ? sum / n : 0);
            }
        }
        boolean cut = false;
        if (prevSig != null) {
            double diff = 0;
            for (int i = 0; i < sig.length; i++) diff += Math.abs((sig[i] & 0xff) - (prevSig[i] & 0xff));
            diff /= sig.length;
            cut = diff >= SCENE_CUT_DIFF;
        }
        prevSig = sig;
        return cut;
    }

    private Seg openSeg(Context ctx, int idx, int outW, int outH, int outFps, List<File> segFiles) throws Exception {
        Seg s = new Seg();
        File f = new File(ctx.getCacheDir(), "itp_seg_" + idx + ".mp4");
        if (f.exists()) f.delete();
        s.file = f;
        segFiles.add(f);
        MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
        codecs.add(enc);
        MediaFormat ef = MediaFormat.createVideoFormat("video/avc", outW, outH);
        ef.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        ef.setInteger(MediaFormat.KEY_BIT_RATE, EncoderTuning.bitrate(outW, outH, outFps));
        ef.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
        ef.setInteger(MediaFormat.KEY_FRAME_RATE, outFps);
        ef.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        s.enc = enc;
        s.mux = new MediaMuxer(f.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        android.util.Log.i("ONRIFE-ITP", "open seg " + idx);
        return s;
    }

    private void encode(Seg seg, int[] px, int w, int h, int rotation,
                        int outW, int outH, int outFps, long[] outFrame, MediaCodec.BufferInfo info, long ptsUs) throws Exception {
        if (cancelled) return;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
        if (rotation != 0) {
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(rotation);
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
        }
        if (bmp.getWidth() != outW || bmp.getHeight() != outH) {
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, outW, outH, true);
            if (scaled != bmp) { bmp.recycle(); bmp = scaled; }
        }
        int inI = -1;
        long guard = System.currentTimeMillis();
        while (inI < 0 && !cancelled && System.currentTimeMillis() - guard < 5000) {
            inI = seg.enc.dequeueInputBuffer(10000);
        }
        if (inI < 0) throw new Exception("编码器输入超时");
        Image ei = seg.enc.getInputImage(inI);
        if (ei == null) throw new Exception("编码器不接受 YUV 输入");
        argbToYuv(bmp, ei);
        long pts = ptsUs >= 0 ? ptsUs : (long) (outFrame[0] * 1_000_000.0 / outFps);
        seg.enc.queueInputBuffer(inI, 0, ei.getWidth() * ei.getHeight() * 3 / 2, pts, 0);
        bmp.recycle();
        outFrame[0]++;
        drain(seg, info);
    }

    private void drain(Seg seg, MediaCodec.BufferInfo info) {
        while (true) {
            int eo = seg.enc.dequeueOutputBuffer(info, 0);
            if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) return;
            if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!seg.started) {
                    seg.format = seg.enc.getOutputFormat();
                    seg.track = seg.mux.addTrack(seg.format);
                    seg.mux.start();
                    seg.started = true;
                }
                continue;
            }
            if (eo >= 0) {
                ByteBuffer eb = seg.enc.getOutputBuffer(eo);
                if (eb != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && seg.started) {
                    eb.position(info.offset);
                    eb.limit(info.offset + info.size);
                    seg.mux.writeSampleData(seg.track, eb, info);
                }
                seg.enc.releaseOutputBuffer(eo, false);
            }
        }
    }

    private void finishSeg(Seg seg, MediaCodec.BufferInfo info) {
        try {
            int inI = seg.enc.dequeueInputBuffer(300000);
            if (inI >= 0) seg.enc.queueInputBuffer(inI, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            long guard = System.currentTimeMillis();
            while (System.currentTimeMillis() - guard < 15000) {
                int eo = seg.enc.dequeueOutputBuffer(info, 10000);
                if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!seg.started) {
                        seg.format = seg.enc.getOutputFormat();
                        seg.track = seg.mux.addTrack(seg.format);
                        seg.mux.start();
                        seg.started = true;
                    }
                    continue;
                }
                if (eo >= 0) {
                    ByteBuffer eb = seg.enc.getOutputBuffer(eo);
                    if (eb != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && seg.started) {
                        eb.position(info.offset);
                        eb.limit(info.offset + info.size);
                        seg.mux.writeSampleData(seg.track, eb, info);
                    }
                    seg.enc.releaseOutputBuffer(eo, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { seg.enc.stop(); } catch (Throwable ignored) { }
            try { seg.enc.release(); } catch (Throwable ignored) { }
            try { if (seg.started) seg.mux.stop(); } catch (Throwable ignored) { }
            try { seg.mux.release(); } catch (Throwable ignored) { }
            codecs.remove(seg.enc);
            android.util.Log.i("ONRIFE-ITP", "close seg frames=" + seg.srcFrames + " size=" + seg.file.length());
        }
    }

    private void mergeSegments(Context ctx, List<File> segs, MediaMuxer out, Uri srcUri, int aTrack,
                               MediaFormat aFmt, int outW, int outH, int outFps, boolean keepSegments) throws Exception {
        MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
        codecs.add(enc);
        MediaFormat ef = MediaFormat.createVideoFormat("video/avc", outW, outH);
        ef.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        ef.setInteger(MediaFormat.KEY_BIT_RATE, EncoderTuning.bitrate(outW, outH, outFps));
        ef.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
        ef.setInteger(MediaFormat.KEY_FRAME_RATE, outFps);
        ef.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();

        int vTrack = -1;
        boolean started = false;
        int audioIdx = aTrack >= 0 && aFmt != null ? out.addTrack(aFmt) : -1;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long outFrame = 0;

        for (File f : segs) {
            MediaExtractor ex = new MediaExtractor();
            ex.setDataSource(f.getAbsolutePath());
            int vt = -1;
            MediaFormat vf = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat fmt = ex.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { vt = i; vf = fmt; break; }
            }
            if (vt < 0) { ex.release(); continue; }
            MediaCodec dec = MediaCodec.createDecoderByType(vf.getString(MediaFormat.KEY_MIME));
            codecs.add(dec);
            dec.configure(vf, null, null, 0);
            dec.start();
            ex.selectTrack(vt);

            boolean inDone = false, outDone = false;
            while (!outDone && !cancelled) {
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer buf = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(buf, 0);
                        if (n < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
                if (oi < 0) continue;
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                if (info.size > 0) {
                    final long vpts = info.presentationTimeUs;
                    Image im = dec.getOutputImage(oi);
                    if (im != null) {
                        int inI = -1;
                        long guard = System.currentTimeMillis();
                        while (inI < 0 && System.currentTimeMillis() - guard < 5000) inI = enc.dequeueInputBuffer(10000);
                        if (inI >= 0) {
                            Image oi2 = enc.getInputImage(inI);
                            if (oi2 != null) {
                                copyYuv(im, oi2);
                                enc.queueInputBuffer(inI, 0, oi2.getWidth() * oi2.getHeight() * 3 / 2, vpts, 0);
                                outFrame++;
                            } else {
                                enc.queueInputBuffer(inI, 0, 0, 0, 0);
                            }
                            while (true) {
                                int eo = enc.dequeueOutputBuffer(info, 0);
                                if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                                if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                    if (!started) {
                                        vTrack = out.addTrack(enc.getOutputFormat());
                                        out.start();
                                        started = true;
                                        if (audioIdx >= 0) copyAudio(ctx, srcUri, aTrack, out, audioIdx);
                                    }
                                    continue;
                                }
                                if (eo >= 0) {
                                    ByteBuffer eb = enc.getOutputBuffer(eo);
                                    if (eb != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && started) {
                                        eb.position(info.offset);
                                        eb.limit(info.offset + info.size);
                                        out.writeSampleData(vTrack, eb, info);
                                    }
                                    enc.releaseOutputBuffer(eo, false);
                                }
                            }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false);
                } else {
                    dec.releaseOutputBuffer(oi, false);
                }
            }
            try { dec.stop(); } catch (Throwable ignored) { }
            try { dec.release(); } catch (Throwable ignored) { }
            codecs.remove(dec);
            ex.release();
        }

        int inI = enc.dequeueInputBuffer(300000);
        if (inI >= 0) enc.queueInputBuffer(inI, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        long guard = System.currentTimeMillis();
        while (System.currentTimeMillis() - guard < 30000) {
            int eo = enc.dequeueOutputBuffer(info, 10000);
            if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
            if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!started) {
                    vTrack = out.addTrack(enc.getOutputFormat());
                    out.start();
                    started = true;
                    if (audioIdx >= 0) copyAudio(ctx, srcUri, aTrack, out, audioIdx);
                }
                continue;
            }
            if (eo >= 0) {
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                ByteBuffer eb = enc.getOutputBuffer(eo);
                if (eb != null && info.size > 0 && started) {
                    eb.position(info.offset);
                    eb.limit(info.offset + info.size);
                    out.writeSampleData(vTrack, eb, info);
                }
                enc.releaseOutputBuffer(eo, false);
                if (eos) break;
            }
        }
        try { enc.stop(); } catch (Throwable ignored) { }
        try { enc.release(); } catch (Throwable ignored) { }
        codecs.remove(enc);
    }

    private static void copyYuv(Image src, Image dst) {
        Image.Plane[] sp = src.getPlanes(), dp = dst.getPlanes();
        for (int p = 0; p < 3; p++) {
            ByteBuffer sb = sp[p].getBuffer(), db = dp[p].getBuffer();
            int sRow = sp[p].getRowStride(), dRow = dp[p].getRowStride();
            int sPix = sp[p].getPixelStride(), dPix = dp[p].getPixelStride();
            int w = Math.min(sp[p].getBuffer().capacity() / Math.max(1, sRow), dp[p].getBuffer().capacity() / Math.max(1, dRow));
            int rows = Math.min(sp[p].getBuffer().capacity() / Math.max(1, sRow), dp[p].getBuffer().capacity() / Math.max(1, dRow));
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < w; x++) {
                    int si = y * sRow + x * sPix;
                    int di = y * dRow + x * dPix;
                    if (si < sb.capacity() && di < db.capacity()) db.put(di, sb.get(si));
                }
            }
        }
    }

    private static void copyAudio(Context ctx, Uri uri, int aTrack, MediaMuxer mux, int muxTrack) {
        try {
            MediaExtractor ae = new MediaExtractor();
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) ae.setDataSource(uri.getPath());
            else ae.setDataSource(ctx, uri, null);
            ae.selectTrack(aTrack);
            ByteBuffer buf = ByteBuffer.allocateDirect(256 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                int n = ae.readSampleData(buf, 0);
                if (n < 0) break;
                bi.offset = 0; bi.size = n;
                bi.presentationTimeUs = ae.getSampleTime();
                bi.flags = 0;
                mux.writeSampleData(muxTrack, buf, bi);
                ae.advance();
            }
            ae.release();
        } catch (Throwable ignored) { }
    }

    private static void yuvToArgb(Image img, int[] out, int w, int h) {
        Image.Plane[] ps = img.getPlanes();
        ByteBuffer yb = ps[0].getBuffer();
        ByteBuffer ub = ps[1].getBuffer();
        ByteBuffer vb = ps[2].getBuffer();
        int yRow = ps[0].getRowStride(), uRow = ps[1].getRowStride(), vRow = ps[2].getRowStride();
        int uPix = ps[1].getPixelStride(), vPix = ps[2].getPixelStride();
        for (int y = 0; y < h; y++) {
            int yOff = y * yRow, uvOff = (y / 2) * uRow, row = y * w;
            for (int x = 0; x < w; x++) {
                int Y = yb.get(yOff + x) & 0xff;
                int U = (ub.get(uvOff + (x / 2) * uPix) & 0xff) - 128;
                int V = (vb.get(uvOff + (x / 2) * vPix) & 0xff) - 128;
                int r = clamp(Y + (int) (1.402f * V));
                int g = clamp(Y - (int) (0.344136f * U + 0.714136f * V));
                int b = clamp(Y + (int) (1.772f * U));
                out[row + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void argbToYuv(Bitmap bmp, Image img) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        Image.Plane[] ps = img.getPlanes();
        ByteBuffer yb = ps[0].getBuffer(), ub = ps[1].getBuffer(), vb = ps[2].getBuffer();
        int yRow = ps[0].getRowStride(), uRow = ps[1].getRowStride(), vRow = ps[2].getRowStride();
        int uPix = ps[1].getPixelStride(), vPix = ps[2].getPixelStride();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
                int Y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yb.put(y * yRow + x, (byte) clamp255(Y));
                if ((y & 1) == 0 && (x & 1) == 0) {
                    int U = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int V = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    ub.put((y / 2) * uRow + (x / 2) * uPix, (byte) clamp255(U));
                    vb.put((y / 2) * vRow + (x / 2) * vPix, (byte) clamp255(V));
                }
            }
        }
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
    private static int clamp255(int v) { return clamp(v); }

    private static byte[] argbToRgb(int[] px, int w, int h) {
        byte[] out = new byte[w * h * 3];
        for (int i = 0; i < px.length; i++) {
            out[i * 3] = (byte) ((px[i] >> 16) & 0xff);
            out[i * 3 + 1] = (byte) ((px[i] >> 8) & 0xff);
            out[i * 3 + 2] = (byte) (px[i] & 0xff);
        }
        return out;
    }

    private static int[] rgbToArgb(byte[] rgb, int w, int h) {
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            out[i] = 0xFF000000 | ((rgb[i * 3] & 0xff) << 16) | ((rgb[i * 3 + 1] & 0xff) << 8) | (rgb[i * 3 + 2] & 0xff);
        }
        return out;
    }
}
