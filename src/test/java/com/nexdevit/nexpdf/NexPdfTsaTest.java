package com.nexdevit.nexpdf;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link NexPdfTsa} with the real engine (host-built libnexpdf_jni over libnexpdf_ffi) against the test
 * TSA {@code mock_pki_server}. Run by {@code scripts/tsa-callback-e2e.sh android}, which sets
 * {@code NEXPDF_LICENSE} (trial key, platform server) and {@code NEXPDF_MOCK_PKI} (skipped otherwise).
 */
public final class NexPdfTsaTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    /** A one-page PDF with a correct xref table. */
    static byte[] blankPdf() {
        String[] objs = {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >>",
        };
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

    /** POSTs a TimeStampReq to the TSA and returns the response body. */
    static byte[] post(String tsaUrl, byte[] request) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(tsaUrl).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/timestamp-query");
        try (OutputStream out = c.getOutputStream()) {
            out.write(request);
        }
        if (c.getResponseCode() != 200) throw new IllegalStateException("TSA HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
            return in.readAllBytes();
        } finally {
            c.disconnect();
        }
    }

    public static void main(String[] args) throws Exception {
        String license = System.getenv("NEXPDF_LICENSE");
        String mock = System.getenv("NEXPDF_MOCK_PKI");
        if (license == null || license.isEmpty() || mock == null || mock.isEmpty()) {
            System.out.println("NexPdfTsaTest: skipped (set NEXPDF_LICENSE and NEXPDF_MOCK_PKI; scripts/tsa-callback-e2e.sh android)");
            return;
        }
        String key = new String(Files.readAllBytes(Paths.get(license)), StandardCharsets.UTF_8);
        check(NexPdfJni.licenseActivate(key, "server", "nexpdf-webviewer") >= 1, "license: " + NexPdfJni.lastError());

        // The test TSA prints one JSON line and serves until its stdin closes.
        Process server = new ProcessBuilder(mock).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            String line = new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8)).readLine();
            Matcher m = Pattern.compile("\"tsa_url\":\"([^\"]+)\"").matcher(line == null ? "" : line);
            check(m.find(), "tsa_url in " + line);
            String tsaUrl = m.group(1);
            run(tsaUrl);
        } finally {
            NexPdfTsa.clearCallback();
            server.getOutputStream().close();
            server.waitFor();
        }
        System.out.println("NexPdfTsaTest: all passed");
    }

    private static void run(String tsaUrl) throws Exception {
        AtomicInteger calls = new AtomicInteger();
        NexPdfTsa.setCallback(request -> {
            calls.incrementAndGet();
            return post(tsaUrl, request);
        });
        long doc = NexPdfJni.openBytes(blankPdf());
        check(doc != 0, "open: " + NexPdfJni.lastError());
        String bt = "{\"name\":\"Ana\",\"level\":\"B-T\"}";
        byte[] signed = NexPdfJni.signPkcs12(doc, null, null, bt);
        check(signed != null && signed.length > 0, "B-T signature: " + NexPdfJni.lastError());
        check(calls.get() == 1, "the callback ran once: " + calls.get());
        String v = NexPdfJni.verifySignaturesJson(signed);
        check(v.contains("\"timestamp\":true") && v.contains("\"timestamp_ok\":true"), "signature time-stamp: " + v);

        // On another thread too (the callback runs on the calling thread).
        byte[][] stamped = new byte[1][];
        Thread t = new Thread(() -> stamped[0] = NexPdfJni.addDocumentTimestampBytes(signed, null));
        t.start();
        t.join();
        check(stamped[0] != null && stamped[0].length > 0, "document time-stamp");
        check(calls.get() == 2, "the callback ran twice: " + calls.get());
        String v2 = NexPdfJni.verifySignaturesJson(stamped[0]);
        check(v2.contains("\"document_timestamp\":true"), "document time-stamp: " + v2);

        // A failing callback fails the call.
        NexPdfTsa.setCallback(request -> {
            throw new java.io.IOException("TSA down");
        });
        byte[] failed = NexPdfJni.addDocumentTimestampBytes(signed, null);
        check(failed == null || failed.length == 0, "a failing callback fails the call");
        check(NexPdfJni.lastError().contains("TSA callback failed"), "error: " + NexPdfJni.lastError());

        // Without a callback, B-T needs tsa_url.
        NexPdfTsa.clearCallback();
        byte[] none = NexPdfJni.signPkcs12(doc, null, null, bt);
        check(none == null || none.length == 0, "B-T without a callback fails");
        check(NexPdfJni.lastError().contains("tsa_url"), "error: " + NexPdfJni.lastError());
        NexPdfJni.free(doc);
    }
}
