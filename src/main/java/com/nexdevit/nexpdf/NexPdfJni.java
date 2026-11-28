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

    public static native String version();

    /**
     * Activates a license for this process. Returns 2 (licensed), 1 (trial) or a negative code
     * (-1 malformed, -2 bad signature, -3 unsupported version, -4 expired, -5 not yet valid,
     * -6 wrong platform, -7 wrong application id). Prefer {@link NexPdfLicense#initialize}.
     */
    public static native int licenseActivate(String keyOrXml, String platform, String appId);
    /** Current license state as JSON. */
    public static native String licenseStatusJson();
    /** Why the last call on this thread failed (e.g. a module the license lacks), or "". */
    public static native String lastError();
    public static native long openBytes(byte[] pdfBytes);
    public static native long fromHtml(String html);
    public static native byte[] saveBytes(long handle);
    public static native void free(long handle);

    public static native int pageCount(long handle);
    public static native String extractPageText(long handle, int pageIndex);
    public static native String extractMarkdown(long handle);
    public static native String toJson(long handle);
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
    public static native String ocrJson(long handle, String optionsJson);
    /** The whole API as one JSON call: {"fn":"to_xlsx","args":[handle]} -> {"ok":true,"result":…}. Handles here are invoke handles, not the long handles above. */
    public static native String invoke(String requestJson);
    /** Responsive HTML of the text for small screens; options {"pages":[..],"images":true,"full_page":true,"title":".."}. */
    public static native String reflowHtml(long handle, String optionsJson);
    /** Page background (colour and/or RGB picture, rgb may be null). Returns pages changed or -1. */
    public static native int setPageBackground(long handle, String optionsJson, byte[] rgb, int width, int height);
    /** Removes NexPDF backgrounds; pagesJson "[0,2]" or null for all. Returns pages changed or -1. */
    public static native int removePageBackground(long handle, String pagesJson);
    /** Picture stamp from RGBA pixels (PDF points, origin bottom-left). */
    public static native boolean addImageStamp(long handle, int pageIndex, double llx, double lly, double urx, double ury, byte[] rgba, int width, int height, double opacity);
    /** Stores a measurement; json {"kind","points":[[x,y],..],"unit","per_point","label","color"}. */
    public static native String addMeasurement(long handle, int pageIndex, String json);
    /** Stored measurements as a JSON array. */
    public static native String measurementsJson(long handle);
    public static native byte[] renderPagePng(long handle, int pageIndex, double dpi);

    public static native boolean addWatermark(long handle, String text);
    public static native boolean encryptAes256(long handle, String userPw, String ownerPw);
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
    public static native boolean addAnnotation(long handle, int pageIndex, String kind, String colorHex, double opacity, String contents, double llx, double lly, double urx, double ury);
    public static native boolean addInk(long handle, int pageIndex, String colorHex, double strokeWidth, double opacity, String coords);
    public static native String searchJson(long handle, String query);
    /** Line or arrow from (x1,y1) to (x2,y2) in PDF points; kind is "Line" or "Arrow". */
    public static native boolean addLine(long handle, int pageIndex, String kind, String colorHex, double opacity, double strokeWidth, double x1, double y1, double x2, double y2);
    /** JSON array of {num, gen, kind, color, contents, llx, lly, urx, ury}. */
    public static native String annotationsJson(long handle, int pageIndex);
    /** {"width","height","rotation","user_unit","crop":[..],"to_display":[a,b,c,d,e,f]} or null. */
    public static native String pageViewJson(long handle, int pageIndex);
    public static native boolean removeAnnotation(long handle, int pageIndex, int num, int gen);
    public static native boolean moveAnnotation(long handle, int num, int gen, double dx, double dy);
    public static native String pageBlocksJson(long handle, int pageIndex);
    /**
     * Text lines and images of the page itself: [{id, kind:"text"|"image", text, rect:[llx,lly,urx,ury],
     * size, color:"#rrggbb", font, family, bold, italic, edited, px:[w,h]}]. Ids last until the next edit.
     */
    public static native String pageContentJson(long handle, int pageIndex);
    /** Edits text line {@code id}: JSON {text?, size?, color?, dx?, dy?, family?, bold?, italic?}; empty text deletes it. */
    public static native boolean editText(long handle, int pageIndex, String id, String changeJson);
    /** Adds editable page text: JSON {text, x, y (baseline), size, color, family, bold, italic}. */
    public static native boolean addPageText(long handle, int pageIndex, String json);
    /** Deletes a text line or image of the page content. */
    public static native boolean deleteContent(long handle, int pageIndex, String id);
    /** Moves / resizes image {@code id} to the rectangle (PDF points). */
    public static native boolean transformImage(long handle, int pageIndex, String id, double llx, double lly, double urx, double ury);
    /** Replaces image {@code id} with RGB24 pixels (width × height × 3 bytes). */
    public static native boolean replaceImage(long handle, int pageIndex, String id, byte[] rgb, int width, int height);
    public static native boolean editTextBlock(long handle, int pageIndex, String text, String colorHex, double fontSize, boolean bold, boolean italic, boolean replaceExisting, double llx, double lly, double urx, double ury);
    public static native boolean addFormField(long handle, int pageIndex, String kind, String name, double llx, double lly, double urx, double ury);
    /** Finds and permanently redacts every match. {@code mode}: 0 text, 1 regular expression,
     *  2 pattern id ({@code email}, {@code phone}, {@code credit-card}, {@code iban}, {@code pt-nif},
     *  {@code us-ssn}, {@code ipv4}, {@code url}, {@code date}). Returns the areas redacted or -1. */
    public static native int redactMatches(long handle, String query, int mode, boolean fillWhite);
    /** Tags the document for accessibility (PDF/UA). {@code lang} is a BCP 47 tag or null for en-US.
     *  Returns a JSON report, or null on error ({@link #lastError()}). */
    public static native String autoTag(long handle, String lang, boolean force);
    /** Inserts one page per picture (JPEG, PNG, TIFF) at {@code index}. Returns the pages added or -1. */
    public static native int insertImagePages(long handle, int index, byte[] data);
    public static native boolean applyRedaction(long handle, int pageIndex, double llx, double lly, double urx, double ury, boolean fillWhite);
    public static native boolean duplicatePage(long handle, int pageIndex);

    // ── Extended API ── Strings come back as "" on failure; see lastError(). ──────────────

    // Annotations
    public static native String exportXfdf(long handle);
    public static native int importXfdf(long handle, String xfdf);
    /** pageIndex &lt; 0 flattens every page. Returns the count or -1. */
    public static native int flattenAnnotations(long handle, int pageIndex);
    public static native boolean setAnnotationContents(long handle, int num, int gen, String contents);

    // Forms
    /** [{"name","kind","value","llx","lly","urx","ury","read_only","required"}] */
    public static native String formFieldsJson(long handle);
    /** Check boxes take "true"/"false"; list fields the option text. */
    /**
     * Sets a field as a viewer would: keystroke/validate scripts check the value (false plus
     * {@link #lastError()} when rejected), then every calculated field is recomputed.
     */
    public static native boolean fillFormField(long handle, String name, String value);
    public static native int flattenForms(long handle);
    public static native String exportFormJson(long handle);
    public static native int importFormJson(long handle, String json);
    /** Runs every calculate script (AFSimple_Calculate and custom ones); returns how many fields changed. */
    public static native int recalculateForms(long handle);
    public static native byte[] exportFormFdf(long handle, String pdfName);
    public static native int importFormFdf(long handle, byte[] fdf);
    public static native String exportFormXfdf(long handle, String pdfName);
    public static native int importFormXfdf(long handle, String xfdf);

    // Pages
    public static native boolean appendDocument(long handle, long other);
    /** New document with the given pages (free with {@link #free}); 0 on failure. */
    public static native long extractPages(long handle, int[] pageIndices);
    public static native boolean movePage(long handle, int from, int to);
    public static native boolean cropPage(long handle, int pageIndex, double llx, double lly, double urx, double ury);

    // Bookmarks, layers, metadata
    /** [{"title","page","children":[…]}] */
    public static native String outlinesJson(long handle);
    public static native boolean setOutlinesJson(long handle, String json);
    /** [{"num","gen","name","visible","printable"}] */
    public static native String layersJson(long handle);
    public static native boolean setLayerVisible(long handle, int num, int gen, boolean visible);
    public static native String metadataJson(long handle);
    /** null arguments keep the current value. */
    public static native boolean setMetadata(long handle, String title, String author, String subject, String keywords);

    // Security
    public static final int PERM_PRINT = 1, PERM_MODIFY = 2, PERM_COPY = 4, PERM_ANNOTATE = 8, PERM_FILL_FORMS = 16, PERM_ASSEMBLE = 32;
    public static native boolean encryptWithPermissions(long handle, String userPw, String ownerPw, int permissions);
    public static native int removeWatermarks(long handle);
    /** "{page}" and "{total}" are replaced; null = none; fontSize &lt;= 0 = default. */
    public static native boolean addHeaderFooter(long handle, String header, String footer, double fontSize);
    public static native boolean addBates(long handle, String prefix, long start, int digits);

    // Digital signatures — write the returned bytes as-is; re-saving the handle breaks the signature.
    public static native byte[] signPades(long handle, String signer, String reason, String location);
    /** [{"signer","subject","digest_ok","signature_ok","timestamp","ltv","level"}] */
    public static native String verifySignaturesJson(byte[] pdfBytes);
    /** Verifies signatures treating the PEM certificates in {@code rootsPem} (nullable) as trust anchors. */
    public static native String verifySignaturesWithRootsJson(byte[] pdfBytes, String rootsPem);
    /** Certificate summary of a PKCS#12 (.p12/.pfx) file, or null (see lastError) on a wrong password. */
    public static native String pkcs12InfoJson(byte[] p12, String password);
    /**
     * PAdES signature with a PKCS#12 identity (null p12 = self-signed test certificate). Options JSON:
     * name, reason, location, contact, field, tsa_url, ltv, appearance {page, rect:[llx,lly,urx,ury], ink, text}.
     */
    public static native byte[] signPkcs12(long handle, byte[] p12, String password, String optionsJson);
    /** Adds a DSS (OCSP/CRL) for long-term validation; returns the updated PDF. */
    public static native byte[] addLtv(byte[] pdfBytes);

    // Compare & optimise
    public static native String compareJson(long a, long b, double dpi);
    public static native byte[] compareOverlayPng(long a, long b, int pageIndex, double dpi);
    public static native String optimize(long handle);

    // Password-protected documents (RC4 40/128, AES-128, AES-256)
    /** 0 on failure; lastError() is "password required" or "incorrect password" for password problems. */
    public static native long openBytesWithPassword(byte[] pdfBytes, String password);
    /** {"encrypted","revision","owner","print","modify","copy","annotate","fill_forms","assemble"} */
    public static native String securityJson(long handle);
    /** Needs owner access: opened with the owner password, or pass it here. */
    public static native boolean removePassword(long handle, String ownerPassword);

    /** Handwritten signature: ink strokes "x,y;x,y|x,y;…" in PDF points, subject "Signature". Visual only. */
    public static native boolean addInkSignature(long handle, int pageIndex, String colorHex, double strokeWidth, String strokes);

    // Attachments
    /** [{"name","description","mime","size","page"}]; page is null for document-level files. */
    public static native String attachmentsJson(long handle);
    public static native byte[] attachmentData(long handle, String name);
    public static native boolean addAttachment(long handle, String name, byte[] data, String mime, String description);
    public static native boolean removeAttachment(long handle, String name);
    /** Paperclip annotation; (x, y) is the icon's top-left corner in PDF points. */
    public static native boolean addFileAttachmentAnnot(long handle, int pageIndex, double x, double y, String name, byte[] data, String mime, String description);
}
