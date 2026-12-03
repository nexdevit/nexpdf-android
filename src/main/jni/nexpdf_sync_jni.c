/* JNI bridge for NexPDF Sync (NexPdfSyncJni.java). Built into libnexpdf_jni.so next to nexpdf_jni.c.
 * Strings travel as UTF-8 byte arrays (as in nexpdf_jni.c), never as Modified UTF-8 jstrings. */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "nexpdf.h"

#define SYNC_DOC(h) ((NexPdfDocument *)(uintptr_t)(h))

static void sync_throw_oom(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass c = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
    if (c) { (*env)->ThrowNew(env, c, "NexPDF Sync"); (*env)->DeleteLocalRef(env, c); }
}

/* NULL from the engine (error, see nexpdf_last_error) becomes a Java null; the string is always freed. */
static jbyteArray sync_take(JNIEnv *env, char *s) {
    if (!s) return NULL;
    jbyteArray out = NULL;
    size_t n = strlen(s);
    if (!(*env)->ExceptionCheck(env)) {
        if (n > (size_t)INT32_MAX) sync_throw_oom(env);
        else if ((out = (*env)->NewByteArray(env, (jsize)n)) != NULL && n)
            (*env)->SetByteArrayRegion(env, out, 0, (jsize)n, (const jbyte *)s);
    }
    nexpdf_free_string(s);
    return out;
}

/* NUL-terminated copy of a UTF-8 byte array; NULL for null or (with an exception pending) on failure. */
static char *sync_str_get(JNIEnv *env, jbyteArray s) {
    if (!s || (*env)->ExceptionCheck(env)) return NULL;
    jsize n = (*env)->GetArrayLength(env, s);
    char *c = malloc((size_t)n + 1);
    if (!c) { sync_throw_oom(env); return NULL; }
    if (n) (*env)->GetByteArrayRegion(env, s, 0, n, (jbyte *)c);
    c[n] = 0;
    return c;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfSyncJni_nExportJson(JNIEnv *env, jclass cls, jlong h, jlong since) {
    (void)cls;
    return sync_take(env, nexpdf_sync_export_json(SYNC_DOC(h), (uint64_t)since));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfSyncJni_nExportLocalJson(JNIEnv *env, jclass cls, jlong h, jlong since) {
    (void)cls;
    return sync_take(env, nexpdf_sync_export_local_json(SYNC_DOC(h), (uint64_t)since));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfSyncJni_nApplyJson(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls;
    char *j = sync_str_get(env, json);
    if ((*env)->ExceptionCheck(env)) { free(j); return NULL; }
    jbyteArray r = sync_take(env, nexpdf_sync_apply_json(SYNC_DOC(h), j));
    free(j);
    return r;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfSyncJni_nSnapshotJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls;
    return sync_take(env, nexpdf_sync_snapshot_json(SYNC_DOC(h)));
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfSyncJni_nSetClientId(JNIEnv *env, jclass cls, jlong h, jbyteArray id) {
    (void)cls;
    char *c = sync_str_get(env, id);
    if ((*env)->ExceptionCheck(env)) { free(c); return 0; }
    jint r = nexpdf_sync_set_client_id(SYNC_DOC(h), c);
    free(c);
    return r;
}
