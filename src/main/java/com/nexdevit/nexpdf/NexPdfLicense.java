package com.nexdevit.nexpdf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * License activation for Android: call once at start-up, before any other NexPDF call.
 *
 * <p>The key is bound to the app's package name ({@code applicationId}), which is read from the
 * {@link Context}, so a key issued for {@code com.acme.app} does nothing in another app.
 * Without a valid license the SDK is view-only and rendered pages carry a watermark.
 *
 * <pre>{@code
 * // Application.onCreate():
 * int rc = NexPdfLicense.initialize(this);          // manifest meta-data or assets/nexpdf_license.xml
 * int rc = NexPdfLicense.initialize(this, "NEX2.…"); // or pass the key explicitly
 * if (rc < 0) Log.w("NexPDF", NexPdfJni.lastError());
 * }</pre>
 */
public final class NexPdfLicense {
    /** {@code <meta-data android:name="com.nexdevit.nexpdf.license_key" android:value="NEX2.…"/>} */
    public static final String META_DATA_KEY = "com.nexdevit.nexpdf.license_key";
    /** License file looked up in the app's assets. */
    public static final String ASSET_FILE = "nexpdf_license.xml";

    public static final int LICENSED = 2;
    public static final int TRIAL = 1;

    private NexPdfLicense() {}

    /** Activates the key from the manifest meta-data, else from {@code assets/nexpdf_license.xml}. */
    public static int initialize(Context context) {
        String key = fromManifest(context);
        if (key == null) key = fromAssets(context);
        if (key == null) return -8; // no license configured
        return initialize(context, key);
    }

    /** Activates {@code keyOrXml} (bare key or license XML) for this app's package name. */
    public static int initialize(Context context, String keyOrXml) {
        return NexPdfJni.licenseActivate(keyOrXml, "android", context.getPackageName());
    }

    /** Current state as JSON: {@code state} (unlicensed|trial|licensed), licensee, modules, days_left… */
    public static String status() {
        return NexPdfJni.licenseStatusJson();
    }

    private static String fromManifest(Context context) {
        try {
            ApplicationInfo ai = context.getPackageManager()
                .getApplicationInfo(context.getPackageName(), PackageManager.GET_META_DATA);
            Bundle md = ai.metaData;
            String v = md != null ? md.getString(META_DATA_KEY) : null;
            return v != null && !v.trim().isEmpty() ? v : null;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static String fromAssets(Context context) {
        try (InputStream in = context.getAssets().open(ASSET_FILE)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (java.io.IOException e) {
            return null;
        }
    }
}
