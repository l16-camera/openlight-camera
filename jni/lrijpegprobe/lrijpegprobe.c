/* ARM probe of system libcp CIAPI::Renderer. Not the shutter path.
 *
 * Create and outputBuffer on this libcp.so return through x8. ImagePyramid is
 * 16 bytes but has a destructor, so it is not an x0/x1 aggregate.
 * writeImage is called only from nativeWriteImage. The stream is a system
 * basic_ostream constructed with basic_ostream::C1(streambuf*), and the
 * progress callback is a zeroed std::__ndk1::function (null at +0x20). This
 * .so is not linked against NDK libc++, so it does not pass an NDK ofstream
 * or an NDK std::function into libcp.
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

typedef struct {
    void *ptr;
    void *ctrl;
} Shared;

typedef struct {
    int x;
    int y;
} PointI;

/* basic_streambuf put area, from xsputn in this device's libc++_shared.so. */
#define SB_PBASE 0x28
#define SB_PPTR 0x30
#define SB_EPPTR 0x38
/* basic_ostream complete object: rdstate word and streambuf*, from C1. */
#define OS_RDSTATE 0x28
#define OS_BUF 0x30
#define OS_BYTES 0x100
#define SB_BYTES 0x40
#define PUT_CAP (32u * 1024u * 1024u)
#define FN_BYTES 0x40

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

static void *sym(void *handle, const char *name) {
    void *fn = dlsym(handle, name);
    char msg[240];
    if (fn) snprintf(msg, sizeof msg, "dlsym %s %p", name, fn);
    else snprintf(msg, sizeof msg, "dlsym %s FAIL %s", name, dlerror());
    line(msg);
    return fn;
}

/* System libc++ only. A null streambuf would set failbit; a null progress
 * function is the empty std::function writeImage already accepts. */
static int open_sink(void *cxx, void **os_out, void **sb_out, unsigned char **put_out) {
    void *sb_ctor = sym(cxx, "_ZNSt6__ndk115basic_streambufIcNS_11char_traitsIcEEEC1Ev");
    void *os_ctor = sym(cxx,
        "_ZNSt6__ndk113basic_ostreamIcNS_11char_traitsIcEEEC1EPNS_15basic_streambufIcS2_EE");
    unsigned char *sb = 0;
    unsigned char *os = 0;
    unsigned char *put = 0;
    char msg[160];
    *os_out = 0;
    *sb_out = 0;
    *put_out = 0;
    if (!sb_ctor || !os_ctor) return 0;
    if (posix_memalign((void **)&sb, 16, SB_BYTES) != 0) return 0;
    if (posix_memalign((void **)&os, 16, OS_BYTES) != 0) {
        free(sb);
        return 0;
    }
    put = malloc(PUT_CAP);
    if (!put) {
        free(sb);
        free(os);
        return 0;
    }
    memset(sb, 0, SB_BYTES);
    memset(os, 0, OS_BYTES);
    ((void (*)(void *))sb_ctor)(sb);
    *(void **)(sb + SB_PBASE) = put;
    *(void **)(sb + SB_PPTR) = put;
    *(void **)(sb + SB_EPPTR) = put + PUT_CAP;
    ((void (*)(void *, void *))os_ctor)(os, sb);
    snprintf(msg, sizeof msg, "ostream rdstate=%u rdbuf=%p sb=%p",
             *(unsigned *)(os + OS_RDSTATE), *(void **)(os + OS_BUF), (void *)sb);
    line(msg);
    if (*(unsigned *)(os + OS_RDSTATE) != 0 || *(void **)(os + OS_BUF) != (void *)sb) {
        line("ostream sink rejected");
        free(put);
        free(os);
        free(sb);
        return 0;
    }
    *os_out = os;
    *sb_out = sb;
    *put_out = put;
    return 1;
}

static void close_sink(void *cxx, void *os, void *sb) {
    void *os_dtor = dlsym(cxx, "_ZNSt6__ndk113basic_ostreamIcNS_11char_traitsIcEEED1Ev");
    void *sb_dtor = dlsym(cxx, "_ZNSt6__ndk115basic_streambufIcNS_11char_traitsIcEEED1Ev");
    if (os && os_dtor) ((void (*)(void *))os_dtor)(os);
    if (sb && sb_dtor) ((void (*)(void *))sb_dtor)(sb);
    free(os);
    free(sb);
}

/* One profile-1 format-0 write of a C-only LRI. Point is the canvas libcp
 * reported, never 1440x1080. Returns 1 when writeImage returned true and the
 * put area starts with a JPEG SOI. */
static int write_once(void *cxx, void *cp, const char *lri, const char *jpg, int run) {
    void *create = sym(cp, "_ZN5CIAPI8Renderer6CreateENS_15RendererProfileE");
    void *dtor = sym(cp, "_ZN5CIAPI8RendererD1Ev");
    void *set_input = sym(cp, "_ZN5CIAPI12RendererBase18setInputDataStreamEPKvm");
    void *set_prop = sym(cp, "_ZN5CIAPI12RendererBase11setPropertyENS_8ParamIntEi");
    void *write_image = sym(cp,
        "_ZN5CIAPI8Renderer10writeImageERKNSt6__ndk110shared_ptrINS1_13basic_ostreamIcNS1_11char_traitsIcEEEEEERKNS_5PointIiEENS_17ExportImageFormatENS1_8functionIFviEEE");
    void *output = sym(cp, "_ZNK5CIAPI8Renderer12outputBufferEv");
    void *pyr_dtor = sym(cp, "_ZN5CIAPI12ImagePyramidD1Ev");
    void *level_count = sym(cp, "_ZNK5CIAPI12ImagePyramid10levelCountEv");
    void *at = sym(cp, "_ZNK5CIAPI12ImagePyramidixEi");
    void *width = sym(cp, "_ZNK5CIAPI5Image5widthEv");
    void *height = sym(cp, "_ZNK5CIAPI5Image6heightEv");
    FILE *f;
    long sz;
    void *bytes;
    size_t nread;
    Renderer renderer;
    ImagePyramid pyramid;
    void *image;
    PointI size;
    void *os = 0;
    void *sb = 0;
    unsigned char *put = 0;
    Shared stream;
    unsigned char function[FN_BYTES];
    unsigned char *pptr;
    size_t produced;
    int ok;
    int levels;
    int w;
    int h;
    long t0;
    long dt;
    char msg[320];
    FILE *out;
    if (!create || !set_input || !write_image || !output || !level_count || !at || !width || !height) {
        line("writeImage symbols missing");
        return 0;
    }
    f = fopen(lri, "rb");
    if (!f) {
        snprintf(msg, sizeof msg, "run %d missing %s", run, lri);
        line(msg);
        return 0;
    }
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f);
        line("seek end failed");
        return 0;
    }
    sz = ftell(f);
    rewind(f);
    if (sz <= 0 || sz > 400L * 1024L * 1024L) {
        fclose(f);
        snprintf(msg, sizeof msg, "run %d size %ld rejected", run, sz);
        line(msg);
        return 0;
    }
    bytes = malloc((size_t)sz);
    if (!bytes) {
        fclose(f);
        line("malloc failed");
        return 0;
    }
    nread = fread(bytes, 1, (size_t)sz, f);
    fclose(f);
    if (nread != (size_t)sz) {
        free(bytes);
        line("short read");
        return 0;
    }
    memset(&renderer, 0, sizeof renderer);
    snprintf(msg, sizeof msg, "run %d before-create bytes=%ld", run, sz);
    line(msg);
    call_create(create, &renderer, 1);
    snprintf(msg, sizeof msg, "run %d after-create ptr=%p ctrl=%p", run, renderer.ptr, renderer.ctrl);
    line(msg);
    if (!renderer.ptr) {
        free(bytes);
        if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
        return 0;
    }
    t0 = millis();
    ((void (*)(Renderer *, const void *, unsigned long))set_input)(
            &renderer, bytes, (unsigned long)sz);
    snprintf(msg, sizeof msg, "run %d setInput ms=%ld", run, millis() - t0);
    line(msg);
    memset(&pyramid, 0, sizeof pyramid);
    call_output(output, &renderer, &pyramid);
    levels = ((int (*)(ImagePyramid *))level_count)(&pyramid);
    image = levels > 0 ? ((void *(*)(ImagePyramid *, int))at)(&pyramid, 0) : 0;
    w = image ? ((int (*)(void *))width)(image) : 0;
    h = image ? ((int (*)(void *))height)(image) : 0;
    snprintf(msg, sizeof msg, "run %d canvas levels=%d %dx%d", run, levels, w, h);
    line(msg);
    if (w <= 0 || h <= 0 || w > 20000 || h > 20000) {
        line("canvas rejected; writeImage not called");
        if (pyr_dtor) ((void (*)(ImagePyramid *))pyr_dtor)(&pyramid);
        if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
        free(bytes);
        return 0;
    }
    if (set_prop) ((void (*)(Renderer *, int, int))set_prop)(&renderer, 12, 1);
    size.x = w;
    size.y = h;
    if (!open_sink(cxx, &os, &sb, &put)) {
        if (pyr_dtor) ((void (*)(ImagePyramid *))pyr_dtor)(&pyramid);
        if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
        free(bytes);
        return 0;
    }
    memset(&stream, 0, sizeof stream);
    stream.ptr = os;
    memset(function, 0, sizeof function);
    snprintf(msg, sizeof msg, "run %d before-writeImage %dx%d format=0", run, w, h);
    line(msg);
    t0 = millis();
    ok = ((int (*)(Renderer *, const Shared *, const PointI *, int, void *))write_image)(
            &renderer, &stream, &size, 0, function);
    dt = millis() - t0;
    pptr = *(unsigned char **)((unsigned char *)sb + SB_PPTR);
    produced = (pptr >= put && pptr <= put + PUT_CAP) ? (size_t)(pptr - put) : 0;
    {
        int head0 = produced > 0 ? put[0] : 0;
        int head1 = produced > 1 ? put[1] : 0;
        int full = pptr == put + PUT_CAP;
        int soi = produced >= 2 && head0 == 0xff && head1 == 0xd8 && !full;
        snprintf(msg, sizeof msg,
                 "run %d after-writeImage ok=%d ms=%ld bytes=%zu full=%d head=%02x%02x",
                 run, ok, dt, produced, full, head0, head1);
        line(msg);
        out = fopen(jpg, "wb");
        if (!out) {
            snprintf(msg, sizeof msg, "run %d cannot write %s", run, jpg);
            line(msg);
            soi = 0;
        } else {
            if (produced) fwrite(put, 1, produced, out);
            fclose(out);
            snprintf(msg, sizeof msg, "run %d wrote %s", run, jpg);
            line(msg);
        }
        close_sink(cxx, os, sb);
        free(put);
        if (pyr_dtor) ((void (*)(ImagePyramid *))pyr_dtor)(&pyramid);
        if (dtor) ((void (*)(Renderer *))dtor)(&renderer);
        free(bytes);
        rss("writeImage");
        return ok && soi;
    }
}

JNIEXPORT jstring JNICALL
Java_openlight_co_camera_utils_LriJpegProbe_nativeWriteImage(JNIEnv *env, jclass clazz,
                                                            jstring lri, jstring prefix) {
    const char *lri_path = (*env)->GetStringUTFChars(env, lri, 0);
    const char *out_prefix = (*env)->GetStringUTFChars(env, prefix, 0);
    char report_path[256];
    char jpg[256];
    int run;
    int passed = 0;
    (void)clazz;
    snprintf(report_path, sizeof report_path, "%s.txt", out_prefix);
    g_out = fopen(report_path, "w");
    line("writeImage-start profile=1 format=0");
    rss("write-start");
    void *cxx = must_open("/system/lib64/libc++_shared.so");
    void *ceres = must_open("/system/lib64/libceres.so");
    void *cp = must_open("/system/lib64/libcp.so");
    if (!cxx || !ceres || !cp) {
        line("dlopen incomplete; writeImage not called");
    } else {
        for (run = 1; run <= 3; run++) {
            snprintf(jpg, sizeof jpg, "%s-%d.jpg", out_prefix, run);
            if (write_once(cxx, cp, lri_path, jpg, run)) passed++;
            else break;
        }
        snprintf(jpg, sizeof jpg, "writeImage-runs passed=%d", passed);
        line(jpg);
    }
    line("writeImage-end");
    if (g_out) fclose(g_out);
    g_out = 0;
    FILE *in = fopen(report_path, "r");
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
    jstring result = (*env)->NewStringUTF(env, text ? text : "writeImage wrote no report");
    free(text);
    (*env)->ReleaseStringUTFChars(env, lri, lri_path);
    (*env)->ReleaseStringUTFChars(env, prefix, out_prefix);
    return result;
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
    line("writeImage not called from nativeProbe. outputBuffer is x8 on this libcp.");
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
