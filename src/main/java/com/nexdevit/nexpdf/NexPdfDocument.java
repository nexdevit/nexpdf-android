package com.nexdevit.nexpdf;

import java.io.Closeable;

/**
 * An open document: a small object API over {@link NexPdfJni}'s handle-based calls.
 *
 * <pre>{@code
 * try (NexPdfDocument doc = NexPdfDocument.openBytes(bytes)) {
 *     byte[] png = doc.renderPagePng(0, 144);
 *     byte[] out = doc.saveBytes();
 * }
 * }</pre>
 *
 * Every other C function is a method too (generated in {@link GeneratedDocument}; failures throw
 * {@link NexPdfException}); functions without a document are in {@link NexPdfFunctions}.
 * Not thread-safe: use one document from one thread at a time.
 */
public final class NexPdfDocument extends GeneratedDocument implements Closeable {
    private long handle;

    private NexPdfDocument(long handle) {
        this.handle = handle;
    }

    private static NexPdfDocument wrap(long handle, String what) {
        if (handle == 0L) {
            String err = NexPdfJni.lastError();
            throw new IllegalArgumentException(err == null || err.isEmpty() ? "could not open " + what : err);
        }
        return new NexPdfDocument(handle);
    }

    /** Takes ownership of a handle a generated call returned (non-zero). */
    static NexPdfDocument adopt(long handle) {
        return new NexPdfDocument(handle);
    }

    /**
     * Opens PDF bytes, or JPEG / PNG / TIFF pictures (one page each). Word / Excel / PowerPoint
     * files and EPUB / FictionBook / XPS books and CBZ comics are converted (module: conversion).
     */
    public static NexPdfDocument openBytes(byte[] bytes) {
        if (ZipKind.isBook(bytes)) return openEbook(bytes);
        if (ZipKind.isZip(bytes)) return openOffice(bytes);
        return wrap(NexPdfJni.openBytes(bytes), "document");
    }

    /**
     * Opens an encrypted PDF with its user or owner password ({@code null} = no password). A missing
     * or wrong password throws {@link IllegalArgumentException} with "password required" or
     * "incorrect password"; {@link #isPasswordError} tells them apart from other failures.
     */
    public static NexPdfDocument openBytes(byte[] bytes, String password) {
        // Office files, books and comics are converted; they carry no PDF password.
        if (password == null || ZipKind.isZip(bytes) || ZipKind.isBook(bytes)) return openBytes(bytes);
        return wrap(NexPdfJni.openBytesWithPassword(bytes, password), "document");
    }

    /** Whether an exception from {@link #openBytes} means the password is missing or wrong. */
    public static boolean isPasswordError(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return "password required".equals(m) || "incorrect password".equals(m);
    }

    /** EPUB, FictionBook (.fb2 / .fb2.zip), XPS / OpenXPS or CBZ comic bytes to a new PDF (module: conversion). */
    public static NexPdfDocument openEbook(byte[] bytes) {
        return wrap(NexPdfJni.openEbook(bytes), "e-book");
    }

    /** JPEG / PNG / TIFF pictures to a new PDF, one page per picture. */
    public static NexPdfDocument openImage(byte[] bytes) {
        return wrap(NexPdfJni.openImage(bytes), "image");
    }

    /** Converts DOCX / XLSX / PPTX bytes to a new PDF. */
    public static NexPdfDocument openOffice(byte[] bytes) {
        return wrap(NexPdfJni.openOffice(bytes), "Office document");
    }

    /** Lays out HTML as a new PDF. */
    public static NexPdfDocument fromHtml(String html) {
        return wrap(NexPdfJni.fromHtml(html), "HTML");
    }

    /** The native handle, for {@link NexPdfJni} calls. */
    @Override
    public long handle() {
        if (handle == 0L) throw new IllegalStateException("document is closed");
        return handle;
    }

    public int pageCount() {
        return NexPdfJni.pageCount(handle());
    }

    /** Displayed page width in points: the crop box (clipped to the media box), after /Rotate and /UserUnit. */
    public double pageWidth(int pageIndex) {
        return NexPdfJni.pageWidth(handle(), pageIndex);
    }

    /** Displayed page height in points: the crop box (clipped to the media box), after /Rotate and /UserUnit. */
    public double pageHeight(int pageIndex) {
        return NexPdfJni.pageHeight(handle(), pageIndex);
    }

    /**
     * How the page is displayed (crop box, rotation, user unit) and the PDF &lt;-&gt; display transform.
     * Use it for every screen/PDF coordinate conversion. Never null: falls back to an unrotated
     * page of {@link #pageWidth} x {@link #pageHeight} at the origin.
     */
    public PageView pageView(int pageIndex) {
        return PageView.of(handle(), pageIndex);
    }

    public byte[] renderPagePng(int pageIndex, double dpi) {
        return NexPdfJni.renderPagePng(handle(), pageIndex, dpi);
    }

    public String pageText(int pageIndex) {
        return NexPdfJni.extractPageText(handle(), pageIndex);
    }

    public String toMarkdown() {
        return NexPdfJni.extractMarkdown(handle());
    }

    public String toJson() {
        return NexPdfJni.toJson(handle());
    }

    public byte[] toDocx() {
        return NexPdfJni.toDocx(handle());
    }

    /**
     * Finds {@code query}; a JSON array of {@code {page, context, llx, lly, urx, ury}}: the 0-based page,
     * the surrounding text and the match rectangle in PDF points (origin bottom-left).
     */
    public String searchJson(String query) {
        return NexPdfJni.searchJson(handle(), query);
    }

    /** The document, with all changes, as PDF bytes. */
    public byte[] saveBytes() {
        return NexPdfJni.saveBytes(handle());
    }

    /** Linearized ("Fast Web View") PDF bytes: the first page shows before the download ends. */
    public byte[] saveLinearized() {
        return NexPdfJni.saveLinearized(handle());
    }

    /** {@code {"labels":["i","ii","1"],"ranges":[{"start":0,"style":"roman","prefix":"","first":1}]}}. */
    public String pageLabelsJson() {
        return NexPdfJni.pageLabelsJson(handle());
    }

    /** Sets the page label ranges ({@code []} removes them; module: editor). */
    public boolean setPageLabelsJson(String rangesJson) {
        return NexPdfJni.setPageLabelsJson(handle(), rangesJson);
    }

    /** Compacts internal buffers; returns the approximate number of bytes reclaimed. */
    public long trimMemory() {
        return NexPdfJni.trimMemory(handle());
    }

    /**
     * External signing, step 1 of 3: this document with an empty signature, to pass to
     * {@link #externalSignatureData} and then {@link #completeExternalSignature}.
     * {@code cert} is the signer certificate in PEM or DER, optionally followed by its chain.
     */
    public byte[] prepareExternalSignature(byte[] cert, String optionsJson) {
        return NexPdfJni.prepareExternalSignature(handle(), cert, optionsJson);
    }

    /** External signing, step 2: the bytes the HSM / card / KMS signs (DER signed attributes). */
    public static byte[] externalSignatureData(byte[] prepared, byte[] cert) {
        return NexPdfJni.externalSignatureData(prepared, cert);
    }

    /**
     * External signing, step 3: the signed PDF. {@code algorithm} 0 = RSA PKCS#1 v1.5 SHA-256,
     * 1 = ECDSA SHA-256 (DER or raw r||s). Options {@code {"tsa_url":"…","ltv":true}} or null.
     */
    public static byte[] completeExternalSignature(byte[] prepared, byte[] cert, byte[] signature, int algorithm, String optionsJson) {
        return NexPdfJni.completeExternalSignature(prepared, cert, signature, algorithm, optionsJson);
    }

    // ── Templates (module: conversion) ─────────────────────────────────────────────────────

    /** Fills a Word template with {@code dataJson} and converts it to PDF. Throws when it fails (e.g. a strict missing field). */
    public static NexPdfDocument fromDocxTemplate(byte[] template, String dataJson, String optionsJson) {
        return wrap(NexPdfJni.templateDocxToPdf(template, dataJson, optionsJson), "Word template");
    }

    /** Fills an HTML template with {@code dataJson} and lays it out as a new PDF. */
    public static NexPdfDocument fromHtmlTemplate(String html, String dataJson, String optionsJson) {
        return wrap(NexPdfJni.templateHtmlToPdf(html, dataJson, optionsJson), "HTML template");
    }

    /** Fills a Word template; the new .docx (empty on failure, see {@link NexPdfJni#lastError()}). */
    public static byte[] fillDocxTemplate(byte[] template, String dataJson) {
        return NexPdfJni.templateDocxFill(template, dataJson);
    }

    /** Fills this PDF's form fields and text placeholders; the number filled, or -1. */
    public int fillTemplate(String dataJson, String optionsJson) {
        return NexPdfJni.templateFillPdf(handle(), dataJson, optionsJson);
    }

    // ── Document time-stamps and comment threads ───────────────────────────────────────────

    /** This document with a PAdES document time-stamp from {@code tsa_url} (module: signatures). */
    public byte[] addDocumentTimestamp(String optionsJson) {
        return NexPdfJni.addDocumentTimestamp(handle(), optionsJson);
    }

    /** Own TSA / HSM, step 1 (then {@link NexPdfJni#documentTimestampRequest}, {@link NexPdfJni#completeDocumentTimestamp}). */
    public byte[] prepareDocumentTimestamp(String optionsJson) {
        return NexPdfJni.prepareDocumentTimestamp(handle(), optionsJson);
    }

    /** Replies to annotation num / gen; the reply's object number, or 0. */
    public int replyToAnnotation(int pageIndex, int num, int gen, String author, String text) {
        return NexPdfJni.replyToAnnotation(handle(), pageIndex, num, gen, author, text);
    }

    /** The thread under an annotation, oldest first, as JSON. */
    public String annotationRepliesJson(int pageIndex, int num, int gen) {
        return NexPdfJni.annotationRepliesJson(handle(), pageIndex, num, gen);
    }

    /** Sets a reviewer state ("Accepted", "Rejected", "Completed", "Marked", …); the state reply's number, or 0. */
    public int setAnnotationState(int pageIndex, int num, int gen, String author, String state) {
        return NexPdfJni.setAnnotationState(handle(), pageIndex, num, gen, author, state);
    }

    // ── Structured data extraction (module: conversion) ────────────────────────────────────

    /** Tables of {@code pageIndex} (&lt; 0 = every page) as JSON. */
    public String extractTablesJson(int pageIndex, String optionsJson) {
        return NexPdfJni.extractTablesJson(handle(), pageIndex, optionsJson);
    }

    public String extractKeyValuesJson(String optionsJson) {
        return NexPdfJni.extractKeyValuesJson(handle(), optionsJson);
    }

    public String extractionPromptJson(String schemaJson, String optionsJson) {
        return NexPdfJni.extractionPromptJson(handle(), schemaJson, optionsJson);
    }

    /** Validates a language model's answer against the schema, grounded on this document's pages. */
    public String extractionValidateJson(String schemaJson, String answerJson) {
        return NexPdfJni.extractionValidateJson(handle(), schemaJson, answerJson);
    }

    public String classifyJson(String labelsJson) {
        return NexPdfJni.classifyDocumentJson(handle(), labelsJson);
    }

    // ── XFA forms (module: forms) ──────────────────────────────────────────────────────────

    public String xfaInfoJson() {
        return NexPdfJni.xfaInfoJson(handle());
    }

    /** "xml" (null) or "json"; "" when there is no XFA. */
    public String xfaExportData(String format) {
        return NexPdfJni.xfaExportData(handle(), format);
    }

    public int xfaImportData(String data, String format) {
        return NexPdfJni.xfaImportData(handle(), data, format);
    }

    public int xfaToAcroform() {
        return NexPdfJni.xfaToAcroform(handle());
    }

    public int xfaFlatten() {
        return NexPdfJni.xfaFlatten(handle());
    }

    public int xfaRemove() {
        return NexPdfJni.xfaRemove(handle());
    }

    // ── Comparison, barcodes, conformance ──────────────────────────────────────────────────

    /** Word-level changes from this (old) document to {@code newer}, as JSON (module: viewer). */
    public String compareTextJson(NexPdfDocument newer, String optionsJson) {
        return NexPdfJni.compareTextJson(handle(), newer.handle(), optionsJson);
    }

    /** The comparison as a PDF with highlight annotations (open it with {@link #openBytes}). */
    public byte[] compareAnnotate(NexPdfDocument newer, String optionsJson) {
        return NexPdfJni.compareAnnotate(handle(), newer.handle(), optionsJson);
    }

    /** Barcodes on {@code pageIndex} (&lt; 0 = every page) as JSON, rectangles in PDF points. */
    public String readBarcodesJson(int pageIndex, String optionsJson) {
        return NexPdfJni.readBarcodesJson(handle(), pageIndex, optionsJson);
    }

    /** Barcodes in a PNG or JPEG picture as JSON, rectangles in pixels. */
    public static String readBarcodesImageJson(byte[] image, String optionsJson) {
        return NexPdfJni.readBarcodesImageJson(image, optionsJson);
    }

    /** Draws {@code text} as a vector barcode into the rectangle (PDF points). */
    public boolean addBarcode(int pageIndex, double llx, double lly, double urx, double ury, String format, String text) {
        return NexPdfJni.addBarcode(handle(), pageIndex, llx, lly, urx, ury, format, text);
    }

    public String validatePdfaJson(String level) {
        return NexPdfJni.validatePdfaJson(handle(), level);
    }

    public String validatePdfuaJson() {
        return NexPdfJni.validatePdfuaJson(handle());
    }

    /** Converts to a PDF/A level; false when clauses still fail ({@link NexPdfJni#lastError()} lists them). */
    public boolean convertPdfaLevel(String level) {
        return NexPdfJni.convertPdfaLevel(handle(), level);
    }

    public boolean isClosed() {
        return handle == 0L;
    }

    @Override
    public void close() {
        if (handle != 0L) {
            NexPdfJni.free(handle);
            handle = 0L;
        }
    }
}
