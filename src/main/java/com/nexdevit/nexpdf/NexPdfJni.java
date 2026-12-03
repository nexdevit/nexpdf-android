package com.nexdevit.nexpdf;

/**
 * Zero-dependency JNI bridge for NexPDF on Android (arm64-v8a / armeabi-v7a / x86_64)
 * and JVM host unit tests.
 */
public final class NexPdfJni {
    static {
        System.loadLibrary("nexpdf_jni");
    }

    private NexPdfJni() {}

    // Strings cross JNI as UTF-8 byte arrays (Gen.cstr in, utf8 out), never as jstring: JNI's
    // Modified UTF-8 would mangle characters outside the BMP and U+0000. The public signatures
    // stay String; each forwards to a private native taking and returning byte[].

    /** UTF-8 from the engine; a null array (engine failure) is "", as this API always returned. */
    static String utf8(byte[] b) {
        return b == null ? "" : new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    static String utf8OrNull(byte[] b) {
        return b == null ? null : new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static String version() { return utf8(nVersion()); }
    private static native byte[] nVersion();

    /**
     * Activates a license for this process. Returns 2 (licensed), 1 (trial) or a negative code
     * (-1 malformed, -2 bad signature, -3 unsupported version, -4 expired, -5 not yet valid,
     * -6 wrong platform, -7 wrong application id). Prefer {@link NexPdfLicense#initialize}.
     */
    public static int licenseActivate(String keyOrXml, String platform, String appId) { return nLicenseActivate(Gen.cstr(keyOrXml), Gen.cstr(platform), Gen.cstr(appId)); }
    private static native int nLicenseActivate(byte[] keyOrXml, byte[] platform, byte[] appId);
    /** Current license state as JSON. */
    public static String licenseStatusJson() { return utf8(nLicenseStatusJson()); }
    private static native byte[] nLicenseStatusJson();
    /** Why the last call on this thread failed (e.g. a module the license lacks), or "". */
    public static String lastError() { return utf8(nLastError()); }
    private static native byte[] nLastError();
    public static native long openBytes(byte[] pdfBytes);
    public static long fromHtml(String html) { return nFromHtml(Gen.cstr(html)); }
    private static native long nFromHtml(byte[] html);
    public static native byte[] saveBytes(long handle);
    public static native void free(long handle);

    public static native int pageCount(long handle);
    public static String extractPageText(long handle, int pageIndex) { return utf8(nExtractPageText(handle, pageIndex)); }
    private static native byte[] nExtractPageText(long handle, int pageIndex);
    public static String extractMarkdown(long handle) { return utf8(nExtractMarkdown(handle)); }
    private static native byte[] nExtractMarkdown(long handle);
    public static String toJson(long handle) { return utf8(nToJson(handle)); }
    private static native byte[] nToJson(long handle);
    public static native byte[] toDocx(long handle);
    /** PDF → Excel workbook (tables rebuilt from text positions, one sheet per page). */
    public static native byte[] toXlsx(long handle);
    /** PDF → PowerPoint (one slide per page, editable text boxes). */
    public static native byte[] toPptx(long handle);
    /** Word / Excel / PowerPoint bytes → new PDF document handle, or 0 (see {@link #lastError()}). */
    public static native long openOffice(byte[] data);
    /**
     * Recognises the text of scanned pages and adds an invisible, searchable text layer.
     * Options: {@code {"engine":"builtin","pages":[0],"force":false,"dpi":300}}. Returns the JSON
     * report {@code {"engine","pages","skipped","words","confidence","text":[...]}} or null.
     */
    public static String ocrJson(long handle, String optionsJson) { return utf8(nOcrJson(handle, Gen.cstr(optionsJson))); }
    private static native byte[] nOcrJson(long handle, byte[] optionsJson);
    /** The whole API as one JSON call: {"fn":"to_xlsx","args":[handle]} -> {"ok":true,"result":…}. Handles here are invoke handles, not the long handles above. */
    public static String invoke(String requestJson) { return utf8(nInvoke(Gen.cstr(requestJson))); }
    private static native byte[] nInvoke(byte[] requestJson);
    /** Responsive HTML of the text for small screens; options {"pages":[..],"images":true,"full_page":true,"title":".."}. */
    public static String reflowHtml(long handle, String optionsJson) { return utf8(nReflowHtml(handle, Gen.cstr(optionsJson))); }
    private static native byte[] nReflowHtml(long handle, byte[] optionsJson);
    /** Page background (colour and/or RGB picture, rgb may be null). Returns pages changed or -1. */
    public static int setPageBackground(long handle, String optionsJson, byte[] rgb, int width, int height) { return nSetPageBackground(handle, Gen.cstr(optionsJson), rgb, width, height); }
    private static native int nSetPageBackground(long handle, byte[] optionsJson, byte[] rgb, int width, int height);
    /** Removes NexPDF backgrounds; pagesJson "[0,2]" or null for all. Returns pages changed or -1. */
    public static int removePageBackground(long handle, String pagesJson) { return nRemovePageBackground(handle, Gen.cstr(pagesJson)); }
    private static native int nRemovePageBackground(long handle, byte[] pagesJson);
    /** Picture stamp from RGBA pixels (PDF points, origin bottom-left). */
    public static native boolean addImageStamp(long handle, int pageIndex, double llx, double lly, double urx, double ury, byte[] rgba, int width, int height, double opacity);
    /** Stores a measurement; json {"kind","points":[[x,y],..],"unit","per_point","label","color"}. */
    public static String addMeasurement(long handle, int pageIndex, String json) { return utf8(nAddMeasurement(handle, pageIndex, Gen.cstr(json))); }
    private static native byte[] nAddMeasurement(long handle, int pageIndex, byte[] json);
    /** Stored measurements as a JSON array. */
    public static String measurementsJson(long handle) { return utf8(nMeasurementsJson(handle)); }
    private static native byte[] nMeasurementsJson(long handle);
    public static native byte[] renderPagePng(long handle, int pageIndex, double dpi);

    public static boolean addWatermark(long handle, String text) { return nAddWatermark(handle, Gen.cstr(text)); }
    private static native boolean nAddWatermark(long handle, byte[] text);
    public static boolean encryptAes256(long handle, String userPw, String ownerPw) { return nEncryptAes256(handle, Gen.cstr(userPw), Gen.cstr(ownerPw)); }
    private static native boolean nEncryptAes256(long handle, byte[] userPw, byte[] ownerPw);
    public static native boolean convertPdfA(long handle);
    public static native boolean reversePages(long handle);
    public static native boolean rotatePage(long handle, int pageIndex, int degrees);
    public static native boolean addBlankPage(long handle);
    public static native boolean deletePage(long handle, int pageIndex);
    public static native long trimMemory(long handle);
    public static native long memoryUsageBytes(long handle);

    public static native double pageWidth(long handle, int pageIndex);
    public static native double pageHeight(long handle, int pageIndex);
    public static native byte[] renderThumbPng(long handle, int pageIndex, int maxDim);
    public static boolean addAnnotation(long handle, int pageIndex, String kind, String colorHex, double opacity, String contents, double llx, double lly, double urx, double ury) { return nAddAnnotation(handle, pageIndex, Gen.cstr(kind), Gen.cstr(colorHex), opacity, Gen.cstr(contents), llx, lly, urx, ury); }
    private static native boolean nAddAnnotation(long handle, int pageIndex, byte[] kind, byte[] colorHex, double opacity, byte[] contents, double llx, double lly, double urx, double ury);
    public static boolean addInk(long handle, int pageIndex, String colorHex, double strokeWidth, double opacity, String coords) { return nAddInk(handle, pageIndex, Gen.cstr(colorHex), strokeWidth, opacity, Gen.cstr(coords)); }
    private static native boolean nAddInk(long handle, int pageIndex, byte[] colorHex, double strokeWidth, double opacity, byte[] coords);
    public static String searchJson(long handle, String query) { return utf8(nSearchJson(handle, Gen.cstr(query))); }
    private static native byte[] nSearchJson(long handle, byte[] query);
    /** Line or arrow from (x1,y1) to (x2,y2) in PDF points; kind is "Line" or "Arrow". */
    public static boolean addLine(long handle, int pageIndex, String kind, String colorHex, double opacity, double strokeWidth, double x1, double y1, double x2, double y2) { return nAddLine(handle, pageIndex, Gen.cstr(kind), Gen.cstr(colorHex), opacity, strokeWidth, x1, y1, x2, y2); }
    private static native boolean nAddLine(long handle, int pageIndex, byte[] kind, byte[] colorHex, double opacity, double strokeWidth, double x1, double y1, double x2, double y2);
    /** JSON array of {num, gen, kind, color, contents, llx, lly, urx, ury}. */
    public static String annotationsJson(long handle, int pageIndex) { return utf8(nAnnotationsJson(handle, pageIndex)); }
    private static native byte[] nAnnotationsJson(long handle, int pageIndex);
    /** {"width","height","rotation","user_unit","crop":[..],"to_display":[a,b,c,d,e,f]} or null. */
    public static String pageViewJson(long handle, int pageIndex) { return utf8(nPageViewJson(handle, pageIndex)); }
    private static native byte[] nPageViewJson(long handle, int pageIndex);
    public static native boolean removeAnnotation(long handle, int pageIndex, int num, int gen);
    public static native boolean moveAnnotation(long handle, int num, int gen, double dx, double dy);
    public static String pageBlocksJson(long handle, int pageIndex) { return utf8(nPageBlocksJson(handle, pageIndex)); }
    private static native byte[] nPageBlocksJson(long handle, int pageIndex);
    /**
     * Text lines and images of the page itself: [{id, kind:"text"|"image", text, rect:[llx,lly,urx,ury],
     * size, color:"#rrggbb", font, family, bold, italic, edited, px:[w,h]}]. Ids last until the next edit.
     */
    public static String pageContentJson(long handle, int pageIndex) { return utf8(nPageContentJson(handle, pageIndex)); }
    private static native byte[] nPageContentJson(long handle, int pageIndex);
    /** Edits text line {@code id}: JSON {text?, size?, color?, dx?, dy?, family?, bold?, italic?}; empty text deletes it. */
    public static boolean editText(long handle, int pageIndex, String id, String changeJson) { return nEditText(handle, pageIndex, Gen.cstr(id), Gen.cstr(changeJson)); }
    private static native boolean nEditText(long handle, int pageIndex, byte[] id, byte[] changeJson);
    /** Adds editable page text: JSON {text, x, y (baseline), size, color, family, bold, italic}. */
    public static boolean addPageText(long handle, int pageIndex, String json) { return nAddPageText(handle, pageIndex, Gen.cstr(json)); }
    private static native boolean nAddPageText(long handle, int pageIndex, byte[] json);
    /** Deletes a text line or image of the page content. */
    public static boolean deleteContent(long handle, int pageIndex, String id) { return nDeleteContent(handle, pageIndex, Gen.cstr(id)); }
    private static native boolean nDeleteContent(long handle, int pageIndex, byte[] id);
    /** Moves / resizes image {@code id} to the rectangle (PDF points). */
    public static boolean transformImage(long handle, int pageIndex, String id, double llx, double lly, double urx, double ury) { return nTransformImage(handle, pageIndex, Gen.cstr(id), llx, lly, urx, ury); }
    private static native boolean nTransformImage(long handle, int pageIndex, byte[] id, double llx, double lly, double urx, double ury);
    /** Replaces image {@code id} with RGB24 pixels (width × height × 3 bytes). */
    public static boolean replaceImage(long handle, int pageIndex, String id, byte[] rgb, int width, int height) { return nReplaceImage(handle, pageIndex, Gen.cstr(id), rgb, width, height); }
    private static native boolean nReplaceImage(long handle, int pageIndex, byte[] id, byte[] rgb, int width, int height);
    public static boolean editTextBlock(long handle, int pageIndex, String text, String colorHex, double fontSize, boolean bold, boolean italic, boolean replaceExisting, double llx, double lly, double urx, double ury) { return nEditTextBlock(handle, pageIndex, Gen.cstr(text), Gen.cstr(colorHex), fontSize, bold, italic, replaceExisting, llx, lly, urx, ury); }
    private static native boolean nEditTextBlock(long handle, int pageIndex, byte[] text, byte[] colorHex, double fontSize, boolean bold, boolean italic, boolean replaceExisting, double llx, double lly, double urx, double ury);
    public static boolean addFormField(long handle, int pageIndex, String kind, String name, double llx, double lly, double urx, double ury) { return nAddFormField(handle, pageIndex, Gen.cstr(kind), Gen.cstr(name), llx, lly, urx, ury); }
    private static native boolean nAddFormField(long handle, int pageIndex, byte[] kind, byte[] name, double llx, double lly, double urx, double ury);
    /** Finds and permanently redacts every match. {@code mode}: 0 text, 1 regular expression,
     *  2 pattern id ({@code email}, {@code phone}, {@code credit-card}, {@code iban}, {@code pt-nif},
     *  {@code us-ssn}, {@code ipv4}, {@code url}, {@code date}). Returns the areas redacted or -1. */
    public static int redactMatches(long handle, String query, int mode, boolean fillWhite) { return nRedactMatches(handle, Gen.cstr(query), mode, fillWhite); }
    private static native int nRedactMatches(long handle, byte[] query, int mode, boolean fillWhite);
    /** Tags the document for accessibility (PDF/UA). {@code lang} is a BCP 47 tag or null for en-US.
     *  Returns a JSON report, or null on error ({@link #lastError()}). */
    public static String autoTag(long handle, String lang, boolean force) { return utf8OrNull(nAutoTag(handle, Gen.cstr(lang), force)); }
    private static native byte[] nAutoTag(long handle, byte[] lang, boolean force);
    /** Inserts one page per picture (JPEG, PNG, TIFF) at {@code index}. Returns the pages added or -1. */
    public static native int insertImagePages(long handle, int index, byte[] data);
    public static native boolean applyRedaction(long handle, int pageIndex, double llx, double lly, double urx, double ury, boolean fillWhite);
    public static native boolean duplicatePage(long handle, int pageIndex);

    // ── Extended API ── Strings come back as "" on failure; see lastError(). ──────────────

    // Annotations
    public static String exportXfdf(long handle) { return utf8(nExportXfdf(handle)); }
    private static native byte[] nExportXfdf(long handle);
    public static int importXfdf(long handle, String xfdf) { return nImportXfdf(handle, Gen.cstr(xfdf)); }
    private static native int nImportXfdf(long handle, byte[] xfdf);
    /** pageIndex &lt; 0 flattens every page. Returns the count or -1. */
    public static native int flattenAnnotations(long handle, int pageIndex);
    public static boolean setAnnotationContents(long handle, int num, int gen, String contents) { return nSetAnnotationContents(handle, num, gen, Gen.cstr(contents)); }
    private static native boolean nSetAnnotationContents(long handle, int num, int gen, byte[] contents);

    // Forms
    /** [{"name","kind","value","llx","lly","urx","ury","read_only","required"}] */
    public static String formFieldsJson(long handle) { return utf8(nFormFieldsJson(handle)); }
    private static native byte[] nFormFieldsJson(long handle);
    /** Check boxes take "true"/"false"; list fields the option text. */
    /**
     * Sets a field as a viewer would: keystroke/validate scripts check the value (false plus
     * {@link #lastError()} when rejected), then every calculated field is recomputed.
     */
    public static boolean fillFormField(long handle, String name, String value) { return nFillFormField(handle, Gen.cstr(name), Gen.cstr(value)); }
    private static native boolean nFillFormField(long handle, byte[] name, byte[] value);
    public static native int flattenForms(long handle);
    public static String exportFormJson(long handle) { return utf8(nExportFormJson(handle)); }
    private static native byte[] nExportFormJson(long handle);
    public static int importFormJson(long handle, String json) { return nImportFormJson(handle, Gen.cstr(json)); }
    private static native int nImportFormJson(long handle, byte[] json);
    /** Runs every calculate script (AFSimple_Calculate and custom ones); returns how many fields changed. */
    public static native int recalculateForms(long handle);
    /**
     * Shows a picture (drawn, typed or scanned signature) in the signature field {@code name}
     * without signing it digitally: {@code rgba} holds width × height RGBA pixels, fitted and
     * centred in every widget of the field. False plus {@link #lastError()} on failure.
     */
    public static boolean setSignatureAppearance(long handle, String name, byte[] rgba, int width, int height) {
        clearError();
        return NexPdfNative.setSignatureAppearance(handle, Gen.cstr(name), rgba, width, height) == 1;
    }
    public static byte[] exportFormFdf(long handle, String pdfName) { return nExportFormFdf(handle, Gen.cstr(pdfName)); }
    private static native byte[] nExportFormFdf(long handle, byte[] pdfName);
    public static native int importFormFdf(long handle, byte[] fdf);
    public static String exportFormXfdf(long handle, String pdfName) { return utf8(nExportFormXfdf(handle, Gen.cstr(pdfName))); }
    private static native byte[] nExportFormXfdf(long handle, byte[] pdfName);
    public static int importFormXfdf(long handle, String xfdf) { return nImportFormXfdf(handle, Gen.cstr(xfdf)); }
    private static native int nImportFormXfdf(long handle, byte[] xfdf);

    // Pages
    public static native boolean appendDocument(long handle, long other);
    /** New document with the given pages (free with {@link #free}); 0 on failure. */
    public static native long extractPages(long handle, int[] pageIndices);
    public static native boolean movePage(long handle, int from, int to);
    public static native boolean cropPage(long handle, int pageIndex, double llx, double lly, double urx, double ury);

    // Bookmarks, layers, metadata
    /** [{"title","page","children":[…]}] */
    public static String outlinesJson(long handle) { return utf8(nOutlinesJson(handle)); }
    private static native byte[] nOutlinesJson(long handle);
    public static boolean setOutlinesJson(long handle, String json) { return nSetOutlinesJson(handle, Gen.cstr(json)); }
    private static native boolean nSetOutlinesJson(long handle, byte[] json);
    /** [{"num","gen","name","visible","printable"}] */
    public static String layersJson(long handle) { return utf8(nLayersJson(handle)); }
    private static native byte[] nLayersJson(long handle);
    public static native boolean setLayerVisible(long handle, int num, int gen, boolean visible);
    public static String metadataJson(long handle) { return utf8(nMetadataJson(handle)); }
    private static native byte[] nMetadataJson(long handle);
    /** null arguments keep the current value. */
    public static boolean setMetadata(long handle, String title, String author, String subject, String keywords) { return nSetMetadata(handle, Gen.cstr(title), Gen.cstr(author), Gen.cstr(subject), Gen.cstr(keywords)); }
    private static native boolean nSetMetadata(long handle, byte[] title, byte[] author, byte[] subject, byte[] keywords);

    // Security
    public static final int PERM_PRINT = 1, PERM_MODIFY = 2, PERM_COPY = 4, PERM_ANNOTATE = 8, PERM_FILL_FORMS = 16, PERM_ASSEMBLE = 32;
    public static boolean encryptWithPermissions(long handle, String userPw, String ownerPw, int permissions) { return nEncryptWithPermissions(handle, Gen.cstr(userPw), Gen.cstr(ownerPw), permissions); }
    private static native boolean nEncryptWithPermissions(long handle, byte[] userPw, byte[] ownerPw, int permissions);
    public static native int removeWatermarks(long handle);
    /** "{page}" and "{total}" are replaced; null = none; fontSize &lt;= 0 = default. */
    public static boolean addHeaderFooter(long handle, String header, String footer, double fontSize) { return nAddHeaderFooter(handle, Gen.cstr(header), Gen.cstr(footer), fontSize); }
    private static native boolean nAddHeaderFooter(long handle, byte[] header, byte[] footer, double fontSize);
    public static boolean addBates(long handle, String prefix, long start, int digits) { return nAddBates(handle, Gen.cstr(prefix), start, digits); }
    private static native boolean nAddBates(long handle, byte[] prefix, long start, int digits);

    // Digital signatures — write the returned bytes as-is; re-saving the handle breaks the signature.
    public static byte[] signPades(long handle, String signer, String reason, String location) { return nSignPades(handle, Gen.cstr(signer), Gen.cstr(reason), Gen.cstr(location)); }
    private static native byte[] nSignPades(long handle, byte[] signer, byte[] reason, byte[] location);
    /** [{"signer","subject","digest_ok","signature_ok","timestamp","ltv","level"}] */
    public static String verifySignaturesJson(byte[] pdfBytes) { return utf8(nVerifySignaturesJson(pdfBytes)); }
    private static native byte[] nVerifySignaturesJson(byte[] pdfBytes);
    /** Verifies signatures treating the PEM certificates in {@code rootsPem} (nullable) as trust anchors. */
    public static String verifySignaturesWithRootsJson(byte[] pdfBytes, String rootsPem) { return utf8(nVerifySignaturesWithRootsJson(pdfBytes, Gen.cstr(rootsPem))); }
    private static native byte[] nVerifySignaturesWithRootsJson(byte[] pdfBytes, byte[] rootsPem);
    /** Certificate summary of a PKCS#12 (.p12/.pfx) file, or null (see lastError) on a wrong password. */
    public static String pkcs12InfoJson(byte[] p12, String password) { return utf8(nPkcs12InfoJson(p12, Gen.cstr(password))); }
    private static native byte[] nPkcs12InfoJson(byte[] p12, byte[] password);
    /**
     * PAdES signature with a PKCS#12 identity (null p12 = self-signed test certificate). Options JSON:
     * name, reason, location, contact, field, tsa_url, ltv, appearance {page, rect:[llx,lly,urx,ury], ink, text}.
     */
    public static byte[] signPkcs12(long handle, byte[] p12, String password, String optionsJson) { return nSignPkcs12(handle, p12, Gen.cstr(password), Gen.cstr(optionsJson)); }
    private static native byte[] nSignPkcs12(long handle, byte[] p12, byte[] password, byte[] optionsJson);
    /** Adds a DSS (OCSP/CRL) for long-term validation; returns the updated PDF. */
    public static native byte[] addLtv(byte[] pdfBytes);

    // Compare & optimise
    public static String compareJson(long a, long b, double dpi) { return utf8(nCompareJson(a, b, dpi)); }
    private static native byte[] nCompareJson(long a, long b, double dpi);
    public static native byte[] compareOverlayPng(long a, long b, int pageIndex, double dpi);
    public static String optimize(long handle) { return utf8(nOptimize(handle)); }
    private static native byte[] nOptimize(long handle);

    // Password-protected documents (RC4 40/128, AES-128, AES-256)
    /** 0 on failure; lastError() is "password required" or "incorrect password" for password problems. */
    public static long openBytesWithPassword(byte[] pdfBytes, String password) { return nOpenBytesWithPassword(pdfBytes, Gen.cstr(password)); }
    private static native long nOpenBytesWithPassword(byte[] pdfBytes, byte[] password);
    /** {"encrypted","revision","owner","print","modify","copy","annotate","fill_forms","assemble"} */
    public static String securityJson(long handle) { return utf8(nSecurityJson(handle)); }
    private static native byte[] nSecurityJson(long handle);
    /** Needs owner access: opened with the owner password, or pass it here. */
    public static boolean removePassword(long handle, String ownerPassword) { return nRemovePassword(handle, Gen.cstr(ownerPassword)); }
    private static native boolean nRemovePassword(long handle, byte[] ownerPassword);

    /** Handwritten signature: ink strokes "x,y;x,y|x,y;…" in PDF points, subject "Signature". Visual only. */
    public static boolean addInkSignature(long handle, int pageIndex, String colorHex, double strokeWidth, String strokes) { return nAddInkSignature(handle, pageIndex, Gen.cstr(colorHex), strokeWidth, Gen.cstr(strokes)); }
    private static native boolean nAddInkSignature(long handle, int pageIndex, byte[] colorHex, double strokeWidth, byte[] strokes);

    // Attachments
    /** [{"name","description","mime","size","page"}]; page is null for document-level files. */
    public static String attachmentsJson(long handle) { return utf8(nAttachmentsJson(handle)); }
    private static native byte[] nAttachmentsJson(long handle);
    public static byte[] attachmentData(long handle, String name) { return nAttachmentData(handle, Gen.cstr(name)); }
    private static native byte[] nAttachmentData(long handle, byte[] name);
    public static boolean addAttachment(long handle, String name, byte[] data, String mime, String description) { return nAddAttachment(handle, Gen.cstr(name), data, Gen.cstr(mime), Gen.cstr(description)); }
    private static native boolean nAddAttachment(long handle, byte[] name, byte[] data, byte[] mime, byte[] description);
    public static boolean removeAttachment(long handle, String name) { return nRemoveAttachment(handle, Gen.cstr(name)); }
    private static native boolean nRemoveAttachment(long handle, byte[] name);
    /** Paperclip annotation; (x, y) is the icon's top-left corner in PDF points. */
    public static boolean addFileAttachmentAnnot(long handle, int pageIndex, double x, double y, String name, byte[] data, String mime, String description) { return nAddFileAttachmentAnnot(handle, pageIndex, x, y, Gen.cstr(name), data, Gen.cstr(mime), Gen.cstr(description)); }
    private static native boolean nAddFileAttachmentAnnot(long handle, int pageIndex, double x, double y, byte[] name, byte[] data, byte[] mime, byte[] description);

    // Opening, saving and fonts
    /** Clears the error of the last failed call on this thread. */
    public static native void clearError();
    /** EPUB, FictionBook (.fb2 / .fb2.zip), XPS / OpenXPS or CBZ bytes -> new PDF handle, or 0 (module: conversion). */
    public static native long openEbook(byte[] data);
    /** JPEG / PNG / TIFF bytes -> new PDF handle (one page per picture), or 0. */
    public static native long openImage(byte[] data);
    /** Linearized ("Fast Web View") PDF: the first page shows before the download ends. */
    public static native byte[] saveLinearized(long handle);
    /** Registers a Helvetica/Times/Courier-compatible font (e.g. Liberation); false if not such a font. */
    public static native boolean registerStandardFont(byte[] fontBytes);
    /** Whether the Liberation fonts are compiled in. */
    public static native boolean hasBundledFonts();
    /** Subsets the embedded fonts to the glyphs used (module: editor); JSON report or null. */
    public static String subsetFonts(long handle) { return utf8(nSubsetFonts(handle)); }
    private static native byte[] nSubsetFonts(long handle);

    // More export formats
    public static String toHtml(long handle) { return utf8(nToHtml(handle)); }
    private static native byte[] nToHtml(long handle);
    public static String toXml(long handle) { return utf8(nToXml(handle)); }
    private static native byte[] nToXml(long handle);
    public static String toCsv(long handle) { return utf8(nToCsv(handle)); }
    private static native byte[] nToCsv(long handle);
    public static String toRtf(long handle) { return utf8(nToRtf(handle)); }
    private static native byte[] nToRtf(long handle);

    // Standards, rendering, page labels, assistant
    /** PDF/X-4 conversion (module: standards). */
    public static native boolean convertPdfX(long handle);
    /** Overprint simulation for later renders: 0 = PDF/X only (default), 1 = always, 2 = never. */
    public static native boolean setOverprint(long handle, int mode);
    /** {"labels":["i","ii","1"],"ranges":[{"start":0,"style":"roman","prefix":"","first":1}]}. */
    public static String pageLabelsJson(long handle) { return utf8(nPageLabelsJson(handle)); }
    private static native byte[] nPageLabelsJson(long handle);
    /** Takes the ranges array ([] removes the labels); styles decimal, roman, ROMAN, letters, LETTERS, none. */
    public static boolean setPageLabelsJson(long handle, String rangesJson) { return nSetPageLabelsJson(handle, Gen.cstr(rangesJson)); }
    private static native boolean nSetPageLabelsJson(long handle, byte[] rangesJson);
    /**
     * Retrieval for a document assistant: the {@code k} passages most relevant to {@code question}
     * and a page-tagged context of at most {@code maxChars} characters (0 = 200000), as JSON.
     */
    public static String askDocument(long handle, String question, int k, int maxChars) { return utf8(nAskDocument(handle, Gen.cstr(question), k, maxChars)); }
    private static native byte[] nAskDocument(long handle, byte[] question, int k, int maxChars);

    // External signing (HSM, smart card, cloud KMS, signing service), no state in between
    /** Step 1: PDF with an empty signature; cert is PEM or DER (optionally with its chain). Options as for signPkcs12. */
    public static byte[] prepareExternalSignature(long handle, byte[] cert, String optionsJson) { return nPrepareExternalSignature(handle, cert, Gen.cstr(optionsJson)); }
    private static native byte[] nPrepareExternalSignature(long handle, byte[] cert, byte[] optionsJson);
    /** Step 2: the bytes to sign (DER signed attributes; sign their SHA-256 on devices that take a digest). */
    public static native byte[] externalSignatureData(byte[] prepared, byte[] cert);
    /** Step 3: the signed PDF. algorithm 0 = RSA PKCS#1 v1.5 SHA-256, 1 = ECDSA SHA-256; options {"tsa_url","ltv"}. */
    public static byte[] completeExternalSignature(byte[] prepared, byte[] cert, byte[] signature, int algorithm, String optionsJson) { return nCompleteExternalSignature(prepared, cert, signature, algorithm, Gen.cstr(optionsJson)); }
    private static native byte[] nCompleteExternalSignature(byte[] prepared, byte[] cert, byte[] signature, int algorithm, byte[] optionsJson);

    // Templates (module: conversion). Syntax: {{customer.name}}, {{total | currency:"EUR"}},
    // {{#each items}}…{{/each}}, {{#if paid}}…{{else}}…{{/if}}, {{% logo}}. dataJson null = {};
    // options {"strict":false,"locale":"en","flatten":false,"fields":true,"text":true} or null.
    /** Fills a Word template and converts it to PDF: a new handle (free with {@link #free}), or 0. */
    public static long templateDocxToPdf(byte[] template, String dataJson, String optionsJson) { return nTemplateDocxToPdf(template, Gen.cstr(dataJson), Gen.cstr(optionsJson)); }
    private static native long nTemplateDocxToPdf(byte[] template, byte[] dataJson, byte[] optionsJson);
    /** Fills a Word template; the new .docx, empty on failure. */
    public static byte[] templateDocxFill(byte[] template, String dataJson) { return nTemplateDocxFill(template, Gen.cstr(dataJson)); }
    private static native byte[] nTemplateDocxFill(byte[] template, byte[] dataJson);
    /** Fills an HTML template (values escaped, {{{raw}}} not) and lays it out: a new handle, or 0. */
    public static long templateHtmlToPdf(String html, String dataJson, String optionsJson) { return nTemplateHtmlToPdf(Gen.cstr(html), Gen.cstr(dataJson), Gen.cstr(optionsJson)); }
    private static native long nTemplateHtmlToPdf(byte[] html, byte[] dataJson, byte[] optionsJson);
    /** Fills form fields and page-text placeholders in place; fields and lines filled, or -1. */
    public static int templateFillPdf(long handle, String dataJson, String optionsJson) { return nTemplateFillPdf(handle, Gen.cstr(dataJson), Gen.cstr(optionsJson)); }
    private static native int nTemplateFillPdf(long handle, byte[] dataJson, byte[] optionsJson);

    // Document time-stamps, PAdES B-LTA (module: signatures). Write the returned bytes as-is.
    /** Time-stamp from a TSA: {"tsa_url" (required),"hash","field","reserved","ltv"}; the new PDF or empty. */
    public static byte[] addDocumentTimestamp(long handle, String optionsJson) { return nAddDocumentTimestamp(handle, Gen.cstr(optionsJson)); }
    private static native byte[] nAddDocumentTimestamp(long handle, byte[] optionsJson);
    /** {@link #addDocumentTimestamp} for PDF bytes (e.g. straight from {@link #signPkcs12}). */
    public static byte[] addDocumentTimestampBytes(byte[] pdfBytes, String optionsJson) { return nAddDocumentTimestampBytes(pdfBytes, Gen.cstr(optionsJson)); }
    private static native byte[] nAddDocumentTimestampBytes(byte[] pdfBytes, byte[] optionsJson);
    /** Own TSA / HSM, step 1: PDF with an empty time-stamp (options as above, without tsa_url). */
    public static byte[] prepareDocumentTimestamp(long handle, String optionsJson) { return nPrepareDocumentTimestamp(handle, Gen.cstr(optionsJson)); }
    private static native byte[] nPrepareDocumentTimestamp(long handle, byte[] optionsJson);
    /** Step 2: the DER TimeStampReq to POST as application/timestamp-query; hash null = SHA-256. */
    public static byte[] documentTimestampRequest(byte[] prepared, String hash) { return nDocumentTimestampRequest(prepared, Gen.cstr(hash)); }
    private static native byte[] nDocumentTimestampRequest(byte[] prepared, byte[] hash);
    /** Step 3: the time-stamped PDF; token is the DER TimeStampResp or TimeStampToken. */
    public static native byte[] completeDocumentTimestamp(byte[] prepared, byte[] token);

    // Comment threads (module: annotations); annotations are named by num / gen as in annotationsJson.
    /** Reply by {@code author}; the reply's object number (generation 0), or 0. */
    public static int replyToAnnotation(long handle, int pageIndex, int num, int gen, String author, String text) { return nReplyToAnnotation(handle, pageIndex, num, gen, Gen.cstr(author), Gen.cstr(text)); }
    private static native int nReplyToAnnotation(long handle, int pageIndex, int num, int gen, byte[] author, byte[] text);
    /** [{"num","gen","in_reply_to":{"num","gen"},"author","date","text","state","state_model"}], oldest first. */
    public static String annotationRepliesJson(long handle, int pageIndex, int num, int gen) { return utf8(nAnnotationRepliesJson(handle, pageIndex, num, gen)); }
    private static native byte[] nAnnotationRepliesJson(long handle, int pageIndex, int num, int gen);
    /** "Accepted", "Rejected", "Cancelled", "Completed", "None", "Marked" or "Unmarked"; the state reply's number, or 0. */
    public static int setAnnotationState(long handle, int pageIndex, int num, int gen, String author, String state) { return nSetAnnotationState(handle, pageIndex, num, gen, Gen.cstr(author), Gen.cstr(state)); }
    private static native int nSetAnnotationState(long handle, int pageIndex, int num, int gen, byte[] author, byte[] state);

    // Structured data extraction (module: conversion), offline. Options may be null.
    /** Tables of {@code pageIndex} (&lt; 0 = every page): {"tables":[{"page","bbox","kind","rows",…,"csv","markdown"}]}. */
    public static String extractTablesJson(long handle, int pageIndex, String optionsJson) { return utf8(nExtractTablesJson(handle, pageIndex, Gen.cstr(optionsJson))); }
    private static native byte[] nExtractTablesJson(long handle, int pageIndex, byte[] optionsJson);
    /** {"pairs":[{"key","value","type","normalized",…}],"entities":[…]}; options {"pages":[0],"date_order":"dmy"}. */
    public static String extractKeyValuesJson(long handle, String optionsJson) { return utf8(nExtractKeyValuesJson(handle, Gen.cstr(optionsJson))); }
    private static native byte[] nExtractKeyValuesJson(long handle, byte[] optionsJson);
    /** A prompt for extracting {@code schemaJson} with a language model: {"system","prompt","response_schema",…}. */
    public static String extractionPromptJson(long handle, String schemaJson, String optionsJson) { return utf8(nExtractionPromptJson(handle, Gen.cstr(schemaJson), Gen.cstr(optionsJson))); }
    private static native byte[] nExtractionPromptJson(long handle, byte[] schemaJson, byte[] optionsJson);
    /** Validates a model's answer against the schema, grounded on the pages ({@code handle} 0 = no grounding). */
    public static String extractionValidateJson(long handle, String schemaJson, String answerJson) { return utf8(nExtractionValidateJson(handle, Gen.cstr(schemaJson), Gen.cstr(answerJson))); }
    private static native byte[] nExtractionValidateJson(long handle, byte[] schemaJson, byte[] answerJson);
    /** Classifies into one of {@code labelsJson}: {"label","scores":[…],"system","prompt","response_schema"}. */
    public static String classifyDocumentJson(long handle, String labelsJson) { return utf8(nClassifyDocumentJson(handle, Gen.cstr(labelsJson))); }
    private static native byte[] nClassifyDocumentJson(long handle, byte[] labelsJson);

    // XFA forms (module: forms)
    /** {"has_xfa","dynamic","field_count","acroform_field_count","data_value_count","packets":[…]}. */
    public static String xfaInfoJson(long handle) { return utf8(nXfaInfoJson(handle)); }
    private static native byte[] nXfaInfoJson(long handle);
    /** format "xml" (null) or "json" (flat {"path":"value"}); "" when there is no XFA. */
    public static String xfaExportData(long handle, String format) { return utf8(nXfaExportData(handle, Gen.cstr(format))); }
    private static native byte[] nXfaExportData(long handle, byte[] format);
    /** XML replaces the data, JSON sets the given values; values imported, or -1. */
    public static int xfaImportData(long handle, String data, String format) { return nXfaImportData(handle, Gen.cstr(data), Gen.cstr(format)); }
    private static native int nXfaImportData(long handle, byte[] data, byte[] format);
    /** Converts to a plain AcroForm PDF; AcroForm fields, or -1. */
    public static native int xfaToAcroform(long handle);
    /** Converts and flattens; flattened widgets, or -1. */
    public static native int xfaFlatten(long handle);
    /** Removes XFA keeping the AcroForm: 1 removed, 0 no XFA, -1 error. */
    public static native int xfaRemove(long handle);

    // Word-level comparison (module: viewer); options {"ignore_case","detect_moves","align",…} or null.
    /** {"pages_old","pages_new","summary":{…},"changes":[{"type","old_text","new_text",…}]}. */
    public static String compareTextJson(long oldHandle, long newHandle, String optionsJson) { return utf8(nCompareTextJson(oldHandle, newHandle, Gen.cstr(optionsJson))); }
    private static native byte[] nCompareTextJson(long oldHandle, long newHandle, byte[] optionsJson);
    /** The comparison as a highlighted PDF (open with {@link #openBytes}); empty on failure. */
    public static byte[] compareAnnotate(long oldHandle, long newHandle, String optionsJson) { return nCompareAnnotate(oldHandle, newHandle, Gen.cstr(optionsJson)); }
    private static native byte[] nCompareAnnotate(long oldHandle, long newHandle, byte[] optionsJson);

    // Barcodes
    /** Reads the barcodes of {@code pageIndex} (&lt; 0 = every page; module: conversion): [{"format","text","bytes_base64","page","rect","points"}]. */
    public static String readBarcodesJson(long handle, int pageIndex, String optionsJson) { return utf8(nReadBarcodesJson(handle, pageIndex, Gen.cstr(optionsJson))); }
    private static native byte[] nReadBarcodesJson(long handle, int pageIndex, byte[] optionsJson);
    /** Same for a PNG or JPEG image; rect and points in pixels, page null. */
    public static String readBarcodesImageJson(byte[] image, String optionsJson) { return utf8(nReadBarcodesImageJson(image, Gen.cstr(optionsJson))); }
    private static native byte[] nReadBarcodesImageJson(byte[] image, byte[] optionsJson);
    /** Draws a vector barcode ("qr_code", "data_matrix", "code_128", "ean_13", …) into the rectangle (module: editor). */
    public static boolean addBarcode(long handle, int pageIndex, double llx, double lly, double urx, double ury, String format, String text) { return nAddBarcode(handle, pageIndex, llx, lly, urx, ury, Gen.cstr(format), Gen.cstr(text)); }
    private static native boolean nAddBarcode(long handle, int pageIndex, double llx, double lly, double urx, double ury, byte[] format, byte[] text);

    // Neural OCR models (module: ocr), loaded at run time and used by ocrJson.
    /** options {"kind":"detection"|"recognition","languages":"ar+fa","name",…}; dictionary for recognition models, else null. */
    public static boolean ocrLoadModel(String optionsJson, byte[] model, String dictionary) { return nOcrLoadModel(Gen.cstr(optionsJson), model, Gen.cstr(dictionary)); }
    private static native boolean nOcrLoadModel(byte[] optionsJson, byte[] model, byte[] dictionary);
    /** [{"kind","name","languages":[…],"symbols","size"}]. */
    public static String ocrModelsJson() { return utf8(nOcrModelsJson()); }
    private static native byte[] nOcrModelsJson();
    /** Unloads the models of any of {@code languages} ("ar+fa"); null or "" unloads all. Count removed. */
    public static int ocrUnloadModels(String languages) { return nOcrUnloadModels(Gen.cstr(languages)); }
    private static native int nOcrUnloadModels(byte[] languages);

    // PDF/A and PDF/UA conformance (module: standards)
    /** {"compliant","level","failures":[{"clause","message","page","object"}]}; level null = declared, else 2b. */
    public static String validatePdfaJson(long handle, String level) { return utf8(nValidatePdfaJson(handle, Gen.cstr(level))); }
    private static native byte[] nValidatePdfaJson(long handle, byte[] level);
    /** PDF/UA-1 or -2 validation, same JSON as {@link #validatePdfaJson}. */
    public static String validatePdfuaJson(long handle) { return utf8(nValidatePdfuaJson(handle)); }
    private static native byte[] nValidatePdfuaJson(long handle);
    /** Converts to a PDF/A level ("1b" … "4f", null = 2b); false when clauses still fail ({@link #lastError()} lists them). */
    public static boolean convertPdfaLevel(long handle, String level) { return nConvertPdfaLevel(handle, Gen.cstr(level)); }
    private static native boolean nConvertPdfaLevel(long handle, byte[] level);
}
