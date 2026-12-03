package com.nexdevit.nexpdf;

/**
 * Native NexPDF Sync calls (src/main/jni/nexpdf_sync_jni.c) on a document handle from {@link NexPdfJni}.
 * The JSON methods return {@code null} on error; read {@link NexPdfJni#lastError()} for the reason.
 * Requires the Annotations licence module. Strings cross JNI as UTF-8 byte arrays.
 */
public final class NexPdfSyncJni {
    static {
        System.loadLibrary("nexpdf_jni");
    }

    private NexPdfSyncJni() {}

    /** Every record changed after {@code sinceVersion} (Lamport clock), as a NexPDF Sync change set. */
    public static String exportJson(long handle, long sinceVersion) { return NexPdfJni.utf8OrNull(nExportJson(handle, sinceVersion)); }
    private static native byte[] nExportJson(long handle, long sinceVersion);

    /** Only this client's own changes after {@code sinceVersion}: what a client pushes to the server. */
    public static String exportLocalJson(long handle, long sinceVersion) { return NexPdfJni.utf8OrNull(nExportLocalJson(handle, sinceVersion)); }
    private static native byte[] nExportLocalJson(long handle, long sinceVersion);

    /** Merges a change set (last writer wins) and returns the apply report JSON. */
    public static String applyJson(long handle, String changesJson) { return NexPdfJni.utf8OrNull(nApplyJson(handle, Gen.cstr(changesJson))); }
    private static native byte[] nApplyJson(long handle, byte[] changesJson);

    /** Every record, including deletions, for a full resync. */
    public static String snapshotJson(long handle) { return NexPdfJni.utf8OrNull(nSnapshotJson(handle)); }
    private static native byte[] nSnapshotJson(long handle);

    /** Sets the client id stamped on local changes (1-64 chars of {@code [A-Za-z0-9-_.:@]}). 1 = ok, 0 = error. */
    public static int setClientId(long handle, String clientId) { return nSetClientId(handle, Gen.cstr(clientId)); }
    private static native int nSetClientId(long handle, byte[] clientId);

    /** A {@link NexPdfSyncClient.Engine} over a native document handle. */
    public static NexPdfSyncClient.Engine engine(final long handle) {
        return new NexPdfSyncClient.Engine() {
            @Override public void setClientId(String clientId) {
                if (NexPdfSyncJni.setClientId(handle, clientId) != 1) throw new IllegalStateException(NexPdfJni.lastError());
            }
            @Override public String exportLocalJson(long sinceVersion) {
                return check(NexPdfSyncJni.exportLocalJson(handle, sinceVersion));
            }
            @Override public String applyJson(String changesJson) {
                return check(NexPdfSyncJni.applyJson(handle, changesJson));
            }
        };
    }

    private static String check(String s) {
        if (s == null) throw new IllegalStateException(NexPdfJni.lastError());
        return s;
    }
}
