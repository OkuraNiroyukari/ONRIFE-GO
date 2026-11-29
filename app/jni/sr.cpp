
#include <jni.h>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>

#include <ncnn/net.h>
#include <ncnn/gpu.h>

#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include <cstdarg>
#include <unistd.h>

static std::string g_logPath;

static void nlog(const char* fmt, ...)
{
    if (g_logPath.empty()) return;
    FILE* f = fopen(g_logPath.c_str(), "a");
    if (!f) return;
    va_list ap;
    va_start(ap, fmt);
    vfprintf(f, fmt, ap);
    va_end(ap);
    fputc('\n', f);
    fflush(f);
    fsync(fileno(f));
    fclose(f);
}
#define LOG_TAG "ONRIFE-SR"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static ncnn::Net* g_net = nullptr;
static ncnn::VulkanDevice* g_vk = nullptr;
static int g_threads = 4;
static bool g_use_gpu = false;

static jclass g_cbClass = nullptr;
static jmethodID g_cbMethod = nullptr;

static jstring to_jstring(JNIEnv* env, const std::string& s)
{
    return env->NewStringUTF(s.c_str());
}

extern "C" void onrife_nlog(const char* s)
{
    __android_log_print(ANDROID_LOG_INFO, "ONRIFE-RIFE", "%s", s);
    nlog("%s", s);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_onrife_go_SrNative_probe(JNIEnv* env, jclass)
{
    char buf[256];
    int gpu = -1;
    try { gpu = ncnn::get_gpu_count(); } catch (...) { gpu = -2; }
    snprintf(buf, sizeof(buf), "ncnn ok | gpu_count=%d | threads_max=%d", gpu, 8);
    return to_jstring(env, buf);
}

extern "C" JNIEXPORT void JNICALL
Java_com_onrife_go_SrNative_setLogPath(JNIEnv* env, jclass, jstring path)
{
    const char* p = env->GetStringUTFChars(path, nullptr);
    g_logPath = p ? p : "";
    if (p) env->ReleaseStringUTFChars(path, p);
    nlog("-- native log attached --");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_onrife_go_SrNative_smoke(JNIEnv* env, jclass)
{
    nlog("smoke: before new Net");
    ncnn::Net* n = new ncnn::Net();
    nlog("smoke: after new Net");
    n->opt.num_threads = 2;
    nlog("smoke: opts set");
    delete n;
    nlog("smoke: after delete");
    return env->NewStringUTF("smoke ok");
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_onrife_go_SrNative_init(JNIEnv* env, jclass, jstring paramPath, jstring modelPath, jint gpu, jint threads)
{
    const char* p = env->GetStringUTFChars(paramPath, nullptr);
    const char* m = env->GetStringUTFChars(modelPath, nullptr);
    std::string pstr(p ? p : "");
    std::string mstr(m ? m : "");
    if (p) env->ReleaseStringUTFChars(paramPath, p);
    if (m) env->ReleaseStringUTFChars(modelPath, m);

    nlog("init: enter");
    if (!g_net) { nlog("init: creating Net"); g_net = new ncnn::Net(); } else { g_net->clear(); nlog("init: reused Net, cleared"); }

    g_threads = threads > 0 ? threads : 4;
    g_use_gpu = false;
    std::string gpuInfo = "cpu";
    if (gpu >= 0) {
        try {
            if (!g_vk) g_vk = ncnn::get_gpu_device(gpu);
            g_use_gpu = (g_vk != nullptr);
            if (g_use_gpu) gpuInfo = "vk" + std::to_string(gpu);
        } catch (...) {
            g_use_gpu = false;
            gpuInfo = "vk-exception";
        }
    }

    g_net->opt.num_threads = g_threads;
    g_net->opt.use_vulkan_compute = g_use_gpu;
    g_net->opt.use_fp16_packed = true;
    g_net->opt.use_fp16_storage = true;
    g_net->opt.use_fp16_arithmetic = false;
    g_net->opt.use_int8_storage = false;

    nlog("init: load_param %s", pstr.c_str());
    int r1 = g_net->load_param(pstr.c_str());
    nlog("init: load_param done r=%d", r1);
    nlog("init: load_model %s", mstr.c_str());
    int r2 = g_net->load_model(mstr.c_str());
    nlog("init: load_model done r=%d", r2);
    LOGI("init param=%d model=%d gpu=%s threads=%d", r1, r2, gpuInfo.c_str(), g_threads);

    char buf[512];
    snprintf(buf, sizeof(buf), "%s|param=%d|model=%d|gpu=%s|threads=%d",
             (r1 == 0 && r2 == 0) ? "OK" : "ERR", r1, r2, gpuInfo.c_str(), g_threads);
    return to_jstring(env, buf);
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_onrife_go_SrNative_isGpu(JNIEnv*, jclass)
{
    return g_use_gpu ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_onrife_go_SrNative_release(JNIEnv*, jclass)
{

    if (g_net) {
        g_net->clear();
    }
    nlog("release: net cleared (device kept)");
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_onrife_go_SrNative_upscale(JNIEnv* env, jclass, jintArray pixels, jint w, jint h, jint tileSize, jobject cb)
{
    if (!g_net) return nullptr;
    nlog("upscale: enter w=%d h=%d tile=%d gpu=%d", w, h, (int)tileSize, (int)g_use_gpu);

    jint* px = env->GetIntArrayElements(pixels, nullptr);
    if (!px) return nullptr;

    const int outW = w * 2;
    const int outH = h * 2;
    const int TILE = tileSize > 0 ? tileSize : 256;

    const int PAD = 24;

    if (!g_cbClass && cb) {
        g_cbClass = (jclass)env->NewGlobalRef(env->GetObjectClass(cb));
        g_cbMethod = env->GetMethodID(g_cbClass, "onProgress", "(I)V");
    }

    std::vector<unsigned char> out((size_t)outW * outH * 4);

    const int tilesX = (w + TILE - 1) / TILE;
    const int tilesY = (h + TILE - 1) / TILE;
    const int totalTiles = tilesX * tilesY;
    int doneTiles = 0;

    for (int ty = 0; ty < h; ty += TILE) {
        for (int tx = 0; tx < w; tx += TILE) {
            const int tw = (tx + TILE > w) ? (w - tx) : TILE;
            const int th = (ty + TILE > h) ? (h - ty) : TILE;
            const int inW = tw + PAD * 2;
            const int inH = th + PAD * 2;

            ncnn::Mat in(inW, inH, 3);
            for (int y = 0; y < inH; y++) {
                int sy = ty + y - PAD;
                if (sy < 0) sy = 0;
                if (sy >= h) sy = h - 1;
                float* r = in.channel(0).row(y);
                float* g = in.channel(1).row(y);
                float* b = in.channel(2).row(y);
                for (int x = 0; x < inW; x++) {
                    int sx = tx + x - PAD;
                    if (sx < 0) sx = 0;
                    if (sx >= w) sx = w - 1;
                    jint c = px[(size_t)sy * w + sx];
                    r[x] = ((c >> 16) & 0xff) * (1.f / 255.f);
                    g[x] = ((c >> 8) & 0xff) * (1.f / 255.f);
                    b[x] = (c & 0xff) * (1.f / 255.f);
                }
            }

            nlog("upscale: tile %d,%d input %dx%d ready", tx, ty, inW, inH);
            ncnn::Extractor ex = g_net->create_extractor();
            int ir = ex.input("Input1", in);
            ncnn::Mat outMat;
            int er = ex.extract("Eltwise4", outMat);
            nlog("upscale: tile %d,%d in=%d out=%d dims=%dx%dx%d", tx, ty, ir, er, outMat.w, outMat.h, outMat.c);
            if (er != 0) {
                LOGE("extract failed at tile %d,%d", tx, ty);
                continue;
            }

            const int offX = (outMat.w - tw * 2) / 2;
            const int offY = (outMat.h - th * 2) / 2;
            const int copyW = tw * 2;
            const int copyH = th * 2;
            if (offX < 0 || offY < 0) { nlog("upscale: bad dims off=%d,%d, skip tile", offX, offY); continue; }
            nlog("upscale: tile %d,%d crop off=%d,%d", tx, ty, offX, offY);
            for (int y = 0; y < copyH; y++) {
                int dy = ty * 2 + y;
                if (dy >= outH) break;
                const float* rr = outMat.channel(0).row(y + offY);
                const float* gg = outMat.channel(1).row(y + offY);
                const float* bb = outMat.channel(2).row(y + offY);
                unsigned char* dst = out.data() + ((size_t)dy * outW + tx * 2) * 4;
                for (int x = 0; x < copyW; x++) {
                    float r = rr[x + offX] * 255.f + 0.5f;
                    float g = gg[x + offX] * 255.f + 0.5f;
                    float b = bb[x + offX] * 255.f + 0.5f;
                    dst[x * 4 + 0] = (unsigned char)(r < 0 ? 0 : (r > 255 ? 255 : r));
                    dst[x * 4 + 1] = (unsigned char)(g < 0 ? 0 : (g > 255 ? 255 : g));
                    dst[x * 4 + 2] = (unsigned char)(b < 0 ? 0 : (b > 255 ? 255 : b));
                    dst[x * 4 + 3] = 255;
                }
            }

            doneTiles++;
            if (cb && g_cbMethod) {
                int pct = (int)((long)doneTiles * 100 / totalTiles);
                env->CallVoidMethod(cb, g_cbMethod, pct);
                if (env->ExceptionCheck()) env->ExceptionClear();
            }
        }
    }

    env->ReleaseIntArrayElements(pixels, px, JNI_ABORT);

    jbyteArray result = env->NewByteArray((jsize)out.size());
    if (result) env->SetByteArrayRegion(result, 0, (jsize)out.size(), (const jbyte*)out.data());
    return result;
}
