package com.nexdevit.nexpdf;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;

/**
 * JVM test of the JNI calls added for parity with the C header: e-book routing, linearized save,
 * page labels, trimMemory, password open, external signing (prepare / data / complete) and the
 * extra export formats. The licensed part runs when NEXPDF_LICENSE holds a key or license.xml for
 * $NEXPDF_PLATFORM (default "server") and $NEXPDF_APP_ID (default "nexpdf-webviewer").
 */
public final class NexPdfAndroidApiTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = NexPdfAndroidApiTest.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new AssertionError("missing test resource " + name);
            return in.readAllBytes();
        }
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
        // Routing works without a license: it only reads ZIP entry names.
        byte[] epub = resource("book.epub"), cbz = resource("comic.cbz"), docx = resource("office.docx");
        check(ZipKind.isBook(epub) && ZipKind.isBook(cbz), "EPUB and CBZ are books");
        check(ZipKind.isZip(docx) && !ZipKind.isBook(docx), "DOCX goes to the Office converter");
        check(ZipKind.isBook("<?xml version=\"1.0\"?><FictionBook>".getBytes(StandardCharsets.UTF_8)), "plain FictionBook XML");
        check(!ZipKind.isBook("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)), "a PDF is not a book");
        check(NexPdfJni.hasBundledFonts() || !NexPdfJni.hasBundledFonts(), "hasBundledFonts links");
        NexPdfJni.clearError();
        check(NexPdfJni.lastError().isEmpty(), "clearError clears");

        if (!activate()) {
            System.out.println("Android API test: routing ok; set NEXPDF_LICENSE to run the licensed part");
            return;
        }

        try (NexPdfDocument book = NexPdfDocument.openBytes(epub); NexPdfDocument comic = NexPdfDocument.openBytes(cbz);
             NexPdfDocument office = NexPdfDocument.openBytes(docx)) {
            check(book.pageCount() >= 1, "EPUB opened through openBytes");
            check(comic.pageCount() == 2, "CBZ has two pages");
            check(office.pageCount() >= 1, "DOCX converted");
        }

        try (NexPdfDocument doc = NexPdfDocument.fromHtml("<h1>Labels</h1><p>One</p>")) {
            NexPdfJni.addBlankPage(doc.handle());
            check(doc.setPageLabelsJson("[{\"start\":0,\"style\":\"roman\"},{\"start\":1,\"style\":\"decimal\",\"prefix\":\"A-\"}]"), "setPageLabels");
            String labels = doc.pageLabelsJson();
            check(labels.contains("\"i\"") && labels.contains("\"A-1\""), "page labels read back: " + labels);
            byte[] lin = doc.saveLinearized();
            check(new String(lin, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"), "linearized PDF");
            check(new String(lin, 0, Math.min(lin.length, 1024), StandardCharsets.ISO_8859_1).contains("/Linearized"), "linearization dictionary");
            check(doc.trimMemory() >= 0, "trimMemory");
            check(NexPdfJni.toHtml(doc.handle()).contains("Labels"), "toHtml");
            check(NexPdfJni.toXml(doc.handle()).contains("Labels"), "toXml");
            check(NexPdfJni.toCsv(doc.handle()) != null, "toCsv");
            check(NexPdfJni.toRtf(doc.handle()).startsWith("{\\rtf"), "toRtf");
            check(NexPdfJni.askDocument(doc.handle(), "labels", 3, 0).contains("passages"), "askDocument");
            check(NexPdfJni.setOverprint(doc.handle(), 1), "setOverprint");

            // Encrypted copies: missing and wrong passwords are told apart from damage.
            check(NexPdfJni.encryptAes256(doc.handle(), "user", "owner"), "encrypt");
            byte[] locked = doc.saveBytes();
            for (String pw : new String[] {null, "wrong"}) {
                try {
                    NexPdfDocument.openBytes(locked, pw).close();
                    throw new AssertionError("FAILED: opened without the right password");
                } catch (IllegalArgumentException e) {
                    check(NexPdfDocument.isPasswordError(e), "password error: " + e.getMessage());
                    check(e.getMessage().equals(pw == null ? "password required" : "incorrect password"), "message " + e.getMessage());
                }
            }
            try (NexPdfDocument open = NexPdfDocument.openBytes(locked, "user")) {
                check(open.pageText(0).contains("One"), "opened with the user password");
            }
        }

        externalSigning();
        System.out.println("Android API test PASSED (books, labels, linearized, passwords, external signing)");
    }

    /** Signs outside the engine with a key from keytool, as an HSM or signing service would. */
    private static void externalSigning() throws Exception {
        File dir = Files.createTempDirectory("nexpdf-ext").toFile();
        File p12 = new File(dir, "signer.p12");
        String keytool = new File(System.getProperty("java.home"), "bin/keytool").getPath();
        Process p = new ProcessBuilder(keytool, "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-sigalg", "SHA256withECDSA",
            "-alias", "signer", "-dname", "CN=Remote Signer", "-validity", "30", "-storetype", "PKCS12",
            "-keystore", p12.getPath(), "-storepass", "secret", "-keypass", "secret").inheritIO().start();
        check(p.waitFor() == 0, "keytool made a test identity");
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12.toPath())) { ks.load(in, "secret".toCharArray()); }
        PrivateKey key = (PrivateKey) ks.getKey("signer", "secret".toCharArray());
        Certificate cert = ks.getCertificate("signer");
        byte[] der = cert.getEncoded();
        try (NexPdfDocument doc = NexPdfDocument.fromHtml("<p>Contract</p>")) {
            byte[] prepared = doc.prepareExternalSignature(der, "{\"name\":\"Remote Signer\",\"reason\":\"Approval\"}");
            check(prepared.length > 0, "prepared: " + NexPdfJni.lastError());
            byte[] toSign = NexPdfDocument.externalSignatureData(prepared, der);
            check(toSign.length > 0, "data to sign");
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(key);
            s.update(toSign);
            byte[] signed = NexPdfDocument.completeExternalSignature(prepared, der, s.sign(), 1, null);
            check(signed.length > prepared.length / 2, "signed: " + NexPdfJni.lastError());
            String report = NexPdfJni.verifySignaturesJson(signed);
            check(report.contains("\"signature_ok\":true"), "signature verifies: " + report);
        } finally {
            p12.delete();
            dir.delete();
        }
    }

    public static void main(String[] args) throws Exception {
        runAllTests();
    }
}
