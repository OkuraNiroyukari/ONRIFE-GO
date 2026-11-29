package com.onrife.go;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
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
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class VideoSrTask {
    public interface Listener {
        void onProgress(int pct, String stage);
        void onDone(String path, int width, int height, long ms);
        void onError(String msg);
    }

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

    public void start(final Context ctx, final Uri uri, final int passes, final int noise,
                      final int gpu, final int threads, final Listener l) {
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            MediaExtractor ex = new MediaExtractor();
            MediaMuxer mux = null;
            ParcelFileDescriptor outPfd = null;
            File outFile = null;
            Uri outUri = null;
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
                    mr.setDataSource(ctx, uri);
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

                int natW = srcW * (1 << passes);
                int natH = srcH * (1 << passes);
                double shrink = Math.min(1.0, 3840.0 / Math.max(natW, natH));
                int outW = (int) Math.round(natW * shrink);
                int outH = (int) Math.round(natH * shrink);
                if (rotation == 90 || rotation == 270) { int t2 = outW; outW = outH; outH = t2; }
                outW &= ~1; outH &= ~1;

                l.onProgress(1, "准备编码器 " + outW + "×" + outH);

                MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
                codecs.add(enc);
                MediaFormat ef = MediaFormat.createVideoFormat("video/avc", outW, outH);
                ef.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                ef.setInteger(MediaFormat.KEY_BIT_RATE, EncoderTuning.bitrate(outW, outH, (int) Math.round(fps)));
                ef.setInteger(MediaFormat.KEY_BITRATE_MODE, android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
                ef.setInteger(MediaFormat.KEY_FRAME_RATE, (int) Math.round(fps));
                ef.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                enc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                enc.start();

                String name = "ONRIFE_" + System.currentTimeMillis() + "_" + outW + "x" + outH + ".mp4";
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ONRIFE");
                    outUri = ctx.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (outUri == null) throw new Exception("无法创建输出文件");
                    outPfd = ctx.getContentResolver().openFileDescriptor(outUri, "rw");
                    mux = new MediaMuxer(outPfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                } else {
                    File dir = new File(ctx.getExternalFilesDir(null), "ONRIFE");
                    if (!dir.exists()) dir.mkdirs();
                    outFile = new File(dir, name);
                    mux = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                }

                int audioTrackIndex = -1;
                if (aTrack >= 0 && aFmt != null) {
                    audioTrackIndex = mux.addTrack(aFmt);
                }

                MediaCodec dec = MediaCodec.createDecoderByType(vFmt.getString(MediaFormat.KEY_MIME));
                codecs.add(dec);
                dec.configure(vFmt, null, null, 0);
                dec.start();

                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                boolean inputDone = false, outputDone = false;
                boolean muxStarted = false;
                int videoTrackIndex = -1;
                long frameIndex = 0;
                long totalFrames = durationUs > 0 ? Math.max(1, (long) (durationUs / 1e6 * fps)) : 0;
                long lastPct = -1;

                int[] cur = null;
                int curW = 0, curH = 0;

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
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = dec.getOutputFormat();

                        continue;
                    }
                    if (outIdx < 0) continue;

                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }

                    if (info.size > 0) {
                        Image img = dec.getOutputImage(outIdx);
                        if (img != null) {
                            int w = img.getWidth(), h = img.getHeight();
                            if (cur == null || curW != w || curH != h) {
                                cur = new int[w * h];
                                curW = w; curH = h;
                            }
                            yuvToArgb(img, cur, w, h);

                            final long fi = frameIndex;
                            int pw = w, ph = h;
                            Bitmap bmp = null;
                            for (int p = 0; p < passes && !cancelled; p++) {
                                final int pass = p;
                                byte[] rgba = SrNative.upscale(cur, pw, ph, 256, pct -> {
                                    double framePart = (pass + pct / 100.0) / passes;
                                    long total = totalFrames > 0 ? totalFrames : Math.max(1, fi + 1);
                                    int overall = totalFrames > 0
                                            ? (int) (5 + (fi + framePart) * 80.0 / totalFrames)
                                            : 5;
                                    String where = totalFrames > 0 ? ("第 " + (fi + 1) + "/" + totalFrames + " 帧") : ("第 " + (fi + 1) + " 帧");
                                    l.onProgress(overall, where + " · 超分 " + (pass + 1) + "/" + passes);
                                });
                                if (rgba == null) throw new Exception("超分失败（显存/内存不足）");
                                pw *= 2; ph *= 2;
                                if (p == passes - 1) {
                                    bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
                                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba));
                                } else {
                                    cur = rgbaToArgb(rgba, pw, ph);
                                    rgba = null;
                                    System.gc();
                                }
                            }
                            if (bmp != null && rotation != 0) {
                                android.graphics.Matrix m = new android.graphics.Matrix();
                                m.postRotate(rotation);
                                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                            }
                            if (bmp == null) throw new Exception("超分结果为空");
                            if (bmp.getWidth() != outW || bmp.getHeight() != outH) {
                                Bitmap scaled = Bitmap.createScaledBitmap(bmp, outW, outH, true);
                                if (scaled != bmp) { bmp.recycle(); bmp = scaled; }
                            }

                            boolean fed = false;
                            while (!fed && !cancelled) {
                                int inI = enc.dequeueInputBuffer(10000);
                                if (inI < 0) continue;
                                Image ei = enc.getInputImage(inI);
                                if (ei == null) throw new Exception("编码器不接受 YUV 输入");
                                argbToYuv(bmp, ei);
                                long pts = (long) (frameIndex * 1_000_000.0 / fps);
                                enc.queueInputBuffer(inI, 0, ei.getWidth() * ei.getHeight() * 3 / 2, pts, 0);
                                fed = true;
                            }
                            bmp.recycle();
                            frameIndex++;

                            if (totalFrames > 0) {
                                long pct = 5 + frameIndex * 80 / totalFrames;
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    l.onProgress((int) pct, "第 " + frameIndex + "/" + totalFrames + " 帧 · 编码");
                                }
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false);
                    } else {
                        dec.releaseOutputBuffer(outIdx, false);
                    }

                    while (true) {
                        int eo = enc.dequeueOutputBuffer(info, 0);
                        if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                        if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            MediaFormat of = enc.getOutputFormat();
                            videoTrackIndex = mux.addTrack(of);
                            mux.start();
                            muxStarted = true;

                            if (audioTrackIndex >= 0) copyAudio(ctx, uri, ex, aTrack, mux, audioTrackIndex);
                            continue;
                        }
                        if (eo >= 0) {
                            ByteBuffer eb = enc.getOutputBuffer(eo);
                            if (eb != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxStarted) {
                                eb.position(info.offset);
                                eb.limit(info.offset + info.size);
                                mux.writeSampleData(videoTrackIndex, eb, info);
                            }
                            enc.releaseOutputBuffer(eo, false);
                        }
                    }
                }

                int inI = enc.dequeueInputBuffer(200000);
                if (inI >= 0) enc.queueInputBuffer(inI, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                boolean encDone = false;
                long guard = System.currentTimeMillis();
                while (!encDone && !cancelled && System.currentTimeMillis() - guard < 30000) {
                    int eo = enc.dequeueOutputBuffer(info, 10000);
                    if (eo == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                    if (eo == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxStarted) {
                            videoTrackIndex = mux.addTrack(enc.getOutputFormat());
                            mux.start();
                            muxStarted = true;
                            if (audioTrackIndex >= 0) copyAudio(ctx, uri, ex, aTrack, mux, audioTrackIndex);
                        }
                        continue;
                    }
                    if (eo >= 0) {
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true;
                        ByteBuffer eb = enc.getOutputBuffer(eo);
                        if (eb != null && info.size > 0 && muxStarted) {
                            eb.position(info.offset);
                            eb.limit(info.offset + info.size);
                            mux.writeSampleData(videoTrackIndex, eb, info);
                        }
                        enc.releaseOutputBuffer(eo, false);
                    }
                }

                if (cancelled) throw new Exception("已取消");
                if (frameIndex == 0) throw new Exception("没有解码到任何视频帧（轨道/解码器异常）");
                if (!muxStarted) throw new Exception("编码器没有输出（可能尺寸或颜色格式不被支持）");

                l.onProgress(97, "封装中");
                if (muxStarted) mux.stop();
                mux.release();
                mux = null;
                ex.release();
                closeAll();
                try { if (outPfd != null) outPfd.close(); } catch (Throwable ignored) { }

                String path = outUri != null ? "Movies/ONRIFE/" + name : outFile.getAbsolutePath();
                l.onDone(path, outW, outH, System.currentTimeMillis() - t0);
            } catch (Throwable t) {
                try { if (mux != null) { mux.stop(); mux.release(); } } catch (Throwable ignored) { }
                try { ex.release(); } catch (Throwable ignored) { }
                try { if (outPfd != null) outPfd.close(); } catch (Throwable ignored) { }
                if (outUri != null) { try { ctx.getContentResolver().delete(outUri, null, null); } catch (Throwable ignored) { } }
                if (outFile != null) { try { outFile.delete(); } catch (Throwable ignored) { } }
                closeAll();
                l.onError(t.getMessage() == null ? t.toString() : t.getMessage());
            }
        }).start();
    }

    private static void copyAudio(Context ctx, Uri uri, MediaExtractor ex, int aTrack, MediaMuxer mux, int muxTrack) {
        try {
            MediaExtractor ae = new MediaExtractor();
            ae.setDataSource(ctx, uri, null);
            ae.selectTrack(aTrack);
            ByteBuffer buf = ByteBuffer.allocateDirect(256 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                int n = ae.readSampleData(buf, 0);
                if (n < 0) break;
                bi.offset = 0;
                bi.size = n;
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
        int yRow = ps[0].getRowStride();
        int uRow = ps[1].getRowStride();
        int vRow = ps[2].getRowStride();
        int uPix = ps[1].getPixelStride();
        int vPix = ps[2].getPixelStride();
        for (int y = 0; y < h; y++) {
            int yOff = y * yRow;
            int uvOff = (y / 2) * uRow;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int Y = yb.get(yOff + x) & 0xff;
                int uIdx = uvOff + (x / 2) * uPix;
                int vIdx = uvOff + (x / 2) * vPix;
                int U = (ub.get(uIdx) & 0xff) - 128;
                int V = (vb.get(vIdx) & 0xff) - 128;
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
        ByteBuffer yb = ps[0].getBuffer();
        ByteBuffer ub = ps[1].getBuffer();
        ByteBuffer vb = ps[2].getBuffer();
        int yRow = ps[0].getRowStride();
        int uRow = ps[1].getRowStride();
        int vRow = ps[2].getRowStride();
        int uPix = ps[1].getPixelStride();
        int vPix = ps[2].getPixelStride();
        yb.position(0); ub.position(0); vb.position(0);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                int r = (c >> 16) & 0xff;
                int g = (c >> 8) & 0xff;
                int b = c & 0xff;
                int Y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yb.put(y * yRow + x, (byte) clamp255(Y));
                if ((y & 1) == 0 && (x & 1) == 0) {
                    int U = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int V = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    int idx = (y / 2) * uRow + (x / 2) * uPix;
                    ub.put(idx, (byte) clamp255(U));
                    vb.put((y / 2) * vRow + (x / 2) * vPix, (byte) clamp255(V));
                }
            }
        }
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
    private static int clamp255(int v) { return clamp(v); }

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
}
