package com.nexdevit.nexpdf.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;

/**
 * Signature pictures for {@code setSignatureAppearance}: typed signatures drawn in a cursive face,
 * picked images with their paper made transparent, cropping to the ink and RGBA conversion.
 * Shared by the reader activity and the Compose viewer.
 */
public final class SignatureImages {
    private SignatureImages() {}

    /** Ink colours offered by the signature dialogs: black, blue, indigo. */
    public static final int[] INK = {0xFF111111, 0xFF1F4FD8, 0xFF3F2BA8};

    /** Largest side of a picture sent to the engine, in pixels. */
    public static final int MAX_SIDE = 1600;

    /** The cursive face for typed signatures (Dancing Script on most devices). */
    public static Typeface cursive() {
        return Typeface.create("cursive", Typeface.NORMAL);
    }

    /** {@code text} drawn in {@code face} and {@code color} on a transparent bitmap, cropped; null when blank. */
    public static Bitmap typed(String text, Typeface face, int color) {
        if (text == null || text.trim().isEmpty()) return null;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(face != null ? face : cursive());
        p.setColor(color);
        p.setTextSize(160f);
        Paint.FontMetrics fm = p.getFontMetrics();
        int w = (int) Math.ceil(p.measureText(text)) + 80;
        int h = (int) Math.ceil(fm.bottom - fm.top) + 40;
        Bitmap bmp = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        new Canvas(bmp).drawText(text.trim(), 40f, 20f - fm.top, p);
        return trim(bmp, 8);
    }

    /**
     * A picked signature image, scaled to at most {@link #MAX_SIDE}: near-white paper becomes
     * transparent (when {@code dropPaper}) and the result is cropped to what is left.
     */
    public static Bitmap fromImage(Bitmap src, boolean dropPaper) {
        if (src == null) return null;
        float k = Math.min(1f, (float) MAX_SIDE / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, Math.round(src.getWidth() * k)), h = Math.max(1, Math.round(src.getHeight() * k));
        Bitmap bmp = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        if (dropPaper) {
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int lum = (r * 299 + g * 587 + b * 114) / 1000;
                // Paper (light, unsaturated) fades out; a soft ramp keeps the ink edges smooth.
                if (lum > 200 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 40) {
                    int a = lum >= 235 ? 0 : (235 - lum) * 255 / 35;
                    int alpha = Math.min((c >>> 24), a);
                    px[i] = (alpha << 24) | (c & 0xFFFFFF);
                }
            }
            bmp.setPixels(px, 0, w, 0, 0, w, h);
        }
        Bitmap t = trim(bmp, 4);
        return t != null ? t : bmp;
    }

    /** Crops {@code bmp} to its non-transparent pixels plus {@code pad}; null when fully transparent. */
    public static Bitmap trim(Bitmap bmp, int pad) {
        if (bmp == null) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] >>> 24) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return null;
        Rect r = new Rect(Math.max(0, minX - pad), Math.max(0, minY - pad), Math.min(w, maxX + pad + 1), Math.min(h, maxY + pad + 1));
        Bitmap out = Bitmap.createBitmap(bmp, r.left, r.top, r.width(), r.height());
        float k = Math.min(1f, (float) MAX_SIDE / Math.max(out.getWidth(), out.getHeight()));
        if (k < 1f) out = Bitmap.createScaledBitmap(out, Math.max(1, Math.round(out.getWidth() * k)), Math.max(1, Math.round(out.getHeight() * k)), true);
        return out;
    }

    /** Non-premultiplied RGBA bytes (width × height × 4), as {@code setSignatureAppearance} takes them. */
    public static byte[] rgba(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        byte[] out = new byte[w * h * 4];
        for (int i = 0, j = 0; i < px.length; i++) {
            int c = px[i];
            out[j++] = (byte) (c >> 16);
            out[j++] = (byte) (c >> 8);
            out[j++] = (byte) c;
            out[j++] = (byte) (c >>> 24);
        }
        return out;
    }
}
