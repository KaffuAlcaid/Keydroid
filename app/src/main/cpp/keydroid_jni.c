// SPDX-License-Identifier: MIT
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <android/log.h>

extern char *game_probe_json(const char *root, const char *nls, const char *cover_cache_dir);
extern char *game_scan_json(const char *path, int32_t depth, const char *cover_cache_dir);
extern void game_string_free(char *ptr);

static void throw_java(JNIEnv *env, const char *type, const char *message) {
    jclass cls = (*env)->FindClass(env, type);
    if (cls != NULL) (*env)->ThrowNew(env, cls, message);
}

// On success, NULL represents an omitted optional argument. A non-NULL
// buffer belongs to the caller, including when a later argument fails.
static int copy_arg(JNIEnv *env, jbyteArray bytes, int required, char **out) {
    if (bytes == NULL) {
        if (!required) return 1;
        throw_java(env, "java/lang/IllegalArgumentException", "Root path is required");
        return 0;
    }
    jsize size = (*env)->GetArrayLength(env, bytes);
    *out = malloc((size_t)size + 1);
    if (*out == NULL) {
        throw_java(env, "java/lang/OutOfMemoryError", "Unable to copy UTF-8 argument");
        return 0;
    }
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)*out);
    if ((*env)->ExceptionCheck(env)) return 0;
    if (memchr(*out, '\0', (size_t)size) != NULL) {
        throw_java(env, "java/lang/IllegalArgumentException", "Embedded NUL in UTF-8 argument");
        return 0;
    }
    (*out)[size] = '\0';
    return 1;
}

static jbyteArray take_json(JNIEnv *env, char *ptr) {
    if (ptr == NULL) {
        throw_java(env, "java/lang/IllegalStateException", "game_launcher returned NULL");
        return NULL;
    }
    size_t size = strlen(ptr);
    jbyteArray result = NULL;
    if (size > INT32_MAX) {
        throw_java(env, "java/lang/OutOfMemoryError", "JSON exceeds JNI array limit");
    } else {
        result = (*env)->NewByteArray(env, (jsize)size);
        if (result != NULL) {
            (*env)->SetByteArrayRegion(env, result, 0, (jsize)size, (const jbyte *)ptr);
        }
    }
    game_string_free(ptr);
    return result;
}

JNIEXPORT jbyteArray JNICALL Java_moe_keydroid_app_NativeProbe_probeJson(
    JNIEnv *env, jobject self, jbyteArray root, jbyteArray nls, jbyteArray cache) {
    (void)self;
    char *r = NULL, *n = NULL, *c = NULL;
    jbyteArray result = NULL;
    if (copy_arg(env, root, 1, &r) && copy_arg(env, nls, 0, &n) && copy_arg(env, cache, 0, &c))
        result = take_json(env, game_probe_json(r, n, c));
    free(c);
    free(n);
    free(r);
    return result;
}

JNIEXPORT jbyteArray JNICALL Java_moe_keydroid_app_NativeProbe_scanJson(
    JNIEnv *env, jobject self, jbyteArray root, jint depth, jbyteArray cache) {
    (void)self;
    char *r = NULL, *c = NULL;
    jbyteArray result = NULL;
    if (copy_arg(env, root, 1, &r) && copy_arg(env, cache, 0, &c))
        result = take_json(env, game_scan_json(r, depth, c));
    free(c);
    free(r);
    return result;
}

typedef void (*DialogFn)(void *, uint64_t, int32_t, const char *, const char *);
extern void siglus_android_init_context(void *, void *);
extern void *siglus_android_create(void *, uint32_t, uint32_t, double, const char *);
extern int32_t siglus_android_step(void *, uint32_t);
extern void siglus_android_resize(void *, uint32_t, uint32_t);
// android_host.rs is authoritative: zero rejects the replacement (including NULL).
extern int32_t siglus_android_set_surface(void *, void *, uint32_t, uint32_t);
extern void siglus_android_touch(void *, int32_t, double, double);
extern void siglus_android_key_down(void *, int32_t);
extern void siglus_android_key_up(void *, int32_t);
extern void siglus_android_key_event(void *, int32_t, const char *, int32_t);
extern void siglus_android_set_native_messagebox_callback(void *, DialogFn, void *);
extern void siglus_android_submit_messagebox_result(void *, uint64_t, int64_t);
extern void siglus_android_destroy(void *);
extern int32_t game_add_font_file(const char *);
extern void *game_fb_open(const char *, const char *, const char *, char **);
extern int32_t game_fb_step(void *, uint32_t);
extern const uint8_t *game_fb_frame(void *, uint32_t *, uint32_t *);
extern void game_fb_pointer_move(void *, int32_t, int32_t);
extern void game_fb_pointer_button(void *, int32_t, int32_t);
extern void game_fb_wheel(void *, int32_t);
extern void game_fb_key(void *, uint32_t, int32_t);
extern void game_fb_text(void *, const char *);
extern const char *game_fb_title(void *);
extern void game_fb_close(void *);

#define PLAYER(name) Java_moe_keydroid_app_NativePlayer_##name
#define PTR(id) ((void *)(intptr_t)(id))
typedef struct {
    void *host;
    ANativeWindow *window;
    jobject listener;
    jmethodID dialog;
    JNIEnv *owner; // Callback is invoked synchronously by host.step on the owner thread.
    int fallback;
    uint64_t request;
} Siglus;

static jstring java_string(JNIEnv *env, const char *s) {
    if (!s) return NULL;
    size_t n = strlen(s);
    if (n > INT32_MAX) { throw_java(env, "java/lang/IllegalArgumentException", "String too long"); return NULL; }
    jbyteArray bytes = (*env)->NewByteArray(env, (jsize)n);
    if (!bytes) return NULL;
    (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)n, (const jbyte *)s);
    if ((*env)->ExceptionCheck(env)) return NULL;
    jclass cls = (*env)->FindClass(env, "java/lang/String");
    if (!cls) return NULL;
    jmethodID ctor = (*env)->GetMethodID(env, cls, "<init>", "([BLjava/lang/String;)V");
    if (!ctor) return NULL;
    jstring charset = (*env)->NewStringUTF(env, "UTF-8");
    return charset ? (*env)->NewObject(env, cls, ctor, bytes, charset) : NULL;
}

JNIEXPORT void JNICALL PLAYER(initAndroidContext)(JNIEnv *env, jobject self, jobject context) {
    (void)self;
    // The upstream Once retains this reference for the lifetime of this player process.
    static jobject application;
    if (application) return;
    JavaVM *vm;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK) {
        throw_java(env, "java/lang/IllegalStateException", "No Java VM");
        return;
    }
    application = (*env)->NewGlobalRef(env, context);
    if (application) siglus_android_init_context(vm, application);
}

JNIEXPORT jlong JNICALL PLAYER(create)(JNIEnv *env, jobject self, jobject surface,
        jint w, jint h, jdouble scale, jbyteArray path) {
    (void)self;
    char *root = NULL;
    if (!copy_arg(env, path, 1, &root)) { free(root); return 0; }
    Siglus *s = calloc(1, sizeof(*s));
    if (!s) {
        free(root);
        throw_java(env, "java/lang/OutOfMemoryError", "Cannot allocate Siglus state");
        return 0;
    }
    s->owner = env;
    s->window = ANativeWindow_fromSurface(env, surface);
    if (s->window) s->host = siglus_android_create(s->window, w, h, scale, root);
    free(root);
    if (!s->host) {
        if (s->window) ANativeWindow_release(s->window);
        free(s);
        return 0;
    }
    return (jlong)(intptr_t)s;
}

static void dialog_request(void *user, uint64_t id, int32_t kind, const char *title, const char *body) {
    Siglus *s = user;
    JNIEnv *env = s->owner;
    if ((*env)->PushLocalFrame(env, 16) == JNI_OK) {
        jstring t = java_string(env, title ? title : "");
        jstring b = t ? java_string(env, body ? body : "") : NULL;
        if (b) (*env)->CallVoidMethod(env, s->listener, s->dialog, (jlong)id, (jint)kind, t, b);
        (*env)->PopLocalFrame(env, NULL);
    }
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        __android_log_print(ANDROID_LOG_ERROR, "KeydroidPlayer", "Cannot deliver dialog; cancelling");
        s->request = id;
        s->fallback = kind == 3 ? 3 : (kind == 1 || kind == 2 ? 2 : 1);
    }
}

JNIEXPORT void JNICALL PLAYER(setMessageboxCallback)(JNIEnv *env, jobject self, jlong id, jobject listener) {
    (void)self;
    Siglus *s = PTR(id);
    jclass cls = (*env)->GetObjectClass(env, listener);
    if (!cls) return;
    jmethodID method = (*env)->GetMethodID(env, cls, "onMessagebox", "(JILjava/lang/String;Ljava/lang/String;)V");
    if (!method) return;
    jobject ref = (*env)->NewGlobalRef(env, listener);
    if (!ref) return;
    if (s->listener) (*env)->DeleteGlobalRef(env, s->listener);
    s->listener = ref;
    s->dialog = method;
    siglus_android_set_native_messagebox_callback(s->host, dialog_request, s);
}

JNIEXPORT void JNICALL PLAYER(submitMessageboxResult)(JNIEnv *env, jobject self, jlong id, jlong request, jint value) {
    Siglus *s = PTR(id);
    siglus_android_submit_messagebox_result(s->host, (uint64_t)request, value);
}
JNIEXPORT jint JNICALL PLAYER(step)(JNIEnv *env, jobject self, jlong id, jint dt) {
    Siglus *s = PTR(id);
    jint result = siglus_android_step(s->host, dt);
    if (s->fallback) {
        siglus_android_submit_messagebox_result(s->host, s->request, s->fallback - 1);
        s->fallback = 0;
    }
    return result;
}
JNIEXPORT jboolean JNICALL PLAYER(setSurface)(JNIEnv *env, jobject self, jlong id, jobject surface, jint w, jint h) {
    Siglus *s = PTR(id);
    if (!surface) return JNI_FALSE;
    ANativeWindow *next = ANativeWindow_fromSurface(env, surface);
    if (!next) return JNI_FALSE;
    if (!siglus_android_set_surface(s->host, next, w, h)) {
        ANativeWindow_release(next);
        return JNI_FALSE;
    }
    ANativeWindow_release(s->window);
    s->window = next;
    return JNI_TRUE;
}
JNIEXPORT void JNICALL PLAYER(resize)(JNIEnv *env, jobject self, jlong id, jint w, jint h) {
    siglus_android_resize(((Siglus *)PTR(id))->host, w, h);
}
JNIEXPORT void JNICALL PLAYER(touch)(JNIEnv *env, jobject self, jlong id, jint phase, jdouble x, jdouble y) {
    siglus_android_touch(((Siglus *)PTR(id))->host, phase, x, y);
}
JNIEXPORT void JNICALL PLAYER(keyDown)(JNIEnv *env, jobject self, jlong id, jint k) {
    siglus_android_key_down(((Siglus *)PTR(id))->host, k);
}
JNIEXPORT void JNICALL PLAYER(keyUp)(JNIEnv *env, jobject self, jlong id, jint k) {
    siglus_android_key_up(((Siglus *)PTR(id))->host, k);
}
JNIEXPORT void JNICALL PLAYER(keyEvent)(JNIEnv *env, jobject self, jlong id, jint k, jbyteArray text, jboolean repeat) {
    char *str = NULL;
    if (copy_arg(env, text, 0, &str)) siglus_android_key_event(((Siglus *)PTR(id))->host, k, str, repeat);
    free(str);
}
JNIEXPORT void JNICALL PLAYER(destroy)(JNIEnv *env, jobject self, jlong id) {
    Siglus *s = PTR(id);
    if (!s) return;
    siglus_android_set_native_messagebox_callback(s->host, NULL, NULL);
    siglus_android_destroy(s->host);
    if (s->listener) (*env)->DeleteGlobalRef(env, s->listener);
    ANativeWindow_release(s->window);
    free(s);
}

JNIEXPORT jboolean JNICALL PLAYER(addFontFile)(JNIEnv *env, jobject self, jbyteArray path) {
    char *p = NULL;
    int ok = copy_arg(env, path, 1, &p) && game_add_font_file(p) == 0;
    free(p);
    return ok;
}
JNIEXPORT jlong JNICALL PLAYER(fbOpen)(JNIEnv *env, jobject self, jbyteArray path, jbyteArray engine, jbyteArray nls) {
    char *p = NULL, *e = NULL, *n = NULL, *error = NULL;
    void *handle = NULL;
    if (copy_arg(env, path, 1, &p) && copy_arg(env, engine, 1, &e) && copy_arg(env, nls, 0, &n)) {
        handle = game_fb_open(p, e, n, &error);
        if (!handle) {
            jstring msg = java_string(env, error ? error : "Unable to open game");
            jclass cls = msg ? (*env)->FindClass(env, "java/io/IOException") : NULL;
            jmethodID ctor = cls ? (*env)->GetMethodID(env, cls, "<init>", "(Ljava/lang/String;)V") : NULL;
            jthrowable ex = ctor ? (*env)->NewObject(env, cls, ctor, msg) : NULL;
            if (ex) (*env)->Throw(env, ex);
        }
    }
    if (error) game_string_free(error);
    free(n); free(e); free(p);
    return (jlong)(intptr_t)handle;
}
JNIEXPORT jint JNICALL PLAYER(fbStep)(JNIEnv *env, jobject self, jlong id, jint dt) {
    return game_fb_step(PTR(id), dt);
}
JNIEXPORT jobject JNICALL PLAYER(fbRenderToBitmap)(JNIEnv *env, jobject self, jlong id, jobject bitmap) {
    uint32_t w = 0, h = 0;
    const uint8_t *src = game_fb_frame(PTR(id), &w, &h);
    if (!src || !w || !h) return NULL;
    // The upstream length check multiplies as u32; reject any overflowing frame.
    if ((uint64_t)w * h > UINT32_MAX / 4 || w > INT32_MAX || h > INT32_MAX) {
        throw_java(env, "java/lang/IllegalStateException", "Invalid framebuffer dimensions"); return NULL;
    }
    AndroidBitmapInfo info;
    if (!bitmap || AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.width != w || info.height != h || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        jclass cls = (*env)->GetObjectClass(env, self);
        jmethodID allocate = cls ? (*env)->GetMethodID(env, cls, "allocateBitmap", "(II)Landroid/graphics/Bitmap;") : NULL;
        bitmap = allocate ? (*env)->CallObjectMethod(env, self, allocate, (jint)w, (jint)h) : NULL;
        if ((*env)->ExceptionCheck(env) || !bitmap) return NULL;
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return NULL;
    }
    void *pixels;
    if (info.stride < w * 4 || AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        if (!(*env)->ExceptionCheck(env)) throw_java(env, "java/lang/IllegalStateException", "Cannot lock framebuffer bitmap");
        return NULL;
    }
    for (uint32_t y = 0; y < h; ++y) {
        uint8_t *row = (uint8_t *)pixels + (size_t)y * info.stride;
        memcpy(row, src + (size_t)y * w * 4, (size_t)w * 4);
        for (uint32_t x = 0; x < w; ++x) row[x * 4 + 3] = 255;
    }
    if (AndroidBitmap_unlockPixels(env, bitmap) != ANDROID_BITMAP_RESULT_SUCCESS && !(*env)->ExceptionCheck(env))
        throw_java(env, "java/lang/IllegalStateException", "Cannot unlock framebuffer bitmap");
    return bitmap;
}
JNIEXPORT void JNICALL PLAYER(fbPointerMove)(JNIEnv *env, jobject self, jlong id, jint x, jint y) {
    game_fb_pointer_move(PTR(id), x, y);
}
JNIEXPORT void JNICALL PLAYER(fbPointerButton)(JNIEnv *env, jobject self, jlong id, jint button, jboolean down) {
    game_fb_pointer_button(PTR(id), button, down);
}
JNIEXPORT void JNICALL PLAYER(fbWheel)(JNIEnv *env, jobject self, jlong id, jboolean up) {
    game_fb_wheel(PTR(id), up);
}
JNIEXPORT void JNICALL PLAYER(fbKey)(JNIEnv *env, jobject self, jlong id, jint code, jboolean down) {
    game_fb_key(PTR(id), code, down);
}
JNIEXPORT void JNICALL PLAYER(fbText)(JNIEnv *env, jobject self, jlong id, jbyteArray text) {
    char *s = NULL;
    if (copy_arg(env, text, 1, &s)) game_fb_text(PTR(id), s);
    free(s);
}
JNIEXPORT jstring JNICALL PLAYER(fbTitle)(JNIEnv *env, jobject self, jlong id) {
    return java_string(env, game_fb_title(PTR(id)));
}
JNIEXPORT void JNICALL PLAYER(fbClose)(JNIEnv *env, jobject self, jlong id) { game_fb_close(PTR(id)); }
