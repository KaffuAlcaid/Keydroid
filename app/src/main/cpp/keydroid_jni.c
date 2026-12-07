// SPDX-License-Identifier: MIT
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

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
