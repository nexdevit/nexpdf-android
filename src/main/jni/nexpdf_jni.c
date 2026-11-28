#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "nexpdf.h"

static jbyteArray bytes_to_jbytearray(JNIEnv *env, NexPdfBytes buf) {
    if (!buf.ptr || buf.len == 0) {
        return (*env)->NewByteArray(env, 0);
    }
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)buf.len);
    (*env)->SetByteArrayRegion(env, arr, 0, (jsize)buf.len, (const jbyte *)buf.ptr);
    nexpdf_free_bytes(buf);
    return arr;
}

static jstring take_jstring(JNIEnv *env, char *s) {
    if (!s) return (*env)->NewStringUTF(env, "");
    jstring out = (*env)->NewStringUTF(env, s);
    nexpdf_free_string(s);
    return out;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_version(JNIEnv *env, jclass cls) {
    (void)cls;
    return (*env)->NewStringUTF(env, nexpdf_version());
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openBytes(JNIEnv *env, jclass cls, jbyteArray data) {
    (void)cls;
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    NexPdfDocument *doc = nexpdf_open_bytes((const uint8_t *)bytes, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return (jlong)(uintptr_t)doc;
}

JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_fromHtml(JNIEnv *env, jclass cls, jstring html) {
    (void)cls;
    const char *cstr = (*env)->GetStringUTFChars(env, html, NULL);
    NexPdfDocument *doc = nexpdf_from_html(cstr);
    (*env)->ReleaseStringUTFChars(env, html, cstr);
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

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_extractPageText(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_jstring(env, nexpdf_extract_page_text((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_extractMarkdown(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return take_jstring(env, nexpdf_extract_markdown((const NexPdfDocument *)(uintptr_t)handle));
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_toJson(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    return take_jstring(env, nexpdf_to_json((const NexPdfDocument *)(uintptr_t)handle));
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
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *buf = (*env)->GetByteArrayElements(env, data, NULL);
    if (buf == NULL) return 0;
    NexPdfDocument *doc = nexpdf_open_office((const uint8_t *)buf, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
    return (jlong)(uintptr_t)doc;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_renderPagePng(JNIEnv *env, jclass cls, jlong handle, jint page, jdouble dpi) {
    (void)cls;
    return bytes_to_jbytearray(env, nexpdf_render_page_png((const NexPdfDocument *)(uintptr_t)handle, (size_t)page, (double)dpi));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addWatermark(JNIEnv *env, jclass cls, jlong handle, jstring text) {
    (void)cls;
    const char *cstr = (*env)->GetStringUTFChars(env, text, NULL);
    int32_t ok = nexpdf_add_watermark((NexPdfDocument *)(uintptr_t)handle, cstr);
    (*env)->ReleaseStringUTFChars(env, text, cstr);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_encryptAes256(JNIEnv *env, jclass cls, jlong handle, jstring u, jstring o) {
    (void)cls;
    const char *cu = (*env)->GetStringUTFChars(env, u, NULL);
    const char *co = (*env)->GetStringUTFChars(env, o, NULL);
    int32_t ok = nexpdf_encrypt_aes256((NexPdfDocument *)(uintptr_t)handle, cu, co);
    (*env)->ReleaseStringUTFChars(env, u, cu);
    (*env)->ReleaseStringUTFChars(env, o, co);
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

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addAnnotation(
    JNIEnv *env, jclass cls, jlong handle, jint page, jstring kind, jstring colorHex,
    jdouble opacity, jstring contents, jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ck = (*env)->GetStringUTFChars(env, kind, NULL);
    const char *cc = (*env)->GetStringUTFChars(env, colorHex, NULL);
    const char *ct = (*env)->GetStringUTFChars(env, contents, NULL);
    int32_t ok = nexpdf_add_annotation((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cc, opacity, ct, llx, lly, urx, ury);
    (*env)->ReleaseStringUTFChars(env, kind, ck);
    (*env)->ReleaseStringUTFChars(env, colorHex, cc);
    (*env)->ReleaseStringUTFChars(env, contents, ct);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addInk(
    JNIEnv *env, jclass cls, jlong handle, jint page, jstring colorHex,
    jdouble strokeWidth, jdouble opacity, jstring coords
) {
    (void)cls;
    const char *cc = (*env)->GetStringUTFChars(env, colorHex, NULL);
    const char *co = (*env)->GetStringUTFChars(env, coords, NULL);
    int32_t ok = nexpdf_add_ink((NexPdfDocument *)(uintptr_t)handle, (size_t)page, cc, strokeWidth, opacity, co);
    (*env)->ReleaseStringUTFChars(env, colorHex, cc);
    (*env)->ReleaseStringUTFChars(env, coords, co);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_searchJson(JNIEnv *env, jclass cls, jlong handle, jstring query) {
    (void)cls;
    const char *cq = (*env)->GetStringUTFChars(env, query, NULL);
    char *res = nexpdf_search_json((const NexPdfDocument *)(uintptr_t)handle, cq);
    (*env)->ReleaseStringUTFChars(env, query, cq);
    return take_jstring(env, res);
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageBlocksJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_jstring(env, nexpdf_page_blocks_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_editTextBlock(
    JNIEnv *env, jclass cls, jlong handle, jint page, jstring text, jstring colorHex,
    jdouble fontSize, jboolean bold, jboolean italic, jboolean replaceExisting,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ct = (*env)->GetStringUTFChars(env, text, NULL);
    const char *cc = (*env)->GetStringUTFChars(env, colorHex, NULL);
    int32_t ok = nexpdf_edit_text_block(
        (NexPdfDocument *)(uintptr_t)handle, (size_t)page, ct, cc, fontSize,
        bold ? 1 : 0, italic ? 1 : 0, replaceExisting ? 1 : 0, llx, lly, urx, ury
    );
    (*env)->ReleaseStringUTFChars(env, text, ct);
    (*env)->ReleaseStringUTFChars(env, colorHex, cc);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addFormField(
    JNIEnv *env, jclass cls, jlong handle, jint page, jstring kind, jstring name,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury
) {
    (void)cls;
    const char *ck = (*env)->GetStringUTFChars(env, kind, NULL);
    const char *cn = (*env)->GetStringUTFChars(env, name, NULL);
    int32_t ok = nexpdf_add_form_field((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cn, llx, lly, urx, ury);
    (*env)->ReleaseStringUTFChars(env, kind, ck);
    (*env)->ReleaseStringUTFChars(env, name, cn);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_applyRedaction(
    JNIEnv *env, jclass cls, jlong handle, jint page,
    jdouble llx, jdouble lly, jdouble urx, jdouble ury, jboolean fillWhite
) {
    (void)env; (void)cls;
    return nexpdf_apply_redaction((NexPdfDocument *)(uintptr_t)handle, (size_t)page, llx, lly, urx, ury, fillWhite ? 1 : 0) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_redactMatches(
    JNIEnv *env, jclass cls, jlong handle, jstring query, jint mode, jboolean fillWhite
) {
    (void)cls;
    if (query == NULL) return -1;
    const char *q = (*env)->GetStringUTFChars(env, query, NULL);
    if (q == NULL) return -1;
    int32_t n = nexpdf_redact_matches((NexPdfDocument *)(uintptr_t)handle, q, mode, fillWhite ? 1 : 0);
    (*env)->ReleaseStringUTFChars(env, query, q);
    return n;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_autoTag(
    JNIEnv *env, jclass cls, jlong handle, jstring lang, jboolean force
) {
    (void)cls;
    const char *l = lang != NULL ? (*env)->GetStringUTFChars(env, lang, NULL) : NULL;
    char *json = nexpdf_auto_tag((NexPdfDocument *)(uintptr_t)handle, l, force ? 1 : 0);
    if (l != NULL) (*env)->ReleaseStringUTFChars(env, lang, l);
    if (json == NULL) return NULL;
    return take_jstring(env, json);
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_insertImagePages(
    JNIEnv *env, jclass cls, jlong handle, jint index, jbyteArray data
) {
    (void)cls;
    if (data == NULL) return -1;
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (bytes == NULL) return -1;
    int32_t n = nexpdf_insert_image_pages((NexPdfDocument *)(uintptr_t)handle, (size_t)index, (const uint8_t *)bytes, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return n;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_duplicatePage(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)env; (void)cls;
    return nexpdf_duplicate_page((NexPdfDocument *)(uintptr_t)handle, (size_t)page) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addLine(
    JNIEnv *env, jclass cls, jlong handle, jint page, jstring kind, jstring colorHex,
    jdouble opacity, jdouble strokeWidth, jdouble x1, jdouble y1, jdouble x2, jdouble y2
) {
    (void)cls;
    const char *ck = (*env)->GetStringUTFChars(env, kind, NULL);
    const char *cc = (*env)->GetStringUTFChars(env, colorHex, NULL);
    int32_t ok = nexpdf_add_line((NexPdfDocument *)(uintptr_t)handle, (size_t)page, ck, cc, opacity, strokeWidth, x1, y1, x2, y2);
    (*env)->ReleaseStringUTFChars(env, kind, ck);
    (*env)->ReleaseStringUTFChars(env, colorHex, cc);
    return ok != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageViewJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_jstring(env, nexpdf_page_view_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_annotationsJson(JNIEnv *env, jclass cls, jlong handle, jint page) {
    (void)cls;
    return take_jstring(env, nexpdf_annotations_json((const NexPdfDocument *)(uintptr_t)handle, (size_t)page));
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
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_licenseActivate(JNIEnv *env, jclass cls, jstring key, jstring platform, jstring appId) {
    (void)cls;
    if (!key || !platform || !appId) return -1;
    const char *k = (*env)->GetStringUTFChars(env, key, NULL);
    const char *p = (*env)->GetStringUTFChars(env, platform, NULL);
    const char *a = (*env)->GetStringUTFChars(env, appId, NULL);
    int32_t rc = nexpdf_license_activate(k, p, a);
    (*env)->ReleaseStringUTFChars(env, key, k);
    (*env)->ReleaseStringUTFChars(env, platform, p);
    (*env)->ReleaseStringUTFChars(env, appId, a);
    return (jint)rc;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_licenseStatusJson(JNIEnv *env, jclass cls) {
    (void)cls;
    return take_jstring(env, nexpdf_license_status_json());
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_lastError(JNIEnv *env, jclass cls) {
    (void)cls;
    return take_jstring(env, nexpdf_last_error());
}

/* ---- Extended API ---------------------------------------------------------------------- */
#define DOC(h) ((NexPdfDocument *)(uintptr_t)(h))
#define CDOC(h) ((const NexPdfDocument *)(uintptr_t)(h))

/* UTF-8 view of a Java string (NULL stays NULL); release with str_release. */
static const char *str_get(JNIEnv *env, jstring s) {
    return s ? (*env)->GetStringUTFChars(env, s, NULL) : NULL;
}
static void str_release(JNIEnv *env, jstring s, const char *c) {
    if (s && c) (*env)->ReleaseStringUTFChars(env, s, c);
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_exportXfdf(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_export_xfdf(CDOC(h)));
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_importXfdf(JNIEnv *env, jclass cls, jlong h, jstring xfdf) {
    (void)cls; const char *x = str_get(env, xfdf); jint r = nexpdf_import_xfdf(DOC(h), x); str_release(env, xfdf, x); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_flattenAnnotations(JNIEnv *env, jclass cls, jlong h, jint page) {
    (void)env; (void)cls; return nexpdf_flatten_annotations(DOC(h), page);
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setAnnotationContents(JNIEnv *env, jclass cls, jlong h, jint num, jint gen, jstring contents) {
    (void)cls; const char *t = str_get(env, contents);
    jboolean r = nexpdf_set_annotation_contents(DOC(h), (uint32_t)num, (uint16_t)gen, t) == 1;
    str_release(env, contents, t); return r;
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_formFieldsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_form_fields_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_fillFormField(JNIEnv *env, jclass cls, jlong h, jstring name, jstring value) {
    (void)cls; const char *n = str_get(env, name), *v = str_get(env, value);
    jboolean r = nexpdf_fill_form_field(DOC(h), n, v) == 1;
    str_release(env, name, n); str_release(env, value, v); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_flattenForms(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_flatten_forms(DOC(h));
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_exportFormJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_export_form_json(CDOC(h)));
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_importFormJson(JNIEnv *env, jclass cls, jlong h, jstring json) {
    (void)cls; const char *j = str_get(env, json); jint r = nexpdf_import_form_json(DOC(h), j); str_release(env, json, j); return r;
}

JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_recalculateForms(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_recalculate_forms(DOC(h));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_exportFormFdf(JNIEnv *env, jclass cls, jlong h, jstring pdfName) {
    (void)cls; const char *n = str_get(env, pdfName);
    NexPdfBytes b = nexpdf_export_form_fdf(CDOC(h), n);
    str_release(env, pdfName, n); return bytes_to_jbytearray(env, b);
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_importFormFdf(JNIEnv *env, jclass cls, jlong h, jbyteArray data) {
    (void)cls;
    if (!data) return -1;
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    jint r = nexpdf_import_form_fdf(DOC(h), (const uint8_t *)b, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    return r;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_exportFormXfdf(JNIEnv *env, jclass cls, jlong h, jstring pdfName) {
    (void)cls; const char *n = str_get(env, pdfName);
    jstring r = take_jstring(env, nexpdf_export_form_xfdf(CDOC(h), n));
    str_release(env, pdfName, n); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_importFormXfdf(JNIEnv *env, jclass cls, jlong h, jstring xfdf) {
    (void)cls; const char *x = str_get(env, xfdf); jint r = nexpdf_import_form_xfdf(DOC(h), x); str_release(env, xfdf, x); return r;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_appendDocument(JNIEnv *env, jclass cls, jlong h, jlong other) {
    (void)env; (void)cls; return nexpdf_append_document(DOC(h), CDOC(other)) == 1;
}
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_extractPages(JNIEnv *env, jclass cls, jlong h, jintArray indices) {
    (void)cls;
    if (!indices) return 0;
    jsize n = (*env)->GetArrayLength(env, indices);
    jint *src = (*env)->GetIntArrayElements(env, indices, NULL);
    size_t count = (size_t)n;
    uint32_t *buf = malloc(count ? count * sizeof(uint32_t) : 1);
    if (!buf) { (*env)->ReleaseIntArrayElements(env, indices, src, JNI_ABORT); return 0; }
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

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_outlinesJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_outlines_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setOutlinesJson(JNIEnv *env, jclass cls, jlong h, jstring json) {
    (void)cls; const char *j = str_get(env, json); jboolean r = nexpdf_set_outlines_json(DOC(h), j) == 1; str_release(env, json, j); return r;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_layersJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_layers_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setLayerVisible(JNIEnv *env, jclass cls, jlong h, jint num, jint gen, jboolean visible) {
    (void)env; (void)cls; return nexpdf_set_layer_visible(DOC(h), (uint32_t)num, (uint16_t)gen, visible ? 1 : 0) == 1;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_metadataJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_metadata_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setMetadata(JNIEnv *env, jclass cls, jlong h, jstring title, jstring author, jstring subject, jstring keywords) {
    (void)cls;
    const char *t = str_get(env, title), *a = str_get(env, author), *s = str_get(env, subject), *k = str_get(env, keywords);
    jboolean r = nexpdf_set_metadata(DOC(h), t, a, s, k) == 1;
    str_release(env, title, t); str_release(env, author, a); str_release(env, subject, s); str_release(env, keywords, k);
    return r;
}

JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_encryptWithPermissions(JNIEnv *env, jclass cls, jlong h, jstring user, jstring owner, jint perms) {
    (void)cls; const char *u = str_get(env, user), *o = str_get(env, owner);
    jboolean r = nexpdf_encrypt_with_permissions(DOC(h), u, o, (uint32_t)perms) == 1;
    str_release(env, user, u); str_release(env, owner, o); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removeWatermarks(JNIEnv *env, jclass cls, jlong h) {
    (void)env; (void)cls; return nexpdf_remove_watermarks(DOC(h));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addHeaderFooter(JNIEnv *env, jclass cls, jlong h, jstring header, jstring footer, jdouble size) {
    (void)cls; const char *hd = str_get(env, header), *ft = str_get(env, footer);
    jboolean r = nexpdf_add_header_footer(DOC(h), hd, ft, size) == 1;
    str_release(env, header, hd); str_release(env, footer, ft); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addBates(JNIEnv *env, jclass cls, jlong h, jstring prefix, jlong start, jint digits) {
    (void)cls; const char *p = str_get(env, prefix);
    jboolean r = nexpdf_add_bates(DOC(h), p, (uint64_t)start, (uint32_t)digits) == 1;
    str_release(env, prefix, p); return r;
}

JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_signPades(JNIEnv *env, jclass cls, jlong h, jstring signer, jstring reason, jstring location) {
    (void)cls; const char *s = str_get(env, signer), *r = str_get(env, reason), *l = str_get(env, location);
    NexPdfBytes out = nexpdf_sign_pades(CDOC(h), s, r, l);
    str_release(env, signer, s); str_release(env, reason, r); str_release(env, location, l);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_verifySignaturesJson(JNIEnv *env, jclass cls, jbyteArray pdf) {
    (void)cls;
    if (!pdf) return take_jstring(env, NULL);
    jsize n = (*env)->GetArrayLength(env, pdf);
    jbyte *b = (*env)->GetByteArrayElements(env, pdf, NULL);
    char *json = nexpdf_verify_signatures_json((const uint8_t *)b, (size_t)n);
    (*env)->ReleaseByteArrayElements(env, pdf, b, JNI_ABORT);
    return take_jstring(env, json);
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_verifySignaturesWithRootsJson(JNIEnv *env, jclass cls, jbyteArray pdf, jstring roots) {
    (void)cls;
    if (!pdf) return take_jstring(env, NULL);
    const char *r = str_get(env, roots);
    jsize n = (*env)->GetArrayLength(env, pdf);
    jbyte *b = (*env)->GetByteArrayElements(env, pdf, NULL);
    char *json = nexpdf_verify_signatures_with_roots_json((const uint8_t *)b, (size_t)n, r);
    (*env)->ReleaseByteArrayElements(env, pdf, b, JNI_ABORT);
    str_release(env, roots, r);
    return take_jstring(env, json);
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pkcs12InfoJson(JNIEnv *env, jclass cls, jbyteArray p12, jstring password) {
    (void)cls;
    if (!p12) return take_jstring(env, NULL);
    const char *pw = str_get(env, password);
    jsize n = (*env)->GetArrayLength(env, p12);
    jbyte *b = (*env)->GetByteArrayElements(env, p12, NULL);
    char *json = nexpdf_pkcs12_info_json((const uint8_t *)b, (size_t)n, pw ? pw : "");
    (*env)->ReleaseByteArrayElements(env, p12, b, JNI_ABORT);
    str_release(env, password, pw);
    return take_jstring(env, json);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_signPkcs12(JNIEnv *env, jclass cls, jlong h, jbyteArray p12, jstring password, jstring options) {
    (void)cls;
    const char *pw = str_get(env, password), *o = str_get(env, options);
    jsize n = p12 ? (*env)->GetArrayLength(env, p12) : 0;
    jbyte *b = p12 ? (*env)->GetByteArrayElements(env, p12, NULL) : NULL;
    NexPdfBytes out = nexpdf_sign_pkcs12(CDOC(h), (const uint8_t *)b, (size_t)n, pw ? pw : "", o);
    if (b) (*env)->ReleaseByteArrayElements(env, p12, b, JNI_ABORT);
    str_release(env, password, pw); str_release(env, options, o);
    return bytes_to_jbytearray(env, out);
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addLtv(JNIEnv *env, jclass cls, jbyteArray pdf) {
    (void)cls;
    if (!pdf) return NULL;
    jsize n = (*env)->GetArrayLength(env, pdf);
    jbyte *b = (*env)->GetByteArrayElements(env, pdf, NULL);
    NexPdfBytes out = nexpdf_add_ltv((const uint8_t *)b, (size_t)n);
    (*env)->ReleaseByteArrayElements(env, pdf, b, JNI_ABORT);
    return bytes_to_jbytearray(env, out);
}

JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_compareJson(JNIEnv *env, jclass cls, jlong a, jlong b, jdouble dpi) {
    (void)cls; return take_jstring(env, nexpdf_compare_json(CDOC(a), CDOC(b), dpi));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_compareOverlayPng(JNIEnv *env, jclass cls, jlong a, jlong b, jint page, jdouble dpi) {
    (void)cls; return bytes_to_jbytearray(env, nexpdf_compare_overlay_png(CDOC(a), CDOC(b), (size_t)page, dpi));
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_optimize(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_optimize(DOC(h)));
}

/* ---- Password-protected documents ------------------------------------------------------ */
JNIEXPORT jlong JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_openBytesWithPassword(JNIEnv *env, jclass cls, jbyteArray pdf, jstring password) {
    (void)cls;
    if (!pdf) return 0;
    jsize n = (*env)->GetArrayLength(env, pdf);
    jbyte *b = (*env)->GetByteArrayElements(env, pdf, NULL);
    const char *pw = str_get(env, password);
    NexPdfDocument *d = nexpdf_open_bytes_with_password((const uint8_t *)b, (size_t)n, pw);
    str_release(env, password, pw);
    (*env)->ReleaseByteArrayElements(env, pdf, b, JNI_ABORT);
    return (jlong)(uintptr_t)d;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_securityJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_security_json(CDOC(h)));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removePassword(JNIEnv *env, jclass cls, jlong h, jstring password) {
    (void)cls; const char *pw = str_get(env, password);
    jboolean r = nexpdf_remove_password(DOC(h), pw) == 1;
    str_release(env, password, pw); return r;
}

/* ---- Content editing (page text and images) -------------------------------------------- */
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_ocrJson(JNIEnv *env, jclass cls, jlong h, jstring json) {
    (void)cls; const char *j = str_get(env, json);
    jstring r = take_jstring(env, nexpdf_ocr(DOC(h), j));
    str_release(env, json, j); return r;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_pageContentJson(JNIEnv *env, jclass cls, jlong h, jint page) {
    (void)cls; return take_jstring(env, nexpdf_page_content_json(CDOC(h), (size_t)page));
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_editText(JNIEnv *env, jclass cls, jlong h, jint page, jstring id, jstring json) {
    (void)cls; const char *i = str_get(env, id), *j = str_get(env, json);
    jboolean r = nexpdf_edit_text(DOC(h), (size_t)page, i, j) == 1;
    str_release(env, id, i); str_release(env, json, j); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addPageText(JNIEnv *env, jclass cls, jlong h, jint page, jstring json) {
    (void)cls; const char *j = str_get(env, json);
    jboolean r = nexpdf_add_page_text(DOC(h), (size_t)page, j) == 1;
    str_release(env, json, j); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_deleteContent(JNIEnv *env, jclass cls, jlong h, jint page, jstring id) {
    (void)cls; const char *i = str_get(env, id);
    jboolean r = nexpdf_delete_content(DOC(h), (size_t)page, i) == 1;
    str_release(env, id, i); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_transformImage(JNIEnv *env, jclass cls, jlong h, jint page, jstring id, jdouble llx, jdouble lly, jdouble urx, jdouble ury) {
    (void)cls; const char *i = str_get(env, id);
    jboolean r = nexpdf_transform_image(DOC(h), (size_t)page, i, llx, lly, urx, ury) == 1;
    str_release(env, id, i); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_replaceImage(JNIEnv *env, jclass cls, jlong h, jint page, jstring id, jbyteArray rgb, jint w, jint hgt) {
    (void)cls;
    if (!rgb) return JNI_FALSE;
    const char *i = str_get(env, id);
    jsize n = (*env)->GetArrayLength(env, rgb);
    jbyte *b = (*env)->GetByteArrayElements(env, rgb, NULL);
    jboolean r = nexpdf_replace_image(DOC(h), (size_t)page, i, (const uint8_t *)b, (size_t)n, (uint32_t)w, (uint32_t)hgt) == 1;
    (*env)->ReleaseByteArrayElements(env, rgb, b, JNI_ABORT);
    str_release(env, id, i); return r;
}

/* ---- Handwritten signature ------------------------------------------------------------ */
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addInkSignature(JNIEnv *env, jclass cls, jlong h, jint page, jstring color, jdouble width, jstring strokes) {
    (void)cls; const char *c = str_get(env, color), *s = str_get(env, strokes);
    jboolean r = nexpdf_add_ink_signature(DOC(h), (size_t)page, c, width, s) == 1;
    str_release(env, color, c); str_release(env, strokes, s); return r;
}

/* ---- Attachments ---------------------------------------------------------------------- */
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_attachmentsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_attachments_json(CDOC(h)));
}
JNIEXPORT jbyteArray JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_attachmentData(JNIEnv *env, jclass cls, jlong h, jstring name) {
    (void)cls; const char *n = str_get(env, name);
    NexPdfBytes b = nexpdf_attachment_data(CDOC(h), n);
    str_release(env, name, n); return bytes_to_jbytearray(env, b);
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addAttachment(JNIEnv *env, jclass cls, jlong h, jstring name, jbyteArray data, jstring mime, jstring desc) {
    (void)cls;
    if (!data) return JNI_FALSE;
    const char *n = str_get(env, name), *m = str_get(env, mime), *d = str_get(env, desc);
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    jboolean r = nexpdf_add_attachment(DOC(h), n, (const uint8_t *)b, (size_t)len, m, d) == 1;
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    str_release(env, name, n); str_release(env, mime, m); str_release(env, desc, d);
    return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removeAttachment(JNIEnv *env, jclass cls, jlong h, jstring name) {
    (void)cls; const char *n = str_get(env, name);
    jboolean r = nexpdf_remove_attachment(DOC(h), n) == 1;
    str_release(env, name, n); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addFileAttachmentAnnot(JNIEnv *env, jclass cls, jlong h, jint page, jdouble x, jdouble y, jstring name, jbyteArray data, jstring mime, jstring desc) {
    (void)cls;
    if (!data) return JNI_FALSE;
    const char *n = str_get(env, name), *m = str_get(env, mime), *d = str_get(env, desc);
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    jboolean r = nexpdf_add_file_attachment_annot(DOC(h), (size_t)page, x, y, n, (const uint8_t *)b, (size_t)len, m, d) == 1;
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    str_release(env, name, n); str_release(env, mime, m); str_release(env, desc, d);
    return r;
}

/* ---- Viewer extras: reflow, background, image stamps, measurements ---------------------- */
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_reflowHtml(JNIEnv *env, jclass cls, jlong h, jstring json) {
    (void)cls; const char *j = str_get(env, json);
    jstring r = take_jstring(env, nexpdf_to_reflow_html(CDOC(h), j));
    str_release(env, json, j); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_setPageBackground(JNIEnv *env, jclass cls, jlong h, jstring json, jbyteArray rgb, jint w, jint hgt) {
    (void)cls; const char *j = str_get(env, json);
    jint r;
    if (rgb) {
        jsize n = (*env)->GetArrayLength(env, rgb);
        jbyte *b = (*env)->GetByteArrayElements(env, rgb, NULL);
        r = nexpdf_set_page_background(DOC(h), j, (const uint8_t *)b, (size_t)n, (uint32_t)w, (uint32_t)hgt);
        (*env)->ReleaseByteArrayElements(env, rgb, b, JNI_ABORT);
    } else {
        r = nexpdf_set_page_background(DOC(h), j, NULL, 0, 0, 0);
    }
    str_release(env, json, j); return r;
}
JNIEXPORT jint JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_removePageBackground(JNIEnv *env, jclass cls, jlong h, jstring pages) {
    (void)cls; const char *p = str_get(env, pages);
    jint r = nexpdf_remove_page_background(DOC(h), p);
    str_release(env, pages, p); return r;
}
JNIEXPORT jboolean JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addImageStamp(JNIEnv *env, jclass cls, jlong h, jint page, jdouble llx, jdouble lly, jdouble urx, jdouble ury, jbyteArray rgba, jint w, jint hgt, jdouble opacity) {
    (void)cls;
    if (!rgba) return JNI_FALSE;
    jsize n = (*env)->GetArrayLength(env, rgba);
    jbyte *b = (*env)->GetByteArrayElements(env, rgba, NULL);
    jboolean r = nexpdf_add_image_stamp(DOC(h), (size_t)page, llx, lly, urx, ury, (const uint8_t *)b, (size_t)n, (uint32_t)w, (uint32_t)hgt, opacity) == 1;
    (*env)->ReleaseByteArrayElements(env, rgba, b, JNI_ABORT);
    return r;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_addMeasurement(JNIEnv *env, jclass cls, jlong h, jint page, jstring json) {
    (void)cls; const char *j = str_get(env, json);
    jstring r = take_jstring(env, nexpdf_add_measurement(DOC(h), (size_t)page, j));
    str_release(env, json, j); return r;
}
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_measurementsJson(JNIEnv *env, jclass cls, jlong h) {
    (void)cls; return take_jstring(env, nexpdf_measurements_json(CDOC(h)));
}

/* ---- One JSON entry point (React Native and other string-only bridges) ------------------- */
JNIEXPORT jstring JNICALL Java_com_nexdevit_nexpdf_NexPdfJni_invoke(JNIEnv *env, jclass cls, jstring request) {
    (void)cls; const char *r = str_get(env, request);
    jstring out = take_jstring(env, nexpdf_invoke(r));
    str_release(env, request, r); return out;
}
