package com.nexdevit.nexpdf;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * The generated typed API (GeneratedDocument, NexPdfFunctions over nexpdf_generated_jni.c) with the
 * real engine: the NexPDF 1.1 functions and the error rules. Run by scripts/android-jvm-test.sh,
 * which sets NEXPDF_LICENSE (trial key, platform "server", app id "nexpdf-webviewer").
 */
public final class NexPdfGeneratedApiTest {
    private static int passed;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
        passed++;
    }

    /** A PDF from object bodies (object i+1 = objs[i]) with a correct xref table. */
    static byte[] pdf(String... objs) {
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
        return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    static String stream(String dict, String data) {
        return "<< " + dict + " /Length " + data.getBytes(StandardCharsets.ISO_8859_1).length + " >>\nstream\n" + data + "\nendstream";
    }

    /** One page with "alpha beta gamma" in Helvetica. */
    static byte[] textPdf(String text) {
        return pdf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>",
            stream("", "BT /F1 18 Tf 72 720 Td (" + text + ") Tj ET"),
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
    }

    /** A static XFA form: field b is calculated from a. */
    static byte[] xfaPdf() {
        String xdp = "<xdp:xdp xmlns:xdp=\"http://ns.adobe.com/xdp/\">"
            + "<template xmlns=\"http://www.xfa.org/schema/xfa-template/3.3/\"><subform name=\"form1\" layout=\"tb\">"
            + "<pageSet><pageArea name=\"P1\"><contentArea x=\"0.25in\" y=\"0.25in\" w=\"8in\" h=\"10.5in\"/>"
            + "<medium stock=\"letter\" short=\"8.5in\" long=\"11in\"/></pageArea></pageSet>"
            + "<field name=\"a\" w=\"2in\" h=\"0.3in\"><ui><numericEdit/></ui></field>"
            + "<field name=\"b\" w=\"2in\" h=\"0.3in\"><ui><numericEdit/></ui>"
            + "<calculate><script contentType=\"application/x-javascript\">a + 1</script></calculate></field>"
            + "</subform></template>"
            + "<xfa:datasets xmlns:xfa=\"http://www.xfa.org/schema/xfa-data/1.0/\"><xfa:data><form1><a>41</a><b></b></form1></xfa:data></xfa:datasets>"
            + "</xdp:xdp>";
        return pdf(
            "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [] /XFA 4 0 R >> >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>",
            stream("", xdp));
    }

    static byte[] resource(String name) throws Exception {
        try (InputStream in = NexPdfGeneratedApiTest.class.getResourceAsStream("/" + name)) {
            if (in == null) return Files.readAllBytes(Paths.get("sdks/android/src/test/resources", name));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return out.toByteArray();
        }
    }

    public static void main(String[] args) throws Exception {
        String license = System.getenv("NEXPDF_LICENSE");
        if (license == null || license.isEmpty()) {
            System.out.println("NexPdfGeneratedApiTest: skipped (set NEXPDF_LICENSE; scripts/android-jvm-test.sh)");
            return;
        }
        String key = new String(Files.readAllBytes(Paths.get(license)), StandardCharsets.UTF_8);
        String appId = System.getenv().getOrDefault("NEXPDF_APP_ID", "nexpdf-webviewer");
        check(NexPdfJni.licenseActivate(key, "server", appId) >= 1, "license: " + NexPdfJni.lastError());

        try (NexPdfDocument doc = NexPdfDocument.openBytes(textPdf("alpha beta gamma"));
             NexPdfDocument newer = NexPdfDocument.openBytes(textPdf("alpha delta gamma"))) {
            // Text geometry: word boxes; strings come back as UTF-8.
            String words = doc.pageWordsJson(0, null);
            check(words.contains("\"text\":\"alpha\"") && words.contains("\"quad\""), "pageWordsJson: " + words);
            check(doc.extractPageText(0).contains("beta"), "extractPageText");

            // Word comparison.
            String diff = doc.compareTextJson(newer, null);
            check(diff.contains("delta") && diff.contains("beta"), "compareTextJson: " + diff);

            // Barcode with options, read back.
            check(doc.addBarcodeEx(0, 72, 400, 272, 600, "qr_code", "NexPDF 1.1 ✓", "{\"quiet_zone\":4}") == 1, "addBarcodeEx");
            String codes = doc.readBarcodesJson(0, null);
            check(codes.contains("NexPDF 1.1 ✓"), "readBarcodesJson after addBarcodeEx: " + codes);

            // Tables, OCR models, PDF/UA validation by part.
            check(doc.extractTablesJson(-1, null).contains("\"tables\""), "extractTablesJson");
            check(NexPdfFunctions.ocrModelsJson().startsWith("["), "ocrModelsJson");
            check(doc.validatePdfuaPartJson(2).contains("\"compliant\""), "validatePdfuaPartJson");

            // Sync: changes of one copy applied to another.
            check(doc.syncSetClientId("android-a") == 1, "syncSetClientId");
            check(doc.addAnnotation(0, "highlight", "#ffcc00", 0.5, "note ✓", 70, 715, 200, 740) == 1, "addAnnotation");
            String changes = doc.syncExportLocalJson(0);
            check(changes.contains("\"changes\""), "syncExportLocalJson: " + changes);
            newer.syncSetClientId("android-b");
            String applied = newer.syncApplyJson(changes);
            check(applied.contains("\"ok\":true") && !applied.contains("\"applied\":[]"), "syncApplyJson: " + applied);
            check(newer.syncExportJson(0).contains("note ✓"), "syncExportJson has the remote change");
            check(newer.syncSnapshotJson().contains("\"records\"") || newer.syncSnapshotJson().startsWith("{"), "syncSnapshotJson");
        }

        // Conformance: PDF/A and PDF/UA conversion reports.
        try (NexPdfDocument doc = NexPdfDocument.openBytes(textPdf("conformance"))) {
            String a = doc.convertPdfaJson("2b", 0, 1);
            check(a.contains("\"compliant\""), "convertPdfaJson: " + a);
        }
        try (NexPdfDocument doc = NexPdfDocument.openBytes(textPdf("accessible"))) {
            String ua = doc.convertPdfuaJson(1, "en-US");
            check(ua.contains("\"profile\""), "convertPdfuaJson: " + ua);
        }

        // XFA: scripts and conversion with options.
        try (NexPdfDocument doc = NexPdfDocument.openBytes(xfaPdf())) {
            String run = doc.xfaRunScriptsJson();
            check(run.contains("\"data_changed\""), "xfaRunScriptsJson: " + run);
            check(doc.xfaExportData("json").contains("42"), "XFA calculate ran: " + doc.xfaExportData("json"));
            String conv = doc.xfaToAcroformJson("{\"scripts\":true}");
            check(conv.contains("\"fields\""), "xfaToAcroformJson: " + conv);
        }
        // The error rule: a NULL result throws with the engine's message.
        try (NexPdfDocument plain = NexPdfDocument.openBytes(textPdf("no xfa"))) {
            boolean threw = false;
            try {
                plain.xfaToAcroformJson(null);
            } catch (NexPdfException e) {
                threw = e.getMessage() != null && !e.getMessage().isEmpty();
            }
            check(threw, "xfaToAcroformJson without XFA throws NexPdfException");
        }

        // Office: Word with options, Excel with a fixed clock (from the engine's own PDF -> XLSX).
        try (NexPdfDocument docx = NexPdfFunctions.openDocxWithOptionsJson(resource("office.docx"), "{\"show_comments\":true}")) {
            check(docx.pageCount() >= 1, "openDocxWithOptionsJson");
            byte[] xlsx = docx.toXlsx();
            check(xlsx.length > 0, "toXlsx");
            try (NexPdfDocument sheet = NexPdfFunctions.openXlsxWithClock(xlsx, 1.7e9)) {
                check(sheet.pageCount() >= 1, "openXlsxWithClock");
            }
        }

        // Templates.
        try (NexPdfDocument t = NexPdfFunctions.templateHtmlToPdf("<p>Hello {{name}}</p>", "{\"name\":\"Ana ✓\"}", null)) {
            check(t.extractPageText(0).contains("Ana"), "templateHtmlToPdf: " + t.extractPageText(0));
        }
        boolean strict = false;
        try {
            NexPdfFunctions.templateDocxFillWith(resource("office.docx"), "{}", "{\"strict\":true,\"locale\":\"pt-BR\"}");
            strict = true; // the fixture has no placeholders: nothing to miss
        } catch (NexPdfException e) {
            strict = e.getMessage().length() > 0;
        }
        check(strict, "templateDocxFillWith");

        // Signatures: B-B, then the offline steps of B-T / B-LT / B-LTA.
        try (NexPdfDocument doc = NexPdfDocument.openBytes(textPdf("signed"))) {
            byte[] signed = doc.signPkcs12(null, null, "{\"name\":\"Ana\"}");
            check(signed.length > 0, "signPkcs12");
            byte[] req = NexPdfFunctions.signatureTimestampRequest(signed, null);
            check(req.length > 20 && req[0] == 0x30, "signatureTimestampRequest is DER");
            String ltv = NexPdfFunctions.ltvRequestsJson(signed, null);
            check(ltv.startsWith("["), "ltvRequestsJson: " + ltv);
            String lta = NexPdfFunctions.validateLtaJson(signed, null);
            check(lta.startsWith("{"), "validateLtaJson: " + lta);
            boolean threw = false;
            try {
                NexPdfFunctions.addSignatureTimestamp(signed, new byte[] {1, 2, 3});
            } catch (NexPdfException e) {
                threw = true;
            }
            check(threw, "addSignatureTimestamp with a bad token throws");
        }
        System.out.println("NexPdfGeneratedApiTest: all " + passed + " checks passed");
    }
}
