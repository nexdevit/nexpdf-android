package com.nexdevit.nexpdf;

import java.nio.charset.StandardCharsets;

/**
 * End-to-end Android / JVM JNI test suite exercising the native Rust NexPDF engine:
 * HTML -> PDF, Rendering PNG, Text/Markdown/JSON/DOCX extraction, Watermark, Docs Editor
 * (Add Blank, Reverse, Rotate, Delete), PDF/A, AES-256 Encryption, and Save/Reopen.
 */
public final class NexPdfAndroidTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    public static void runAllTests() {
        long t0 = System.nanoTime();

        String ver = NexPdfJni.version();
        check(ver != null && !ver.isEmpty(), "version must be non-empty");

        // 1. HTML -> PDF Generation
        String html = "<h1>NexPDF Android SDK</h1><p>Native ARM64 Rust engine via JNI.</p>"
            + "<table><tr><th>Feature</th><th>Status</th></tr><tr><td>Annotations</td><td>OK</td></tr></table>";
        long doc = NexPdfJni.fromHtml(html);
        check(doc != 0L, "fromHtml returned valid native handle: " + NexPdfJni.lastError());

        try {
            check(NexPdfJni.pageCount(doc) == 1, "initial pageCount == 1");

            // 2. Render page to PNG at 144 DPI
            byte[] png = NexPdfJni.renderPagePng(doc, 0, 144.0);
            check(png.length > 5000, "rendered PNG non-trivial");
            check(png[0] == (byte) 0x89 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G', "valid PNG header");

            // 3. Text, Markdown, JSON & DOCX conversion
            String text = NexPdfJni.extractPageText(doc, 0);
            check(text.contains("NexPDF Android SDK"), "extracted text contains title");
            String md = NexPdfJni.extractMarkdown(doc);
            check(md.contains("NexPDF Android SDK"), "markdown contains title");
            String json = NexPdfJni.toJson(doc);
            check(json.contains("Native ARM64 Rust engine"), "JSON contains body");
            byte[] docx = NexPdfJni.toDocx(doc);
            check(docx.length > 500 && docx[0] == 'P' && docx[1] == 'K', "valid OOXML DOCX ZIP");

            // 4. Mobile Docs Editor ops: Add Blank -> Reverse -> Rotate -> Delete
            check(NexPdfJni.addBlankPage(doc), "addBlankPage succeeded");
            check(NexPdfJni.pageCount(doc) == 2, "pageCount == 2 after addBlankPage");
            check(NexPdfJni.reversePages(doc), "reversePages succeeded");
            check(NexPdfJni.rotatePage(doc, 0, 90), "rotatePage succeeded");
            check(NexPdfJni.deletePage(doc, 0), "deletePage succeeded");
            check(NexPdfJni.pageCount(doc) == 1, "pageCount == 1 after deletePage");

            // 5. Watermark, PDF/A & Save/Reopen roundtrip
            check(NexPdfJni.addWatermark(doc, "ANDROID TEST"), "addWatermark succeeded");
            check(NexPdfJni.convertPdfA(doc), "convertPdfA succeeded");
            byte[] saved = NexPdfJni.saveBytes(doc);
            String hdr = new String(saved, 0, 5, StandardCharsets.US_ASCII);
            check(hdr.equals("%PDF-"), "saved PDF has valid %PDF- header");

            long reopened = NexPdfJni.openBytes(saved);
            check(reopened != 0L, "reopened saved PDF");
            check(NexPdfJni.pageCount(reopened) == 1, "reopened pageCount == 1");
            check(NexPdfJni.encryptAes256(reopened, "user123", "owner456"), "encryptAes256 succeeded");
            NexPdfJni.free(reopened);

            double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
            System.out.printf(
                "Android JNI Test Suite PASSED (version=%s, PNG=%d B, DOCX=%d B, PDF=%d B, %.1f ms)%n",
                ver, png.length, docx.length, saved.length, elapsedMs
            );
        } finally {
            NexPdfJni.free(doc);
        }
    }

    public static void main(String[] args) throws Exception {
        // Creating and editing documents needs a license: NEXPDF_LICENSE is a key or license.xml
        // for $NEXPDF_PLATFORM (default "server") and $NEXPDF_APP_ID (default "nexpdf-webviewer").
        String key = System.getenv("NEXPDF_LICENSE");
        if (key != null && !key.isEmpty()) {
            if (!key.startsWith("NEX") && !key.trim().startsWith("<")) key = java.nio.file.Files.readString(java.nio.file.Paths.get(key));
            int state = NexPdfJni.licenseActivate(key, System.getenv().getOrDefault("NEXPDF_PLATFORM", "server"),
                System.getenv().getOrDefault("NEXPDF_APP_ID", "nexpdf-webviewer"));
            check(state >= 1, "license activation returned " + state);
        }
        runAllTests();
    }
}
