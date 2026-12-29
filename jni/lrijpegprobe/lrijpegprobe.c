/* ARM probe of system libcp CIAPI::Renderer. Not the shutter path.
 *
 * Create and outputBuffer on this libcp.so return through x8. ImagePyramid is
 * 16 bytes but has a destructor, so it is not an x0/x1 aggregate.
 * writeImage is resolved and not called: its ofstream and std::function are
 * the system libc++, and this .so is not linked against that ABI.
 */
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "LriJpegProbe", __VA_ARGS__)

typedef struct {
    void *vptr;
    void *ptr;
    void *ctrl;
} Renderer;

typedef struct {
    void *ptr;
    void *ctrl;
} ImagePyramid;

static FILE *g_out;

static void line(const char *s) {
    LOGI("%s", s);
    if (g_out) {
        fputs(s, g_out);
        fputc('\n', g_out);
        fflush(g_out);
    }
}

static long millis(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long)ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

static void rss(const char *tag) {
    FILE *f = fopen("/proc/self/status", "r");
    char buf[256];
    long hwm = -1, rsskb = -1;
    if (!f) {
        line("rss unreadable");
        return;
    }
    while (fgets(buf, sizeof buf, f)) {
        if (strncmp(buf, "VmHWM:", 6) == 0) hwm = strtol(buf + 6, 0, 10);
        if (strncmp(buf, "VmRSS:", 6) == 0) rsskb = strtol(buf + 6, 0, 10);
    }
    fclose(f);
    char msg[160];
    snprintf(msg, sizeof msg, "rss %s VmRSS=%ldkB VmHWM=%ldkB", tag, rsskb, hwm);
    line(msg);
}

static void call_create(void *fn, Renderer *out, int profile) {
    register Renderer *x8 asm("x8") = out;
    register int w0 asm("w0") = profile;
    register void *x9 asm("x9") = fn;
    asm volatile("blr x9"
                 :
                 : "r"(x8), "r"(w0), "r"(x9)
                 : "x1", "x2", "x3", "x4", "x5", "x6", "x7", "x10", "x11", "x12",
                   "x13", "x14", "x15", "x16", "x17", "x30", "memory", "cc");
}

static void call_output(void *fn, const Renderer *self, ImagePyramid *out) {
    register ImagePyramid *x8 asm("x8") = out;
    register const Renderer *x0 asm("x0") = self;
    register void *x9 asm("x9") = fn;
    asm volatile("blr x9"
                 :
                 : "r"(x8), "r"(x0), "r"(x9)
                 : "x1", "x2", "x3", "x4", "x5", "x6", "x7", "x10", "x11", "x12",
                   "x13", "x14", "x15", "x16", "x17", "x30", "memory", "cc");
}

static void *must_open(const char *path) {
    void *h = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    char msg[320];
    if (h) snprintf(msg, sizeof msg, "dlopen %s %p", path, h);
    else snprintf(msg, sizeof msg, "dlopen %s FAIL %s", path, dlerror());
    line(msg);
    return h;
}

static void probe_one(void *cp, const char *label, const char *path, int profile,
                      void *create, void *dtor, void *hw, void *set_input, void *output,
                      void *pyr_dtor, void *level_count, void *at, void *width, void *height) {
    char msg[320];
    FILE *f = fopen(path, "rb");
    if (!f) {
        snprintf(msg, sizeof msg, "%s profile=%d missing %s", label, profile, path);
        line(msg);
        return;
    }
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f);
        line("seek end failed");
        return;
    }
    long sz = ftell(f);
    rewind(f);
    if (sz <= 0 || sz > 400L * 1024L * 1024L) {
        fclose(f);
        snprintf(msg, sizeof msg, "%s profile=%d size %ld rejected", label, profile, sz);
        line(msg);
        return;
    }
    void *bytes = malloc((size_t)sz);
    if (!bytes) {
        fclose(f);
        line("malloc failed");
        return;
    }
    size_t n = fread(bytes, 1, (size_t)sz, f);
    fclose(f);
    if (n != (size_t)sz) {
        free(bytes);
        line("short read");
        return;
    }
    snprintf(msg, sizeof msg, "before-create %s profile=%d bytes=%ld", label, profile, sz);
    line(msg);
    Renderer renderer;
    memset(&renderer, 0, sizeof renderer);
    long t0 = millis();
    call_create(create, &renderer, profile);
    long dt = millis() - t0;
    snprintf(msg, sizeof msg, "after-create %s profile=%d ptr=%p ctrl=%p ms=%ld sizeof=%ld",
             label, profile, renderer.ptr, renderer.ctrl, dt, (long)sizeof renderer);
    line(msg);
    if (!renderer.ptr) {
        free(bytes);
        if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
        return;
    }
    int compatible = ((int (*)(Renderer *))hw)(&renderer);
    snprintf(msg, sizeof msg, "IsHardwareCompatible %s profile=%d %d", label, profile, compatible);
    line(msg);
    snprintf(msg, sizeof msg, "before-setInput %s profile=%d", label, profile);
    line(msg);
    t0 = millis();
    ((void (*)(Renderer *, const void *, unsigned long))set_input)(&renderer, bytes, (unsigned long)sz);
    snprintf(msg, sizeof msg, "after-setInput %s profile=%d ms=%ld", label, profile, millis() - t0);
    line(msg);
    ImagePyramid pyramid;
    memset(&pyramid, 0, sizeof pyramid);
    call_output(output, &renderer, &pyramid);
    snprintf(msg, sizeof msg, "outputBuffer %s profile=%d ptr=%p sizeof=%ld",
             label, profile, pyramid.ptr, (long)sizeof pyramid);
    line(msg);
    if (pyramid.ptr && level_count && at && width && height) {
        int levels = ((int (*)(ImagePyramid *))level_count)(&pyramid);
        void *image = ((void *(*)(ImagePyramid *, int))at)(&pyramid, 0);
        int w = 0, h = 0;
        if (image) {
            w = ((int (*)(void *))width)(image);
            h = ((int (*)(void *))height)(image);
        }
        snprintf(msg, sizeof msg, "canvas %s profile=%d levels=%d %dx%d", label, profile, levels, w, h);
        line(msg);
    }
    if (pyr_dtor) ((void (*)(ImagePyramid *))pyr_dtor)(&pyramid);
    if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
    free(bytes);
    rss(label);
}

JNIEXPORT jstring JNICALL
Java_openlight_co_camera_utils_LriJpegProbe_nativeProbe(JNIEnv *env, jclass clazz,
                                                        jstring c_only, jstring bc, jstring report) {
    (void)clazz;
    const char *c_path = (*env)->GetStringUTFChars(env, c_only, 0);
    const char *b_path = (*env)->GetStringUTFChars(env, bc, 0);
    const char *r_path = (*env)->GetStringUTFChars(env, report, 0);
    g_out = fopen(r_path, "w");
    line("probe-start");
    rss("start");
    void *cxx = must_open("/system/lib64/libc++_shared.so");
    void *ceres = must_open("/system/lib64/libceres.so");
    void *cp = must_open("/system/lib64/libcp.so");
    if (!cxx || !ceres || !cp) {
        line("dlopen incomplete; writeImage not called");
        if (g_out) fclose(g_out);
        g_out = 0;
        (*env)->ReleaseStringUTFChars(env, c_only, c_path);
        (*env)->ReleaseStringUTFChars(env, bc, b_path);
        (*env)->ReleaseStringUTFChars(env, report, r_path);
        return (*env)->NewStringUTF(env, "dlopen failed");
    }
    void *version = dlsym(cp, "_ZN5CIAPI10GetVersionEv");
    void *create = dlsym(cp, "_ZN5CIAPI8Renderer6CreateENS_15RendererProfileE");
    void *dtor = dlsym(cp, "_ZN5CIAPI8RendererD1Ev");
    void *hw = dlsym(cp, "_ZN5CIAPI8Renderer20IsHardwareCompatibleEv");
    void *set_input = dlsym(cp, "_ZN5CIAPI12RendererBase18setInputDataStreamEPKvm");
    void *set_prop = dlsym(cp, "_ZN5CIAPI12RendererBase11setPropertyENS_8ParamIntEi");
    void *write_image = dlsym(cp, "_ZN5CIAPI8Renderer10writeImageERKNSt6__ndk110shared_ptrINS1_13basic_ostreamIcNS1_11char_traitsIcEEEEEERKNS_5PointIiEENS_17ExportImageFormatENS1_8functionIFviEEE");
    void *output = dlsym(cp, "_ZNK5CIAPI8Renderer12outputBufferEv");
    void *pyr_dtor = dlsym(cp, "_ZN5CIAPI12ImagePyramidD1Ev");
    void *level_count = dlsym(cp, "_ZNK5CIAPI12ImagePyramid10levelCountEv");
    void *at = dlsym(cp, "_ZNK5CIAPI12ImagePyramidixEi");
    void *width = dlsym(cp, "_ZNK5CIAPI5Image5widthEv");
    void *height = dlsym(cp, "_ZNK5CIAPI5Image6heightEv");
    char msg[400];
    const char *ver = version ? ((const char *(*)(void))version)() : "(null)";
    snprintf(msg, sizeof msg, "GetVersion %s", ver ? ver : "(null)");
    line(msg);
    snprintf(msg, sizeof msg,
             "dlsym create=%p dtor=%p hw=%p setInput=%p setProp=%p writeImage=%p output=%p levels=%p at=%p wh=%p/%p",
             create, dtor, hw, set_input, set_prop, write_image, output, level_count, at, width, height);
    line(msg);
    line("writeImage not called: ofstream and std::function belong to system libc++. This probe is not that ABI. outputBuffer is x8 on this libcp.");
    (void)set_prop;
    if (create && hw && set_input && output) {
        const int profiles[] = {1, 3, 0};
        int i;
        for (i = 0; i < 3; i++) {
            probe_one(cp, "c-only", c_path, profiles[i], create, dtor, hw, set_input, output,
                      pyr_dtor, level_count, at, width, height);
            probe_one(cp, "b+c", b_path, profiles[i], create, dtor, hw, set_input, output,
                      pyr_dtor, level_count, at, width, height);
        }
    } else {
        line("required symbol missing");
    }
    line("probe-end");
    if (g_out) fclose(g_out);
    g_out = 0;
    FILE *in = fopen(r_path, "r");
    char *text = 0;
    long len = 0;
    if (in) {
        fseek(in, 0, SEEK_END);
        len = ftell(in);
        rewind(in);
        if (len > 0 && len < 200000) {
            text = malloc((size_t)len + 1);
            if (text) {
                size_t got = fread(text, 1, (size_t)len, in);
                text[got] = 0;
            }
        }
        fclose(in);
    }
    jstring result = (*env)->NewStringUTF(env, text ? text : "probe wrote no report");
    free(text);
    (*env)->ReleaseStringUTFChars(env, c_only, c_path);
    (*env)->ReleaseStringUTFChars(env, bc, b_path);
    (*env)->ReleaseStringUTFChars(env, report, r_path);
    return result;
}
