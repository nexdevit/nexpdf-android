/* JNI bridge for nexpdf_set_tsa_callback (NexPdfTsa.java). Built into libnexpdf_jni.so next to nexpdf_jni.c.
 *
 * The Java callback is held as a global ref (its address is the C user_data) while registered.
 * The C trampoline may run on any thread calling NexPDF: it attaches that thread to the JVM when
 * needed, calls Callback.timestamp(byte[]), and copies the answer to a per-thread malloc buffer
 * kept until that thread's next callback (NexPDF copies it as soon as the callback returns).
 * Codes: 1 the Java callback threw, 2 null / empty answer, 3 the callback was replaced or
 * cleared meanwhile, 4 the thread could not be attached, 5 out of memory. */
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "nexpdf.h"

static JavaVM *tsa_vm;
static jobject tsa_callback;   /* global ref, or NULL */
static jmethodID tsa_method;   /* Callback.timestamp([B)[B */
static pthread_mutex_t tsa_lock = PTHREAD_MUTEX_INITIALIZER;

/* The last answer of this thread: { size_t len; bytes }. */
static pthread_key_t tsa_answer_key;
static pthread_once_t tsa_answer_once = PTHREAD_ONCE_INIT;

static void tsa_answer_init(void) { pthread_key_create(&tsa_answer_key, free); }

static int32_t tsa_trampoline(const uint8_t *request, size_t len, void *user_data, const uint8_t **out_token, size_t *out_len) {
    JNIEnv *env = NULL;
    int attached = 0;
    if ((*tsa_vm)->GetEnv(tsa_vm, (void **)&env, JNI_VERSION_1_6) == JNI_EDETACHED) {
#ifdef __ANDROID__
        if ((*tsa_vm)->AttachCurrentThread(tsa_vm, &env, NULL) != JNI_OK) return 4;
#else
        if ((*tsa_vm)->AttachCurrentThread(tsa_vm, (void **)&env, NULL) != JNI_OK) return 4;
#endif
        attached = 1;
    }
    if (!env) return 4;
    int32_t code = 0;
    /* A local ref taken under the lock keeps the callback alive even if it is cleared meanwhile. */
    pthread_mutex_lock(&tsa_lock);
    jobject cb = (tsa_callback && user_data == (void *)tsa_callback) ? (*env)->NewLocalRef(env, tsa_callback) : NULL;
    jmethodID mid = tsa_method;
    pthread_mutex_unlock(&tsa_lock);
    if (!cb) {
        code = 3;
        goto done;
    }
    jbyteArray req = (*env)->NewByteArray(env, (jsize)len);
    if (!req) {
        (*env)->ExceptionClear(env);
        code = 5;
        goto release_cb;
    }
    if (len) (*env)->SetByteArrayRegion(env, req, 0, (jsize)len, (const jbyte *)request);
    jbyteArray answer = (jbyteArray)(*env)->CallObjectMethod(env, cb, mid, req);
    (*env)->DeleteLocalRef(env, req);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        code = 1;
    } else if (!answer || (*env)->GetArrayLength(env, answer) == 0) {
        code = 2;
    } else {
        jsize n = (*env)->GetArrayLength(env, answer);
        pthread_once(&tsa_answer_once, tsa_answer_init);
        free(pthread_getspecific(tsa_answer_key));
        uint8_t *buf = malloc((size_t)n);
        pthread_setspecific(tsa_answer_key, buf);
        if (!buf) {
            code = 5;
        } else {
            (*env)->GetByteArrayRegion(env, answer, 0, n, (jbyte *)buf);
            *out_token = buf;
            *out_len = (size_t)n;
        }
    }
    if (answer) (*env)->DeleteLocalRef(env, answer);
release_cb:
    (*env)->DeleteLocalRef(env, cb);
done:
    if (attached) (*tsa_vm)->DetachCurrentThread(tsa_vm);
    return code;
}

JNIEXPORT void JNICALL Java_com_nexdevit_nexpdf_NexPdfTsa_nativeSetCallback(JNIEnv *env, jclass cls, jobject callback) {
    (void)cls;
    jmethodID mid = NULL;
    if (callback) {
        jclass iface = (*env)->FindClass(env, "com/nexdevit/nexpdf/NexPdfTsa$Callback");
        if (!iface) return; /* NoClassDefFoundError pending */
        mid = (*env)->GetMethodID(env, iface, "timestamp", "([B)[B");
        (*env)->DeleteLocalRef(env, iface);
        if (!mid) return;
        if (!tsa_vm && (*env)->GetJavaVM(env, &tsa_vm) != JNI_OK) return;
    }
    jobject ref = callback ? (*env)->NewGlobalRef(env, callback) : NULL;
    pthread_mutex_lock(&tsa_lock);
    jobject old = tsa_callback;
    tsa_callback = ref;
    tsa_method = mid;
    if (ref) nexpdf_set_tsa_callback(tsa_trampoline, (void *)ref);
    else nexpdf_set_tsa_callback(NULL, NULL);
    pthread_mutex_unlock(&tsa_lock);
    if (old) (*env)->DeleteGlobalRef(env, old);
}
