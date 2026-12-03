/* Hand-written JNI bridge (class NexPdfJni).
 *
 * Conventions, shared with the generated bridge (nexpdf_generated_jni.c):
 *  - Strings travel as UTF-8 byte arrays in both directions, never as jstring: JNI's
 *    GetStringUTFChars / NewStringUTF use Modified UTF-8, which mangles 4-byte characters and
 *    U+0000. Java passes NUL-terminated arrays (Gen.cstr); a null array is a NULL C string. Strings
 *    come back as byte arrays without the NUL; NULL from the engine is a null array.
 *  - Every JNI allocation is checked. When one fails an OutOfMemoryError is pending: no further JNI
 *    call is made except releases, engine buffers are still freed, and the Java caller sees the
 *    exception.
 *  - Engine buffers (NexPdfBytes, char *) are always freed, whatever happens on the Java side. */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "nexpdf.h"

static void throw_oom(JNIEnv *env, const char *what) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass c = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
    if (c) { (*env)->ThrowNew(env, c, what); (*env)->DeleteLocalRef(env, c); }
}

/* Copies n bytes into a new Java array; NULL (with an exception pending) on failure. */
static jbyteArray new_bytes(JNIEnv *env, const void *p, size_t n) {
    if ((*env)->ExceptionCheck(env)) return NULL;
    if (n > (size_t)INT32_MAX) { throw_oom(env, "NexPDF result larger than a Java array"); return NULL; }
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)n);
    if (!arr) return NULL; /* OutOfMemoryError pending */
    if (n) (*env)->SetByteArrayRegion(env, arr, 0, (jsize)n, (const jbyte *)p);
    return arr;
}

/* Engine bytes -> Java byte[] (empty when the engine returned none); the engine buffer is always freed. */
static jbyteArray bytes_to_jbytearray(JNIEnv *env, NexPdfBytes buf) {
    jbyteArray arr = new_bytes(env, buf.ptr, buf.ptr ? buf.len : 0);
    if (buf.ptr) nexpdf_free_bytes(buf);
    return arr;
}

/* Engine UTF-8 string -> Java byte[] (null for NULL); the engine string is always freed. */
static jbyteArray take_string(JNIEnv *env, char *s) {
    if (!s) return NULL;
    jbyteArray out = new_bytes(env, s, strlen(s));
    nexpdf_free_string(s);
    return out;
}

/* NUL-terminated copy of a Java UTF-8 byte array (null array -> NULL); free with str_release.
 * NULL with an OutOfMemoryError pending when the copy cannot be made (STR_FAILED). */
static const char *str_get(JNIEnv *env, jbyteArray s) {
    if (!s || (*env)->ExceptionCheck(env)) return NULL;
    jsize n = (*env)->GetArrayLength(env, s);
    char *c = malloc((size_t)n + 1);
    if (!c) { throw_oom(env, "NexPDF string argument"); return NULL; }
    if (n) (*env)->GetByteArrayRegion(env, s, 0, n, (jbyte *)c);
    c[n] = 0;
    return c;
}
static void str_release(JNIEnv *env, jbyteArray s, const char *c) {
    (void)env; (void)s;
    free((void *)c);
}
/* A string argument that was given but could not be copied. */
#define STR_FAILED(s, c) ((s) != NULL && (c) == NULL)

/* A Java byte[] pinned for one call (null array -> NULL pointer, length 0). JB_FAILED when the
 * array was given but could not be pinned (OutOfMemoryError pending): do not call the engine. */
typedef struct { jbyteArray arr; jbyte *ptr; jsize len; } JBytes;
static JBytes jbytes_get(JNIEnv *env, jbyteArray a) {
    JBytes b = { a, NULL, 0 };
    if (a && !(*env)->ExceptionCheck(env)) {
        b.len = (*env)->GetArrayLength(env, a);
        b.ptr = (*env)->GetByteArrayElements(env, a, NULL);
        if (!b.ptr) b.len = 0;
    }
    return b;
}
static void jbytes_release(JNIEnv *env, JBytes b) {
    if (b.arr && b.ptr) (*env)->ReleaseByteArrayElements(env, b.arr, b.ptr, JNI_ABORT);
}
#define JB(b) ((const uint8_t *)(b).ptr), ((size_t)(b).len)
#define JB_FAILED(b) ((b).arr != NULL && (b).ptr == NULL)
/* True when an argument could not be converted: an exception is pending, skip the engine call. */
#define PENDING() ((*env)->ExceptionCheck(env))
static const NexPdfBytes NO_BYTES = { NULL, 0 };

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nVersion(JNIEnv *env, jclass cls) {
    (void)cls;
    const char *v = nexpdf_version(); /* static, not freed */
    return v ? new_bytes(env, v, strlen(v)) : NULL;
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openBytes(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls;
    JBytes b = jbytes_get(env, data);
    if (JB_FAILED(b)) return 0;
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_open_bytes(JB(b));
    jbytes_release(env, b);
    return (jlong)(uintptr_t)doc;
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nFromHtml(JNIEnv *env, jclass cls, jbyteArray html) {
    (void)cls;
    const char *cstr = str_get(env, html);
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_from_html(cstr);
    str_release(env, html, cstr);
    return (jlong)(uintptr_t)doc;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_saveBytes(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_save_bytes((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT void JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_free(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    nexpdf_free((NexPdfDocument *)(uintptr_t)handle);
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageCount(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return (jint)nexpdf_page_count((const NexPdfDocument *)(uintptr_t)handle);
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExtractPageText(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_string(env, nexpdf_extract_page_text((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExtractMarkdown(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return take_string(env, nexpdf_extract_markdown((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nToJson(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return take_string(env, nexpdf_to_json((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_toDocx(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_to_docx((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_toXlsx(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_to_xlsx((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_toPptx(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_to_pptx((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openOffice(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls;
    if (data == NULL) return 0;
    JBytes b = jbytes_get(env, data);
    if (JB_FAILED(b)) return 0;
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_open_office(JB(b));
    jbytes_release(env, b);
    return (jlong)(uintptr_t)doc;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_renderPagePng(JNIEnv *env, jclass cls, jlong handle, jint page, jdouble dpi) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_render_page_png((const NexPdfDocument *)(uintptr_t)handle, (size_t)page, (double)dpi));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddWatermark(JNIEnv *env, jclass cls, jlong handle, jbyteArray text) {
    (void)cls;
    const char *cstr = str_get(env, text);
    int32_t ok = PENDING() ? 0 : nexpdf_add_watermark((NexPdfDocument *)(uintptr_t)handle, cstr);
    str_release(env, text, cstr);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nEncryptAes256(JNIEnv *env, jclass cls, jlong handle, jbyteArray u, jbyteArray o) {
    (void)cls;
    const char *cu = str_get(env, u);
    const char *co = str_get(env, o);
    int32_t ok = PENDING() ? 0 : nexpdf_encrypt_aes256((NexPdfDocument *)(uintptr_t)handle, cu, co);
    str_release(env, u, cu);
    str_release(env, o, co);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_convertPdfA(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return nexpdf_convert_pdfa((NexPdfDocument *)(uintptr_t)handle) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_reversePages(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return nexpdf_reverse_pages((NexPdfDocument *)(uintptr_t)handle) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_rotatePage(JNIEnv *env, jclass cls, jlong handle, jint page, jint deg) {
    (void)env; (void)cls;
    return nexpdf_rotate_page((NexPdfDocument *)(uintptr_t)handle, (size_t)page, (int32_t)deg) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addBlankPage(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return nexpdf_add_blank_page((NexPdfDocument *)(uintptr_t)handle) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_deletePage(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)env; (void)cls;
    return nexpdf_delete_page((NexPdfDocument *)(uintptr_t)handle, (size_t)page) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_trimMemory(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return (jlong)nexpdf_trim_memory((NexPdfDocument *)(uintptr_t)handle);
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_memoryUsageBytes(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    return (jlong)nexpdf_memory_usage_bytes((const NexPdfDocument *)(uintptr_t)handle);
}

JNIEXPORT jdouble JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageWidth(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)env; (void)cls;
    return (jdouble)nexpdf_page_width((const NexPdfDocument *)(uintptr_t)handle, (size_t)page);
}

JNIEXPORT jdouble JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageHeight(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)env; (void)cls;
    return (jdouble)nexpdf_page_height((const NexPdfDocument *)(uintptr_t)handle, (size_t)page);
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_renderThumbPng(JNIEnv *env, jclass cls, jlong handle, jint page, jint maxDim) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_render_thumb_png((const NexPdfDocument *)(uintptr_t)handle, (size_t)page, (uint32_t)maxDim));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddAnnotation(
    JNIEnv *env, jclass cls, jlong handle, jint page, jbyteArray kind, jbyteArray colorHex,
    jdouble opacity, jbyteArray contents, jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ck = str_get(env, kind);
    const char *cc = str_get(env, colorHex);
    const char *ct = str_get(env, contents);
    int32_t ok = PENDING() ? 0 : nexpdf_add_annotation((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cc, opacity, ct, llx, lly, urx, ury);
    str_release(env, kind, ck);
    str_release(env, colorHex, cc);
    str_release(env, contents, ct);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddInk(
    JNIEnv *env, jclass cls, jlong handle, jint page, jbyteArray colorHex,
    jdouble strokeWidth, jdouble opacity, jbyteArray coords
) {
    (void)cls;
    const char *cc = str_get(env, colorHex);
    const char *co = str_get(env, coords);
    int32_t ok = PENDING() ? 0 : nexpdf_add_ink((NexPdfDocument *)(uintptr_t)handle, (size_t)page, cc, strokeWidth, opacity, co);
    str_release(env, colorHex, cc);
    str_release(env, coords, co);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSearchJson(JNIEnv *env, jclass cls, jlong handle, jbyteArray query) {
    (void)cls;
    const char *cq = str_get(env, query);
    char *res = PENDING() ? NULL : nexpdf_search_json((const NexPdfDocument *)(uintptr_t)handle, cq);
    str_release(env, query, cq);
    return take_string(env, res);
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPageBlocksJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_string(env, nexpdf_page_blocks_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nEditTextBlock(
    JNIEnv *env, jclass cls, jlong handle, jint page, jbyteArray text, jbyteArray colorHex,
    jdouble fontSize, jboolean bold, jboolean italic, jboolean replaceExisting,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ct = str_get(env, text);
    const char *cc = str_get(env, colorHex);
    int32_t ok = PENDING() ? 0 : nexpdf_edit_text_block(
        (NexPdfDocument *)(uintptr_t)handle, (size_t)page, ct, cc, fontSize,
        bold ? 1 : 0, italic ? 1 : 0, replaceExisting ? 1 : 0, llx, lly, urx, ury
    );
    str_release(env, text, ct);
    str_release(env, colorHex, cc);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddFormField(
    JNIEnv *env, jclass cls, jlong handle, jint page, jbyteArray kind, jbyteArray name,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ck = str_get(env, kind);
    const char *cn = str_get(env, name);
    int32_t ok = PENDING() ? 0 : nexpdf_add_form_field((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cn, llx, lly, urx, ury);
    str_release(env, kind, ck);
    str_release(env, name, cn);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_applyRedaction(
    JNIEnv *env, jclass cls, jlong handle, jint page,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury, jboolean fillWhite
) {
    (void)env; (void)cls;
    return nexpdf_apply_redaction((NexPdfDocument *)(uintptr_t)handle, (size_t)page, llx, lly, urx, ury, fillWhite ? 1 : 0) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nRedactMatches(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray query, jint mode, jboolean fillWhite
) {
    (void)cls;
    if (query == NULL) return -1;
    const char *q = str_get(env, query);
    if (q == NULL) return -1;
    int32_t n = PENDING() ? -1 : nexpdf_redact_matches((NexPdfDocument *)(uintptr_t)handle, q, mode, fillWhite ? 1 : 0);
    str_release(env, query, q);
    return n;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAutoTag(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray lang, jboolean force
) {
    (void)cls;
    const char *l = lang != NULL ? str_get(env, lang) : NULL;
    char *json = PENDING() ? NULL : nexpdf_auto_tag((NexPdfDocument *)(uintptr_t)handle, l, force ? 1 : 0);
    if (l != NULL) str_release(env, lang, l);
    if (json == NULL) return NULL;
    return take_string(env, json);
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_insertImagePages(
    JNIEnv *env, jclass cls, jlong handle, jint index, jbyteArray data
) {
    (void)cls;
    if (data == NULL) return -1;
    JBytes b = jbytes_get(env, data);
    if (JB_FAILED(b)) return -1;
    int32_t n = PENDING() ? -1 : nexpdf_insert_image_pages((NexPdfDocument *)(uintptr_t)handle, (size_t)index, JB(b));
    jbytes_release(env, b);
    return n;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_duplicatePage(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)env; (void)cls;
    return nexpdf_duplicate_page((NexPdfDocument *)(uintptr_t)handle, (size_t)page) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddLine(
    JNIEnv *env, jclass cls, jlong handle, jint page, jbyteArray kind, jbyteArray colorHex,
    jdouble opacity, jdouble strokeWidth, jdouble x1, jdouble y1, jdouble x2, jdouble y2
) {
    (void)cls;
    const char *ck = str_get(env, kind);
    const char *cc = str_get(env, colorHex);
    int32_t ok = PENDING() ? 0 : nexpdf_add_line((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cc, opacity, strokeWidth, x1, y1, x2, y2);
    str_release(env, kind, ck);
    str_release(env, colorHex, cc);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPageViewJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_string(env, nexpdf_page_view_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAnnotationsJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_string(env, nexpdf_annotations_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removeAnnotation(
    JNIEnv *env, jclass cls, jlong handle, jint page, jint num, jint gen
) {
    (void)env; (void)cls;
    return nexpdf_remove_annotation((NexPdfDocument *)(uintptr_t)handle, (size_t)page, (uint32_t)num, (uint16_t)gen) != 0
        ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_moveAnnotation(
    JNIEnv *env, jclass cls, jlong handle, jint num, jint gen, jdouble dx, jdouble dy
) {
    (void)env; (void)cls;
    return nexpdf_move_annotation((NexPdfDocument *)(uintptr_t)handle, (uint32_t)num, (uint16_t)gen, dx, dy) != 0
        ? JNI_TRUE : JNI_FALSE;
}

/* ---- Licensing ---- */
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nLicenseActivate(JNIEnv *env, jclass cls, jbyteArray key, jbyteArray platform, jbyteArray appId) {
    (void)cls;
    if (!key || !platform || !appId) return -1;
    const char *k = str_get(env, key);
    const char *p = str_get(env, platform);
    const char *a = str_get(env, appId);
    int32_t rc = PENDING() ? -1 : nexpdf_license_activate(k, p, a);
    str_release(env, key, k);
    str_release(env, platform, p);
    str_release(env, appId, a);
    return (jint)rc;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nLicenseStatusJson(JNIEnv *env, jclass cls) {
    (void)cls;
    return take_string(env, nexpdf_license_status_json());
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nLastError(JNIEnv *env, jclass cls) {
    (void)cls;
    return take_string(env, nexpdf_last_error());
}

/* ---- Extended API ---------------------------------------------------------------------- */
#define DOC(h) ((NexPdfDocument *)(uintptr_t)(h))
#define CDOC(h) ((const NexPdfDocument *)(uintptr_t)(h))


JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExportXfdf(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_export_xfdf(CDOC(h)));
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nImportXfdf(JNIEnv *env, jclass cls, jlong h, jbyteArray xfdf) {
    (void)cls; const char *x = str_get(env, xfdf); jint r = PENDING() ? -1 : nexpdf_import_xfdf(DOC(h), x); str_release(env, xfdf, x); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_flattenAnnotations(JNIEnv *env, jclass cls, jlong h, jint page) {
    (void)env; (void)cls; return nexpdf_flatten_annotations(DOC(h), page);
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSetAnnotationContents(JNIEnv *env, jclass cls, jlong h, jint num, jint gen, jbyteArray contents) {
    (void)cls; const char *t = str_get(env, contents);
    jboolean r = !PENDING() && nexpdf_set_annotation_contents(DOC(h), (uint32_t)num, (uint16_t)gen, t) == 1;
    str_release(env, contents, t); return r;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nFormFieldsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_form_fields_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nFillFormField(JNIEnv *env, jclass cls, jlong h, jbyteArray name, jbyteArray value) {
    (void)cls; const char *n = str_get(env, name), *v = str_get(env, value);
    jboolean r = !PENDING() && nexpdf_fill_form_field(DOC(h), n, v) == 1;
    str_release(env, name, n); str_release(env, value, v); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_flattenForms(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_flatten_forms(DOC(h));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExportFormJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_export_form_json(CDOC(h)));
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nImportFormJson(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json); jint r = PENDING() ? -1 : nexpdf_import_form_json(DOC(h), j); str_release(env, json, j); return r;
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_recalculateForms(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_recalculate_forms(DOC(h));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExportFormFdf(JNIEnv *env, jclass cls, jlong h, jbyteArray pdfName) {
    (void)cls; const char *n = str_get(env, pdfName);
    NexPdfBytes b = PENDING() ? NO_BYTES : nexpdf_export_form_fdf(CDOC(h), n);
    str_release(env, pdfName, n); return bytes_to_jbytearray(env, b);
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_importFormFdf(JNIEnv *env, jclass cls, jlong h, jbyteArray data) {
    (void)cls;
    if (!data) return -1;
    JBytes b = jbytes_get(env, data);
    if (JB_FAILED(b)) return -1;
    jint r = PENDING() ? -1 : nexpdf_import_form_fdf(DOC(h), JB(b));
    jbytes_release(env, b);
    return r;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nExportFormXfdf(JNIEnv *env, jclass cls, jlong h, jbyteArray pdfName) {
    (void)cls; const char *n = str_get(env, pdfName);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_export_form_xfdf(CDOC(h), n));
    str_release(env, pdfName, n); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nImportFormXfdf(JNIEnv *env, jclass cls, jlong h, jbyteArray xfdf) {
    (void)cls; const char *x = str_get(env, xfdf); jint r = PENDING() ? -1 : nexpdf_import_form_xfdf(DOC(h), x); str_release(env, xfdf, x); return r;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_appendDocument(JNIEnv *env, jclass cls, jlong h, jlong other) {
    (void)env; (void)cls; return nexpdf_append_document(DOC(h), CDOC(other)) == 1;
}
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_extractPages(JNIEnv *env, jclass cls, jlong h, jintArray indices) {
    (void)cls;
    if (!indices) return 0;
    jsize n = (*env)->GetArrayLength(env, indices);
    size_t count = (size_t)n;
    uint32_t *buf = malloc(count ? count * sizeof(uint32_t) : 1);
    if (!buf) { throw_oom(env, "NexPDF page list"); return 0; }
    jint *src = (*env)->GetIntArrayElements(env, indices, NULL);
    if (!src) { free(buf); return 0; } /* OutOfMemoryError pending */
    for (size_t i = 0; i < count; i++) buf[i] = (uint32_t)src[i];
    (*env)->ReleaseIntArrayElements(env, indices, src, JNI_ABORT);
    jlong out = (jlong)(uintptr_t)nexpdf_extract_pages(CDOC(h), buf, count);
    free(buf);
    return out;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_movePage(JNIEnv *env, jclass cls, jlong h, jint from, jint to) {
    (void)env; (void)cls; return nexpdf_move_page(DOC(h), (size_t)from, (size_t)to) == 1;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_cropPage(JNIEnv *env, jclass cls, jlong h, jint page, jdouble llx, jdouble lly, jdouble urx, jdouble ury) {
    (void)env; (void)cls; return nexpdf_crop_page(DOC(h), (size_t)page, llx, lly, urx, ury) == 1;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nOutlinesJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_outlines_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSetOutlinesJson(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json); jboolean r = !PENDING() && nexpdf_set_outlines_json(DOC(h), j) == 1; str_release(env, json, j); return r;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nLayersJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_layers_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setLayerVisible(JNIEnv *env, jclass cls, jlong h, jint num, jint gen, jboolean visible) {
    (void)env; (void)cls; return nexpdf_set_layer_visible(DOC(h), (uint32_t)num, (uint16_t)gen, visible ? 1 : 0) == 1;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nMetadataJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_metadata_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSetMetadata(JNIEnv *env, jclass cls, jlong h, jbyteArray title, jbyteArray author, jbyteArray subject, jbyteArray keywords) {
    (void)cls;
    const char *t = str_get(env, title), *a = str_get(env, author), *s = str_get(env, subject), *k = str_get(env, keywords);
    jboolean r = !PENDING() && nexpdf_set_metadata(DOC(h), t, a, s, k) == 1;
    str_release(env, title, t); str_release(env, author, a); str_release(env, subject, s); str_release(env, keywords, k);
    return r;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nEncryptWithPermissions(JNIEnv *env, jclass cls, jlong h, jbyteArray user, jbyteArray owner, jint perms) {
    (void)cls; const char *u = str_get(env, user), *o = str_get(env, owner);
    jboolean r = !PENDING() && nexpdf_encrypt_with_permissions(DOC(h), u, o, (uint32_t)perms) == 1;
    str_release(env, user, u); str_release(env, owner, o); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removeWatermarks(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_remove_watermarks(DOC(h));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddHeaderFooter(JNIEnv *env, jclass cls, jlong h, jbyteArray header, jbyteArray footer, jdouble size) {
    (void)cls; const char *hd = str_get(env, header), *ft = str_get(env, footer);
    jboolean r = !PENDING() && nexpdf_add_header_footer(DOC(h), hd, ft, size) == 1;
    str_release(env, header, hd); str_release(env, footer, ft); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddBates(JNIEnv *env, jclass cls, jlong h, jbyteArray prefix, jlong start, jint digits) {
    (void)cls; const char *p = str_get(env, prefix);
    jboolean r = !PENDING() && nexpdf_add_bates(DOC(h), p, (uint64_t)start, (uint32_t)digits) == 1;
    str_release(env, prefix, p); return r;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSignPades(JNIEnv *env, jclass cls, jlong h, jbyteArray signer, jbyteArray reason, jbyteArray location) {
    (void)cls; const char *s = str_get(env, signer), *r = str_get(env, reason), *l = str_get(env, location);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_sign_pades(CDOC(h), s, r, l);
    str_release(env, signer, s); str_release(env, reason, r); str_release(env, location, l);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nVerifySignaturesJson(JNIEnv *env, jclass cls, jbyteArray pdf) {
    (void)cls;
    if (!pdf) return take_string(env, NULL);
    JBytes jb_pdf = jbytes_get(env, pdf);
    char *json = PENDING() ? NULL : nexpdf_verify_signatures_json(JB(jb_pdf));
    jbytes_release(env, jb_pdf);
    return take_string(env, json);
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nVerifySignaturesWithRootsJson(JNIEnv *env, jclass cls, jbyteArray pdf, jbyteArray roots) {
    (void)cls;
    if (!pdf) return take_string(env, NULL);
    const char *r = str_get(env, roots);
    JBytes jb_pdf = jbytes_get(env, pdf);
    char *json = PENDING() ? NULL : nexpdf_verify_signatures_with_roots_json(JB(jb_pdf), r);
    jbytes_release(env, jb_pdf);
    str_release(env, roots, r);
    return take_string(env, json);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPkcs12InfoJson(JNIEnv *env, jclass cls, jbyteArray p12, jbyteArray password) {
    (void)cls;
    if (!p12) return take_string(env, NULL);
    const char *pw = str_get(env, password);
    JBytes jb_p12 = jbytes_get(env, p12);
    char *json = PENDING() ? NULL : nexpdf_pkcs12_info_json(JB(jb_p12), pw ? pw : "");
    jbytes_release(env, jb_p12);
    str_release(env, password, pw);
    return take_string(env, json);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSignPkcs12(JNIEnv *env, jclass cls, jlong h, jbyteArray p12, jbyteArray password, jbyteArray options) {
    (void)cls;
    const char *pw = str_get(env, password), *o = str_get(env, options);
    JBytes jb_p12 = jbytes_get(env, p12);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_sign_pkcs12(CDOC(h), JB(jb_p12), pw ? pw : "", o);
    jbytes_release(env, jb_p12);
    str_release(env, password, pw); str_release(env, options, o);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addLtv(JNIEnv *env, jclass cls, jbyteArray pdf) {
    (void)cls;
    if (!pdf) return NULL;
    JBytes jb_pdf = jbytes_get(env, pdf);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_add_ltv(JB(jb_pdf));
    jbytes_release(env, jb_pdf);
    return bytes_to_jbytearray(env, out);
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nCompareJson(JNIEnv *env, jclass cls, jlong a, jlong b, jdouble dpi) {
    (void)cls; return take_string(env, nexpdf_compare_json(CDOC(a), CDOC(b), dpi));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_compareOverlayPng(JNIEnv *env, jclass cls, jlong a, jlong b, jint page, jdouble dpi) {
    (void)cls; return bytes_to_jbytearray(env, nexpdf_compare_overlay_png(CDOC(a), CDOC(b), (size_t)page, dpi));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nOptimize(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_optimize(DOC(h)));
}

/* ---- Password-protected documents ------------------------------------------------------ */
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nOpenBytesWithPassword(JNIEnv *env, jclass cls, jbyteArray pdf, jbyteArray password) {
    (void)cls;
    if (!pdf) return 0;
    JBytes jb_pdf = jbytes_get(env, pdf);
    const char *pw = str_get(env, password);
    NexPdfDocument *d = PENDING() ? NULL : nexpdf_open_bytes_with_password(JB(jb_pdf), pw);
    str_release(env, password, pw);
    jbytes_release(env, jb_pdf);
    return (jlong)(uintptr_t)d;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSecurityJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_security_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nRemovePassword(JNIEnv *env, jclass cls, jlong h, jbyteArray password) {
    (void)cls; const char *pw = str_get(env, password);
    jboolean r = !PENDING() && nexpdf_remove_password(DOC(h), pw) == 1;
    str_release(env, password, pw); return r;
}

/* ---- Content editing (page text and images) -------------------------------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nOcrJson(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_ocr(DOC(h), j));
    str_release(env, json, j); return r;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPageContentJson(JNIEnv *env, jclass cls, jlong h, jint page) {
    (void)cls; return take_string(env, nexpdf_page_content_json(CDOC(h), (size_t)page));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nEditText(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray id, jbyteArray json) {
    (void)cls; const char *i = str_get(env, id), *j = str_get(env, json);
    jboolean r = !PENDING() && nexpdf_edit_text(DOC(h), (size_t)page, i, j) == 1;
    str_release(env, id, i); str_release(env, json, j); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddPageText(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json);
    jboolean r = !PENDING() && nexpdf_add_page_text(DOC(h), (size_t)page, j) == 1;
    str_release(env, json, j); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nDeleteContent(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray id) {
    (void)cls; const char *i = str_get(env, id);
    jboolean r = !PENDING() && nexpdf_delete_content(DOC(h), (size_t)page, i) == 1;
    str_release(env, id, i); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nTransformImage(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray id, jdouble llx, jdouble lly, jdouble urx, jdouble ury) {
    (void)cls; const char *i = str_get(env, id);
    jboolean r = !PENDING() && nexpdf_transform_image(DOC(h), (size_t)page, i, llx, lly, urx, ury) == 1;
    str_release(env, id, i); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nReplaceImage(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray id, jbyteArray rgb, jint w, jint hgt) {
    (void)cls;
    if (!rgb) return JNI_FALSE;
    const char *i = str_get(env, id);
    JBytes jb_rgb = jbytes_get(env, rgb);
    jboolean r = !PENDING() && nexpdf_replace_image(DOC(h), (size_t)page, i, JB(jb_rgb), (uint32_t)w, (uint32_t)hgt) == 1;
    jbytes_release(env, jb_rgb);
    str_release(env, id, i); return r;
}

/* ---- Handwritten signature ------------------------------------------------------------ */
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddInkSignature(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray color, jdouble width, jbyteArray strokes) {
    (void)cls; const char *c = str_get(env, color), *s = str_get(env, strokes);
    jboolean r = !PENDING() && nexpdf_add_ink_signature(DOC(h), (size_t)page, c, width, s) == 1;
    str_release(env, color, c); str_release(env, strokes, s); return r;
}

/* ---- Attachments ---------------------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAttachmentsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_attachments_json(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAttachmentData(JNIEnv *env, jclass cls, jlong h, jbyteArray name) {
    (void)cls; const char *n = str_get(env, name);
    NexPdfBytes b = PENDING() ? NO_BYTES : nexpdf_attachment_data(CDOC(h), n);
    str_release(env, name, n); return bytes_to_jbytearray(env, b);
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddAttachment(JNIEnv *env, jclass cls, jlong h, jbyteArray name, jbyteArray data, jbyteArray mime, jbyteArray desc) {
    (void)cls;
    if (!data) return JNI_FALSE;
    const char *n = str_get(env, name), *m = str_get(env, mime), *d = str_get(env, desc);
    JBytes jb_data = jbytes_get(env, data);
    jboolean r = !PENDING() && nexpdf_add_attachment(DOC(h), n, JB(jb_data), m, d) == 1;
    jbytes_release(env, jb_data);
    str_release(env, name, n); str_release(env, mime, m); str_release(env, desc, d);
    return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nRemoveAttachment(JNIEnv *env, jclass cls, jlong h, jbyteArray name) {
    (void)cls; const char *n = str_get(env, name);
    jboolean r = !PENDING() && nexpdf_remove_attachment(DOC(h), n) == 1;
    str_release(env, name, n); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddFileAttachmentAnnot(JNIEnv *env, jclass cls, jlong h, jint page, jdouble x, jdouble y, jbyteArray name, jbyteArray data, jbyteArray mime, jbyteArray desc) {
    (void)cls;
    if (!data) return JNI_FALSE;
    const char *n = str_get(env, name), *m = str_get(env, mime), *d = str_get(env, desc);
    JBytes jb_data = jbytes_get(env, data);
    jboolean r = !PENDING() && nexpdf_add_file_attachment_annot(DOC(h), (size_t)page, x, y, n, JB(jb_data), m, d) == 1;
    jbytes_release(env, jb_data);
    str_release(env, name, n); str_release(env, mime, m); str_release(env, desc, d);
    return r;
}

/* ---- Viewer extras: reflow, background, image stamps, measurements ---------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nReflowHtml(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_to_reflow_html(CDOC(h), j));
    str_release(env, json, j); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSetPageBackground(JNIEnv *env, jclass cls, jlong h, jbyteArray json, jbyteArray rgb, jint w, jint hgt) {
    (void)cls; const char *j = str_get(env, json);
    jint r;
    if (rgb) {
        JBytes jb_rgb = jbytes_get(env, rgb);
        r = PENDING() ? -1 : nexpdf_set_page_background(DOC(h), j, JB(jb_rgb), (uint32_t)w, (uint32_t)hgt);
        jbytes_release(env, jb_rgb);
    } else {
        r = PENDING() ? -1 : nexpdf_set_page_background(DOC(h), j, NULL, 0, 0, 0);
    }
    str_release(env, json, j); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nRemovePageBackground(JNIEnv *env, jclass cls, jlong h, jbyteArray pages) {
    (void)cls; const char *p = str_get(env, pages);
    jint r = PENDING() ? -1 : nexpdf_remove_page_background(DOC(h), p);
    str_release(env, pages, p); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addImageStamp(JNIEnv *env, jclass cls, jlong h, jint page, jdouble llx, jdouble lly, jdouble urx, jdouble ury, jbyteArray rgba, jint w, jint hgt, jdouble opacity) {
    (void)cls;
    if (!rgba) return JNI_FALSE;
    JBytes jb_rgba = jbytes_get(env, rgba);
    jboolean r = !PENDING() && nexpdf_add_image_stamp(DOC(h), (size_t)page, llx, lly, urx, ury, JB(jb_rgba), (uint32_t)w, (uint32_t)hgt, opacity) == 1;
    jbytes_release(env, jb_rgba);
    return r;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAddMeasurement(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_add_measurement(DOC(h), (size_t)page, j));
    str_release(env, json, j); return r;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nMeasurementsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_measurements_json(CDOC(h)));
}

/* ---- One JSON entry point (React Native and other string-only bridges) ------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nInvoke(JNIEnv *env, jclass cls, jbyteArray request) {
    (void)cls; const char *r = str_get(env, request);
    jbyteArray out = take_string(env, PENDING() ? NULL : nexpdf_invoke(r));
    str_release(env, request, r); return out;
}

/* ---- Opening, saving and fonts --------------------------------------------------------- */

JNIEXPORT void JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_clearError(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; nexpdf_clear_error();
}
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openEbook(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls; if (!data) return 0;
    JBytes b = jbytes_get(env, data);
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_open_ebook(JB(b));
    jbytes_release(env, b); return (jlong)(uintptr_t)doc;
}
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openImage(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls; if (!data) return 0;
    JBytes b = jbytes_get(env, data);
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_open_image(JB(b));
    jbytes_release(env, b); return (jlong)(uintptr_t)doc;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_saveLinearized(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return bytes_to_jbytearray(env, nexpdf_save_linearized(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_registerStandardFont(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls; if (!data) return JNI_FALSE;
    JBytes b = jbytes_get(env, data);
    jboolean ok = !PENDING() && nexpdf_register_standard_font(JB(b)) == 1;
    jbytes_release(env, b); return ok;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_hasBundledFonts(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return nexpdf_has_bundled_fonts() == 1;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSubsetFonts(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_subset_fonts(DOC(h)));
}

/* ---- More export formats ----------------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nToHtml(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_to_html(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nToXml(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_to_xml(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nToCsv(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_to_csv(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nToRtf(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_to_rtf(CDOC(h)));
}

/* ---- Standards, rendering, page labels, assistant ---------------------------------------- */
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_convertPdfX(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_convert_pdfx(DOC(h)) == 1;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setOverprint(JNIEnv *env, jclass cls, jlong h, jint mode) {
    (void)env; (void)cls; return nexpdf_set_overprint(DOC(h), (int32_t)mode) == 1;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPageLabelsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_page_labels_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nSetPageLabelsJson(JNIEnv *env, jclass cls, jlong h, jbyteArray json) {
    (void)cls; const char *j = str_get(env, json);
    jboolean ok = !PENDING() && nexpdf_set_page_labels_json(DOC(h), j) == 1;
    str_release(env, json, j); return ok;
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nAskDocument(JNIEnv *env, jclass cls, jlong h, jbyteArray question, jint k, jint maxChars) {
    (void)cls; const char *q = str_get(env, question);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_ask_document(CDOC(h), q, (uint32_t)k, (uint32_t)maxChars));
    str_release(env, question, q); return r;
}

/* ---- External signing (HSM, smart card, cloud KMS) --------------------------------------- */
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nPrepareExternalSignature(JNIEnv *env, jclass cls, jlong h, jbyteArray cert, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    JBytes c = jbytes_get(env, cert);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_prepare_external_signature(CDOC(h), JB(c), o);
    jbytes_release(env, c); str_release(env, options, o);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_externalSignatureData(JNIEnv *env, jclass cls, jbyteArray prepared, jbyteArray cert) {
    (void)cls;
    JBytes p = jbytes_get(env, prepared), c = jbytes_get(env, cert);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_external_signature_data(JB(p), JB(c));
    jbytes_release(env, p); jbytes_release(env, c);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_nCompleteExternalSignature(JNIEnv *env, jclass cls, jbyteArray prepared, jbyteArray cert, jbyteArray signature, jint algorithm, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    JBytes p = jbytes_get(env, prepared), c = jbytes_get(env, cert), s = jbytes_get(env, signature);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_complete_external_signature(JB(p), JB(c), JB(s), (int32_t)algorithm, o);
    jbytes_release(env, p); jbytes_release(env, c); jbytes_release(env, s); str_release(env, options, o);
    return bytes_to_jbytearray(env, out);
}

/* ---- Templates ----------------------------------------------------------------------------- */
#define J(name) Java_com_nexdevit_nexpdf_NexPdfJni_##name

JNIEXPORT jlong JNICALL J(nTemplateDocxToPdf)(JNIEnv *env, jclass cls, jbyteArray tpl, jbyteArray data, jbyteArray options) {
    (void)cls; if (!tpl) return 0;
    const char *d = str_get(env, data), *o = str_get(env, options);
    JBytes t = jbytes_get(env, tpl);
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_template_docx_to_pdf(JB(t), d, o);
    jbytes_release(env, t); str_release(env, data, d); str_release(env, options, o);
    return (jlong)(uintptr_t)doc;
}
JNIEXPORT jbyteArray JNICALL J(nTemplateDocxFill)(JNIEnv *env, jclass cls, jbyteArray tpl, jbyteArray data) {
    (void)cls; const char *d = str_get(env, data);
    JBytes t = jbytes_get(env, tpl);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_template_docx_fill(JB(t), d);
    jbytes_release(env, t); str_release(env, data, d);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jlong JNICALL J(nTemplateHtmlToPdf)(JNIEnv *env, jclass cls, jbyteArray html, jbyteArray data, jbyteArray options) {
    (void)cls; const char *h = str_get(env, html), *d = str_get(env, data), *o = str_get(env, options);
    NexPdfDocument *doc = PENDING() ? NULL : nexpdf_template_html_to_pdf(h, d, o);
    str_release(env, html, h); str_release(env, data, d); str_release(env, options, o);
    return (jlong)(uintptr_t)doc;
}
JNIEXPORT jint JNICALL J(nTemplateFillPdf)(JNIEnv *env, jclass cls, jlong h, jbyteArray data, jbyteArray options) {
    (void)cls; const char *d = str_get(env, data), *o = str_get(env, options);
    jint r = PENDING() ? -1 : nexpdf_template_fill_pdf(DOC(h), d, o);
    str_release(env, data, d); str_release(env, options, o); return r;
}

/* ---- Document time-stamps (PAdES B-LTA) and comment threads ------------------------------ */
JNIEXPORT jbyteArray JNICALL J(nAddDocumentTimestamp)(JNIEnv *env, jclass cls, jlong h, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_add_document_timestamp(CDOC(h), o);
    str_release(env, options, o); return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL J(nAddDocumentTimestampBytes)(JNIEnv *env, jclass cls, jbyteArray pdf, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    JBytes p = jbytes_get(env, pdf);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_add_document_timestamp_bytes(JB(p), o);
    jbytes_release(env, p); str_release(env, options, o);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL J(nPrepareDocumentTimestamp)(JNIEnv *env, jclass cls, jlong h, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_prepare_document_timestamp(CDOC(h), o);
    str_release(env, options, o); return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL J(nDocumentTimestampRequest)(JNIEnv *env, jclass cls, jbyteArray prepared, jbyteArray hash) {
    (void)cls; const char *a = str_get(env, hash);
    JBytes p = jbytes_get(env, prepared);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_document_timestamp_request(JB(p), a);
    jbytes_release(env, p); str_release(env, hash, a);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL J(completeDocumentTimestamp)(JNIEnv *env, jclass cls, jbyteArray prepared, jbyteArray token) {
    (void)cls;
    JBytes p = jbytes_get(env, prepared), t = jbytes_get(env, token);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_complete_document_timestamp(JB(p), JB(t));
    jbytes_release(env, p); jbytes_release(env, t);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jint JNICALL J(nReplyToAnnotation)(JNIEnv *env, jclass cls, jlong h, jint page, jint num, jint gen, jbyteArray author, jbyteArray text) {
    (void)cls; const char *a = str_get(env, author), *t = str_get(env, text);
    jint r = PENDING() ? -1 : nexpdf_reply_to_annotation(DOC(h), (size_t)page, (uint32_t)num, (uint16_t)gen, a, t);
    str_release(env, author, a); str_release(env, text, t); return r;
}
JNIEXPORT jbyteArray JNICALL J(nAnnotationRepliesJson)(JNIEnv *env, jclass cls, jlong h, jint page, jint num, jint gen) {
    (void)cls; return take_string(env, nexpdf_annotation_replies_json(CDOC(h), (size_t)page, (uint32_t)num, (uint16_t)gen));
}
JNIEXPORT jint JNICALL J(nSetAnnotationState)(JNIEnv *env, jclass cls, jlong h, jint page, jint num, jint gen, jbyteArray author, jbyteArray state) {
    (void)cls; const char *a = str_get(env, author), *s = str_get(env, state);
    jint r = PENDING() ? -1 : nexpdf_set_annotation_state(DOC(h), (size_t)page, (uint32_t)num, (uint16_t)gen, a, s);
    str_release(env, author, a); str_release(env, state, s); return r;
}

/* ---- Structured data extraction ---------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL J(nExtractTablesJson)(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_extract_tables_json(CDOC(h), (int32_t)page, o));
    str_release(env, options, o); return r;
}
JNIEXPORT jbyteArray JNICALL J(nExtractKeyValuesJson)(JNIEnv *env, jclass cls, jlong h, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_extract_key_values_json(CDOC(h), o));
    str_release(env, options, o); return r;
}
JNIEXPORT jbyteArray JNICALL J(nExtractionPromptJson)(JNIEnv *env, jclass cls, jlong h, jbyteArray schema, jbyteArray options) {
    (void)cls; const char *s = str_get(env, schema), *o = str_get(env, options);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_extraction_prompt_json(CDOC(h), s, o));
    str_release(env, schema, s); str_release(env, options, o); return r;
}
JNIEXPORT jbyteArray JNICALL J(nExtractionValidateJson)(JNIEnv *env, jclass cls, jlong h, jbyteArray schema, jbyteArray answer) {
    (void)cls; const char *s = str_get(env, schema), *a = str_get(env, answer);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_extraction_validate_json(CDOC(h), s, a));
    str_release(env, schema, s); str_release(env, answer, a); return r;
}
JNIEXPORT jbyteArray JNICALL J(nClassifyDocumentJson)(JNIEnv *env, jclass cls, jlong h, jbyteArray labels) {
    (void)cls; const char *l = str_get(env, labels);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_classify_document_json(CDOC(h), l));
    str_release(env, labels, l); return r;
}

/* ---- XFA forms ----------------------------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL J(nXfaInfoJson)(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_xfa_info_json(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL J(nXfaExportData)(JNIEnv *env, jclass cls, jlong h, jbyteArray format) {
    (void)cls; const char *f = str_get(env, format);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_xfa_export_data(CDOC(h), f));
    str_release(env, format, f); return r;
}
JNIEXPORT jint JNICALL J(nXfaImportData)(JNIEnv *env, jclass cls, jlong h, jbyteArray data, jbyteArray format) {
    (void)cls; const char *d = str_get(env, data), *f = str_get(env, format);
    jint r = PENDING() ? -1 : nexpdf_xfa_import_data(DOC(h), d, f);
    str_release(env, data, d); str_release(env, format, f); return r;
}
JNIEXPORT jint JNICALL J(xfaToAcroform)(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_xfa_to_acroform(DOC(h));
}
JNIEXPORT jint JNICALL J(xfaFlatten)(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_xfa_flatten(DOC(h));
}
JNIEXPORT jint JNICALL J(xfaRemove)(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_xfa_remove(DOC(h));
}

/* ---- Word-level comparison ----------------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL J(nCompareTextJson)(JNIEnv *env, jclass cls, jlong a, jlong b, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_compare_text_json(CDOC(a), CDOC(b), o));
    str_release(env, options, o); return r;
}
JNIEXPORT jbyteArray JNICALL J(nCompareAnnotate)(JNIEnv *env, jclass cls, jlong a, jlong b, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    NexPdfBytes out = PENDING() ? NO_BYTES : nexpdf_compare_annotate(CDOC(a), CDOC(b), o);
    str_release(env, options, o); return bytes_to_jbytearray(env, out);
}

/* ---- Barcodes ------------------------------------------------------------------------------ */
JNIEXPORT jbyteArray JNICALL J(nReadBarcodesJson)(JNIEnv *env, jclass cls, jlong h, jint page, jbyteArray options) {
    (void)cls; const char *o = str_get(env, options);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_read_barcodes_json(CDOC(h), (int32_t)page, o));
    str_release(env, options, o); return r;
}
JNIEXPORT jbyteArray JNICALL J(nReadBarcodesImageJson)(JNIEnv *env, jclass cls, jbyteArray image, jbyteArray options) {
    (void)cls; if (!image) return take_string(env, NULL);
    const char *o = str_get(env, options);
    JBytes b = jbytes_get(env, image);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_read_barcodes_image_json(JB(b), o));
    jbytes_release(env, b); str_release(env, options, o); return r;
}
JNIEXPORT jboolean JNICALL J(nAddBarcode)(JNIEnv *env, jclass cls, jlong h, jint page, jdouble llx, jdouble lly, jdouble urx, jdouble ury, jbyteArray format, jbyteArray text) {
    (void)cls; const char *f = str_get(env, format), *t = str_get(env, text);
    jboolean r = !PENDING() && nexpdf_add_barcode(DOC(h), (size_t)page, llx, lly, urx, ury, f, t) == 1;
    str_release(env, format, f); str_release(env, text, t); return r;
}

/* ---- OCR models ---------------------------------------------------------------------------- */
JNIEXPORT jboolean JNICALL J(nOcrLoadModel)(JNIEnv *env, jclass cls, jbyteArray options, jbyteArray model, jbyteArray dictionary) {
    (void)cls; if (!model) return JNI_FALSE;
    const char *o = str_get(env, options), *d = str_get(env, dictionary);
    JBytes m = jbytes_get(env, model);
    jboolean r = !PENDING() && nexpdf_ocr_load_model(o, JB(m), d) == 1;
    jbytes_release(env, m); str_release(env, options, o); str_release(env, dictionary, d); return r;
}
JNIEXPORT jbyteArray JNICALL J(nOcrModelsJson)(JNIEnv *env, jclass cls) {
    (void)cls; return take_string(env, nexpdf_ocr_models_json());
}
JNIEXPORT jint JNICALL J(nOcrUnloadModels)(JNIEnv *env, jclass cls, jbyteArray languages) {
    (void)cls; const char *l = str_get(env, languages);
    jint r = PENDING() ? -1 : nexpdf_ocr_unload_models(l);
    str_release(env, languages, l); return r;
}

/* ---- PDF/A and PDF/UA conformance ---------------------------------------------------------- */
JNIEXPORT jbyteArray JNICALL J(nValidatePdfaJson)(JNIEnv *env, jclass cls, jlong h, jbyteArray level) {
    (void)cls; const char *l = str_get(env, level);
    jbyteArray r = take_string(env, PENDING() ? NULL : nexpdf_validate_pdfa_json(CDOC(h), l));
    str_release(env, level, l); return r;
}
JNIEXPORT jbyteArray JNICALL J(nValidatePdfuaJson)(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_string(env, nexpdf_validate_pdfua_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL J(nConvertPdfaLevel)(JNIEnv *env, jclass cls, jlong h, jbyteArray level) {
    (void)cls; const char *l = str_get(env, level);
    jboolean r = !PENDING() && nexpdf_convert_pdfa_level(DOC(h), l) == 1;
    str_release(env, level, l); return r;
}
#undef J
