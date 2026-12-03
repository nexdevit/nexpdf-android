package com.nexdevit.nexpdf.demo;

import android.content.Context;
import android.util.Log;

import com.nexdevit.nexpdf.NexPdfJni;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** On-device check of the extended API. Run: adb shell am start -n com.nexdevit.nexpdf.demo/.MainActivity --ez selftest true */
final class SelfTest {
    private static final String TAG = "NexPdfSelfTest";
    private static int pass, fail;

    private SelfTest() {}

    private static void check(String name, boolean ok, String detail) {
        if (ok) pass++; else fail++;
        Log.i(TAG, (ok ? "PASS " : "FAIL ") + name + (ok ? "" : " — " + detail + " / " + NexPdfJni.lastError()));
    }

    static void run(Context ctx) {
        pass = 0; fail = 0;
        try {
            byte[] pdf = readAsset(ctx, "sample.pdf");
            long doc = NexPdfJni.openBytes(pdf);
            check("openBytes", doc != 0, "handle 0");
            int pages = NexPdfJni.pageCount(doc);
            NexPdfJni.addBlankPage(doc);
            NexPdfJni.addBlankPage(doc);
            check("pages", NexPdfJni.pageCount(doc) == pages + 2, "count");

            check("addFormField", NexPdfJni.addFormField(doc, 0, "text", "nome", 72, 600, 300, 624), "");
            check("fillFormField", NexPdfJni.fillFormField(doc, "nome", "Ana Conceição"), "");
            String fields = NexPdfJni.formFieldsJson(doc);
            check("formFieldsJson", fields.contains("Ana Conceição"), fields);
            check("exportFormJson", NexPdfJni.exportFormJson(doc).contains("nome"), "");
            byte[] fdf = NexPdfJni.exportFormFdf(doc, "t.pdf");
            check("exportFormFdf", fdf != null && fdf.length > 8 && fdf[1] == 'F', "");
            String fx = NexPdfJni.exportFormXfdf(doc, null);
            check("exportFormXfdf", fx.contains("Ana Concei"), fx);
            check("importFormXfdf", NexPdfJni.importFormXfdf(doc, fx) == 1, NexPdfJni.lastError());
            check("importFormFdf", NexPdfJni.importFormFdf(doc, fdf) == 1, NexPdfJni.lastError());
            check("recalculateForms", NexPdfJni.recalculateForms(doc) == 0, NexPdfJni.lastError());
            check("addPageText", NexPdfJni.addPageText(doc, 0, "{\"text\":\"Teste de edição\",\"x\":72,\"y\":120,\"size\":14}"), NexPdfJni.lastError());
            String content = NexPdfJni.pageContentJson(doc, 0);
            int at = content.indexOf("Teste de edição");
            check("pageContentJson", at > 0, content);
            if (at > 0) {
                int s0 = content.lastIndexOf("\"id\":\"", at) + 6;
                String cid = content.substring(s0, content.indexOf('"', s0));
                check("editText", NexPdfJni.editText(doc, 0, cid, "{\"text\":\"Edição concluída\",\"size\":18,\"dx\":10}"), NexPdfJni.lastError());
                String after = NexPdfJni.pageContentJson(doc, 0);
                check("editText result", after.contains("Edição concluída") && !after.contains("Teste de edição"), after);
            }

            NexPdfJni.addAnnotation(doc, 0, "Square", "#e5372b", 1.0f, "caixa", 100, 300, 200, 380);
            String xfdf = NexPdfJni.exportXfdf(doc);
            check("exportXfdf", xfdf.contains("<square"), xfdf);
            long other = NexPdfJni.openBytes(pdf);
            check("importXfdf", NexPdfJni.importXfdf(other, xfdf) >= 1, "");

            String tree = "[{\"title\":\"Capítulo 1\",\"page\":0,\"children\":[{\"title\":\"Secção 1.1\",\"page\":1}]}]";
            check("setOutlinesJson", NexPdfJni.setOutlinesJson(doc, tree), "");
            check("outlinesJson", NexPdfJni.outlinesJson(doc).contains("Secção 1.1"), NexPdfJni.outlinesJson(doc));

            check("setMetadata", NexPdfJni.setMetadata(doc, "Relatório", "Equipa", null, null), "");
            check("metadataJson", NexPdfJni.metadataJson(doc).contains("Relatório"), NexPdfJni.metadataJson(doc));
            check("layersJson", NexPdfJni.layersJson(doc).startsWith("["), NexPdfJni.layersJson(doc));

            check("movePage", NexPdfJni.movePage(doc, 0, 1) && NexPdfJni.movePage(doc, 1, 0), "");
            check("cropPage", NexPdfJni.cropPage(doc, 1, 0, 0, 300, 400), "");
            long part = NexPdfJni.extractPages(doc, new int[]{0, 1});
            check("extractPages", part != 0 && NexPdfJni.pageCount(part) == 2, "");
            check("appendDocument", NexPdfJni.appendDocument(part, other) && NexPdfJni.pageCount(part) == 2 + pages, "");

            check("addWatermark", NexPdfJni.addWatermark(doc, "RASCUNHO"), "");
            check("removeWatermarks", NexPdfJni.removeWatermarks(doc) >= 1, "");
            check("addHeaderFooter", NexPdfJni.addHeaderFooter(doc, "Relatório", "Página {page} de {total}", 0), "");
            check("addBates", NexPdfJni.addBates(doc, "NEX-", 1, 6), "");
            check("optimize", NexPdfJni.optimize(doc).contains("objects_pruned"), "");
            check("compareJson", NexPdfJni.compareJson(doc, part, 36).contains("pages_a"), "");
            byte[] png = NexPdfJni.compareOverlayPng(doc, part, 0, 36);
            check("compareOverlayPng", png != null && png.length > 8 && png[1] == 'P', "");

            byte[] signed = NexPdfJni.signPades(doc, "Ana Conceição", "Aprovação", "Lisboa");
            check("signPades", signed != null && signed.length > 0, "");
            String report = NexPdfJni.verifySignaturesJson(signed);
            check("verifySignaturesJson", report.contains("\"signature_ok\":true"), report);
            String opts = "{\"name\":\"Teste Automático\",\"reason\":\"Revisão\",\"appearance\":{\"page\":0,\"rect\":[340,36,560,106],\"ink\":\"0.1,0.5;0.5,0.2;0.9,0.6\",\"text\":\"Assinado por {name}\\nData: {date}\"}}";
            byte[] visible = NexPdfJni.signPkcs12(doc, null, null, opts);
            check("signPkcs12 visible", visible != null && visible.length > 0, NexPdfJni.lastError());
            String rich = visible == null ? "" : NexPdfJni.verifySignaturesWithRootsJson(visible, null);
            check("verifySignaturesWithRootsJson", rich != null && rich.contains("\"signature_ok\":true") && rich.contains("\"self_signed\":true"), rich);
            String info = NexPdfJni.pkcs12InfoJson(new byte[]{0x30, 0x03, 0x02, 0x01, 0x03}, "x");
            check("pkcs12InfoJson rejects junk", info == null || info.isEmpty(), info);

            byte[] xlsx = NexPdfJni.toXlsx(doc);
            check("toXlsx", xlsx != null && xlsx.length > 4 && xlsx[0] == 'P', NexPdfJni.lastError());
            byte[] pptx = NexPdfJni.toPptx(doc);
            check("toPptx", pptx != null && pptx.length > 4 && pptx[0] == 'P', NexPdfJni.lastError());
            long fromOffice = pptx != null ? NexPdfJni.openOffice(pptx) : 0L;
            check("openOffice", fromOffice != 0L && NexPdfJni.pageCount(fromOffice) >= 1, NexPdfJni.lastError());
            if (fromOffice != 0L) NexPdfJni.free(fromOffice);
            String ocr = NexPdfJni.ocrJson(doc, "{\"engine\":\"builtin\",\"pages\":[0],\"force\":true,\"dpi\":150}");
            check("ocrJson", ocr != null && ocr.contains("\"pages\":1"), ocr == null ? NexPdfJni.lastError() : ocr);
            String reflow = NexPdfJni.reflowHtml(doc, "{\"images\":false}");
            check("reflowHtml", reflow != null && reflow.contains("<section data-page"), NexPdfJni.lastError());
            check("setPageBackground", NexPdfJni.setPageBackground(doc, "{\"color\":\"#fbf4e2\",\"pages\":[0]}", null, 0, 0) == 1, NexPdfJni.lastError());
            check("removePageBackground", NexPdfJni.removePageBackground(doc, null) >= 1, NexPdfJni.lastError());
            byte[] rgba = new byte[4 * 4 * 4];
            for (int i = 0; i < rgba.length; i += 4) { rgba[i] = (byte) 200; rgba[i + 3] = (byte) 128; }
            check("addImageStamp", NexPdfJni.addImageStamp(doc, 0, 40, 40, 120, 120, rgba, 4, 4, 1.0), NexPdfJni.lastError());
            String meas = NexPdfJni.addMeasurement(doc, 0, "{\"kind\":\"distance\",\"points\":[[0,0],[72,0]],\"unit\":\"mm\"}");
            check("addMeasurement", meas != null && meas.contains("25.4"), meas == null ? NexPdfJni.lastError() : meas);
            String ml = NexPdfJni.measurementsJson(doc);
            check("measurementsJson", ml != null && ml.contains("distance"), ml);
            String inv = NexPdfJni.invoke("{\"fn\":\"version\",\"args\":[]}");
            check("invoke", inv != null && inv.contains("\"ok\":true"), inv);
            check("flattenAnnotations", NexPdfJni.flattenAnnotations(doc, -1) >= 0, "");
            check("flattenForms", NexPdfJni.flattenForms(doc) >= 0, "");
            check("encryptWithPermissions", NexPdfJni.encryptWithPermissions(doc, "abrir", "dono", NexPdfJni.PERM_PRINT), "");
            byte[] saved = NexPdfJni.saveBytes(doc);
            check("saveBytes", saved != null && saved.length > 4 && saved[0] == '%', "");

            NexPdfJni.free(doc); NexPdfJni.free(part); NexPdfJni.free(other);
        } catch (Throwable t) {
            fail++;
            Log.e(TAG, "crash", t);
        }
        Log.i(TAG, "RESULT pass=" + pass + " fail=" + fail);
    }

    private static byte[] readAsset(Context ctx, String name) throws Exception {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
