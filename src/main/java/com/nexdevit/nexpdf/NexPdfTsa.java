package com.nexdevit.nexpdf;

/**
 * A time-stamp authority given by the application ({@code nexpdf_set_tsa_callback}, bound by hand in
 * src/main/jni/nexpdf_tsa_jni.c). Registered process-wide, it is used by every call that needs a
 * time-stamp and has no {@code tsa_url} option: {@link NexPdfJni#addDocumentTimestamp},
 * {@link NexPdfJni#addDocumentTimestampBytes}, and {@link NexPdfJni#signPkcs12} /
 * {@link NexPdfJni#completeExternalSignature} with {@code "level"} B-T, B-LT or B-LTA. A {@code tsa_url}
 * always wins.
 */
public final class NexPdfTsa {
    static {
        System.loadLibrary("nexpdf_jni");
    }

    private NexPdfTsa() {}

    /** Turns a DER RFC 3161 TimeStampReq into the DER TimeStampResp (or TimeStampToken). */
    public interface Callback {
        /**
         * Called on the thread that called NexPDF (possibly several at once), for example to POST
         * {@code request} to the company TSA with {@code Content-Type: application/timestamp-query}
         * and return the response body. Throwing, or returning null / an empty array, fails the
         * NexPDF call with "TSA callback failed (code N)". Must not call {@link NexPdfTsa}.
         */
        byte[] timestamp(byte[] request) throws Exception;
    }

    /** Registers {@code callback} (replacing any earlier one). It is kept reachable while registered. */
    public static void setCallback(Callback callback) {
        if (callback == null) throw new NullPointerException("callback");
        nativeSetCallback(callback);
    }

    /** Unregisters the callback: time-stamps need {@code tsa_url} again. */
    public static void clearCallback() {
        nativeSetCallback(null);
    }

    private static native void nativeSetCallback(Callback callback);
}
