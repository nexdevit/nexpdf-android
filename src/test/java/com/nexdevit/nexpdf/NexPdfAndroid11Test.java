package com.nexdevit.nexpdf;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * JVM test of the JNI methods added for the NexPDF 1.1 C functions. Without a license it checks
 * that every native links, that the viewer-level word comparison works end to end, and that
 * licensed calls fail the documented way ("" / empty / 0 / -1 / false plus lastError). With
 * NEXPDF_LICENSE (key or license.xml for $NEXPDF_PLATFORM, default "server", and
 * $NEXPDF_APP_ID, default "nexpdf-webviewer") it also runs templates, threads, barcodes,
 * extraction and PDF/A.
 */
public final class NexPdfAndroid11Test {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    /** A one-page PDF with the given lines of Helvetica text, built by hand (no license needed). */
    static byte[] simplePdf(String... lines) {
        StringBuilder content = new StringBuilder("BT /F1 14 Tf 72 720 Td 18 TL\n");
        for (String l : lines) content.append('(').append(l.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")).append(") Tj T*\n");
        content.append("ET");
        String[] objs = {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>",
            "<< /Length " + content.length() + " >>\nstream\n" + content + "\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        StringBuilder sb = new StringBuilder("%PDF-1.7\n");
        for (int i = 0; i < objs.length; i++) {
            offsets.add(sb.length());
            sb.append(i + 1).append(" 0 obj\n").append(objs[i]).append("\nendobj\n");
        }
        int xref = sb.length();
        sb.append("xref\n0 ").append(objs.length + 1).append("\n0000000000 65535 f \n");
        for (int off : offsets) sb.append(String.format("%010d 00000 n \n", off));
        sb.append("trailer\n<< /Size ").append(objs.length + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        out.writeBytes(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        return out.toByteArray();
    }

    private static void failsWithLicenseError(boolean failed, String what) {
        check(failed, what + " fails without a license");
        String err = NexPdfJni.lastError();
        check(err.toLowerCase().contains("licen"), what + " sets a license error: " + err);
        NexPdfJni.clearError();
    }

    private static boolean activate() throws Exception {
        String key = System.getenv("NEXPDF_LICENSE");
        if (key == null || key.isEmpty()) return false;
        if (!key.startsWith("NEX") && !key.trim().startsWith("<")) key = Files.readString(new File(key).toPath());
        String platform = System.getenv().getOrDefault("NEXPDF_PLATFORM", "server");
        String app = System.getenv().getOrDefault("NEXPDF_APP_ID", "nexpdf-webviewer");
        int state = NexPdfJni.licenseActivate(key, platform, app);
        check(state >= 1, "license activation returned " + state);
        return true;
    }

    public static void runAllTests() throws Exception {
        byte[] oldPdf = simplePdf("The quick brown fox jumps over the lazy dog.", "Payment is due in thirty days.");
        byte[] newPdf = simplePdf("The quick red fox jumps over the lazy dog.", "Payment is due in thirty days.");
        try (NexPdfDocument a = NexPdfDocument.openBytes(oldPdf); NexPdfDocument b = NexPdfDocument.openBytes(newPdf)) {
            check(a.pageText(0).contains("brown fox"), "hand-made PDF opens: " + a.pageText(0));

            // Viewer module: works unlicensed.
            String diff = a.compareTextJson(b, null);
            check(diff.contains("\"changes\"") && diff.contains("brown") && diff.contains("red"), "compareTextJson: " + diff);
            byte[] annotated = a.compareAnnotate(b, "{\"output\":\"both\"}");
            check(annotated.length > 0 && new String(annotated, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"), "compareAnnotate: " + NexPdfJni.lastError());
            try (NexPdfDocument marked = NexPdfDocument.openBytes(annotated)) {
                check(marked.pageCount() == 2, "old page then new page");
                check(NexPdfJni.annotationsJson(marked.handle(), 0).contains("Highlight"), "highlights on the old page");
            }

            if (!activate()) {
                // Every other 1.1 call links and fails the documented way without a license.
                long h = a.handle();
                failsWithLicenseError(NexPdfJni.templateHtmlToPdf("<p>{{name}}</p>", "{\"name\":\"Ana\"}", null) == 0L, "templateHtmlToPdf");
                failsWithLicenseError(NexPdfJni.templateDocxToPdf(new byte[] {1, 2, 3}, null, null) == 0L, "templateDocxToPdf");
                failsWithLicenseError(NexPdfJni.templateDocxFill(new byte[] {1, 2, 3}, "{}").length == 0, "templateDocxFill");
                failsWithLicenseError(NexPdfJni.templateFillPdf(h, "{}", null) == -1, "templateFillPdf");
                failsWithLicenseError(NexPdfJni.addDocumentTimestamp(h, "{\"tsa_url\":\"http://127.0.0.1:9/\"}").length == 0, "addDocumentTimestamp");
                failsWithLicenseError(NexPdfJni.addDocumentTimestampBytes(oldPdf, "{\"tsa_url\":\"http://127.0.0.1:9/\"}").length == 0, "addDocumentTimestampBytes");
                failsWithLicenseError(NexPdfJni.prepareDocumentTimestamp(h, null).length == 0, "prepareDocumentTimestamp");
                failsWithLicenseError(NexPdfJni.documentTimestampRequest(oldPdf, null).length == 0, "documentTimestampRequest");
                failsWithLicenseError(NexPdfJni.completeDocumentTimestamp(oldPdf, new byte[] {0x30}).length == 0, "completeDocumentTimestamp");
                failsWithLicenseError(NexPdfJni.replyToAnnotation(h, 0, 1, 0, "Ana", "ok") == 0, "replyToAnnotation");
                failsWithLicenseError(NexPdfJni.annotationRepliesJson(h, 0, 1, 0).isEmpty(), "annotationRepliesJson");
                failsWithLicenseError(NexPdfJni.setAnnotationState(h, 0, 1, 0, "Ana", "Accepted") == 0, "setAnnotationState");
                failsWithLicenseError(NexPdfJni.extractTablesJson(h, -1, null).isEmpty(), "extractTablesJson");
                failsWithLicenseError(NexPdfJni.extractKeyValuesJson(h, null).isEmpty(), "extractKeyValuesJson");
                failsWithLicenseError(NexPdfJni.extractionPromptJson(h, "{\"total\":\"number\"}", null).isEmpty(), "extractionPromptJson");
                failsWithLicenseError(NexPdfJni.extractionValidateJson(0L, "{\"total\":\"number\"}", "{\"total\":1}").isEmpty(), "extractionValidateJson");
                failsWithLicenseError(NexPdfJni.classifyDocumentJson(h, "[\"invoice\",\"contract\"]").isEmpty(), "classifyDocumentJson");
                failsWithLicenseError(NexPdfJni.xfaInfoJson(h).isEmpty(), "xfaInfoJson");
                failsWithLicenseError(NexPdfJni.xfaExportData(h, "json").isEmpty(), "xfaExportData");
                failsWithLicenseError(NexPdfJni.xfaImportData(h, "{}", "json") == -1, "xfaImportData");
                failsWithLicenseError(NexPdfJni.xfaToAcroform(h) == -1, "xfaToAcroform");
                failsWithLicenseError(NexPdfJni.xfaFlatten(h) == -1, "xfaFlatten");
                failsWithLicenseError(NexPdfJni.xfaRemove(h) == -1, "xfaRemove");
                failsWithLicenseError(NexPdfJni.readBarcodesJson(h, 0, null).isEmpty(), "readBarcodesJson");
                failsWithLicenseError(NexPdfJni.readBarcodesImageJson(new byte[] {(byte) 0x89, 'P', 'N', 'G'}, null).isEmpty(), "readBarcodesImageJson");
                failsWithLicenseError(!NexPdfJni.addBarcode(h, 0, 72, 72, 172, 172, "qr_code", "hello"), "addBarcode");
                failsWithLicenseError(!NexPdfJni.ocrLoadModel("{\"kind\":\"detection\"}", new byte[] {0}, null), "ocrLoadModel");
                failsWithLicenseError(NexPdfJni.validatePdfaJson(h, "2b").isEmpty(), "validatePdfaJson");
                failsWithLicenseError(NexPdfJni.validatePdfuaJson(h).isEmpty(), "validatePdfuaJson");
                failsWithLicenseError(!NexPdfJni.convertPdfaLevel(h, "2b"), "convertPdfaLevel");
                // Model registry queries link; they report the (empty) registry or 0 removed, or a license error.
                String models = NexPdfJni.ocrModelsJson();
                check(models.isEmpty() || models.startsWith("["), "ocrModelsJson: " + models);
                check(NexPdfJni.ocrUnloadModels(null) <= 0, "ocrUnloadModels");
                NexPdfJni.clearError();
                // The generic entry point reaches the same functions.
                String reply = NexPdfJni.invoke("{\"fn\":\"validate_pdfua_json\",\"args\":[999]}");
                check(reply.contains("\"ok\":false"), "invoke reports errors: " + reply);
                System.out.println("Android 1.1 API test: compare ok, every licensed call links and reports the license error; set NEXPDF_LICENSE for the rest");
                return;
            }
            licensed(a);
        }
        System.out.println("Android 1.1 API test PASSED");
    }

    private static void licensed(NexPdfDocument a) {
        try (NexPdfDocument t = NexPdfDocument.fromHtmlTemplate("<h1>Invoice {{number}}</h1><p>{{customer.name | upper}}</p>",
                "{\"number\":\"A-7\",\"customer\":{\"name\":\"Ana\"}}", null)) {
            String text = t.pageText(0);
            check(text.contains("A-7") && text.contains("ANA"), "HTML template: " + text);
            check(t.addBarcode(0, 72, 72, 172, 172, "qr_code", "NEXPDF-1.1"), "addBarcode: " + NexPdfJni.lastError());
            String codes = t.readBarcodesJson(0, null);
            check(codes.contains("NEXPDF-1.1"), "barcode read back: " + codes);
            check(t.extractKeyValuesJson(null).contains("\"pairs\""), "extractKeyValuesJson");
            check(t.extractTablesJson(-1, null).contains("\"tables\""), "extractTablesJson");
            check(t.extractionPromptJson("{\"number\":\"string\"}", null).contains("\"prompt\""), "extractionPromptJson");
            check(t.extractionValidateJson("{\"number\":\"string\"}", "{\"number\":\"A-7\"}").contains("\"valid\":true"), "extractionValidateJson");
            check(t.classifyJson("[\"invoice\",\"contract\"]").contains("invoice"), "classifyJson");
            check(t.xfaInfoJson().contains("\"has_xfa\":false"), "xfaInfoJson");
            check(t.xfaRemove() == 0, "no XFA to remove");
            check(t.validatePdfaJson("2b").contains("\"compliant\""), "validatePdfaJson");
            check(t.validatePdfuaJson().contains("PDF/UA"), "validatePdfuaJson");
            check(t.convertPdfaLevel("2b") || !NexPdfJni.lastError().isEmpty(), "convertPdfaLevel reports its result");
            check(NexPdfJni.addAnnotation(t.handle(), 0, "Text", "#ffcc00", 1.0, "Check", 300, 700, 320, 720), "note");
            String annots = NexPdfJni.annotationsJson(t.handle(), 0);
            int num = Integer.parseInt(annots.replaceAll("(?s).*?\"num\":(\\d+).*", "$1"));
            check(t.replyToAnnotation(0, num, 0, "Rui", "Looks good") > 0, "reply: " + NexPdfJni.lastError());
            check(t.setAnnotationState(0, num, 0, "Rui", "Accepted") > 0, "state");
            String thread = t.annotationRepliesJson(0, num, 0);
            check(thread.contains("Looks good") && thread.contains("Accepted"), "thread: " + thread);
            // Signature field picture (the reader's "Add signature" dialog), without signing.
            check(NexPdfJni.addFormField(t.handle(), 0, "signature", "sig1", 300, 100, 500, 160), "signature field: " + NexPdfJni.lastError());
            byte[] rgba = new byte[4 * 3 * 2];
            for (int i = 0; i < rgba.length; i += 4) { rgba[i + 2] = (byte) 200; rgba[i + 3] = (byte) (i == 0 ? 0 : 255); }
            check(NexPdfJni.setSignatureAppearance(t.handle(), "sig1", rgba, 4, 3) == false, "wrong RGBA size is refused");
            check(!NexPdfJni.lastError().isEmpty(), "wrong RGBA size sets an error");
            check(NexPdfJni.setSignatureAppearance(t.handle(), "sig1", java.util.Arrays.copyOf(rgba, 4 * 3 * 4), 4, 3), "setSignatureAppearance: " + NexPdfJni.lastError());
            String sig = NexPdfJni.formFieldsJson(t.handle());
            check(sig.contains("\"has_appearance\":true") && sig.contains("\"signed\":false"), "signature picture shown, unsigned: " + sig);
        }
        check(a.fillTemplate("{}", null) >= 0, "fillTemplate");
        check(NexPdfJni.ocrModelsJson().startsWith("["), "ocrModelsJson");
        check(NexPdfJni.ocrUnloadModels(null) >= 0, "ocrUnloadModels");
    }

    public static void main(String[] args) throws Exception {
        runAllTests();
    }
}
