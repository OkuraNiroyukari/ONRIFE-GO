
#include <jni.h>
#include <string>
#include <cstdarg>
#include <cstdio>
#include <vector>

#include <android/log.h>

#include "rife.h"
#include "net.h"

#define LOG_TAG "ONRIFE-RIFE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static RIFE* g_rife = nullptr;
static bool g_gpu = false;
static int g_profile = 1;
bool g_rife_fp16 = true;
static std::string g_dir;
static int g_threads = 4;

static void configure_omp()
{

    setenv("KMP_AFFINITY", "disabled", 1);
    setenv("KMP_HW_SUBSET", "1", 1);
    setenv("OMP_PROC_BIND", "false", 1);
    setenv("OMP_WAIT_POLICY", "passive", 1);
}

__attribute__((constructor(101)))
static void onrife_early_env()
{
    setenv("KMP_AFFINITY", "disabled", 1);
    setenv("KMP_HW_SUBSET", "1", 1);
    setenv("OMP_PROC_BIND", "false", 1);
    setenv("OMP_WAIT_POLICY", "passive", 1);
    setenv("GOMP_CPU_AFFINITY", "", 1);
}

static std::string g_logPath;

static void rlog(const char* fmt, ...)
{
    char buf[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    __android_log_print(ANDROID_LOG_INFO, "ONRIFE-RIFE", "%s", buf);
    if (g_logPath.empty()) return;
    FILE* fp = fopen(g_logPath.c_str(), "a");
    if (!fp) return;
    fputs(buf, fp);
    fputc(10, fp);
    fflush(fp);
    fclose(fp);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onrife_go_RifeNative_setLogPath(JNIEnv* env, jclass, jstring path)
{
    const char* p = env->GetStringUTFChars(path, nullptr);
    g_logPath = p ? p : "";
    if (p) env->ReleaseStringUTFChars(path, p);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_onrife_go_RifeNative_init(JNIEnv* env, jclass, jstring dir, jint gpuid, jint threads, jint profile)
{
    const char* d = env->GetStringUTFChars(dir, nullptr);
    std::string dirStr = d ? d : "";
    if (d) env->ReleaseStringUTFChars(dir, d);

    configure_omp();
    if (g_rife) { delete g_rife; g_rife = nullptr; }

    int t = threads > 0 ? threads : 4;
    g_threads = t;

    std::string pp = dirStr + "/flownet.param";
    std::string bp = dirStr + "/flownet.bin";
    FILE* fp1 = fopen(pp.c_str(), "rb");
    FILE* fp2 = fopen(bp.c_str(), "rb");
    long s1 = 0, s2 = 0;
    if (fp1) { fseek(fp1, 0, SEEK_END); s1 = ftell(fp1); fclose(fp1); }
    if (fp2) { fseek(fp2, 0, SEEK_END); s2 = ftell(fp2); fclose(fp2); }
    rlog("rife: files param=%ld bin=%ld", s1, s2);
    if (s1 <= 0 || s2 <= 0) return env->NewStringUTF("ERR|missing-model");
    rlog("rife: init dir=%s gpu=%d threads=%d", dirStr.c_str(), (int)gpuid, t);
    g_gpu = (gpuid >= 0);
    g_dir = dirStr;
    g_profile = profile;
    g_rife_fp16 = (profile != 2);
    bool hasCtx = (fopen((dirStr + "/contextnet.param").c_str(), "rb") != NULL);
    rlog("rife: model=%s v4=%d", dirStr.c_str(), hasCtx ? 0 : 1);
    g_rife = new RIFE(gpuid, false, false, false, t, false, !hasCtx);
    int r = g_rife->load(dirStr);
    rlog("rife: load ret=%d", r);
    LOGI("rife init dir=%s threads=%d ret=%d", dirStr.c_str(), t, r);
    if (r != 0) {
        delete g_rife;
        g_rife = nullptr;
        return env->NewStringUTF("ERR|load");
    }
    char buf[64];
    snprintf(buf, sizeof(buf), "OK|gpu=%d|threads=%d", (int)gpuid, t);
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_onrife_go_RifeNative_reinit(JNIEnv* env, jclass, jint gpuid, jint threads)
{
    std::string dirStr = g_dir;
    if (g_dir.empty()) return env->NewStringUTF("ERR|no-dir");
    int t = threads > 0 ? threads : g_threads;
    if (g_rife) { delete g_rife; g_rife = nullptr; }
    rlog("rife: reinit gpu=%d threads=%d", (int)gpuid, t);
    bool hasCtx = (fopen((dirStr + "/contextnet.param").c_str(), "rb") != NULL);
    rlog("rife: model=%s v4=%d", dirStr.c_str(), hasCtx ? 0 : 1);
    g_rife = new RIFE(gpuid, false, false, false, t, false, !hasCtx);
    int r = g_rife->load(g_dir);
    if (r != 0) { delete g_rife; g_rife = nullptr; return env->NewStringUTF("ERR|load"); }
    return env->NewStringUTF("OK");
}

extern "C" JNIEXPORT void JNICALL
Java_com_onrife_go_RifeNative_release(JNIEnv*, jclass)
{
    configure_omp();
    if (g_rife) { delete g_rife; g_rife = nullptr; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_onrife_go_RifeNative_interp(JNIEnv* env, jclass, jbyteArray a0, jbyteArray a1, jint w, jint h, jfloat timestep)
{
    if (!g_rife) return nullptr;

    jbyte* p0 = env->GetByteArrayElements(a0, nullptr);
    jbyte* p1 = env->GetByteArrayElements(a1, nullptr);
    if (!p0 || !p1) {
        if (p0) env->ReleaseByteArrayElements(a0, p0, JNI_ABORT);
        if (p1) env->ReleaseByteArrayElements(a1, p1, JNI_ABORT);
        return nullptr;
    }

    ncnn::Mat in0(w, h, 3, (void*)p0, (size_t)3);
    ncnn::Mat in1(w, h, 3, (void*)p1, (size_t)3);

    env->ReleaseByteArrayElements(a0, p0, JNI_ABORT);
    env->ReleaseByteArrayElements(a1, p1, JNI_ABORT);

    rlog("rife: interp start %dx%d t=%.3f", w, h, timestep);

    std::vector<unsigned char> dst((size_t)w * h * 3);
    const int TILE = (g_profile == 2) ? 256 : 320;
    const int PAD = 32;

    int singleLimit = g_gpu ? 1920 * 1080 : 320 * 320;
    if (g_profile == 1) singleLimit = g_gpu ? 1280 * 720 : 320 * 320;
    if (g_profile == 2) singleLimit = 0;
    if (w * h <= singleLimit) {
        ncnn::Mat out(w, h, 3, (size_t)3);
        int r = g_rife->process(in0, in1, timestep, out);
        rlog("rife: interp done r=%d (single)", r);
        if (r != 0) return nullptr;
        memcpy(dst.data(), out.data, (size_t)w * h * 3);
    } else {
        std::vector<unsigned char> b0((size_t)(TILE + PAD * 2) * (TILE + PAD * 2) * 3);
        std::vector<unsigned char> b1(b0.size());
        int tilesX = (w + TILE - 1) / TILE;
        int tilesY = (h + TILE - 1) / TILE;
        rlog("rife: tiled %dx%d tiles=%dx%d", w, h, tilesX, tilesY);
        for (int ty = 0; ty < h; ty += TILE) {
            for (int tx = 0; tx < w; tx += TILE) {
                int tw = std::min(TILE, w - tx);
                int th = std::min(TILE, h - ty);
                int inW = tw + PAD * 2, inH = th + PAD * 2;
                for (int y = 0; y < inH; y++) {
                    int sy = ty + y - PAD;
                    sy = sy < 0 ? 0 : (sy >= h ? h - 1 : sy);
                    for (int x = 0; x < inW; x++) {
                        int sx = tx + x - PAD;
                        sx = sx < 0 ? 0 : (sx >= w ? w - 1 : sx);
                        size_t si = ((size_t)sy * w + sx) * 3;
                        size_t di = ((size_t)y * inW + x) * 3;
                        b0[di] = (unsigned char)p0[si];
                        b0[di + 1] = (unsigned char)p0[si + 1];
                        b0[di + 2] = (unsigned char)p0[si + 2];
                        b1[di] = (unsigned char)p1[si];
                        b1[di + 1] = (unsigned char)p1[si + 1];
                        b1[di + 2] = (unsigned char)p1[si + 2];
                    }
                }
                ncnn::Mat t0(inW, inH, 3, (void*)b0.data(), (size_t)3);
                ncnn::Mat t1(inW, inH, 3, (void*)b1.data(), (size_t)3);
                ncnn::Mat to(inW, inH, 3, (size_t)3);
                int r = g_rife->process(t0, t1, timestep, to);
                if (r != 0) { rlog("rife: tile %d,%d failed r=%d", tx, ty, r); continue; }
                for (int y = 0; y < th; y++) {
                    const unsigned char* src = (const unsigned char*)to.data + ((size_t)(y + PAD) * inW + PAD) * 3;
                    unsigned char* d = dst.data() + ((size_t)(ty + y) * w + tx) * 3;
                    memcpy(d, src, (size_t)tw * 3);
                }
            }
        }
        rlog("rife: interp done (tiled)");
    }

    jbyteArray res = env->NewByteArray(w * h * 3);
    if (res) env->SetByteArrayRegion(res, 0, w * h * 3, (const jbyte*)dst.data());
    return res;
}
