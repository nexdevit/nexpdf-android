package com.nexdevit.nexpdf;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What a viewer shows of a page and how to map coordinates. {@code toDisplay} maps PDF user space
 * to display points (origin at the top-left of the rotated crop box, y down):
 * x' = a*x + c*y + e, y' = b*x + d*y + f. Methods take {@code k}, view pixels per display point.
 * PDF rects are always {llx, lly, urx, ury}.
 */
public final class PageView {
    public final double width, height, userUnit;
    public final int rotation;
    /** Crop box in PDF user space: {llx, lly, urx, ury}. */
    public final double[] crop;
    /** PDF user space to display points: {a, b, c, d, e, f}. */
    public final double[] toDisplay;

    public PageView(double width, double height, int rotation, double userUnit, double[] crop, double[] toDisplay) {
        this.width = width; this.height = height; this.rotation = rotation; this.userUnit = userUnit;
        this.crop = crop; this.toDisplay = toDisplay;
    }

    /** The page's view for a raw document handle, never null. */
    public static PageView of(long handle, int pageIndex) {
        PageView v = parse(NexPdfJni.pageViewJson(handle, pageIndex));
        return v != null ? v : fallback(Math.max(1, NexPdfJni.pageWidth(handle, pageIndex)), Math.max(1, NexPdfJni.pageHeight(handle, pageIndex)));
    }

    static PageView parse(String json) {
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray c = o.getJSONArray("crop"), m = o.getJSONArray("to_display");
            double[] crop = new double[4], mat = new double[6];
            for (int i = 0; i < 4; i++) crop[i] = c.getDouble(i);
            for (int i = 0; i < 6; i++) mat[i] = m.getDouble(i);
            return new PageView(o.getDouble("width"), o.getDouble("height"), o.optInt("rotation", 0), o.optDouble("user_unit", 1.0), crop, mat);
        } catch (Exception e) {
            return null;
        }
    }

    public static PageView fallback(double w, double h) {
        return new PageView(w, h, 0, 1.0, new double[] {0, 0, w, h}, new double[] {1, 0, 0, -1, 0, h});
    }

    /** PDF point -> view pixels {x, y}. */
    public float[] toView(double k, double x, double y) {
        double[] m = toDisplay;
        return new float[] {(float) ((m[0] * x + m[2] * y + m[4]) * k), (float) ((m[1] * x + m[3] * y + m[5]) * k)};
    }

    /** View pixels -> PDF point {x, y}. */
    public double[] toPdf(double k, double vx, double vy) {
        double[] m = toDisplay;
        double det = m[0] * m[3] - m[1] * m[2];
        double x = vx / k - m[4], y = vy / k - m[5];
        return new double[] {(m[3] * x - m[2] * y) / det, (m[0] * y - m[1] * x) / det};
    }

    /** A view displacement (pixels) as a PDF displacement {dx, dy}. */
    public double[] deltaToPdf(double k, double dx, double dy) {
        double[] m = toDisplay;
        double det = (m[0] * m[3] - m[1] * m[2]) * k;
        return new double[] {(m[3] * dx - m[2] * dy) / det, (m[0] * dy - m[1] * dx) / det};
    }

    /** PDF rect {llx, lly, urx, ury} -> view rect {left, top, right, bottom} in pixels. */
    public float[] rectToView(double k, double llx, double lly, double urx, double ury) {
        float[] a = toView(k, llx, lly), b = toView(k, urx, ury);
        return new float[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    public float[] rectToView(double k, double[] r) {
        return rectToView(k, r[0], r[1], r[2], r[3]);
    }

    /** View rect (any two corners, pixels) -> PDF rect {llx, lly, urx, ury}. */
    public double[] rectToPdf(double k, double x1, double y1, double x2, double y2) {
        double[] a = toPdf(k, x1, y1), b = toPdf(k, x2, y2);
        return new double[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }
}
