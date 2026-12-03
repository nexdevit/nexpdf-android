package com.nexdevit.nexpdf.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Pad for drawing a handwritten signature with a finger or stylus. Strokes are kept in view
 * pixels and exported normalised to their bounding box, so a saved signature can be placed at
 * any size on any page.
 */
public final class SignaturePadView extends View {
    private final List<List<float[]>> strokes = new ArrayList<>();
    private List<float[]> current;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final String hintText;
    private int color = 0xFF1D1B18;
    private float widthPx;
    private Runnable onChange;

    public SignaturePadView(Context ctx, String hintText) {
        super(ctx);
        this.hintText = hintText;
        float d = ctx.getResources().getDisplayMetrics().density;
        widthPx = 2.6f * d;
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        guide.setColor(0xFFB8BCC4);
        guide.setStrokeWidth(d);
        guide.setStyle(Paint.Style.STROKE);
        guide.setPathEffect(new DashPathEffect(new float[]{6 * d, 4 * d}, 0));
        hint.setColor(0xFF9AA0A8);
        hint.setTextSize(15 * d);
        hint.setTextAlign(Paint.Align.CENTER);
        setBackgroundColor(Color.WHITE);
    }

    public void setInkColor(int c) { color = c; invalidate(); }
    public int getInkColor() { return color; }
    public void setStrokeWidthPx(float w) { widthPx = w; invalidate(); }
    public float getStrokeWidthPx() { return widthPx; }
    public void setOnChange(Runnable r) { onChange = r; }
    public boolean isEmpty() { return strokes.isEmpty(); }

    public void clear() {
        strokes.clear();
        current = null;
        invalidate();
        if (onChange != null) onChange.run();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                current = new ArrayList<>();
                current.add(new float[]{x, y});
                strokes.add(current);
                break;
            case MotionEvent.ACTION_MOVE:
                if (current == null) return true;
                // Historical samples keep fast strokes smooth (stylus reports ~240 Hz).
                for (int h = 0; h < e.getHistorySize(); h++) current.add(new float[]{e.getHistoricalX(h), e.getHistoricalY(h)});
                current.add(new float[]{x, y});
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                current = null;
                if (onChange != null) onChange.run();
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        float base = getHeight() * 0.72f;
        float d = getResources().getDisplayMetrics().density;
        c.drawLine(24 * d, base, getWidth() - 24 * d, base, guide);
        if (strokes.isEmpty()) {
            c.drawText(hintText, getWidth() / 2f, getHeight() * 0.45f, hint);
            hint.setTextAlign(Paint.Align.LEFT);
            c.drawText("×", 24 * d, base - 8 * d, hint);
            hint.setTextAlign(Paint.Align.CENTER);
        }
        ink.setColor(color);
        ink.setStrokeWidth(widthPx);
        for (List<float[]> s : strokes) drawSmooth(c, s, 1f, 0f, 0f, ink, path);
    }

    /** Quadratic smoothing through stroke midpoints, so handwriting does not look polygonal. */
    static void drawSmooth(Canvas c, List<float[]> s, float scale, float ox, float oy, Paint p, Path path) {
        if (s.isEmpty()) return;
        path.reset();
        float[] a = s.get(0);
        path.moveTo(ox + a[0] * scale, oy + a[1] * scale);
        if (s.size() == 1) {
            path.lineTo(ox + a[0] * scale + 0.5f, oy + a[1] * scale);
        }
        for (int i = 1; i < s.size(); i++) {
            float[] q = s.get(i - 1), r = s.get(i);
            float mx = (q[0] + r[0]) / 2f, my = (q[1] + r[1]) / 2f;
            path.quadTo(ox + q[0] * scale, oy + q[1] * scale, ox + mx * scale, oy + my * scale);
        }
        float[] last = s.get(s.size() - 1);
        path.lineTo(ox + last[0] * scale, oy + last[1] * scale);
        c.drawPath(path, p);
    }

    /**
     * The drawing as a transparent bitmap (no guide line or hint), cropped to the ink; null
     * when nothing is drawn.
     */
    public android.graphics.Bitmap renderBitmap() {
        if (strokes.isEmpty() || getWidth() <= 0 || getHeight() <= 0) return null;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(getWidth(), getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(ink);
        p.setColor(color);
        p.setStrokeWidth(widthPx);
        Path tmp = new Path();
        for (List<float[]> s : strokes) drawSmooth(c, s, 1f, 0f, 0f, p, tmp);
        return SignatureImages.trim(bmp, Math.round(widthPx));
    }

    /**
     * Exports {"c":color,"a":aspect,"w":widthFraction,"s":[[x,y,x,y,…],…]} with coordinates in
     * 0..1 of the drawing's bounding box (y down).
     */
    public JSONObject export() throws JSONException {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (List<float[]> s : strokes) for (float[] p : s) {
            minX = Math.min(minX, p[0]); minY = Math.min(minY, p[1]);
            maxX = Math.max(maxX, p[0]); maxY = Math.max(maxY, p[1]);
        }
        float pad = widthPx / 2f;
        minX -= pad; minY -= pad; maxX += pad; maxY += pad;
        float bw = Math.max(1f, maxX - minX), bh = Math.max(1f, maxY - minY);
        JSONArray all = new JSONArray();
        for (List<float[]> s : strokes) {
            JSONArray arr = new JSONArray();
            for (float[] p : s) {
                arr.put(Math.round((p[0] - minX) / bw * 10000) / 10000.0);
                arr.put(Math.round((p[1] - minY) / bh * 10000) / 10000.0);
            }
            all.put(arr);
        }
        JSONObject o = new JSONObject();
        o.put("c", String.format("#%06X", color & 0xFFFFFF));
        o.put("a", bw / bh);
        o.put("w", widthPx / bw);
        o.put("s", all);
        return o;
    }

    /** Draws a saved signature centred in {@code box} (view pixels), for list previews. */
    static void drawSaved(Canvas c, JSONObject sig, RectF box) {
        double aspect = sig.optDouble("a", 3);
        float w = box.width(), h = (float) (w / aspect);
        if (h > box.height()) { h = box.height(); w = (float) (h * aspect); }
        float ox = box.left + (box.width() - w) / 2f, oy = box.top + (box.height() - h) / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(Color.parseColor(sig.optString("c", "#1D1B18")));
        p.setStrokeWidth(Math.max(1.5f, (float) sig.optDouble("w", 0.01) * w));
        Path path = new Path();
        JSONArray all = sig.optJSONArray("s");
        if (all == null) return;
        for (int i = 0; i < all.length(); i++) {
            JSONArray arr = all.optJSONArray(i);
            if (arr == null) continue;
            List<float[]> s = new ArrayList<>();
            for (int k = 0; k + 1 < arr.length(); k += 2) s.add(new float[]{(float) arr.optDouble(k) * w, (float) arr.optDouble(k + 1) * h});
            drawSmooth(c, s, 1f, ox, oy, p, path);
        }
    }

    /**
     * Converts a saved signature into ink strokes ("x,y;x,y|…") filling the PDF box
     * (llx, lly)-(urx, ury); returns {strokes, widthPt}.
     */
    /**
     * Strokes laid out upright on screen in the box ({@code left}, {@code top}, {@code w}, {@code h})
     * of display points, mapped into PDF user space through {@code pv}.
     */
    static String[] toPdfStrokes(JSONObject sig, com.nexdevit.nexpdf.PageView pv, float left, float top, float w, float h) {
        StringBuilder sb = new StringBuilder();
        JSONArray all = sig.optJSONArray("s");
        if (all != null) {
            for (int i = 0; i < all.length(); i++) {
                JSONArray arr = all.optJSONArray(i);
                if (arr == null || arr.length() < 2) continue;
                if (sb.length() > 0) sb.append('|');
                for (int k = 0; k + 1 < arr.length(); k += 2) {
                    if (k > 0) sb.append(';');
                    double[] p = pv.toPdf(1, left + arr.optDouble(k) * w, top + arr.optDouble(k + 1) * h);
                    sb.append(String.format(java.util.Locale.ROOT, "%.2f,%.2f", p[0], p[1]));
                }
            }
        }
        float widthPt = Math.max(0.6f, Math.min(6f, (float) sig.optDouble("w", 0.01) * w / (float) pv.userUnit));
        return new String[]{sb.toString(), Float.toString(widthPt)};
    }
}
