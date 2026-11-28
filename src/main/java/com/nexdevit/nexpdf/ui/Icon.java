package com.nexdevit.nexpdf.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** Monochrome line icons drawn on a 24×24 grid, so the demo APK needs no image resources. */
public final class Icon extends Drawable {
    private final String name;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int color;

    public Icon(String name, int color) {
        this.name = name;
        this.color = color;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setColor(int c) { color = c; invalidateSelf(); }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private void stroke() { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.7f); p.setColor(color); }
    private void fill() { p.setStyle(Paint.Style.FILL); p.setColor(color); }
    private void ln(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(x1, y1, x2, y2, p); }
    private void rr(Canvas c, float l, float t, float r, float b, float rad) { c.drawRoundRect(new RectF(l, t, r, b), rad, rad, p); }
    private void poly(Canvas c, boolean close, float... xy) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        if (close) path.close();
        c.drawPath(path, p);
    }
    private void arc(Canvas c, float l, float t, float r, float b, float start, float sweep) {
        c.drawArc(new RectF(l, t, r, b), start, sweep, false, p);
    }
    private void glyph(Canvas c, String s, float size, float y) {
        fill();
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        c.drawText(s, 12f, y, p);
        stroke();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        canvas.save();
        canvas.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f);
        canvas.scale(s, s);
        stroke();
        drawGlyph(canvas);
        canvas.restore();
    }

    private void drawGlyph(Canvas c) {
        switch (name) {
            case "back": ln(c, 20, 12, 4, 12); poly(c, false, 10, 6, 4, 12, 10, 18); break;
            case "close": ln(c, 6, 6, 18, 18); ln(c, 18, 6, 6, 18); break;
            case "chevdown": poly(c, false, 7, 10, 12, 15, 17, 10); break;
            case "up": poly(c, false, 6, 15, 12, 9, 18, 15); break;
            case "down": poly(c, false, 6, 9, 12, 15, 18, 9); break;
            case "search": c.drawCircle(10.5f, 10.5f, 6f, p); ln(c, 15, 15, 20, 20); break;
            case "thumbs":
                rr(c, 4, 4, 10.5f, 10.5f, 1.5f); rr(c, 13.5f, 4, 20, 10.5f, 1.5f);
                rr(c, 4, 13.5f, 10.5f, 20, 1.5f); rr(c, 13.5f, 13.5f, 20, 20, 1.5f); break;
            case "more":
                fill(); c.drawCircle(12, 5.5f, 1.7f, p); c.drawCircle(12, 12, 1.7f, p); c.drawCircle(12, 18.5f, 1.7f, p); break;
            case "undo":
                poly(c, false, 8.5f, 4.5f, 4, 9, 8.5f, 13.5f); ln(c, 4, 9, 14, 9);
                arc(c, 8.5f, 9, 19.5f, 20, -90, 180); ln(c, 14, 20, 9, 20); break;
            case "redo":
                c.save(); c.scale(-1, 1, 12, 12);
                poly(c, false, 8.5f, 4.5f, 4, 9, 8.5f, 13.5f); ln(c, 4, 9, 14, 9);
                arc(c, 8.5f, 9, 19.5f, 20, -90, 180); ln(c, 14, 20, 9, 20);
                c.restore(); break;
            case "tune":
                ln(c, 4, 7, 6.8f, 7); ln(c, 11.2f, 7, 20, 7); c.drawCircle(9, 7, 2.2f, p);
                ln(c, 4, 17, 12.8f, 17); ln(c, 17.2f, 17, 20, 17); c.drawCircle(15, 17, 2.2f, p); break;
            case "eye":
                path.reset(); path.moveTo(2.5f, 12); path.cubicTo(6, 5.5f, 18, 5.5f, 21.5f, 12);
                path.cubicTo(18, 18.5f, 6, 18.5f, 2.5f, 12); path.close(); c.drawPath(path, p);
                c.drawCircle(12, 12, 3, p); break;
            case "select":
                poly(c, true, 5, 4, 19, 11, 12.5f, 12.5f, 9.5f, 19.5f); break;
            case "note":
                rr(c, 4, 4, 20, 16, 2); poly(c, false, 8, 16, 8, 20, 12, 16);
                ln(c, 8, 8.5f, 16, 8.5f); ln(c, 8, 12, 13, 12); break;
            case "highlight":
                glyph(c, "A", 12, 14);
                p.setStrokeWidth(3.2f); p.setAlpha(150); ln(c, 5, 19, 19, 19); p.setAlpha(255); break;
            case "underline": glyph(c, "U", 13, 15); ln(c, 6, 19.5f, 18, 19.5f); break;
            case "strikeout": glyph(c, "S", 13, 16.5f); ln(c, 5, 12, 19, 12); break;
            case "squiggly":
                glyph(c, "A", 12, 14.5f);
                path.reset(); path.moveTo(4, 19);
                for (int i = 0; i < 4; i++) path.quadTo(5.75f + i * 4, i % 2 == 0 ? 16.5f : 21.5f, 7.5f + i * 4, 19);
                c.drawPath(path, p); break;
            case "ink":
                poly(c, true, 4, 20, 5, 15, 16, 4, 20, 8, 9, 19); ln(c, 13.5f, 6.5f, 17.5f, 10.5f); break;
            case "marker":
                poly(c, true, 8, 12.5f, 15, 5.5f, 19, 9.5f, 12, 16.5f); poly(c, false, 8, 12.5f, 6.5f, 17.5f, 12, 16.5f);
                p.setStrokeWidth(2.6f); p.setAlpha(150); ln(c, 4, 20.5f, 11, 20.5f); p.setAlpha(255); break;
            case "circle": c.drawCircle(12, 12, 7.5f, p); break;
            case "square": rr(c, 5, 5, 19, 19, 1.5f); break;
            case "line": ln(c, 5, 19, 19, 5); break;
            case "arrow": ln(c, 5, 19, 19, 5); poly(c, false, 11, 5, 19, 5, 19, 13); break;
            case "polygon": poly(c, true, 12, 4, 20, 10, 17, 20, 7, 20, 4, 10); break;
            case "cloud":
                path.reset(); path.moveTo(7, 18); path.cubicTo(2, 18, 2, 11, 7, 11);
                path.cubicTo(7.5f, 5, 16, 5, 16.5f, 10); path.cubicTo(21.5f, 10, 21.5f, 18, 17, 18); path.close();
                c.drawPath(path, p); break;
            case "freetext":
                rr(c, 4, 4, 20, 20, 2); ln(c, 8, 8.5f, 16, 8.5f); ln(c, 12, 8.5f, 12, 16.5f); break;
            case "callout":
                rr(c, 3.5f, 3.5f, 20.5f, 15.5f, 2); poly(c, false, 7, 15.5f, 5.5f, 20.5f, 11, 15.5f);
                ln(c, 8.5f, 7, 15.5f, 7); ln(c, 12, 7, 12, 12.5f); break;
            case "stamp":
                c.drawCircle(12, 7, 3, p); ln(c, 10.6f, 9.8f, 9.6f, 15.5f); ln(c, 13.4f, 9.8f, 14.4f, 15.5f);
                rr(c, 4, 15.5f, 20, 19.5f, 1); ln(c, 6, 21.5f, 18, 21.5f); break;
            case "f_text": rr(c, 3, 7, 21, 17, 2); ln(c, 7, 10, 7, 14); break;
            case "f_checkbox": rr(c, 4, 4, 20, 20, 3); poly(c, false, 8, 12, 11, 15, 16, 9); break;
            case "f_radio": c.drawCircle(12, 12, 8, p); fill(); c.drawCircle(12, 12, 3.5f, p); break;
            case "f_combobox": rr(c, 3, 7, 21, 17, 2); poly(c, false, 14, 11, 16, 13, 18, 11); ln(c, 6.5f, 12, 11, 12); break;
            case "f_listbox":
                rr(c, 4, 4, 20, 20, 2); ln(c, 8, 9, 16, 9); ln(c, 8, 12, 16, 12); ln(c, 8, 15, 13, 15); break;
            case "f_button": rr(c, 3, 8, 21, 16, 4); ln(c, 8.5f, 12, 15.5f, 12); break;
            case "f_signature":
                path.reset(); path.moveTo(3, 16); path.cubicTo(6, 6, 9.5f, 6, 8.5f, 13);
                path.cubicTo(7.5f, 19, 11, 12.5f, 13, 12.5f); path.cubicTo(14.5f, 12.5f, 14, 16, 16, 16); path.lineTo(21, 16);
                c.drawPath(path, p); ln(c, 3, 20, 21, 20); break;
            case "f_barcode":
                ln(c, 4.5f, 6, 4.5f, 18); ln(c, 7.5f, 6, 7.5f, 18); ln(c, 10, 6, 10, 18);
                p.setStrokeWidth(2.6f); ln(c, 13.5f, 6, 13.5f, 18); p.setStrokeWidth(1.7f);
                ln(c, 17, 6, 17, 18); ln(c, 19.5f, 6, 19.5f, 18); break;
            case "edittext":
                ln(c, 4, 6, 15, 6); ln(c, 9.5f, 6, 9.5f, 18); poly(c, true, 14, 20, 14.5f, 17.5f, 19, 13, 21, 15, 16.5f, 19.5f); break;
            case "addtext":
                ln(c, 3.5f, 6, 14, 6); ln(c, 8.75f, 6, 8.75f, 18); ln(c, 17.5f, 13, 17.5f, 21); ln(c, 13.5f, 17, 21.5f, 17); break;
            case "redact":
                rr(c, 3.5f, 5, 20.5f, 19, 1.5f); fill(); rr(c, 6.5f, 9.5f, 15.5f, 14.5f, 0.5f); break;
            case "fillblack": fill(); rr(c, 5, 5, 19, 19, 2); break;
            case "fillwhite": rr(c, 5, 5, 19, 19, 2); break;
            case "plus": ln(c, 12, 5, 12, 19); ln(c, 5, 12, 19, 12); break;
            case "copy": rr(c, 8, 8, 20, 20, 2); poly(c, false, 16, 8, 16, 4, 4, 4, 4, 16, 8, 16); break;
            case "rotate": arc(c, 5, 5, 19, 19, 0, 270); poly(c, false, 9.5f, 2.5f, 12, 5, 9.5f, 7.5f); break;
            case "reverse":
                ln(c, 8, 4, 8, 20); poly(c, false, 5, 17, 8, 20, 11, 17);
                ln(c, 16, 20, 16, 4); poly(c, false, 13, 7, 16, 4, 19, 7); break;
            case "trash":
                ln(c, 4, 7, 20, 7); poly(c, false, 6, 7, 7, 20, 17, 20, 18, 7); poly(c, false, 9, 7, 9, 4, 15, 4, 15, 7);
                ln(c, 10, 11, 10, 16); ln(c, 14, 11, 14, 16); break;
            case "check": poly(c, false, 5, 12, 10, 17, 19, 7); break;
            case "move":
                ln(c, 12, 3, 12, 21); ln(c, 3, 12, 21, 12);
                poly(c, false, 9, 6, 12, 3, 15, 6); poly(c, false, 9, 18, 12, 21, 15, 18);
                poly(c, false, 6, 9, 3, 12, 6, 15); poly(c, false, 18, 9, 21, 12, 18, 15); break;
            case "image":
                rr(c, 3, 5, 21, 19, 2); c.drawCircle(8.5f, 10, 1.6f, p); poly(c, false, 4, 18, 10, 12, 14, 16, 16.5f, 13.5f, 20, 17); break;
            case "folder": poly(c, true, 3, 6, 10, 6, 12, 8.5f, 21, 8.5f, 21, 19, 3, 19); break;
            case "save": ln(c, 12, 4, 12, 15); poly(c, false, 7, 10, 12, 15, 17, 10); ln(c, 5, 20, 19, 20); break;
            case "info": c.drawCircle(12, 12, 8.5f, p); ln(c, 12, 11, 12, 16.5f); fill(); c.drawCircle(12, 7.8f, 1.1f, p); break;
            case "watermark":
                path.reset(); path.moveTo(12, 3); path.cubicTo(8, 8, 5, 11.5f, 5, 15); path.cubicTo(5, 19, 8.2f, 21, 12, 21);
                path.cubicTo(15.8f, 21, 19, 19, 19, 15); path.cubicTo(19, 11.5f, 16, 8, 12, 3); path.close(); c.drawPath(path, p); break;
            case "lock":
                rr(c, 5, 11, 19, 20, 2); ln(c, 8, 11, 8, 8); arc(c, 8, 4, 16, 12, 180, 180); ln(c, 16, 8, 16, 11); break;
            case "archive": rr(c, 3, 4, 21, 8, 1); poly(c, false, 5, 8, 5, 20, 19, 20, 19, 8); ln(c, 10, 12, 14, 12); break;
            case "docx":
                poly(c, true, 6, 3, 14, 3, 19, 8, 19, 21, 6, 21); poly(c, false, 14, 3, 14, 8, 19, 8);
                ln(c, 9, 13, 16, 13); ln(c, 9, 17, 16, 17); break;
            case "pages": rr(c, 8, 3, 20, 17, 1.5f); poly(c, false, 4, 7, 4, 21, 16, 21); break;
            case "unlock":
                rr(c, 5, 11, 19, 20, 2); ln(c, 8, 11, 8, 8); arc(c, 8, 4, 16, 12, 180, 150); break;
            case "signature":
                path.reset(); path.moveTo(3, 16); path.cubicTo(6, 4, 9, 4, 8, 12); path.cubicTo(7, 19, 11, 17, 13, 12);
                path.cubicTo(14, 10, 15, 15, 17, 14); path.cubicTo(18, 13.5f, 19, 13, 21, 13); c.drawPath(path, p);
                ln(c, 3, 20.5f, 21, 20.5f); break;
            case "paperclip":
                path.reset(); path.moveTo(15.5f, 7); path.lineTo(15.5f, 16); path.cubicTo(15.5f, 18.5f, 13.9f, 20.5f, 12, 20.5f);
                path.cubicTo(10.1f, 20.5f, 8.5f, 18.5f, 8.5f, 16); path.lineTo(8.5f, 5.5f); path.cubicTo(8.5f, 4, 9.6f, 3, 10.8f, 3);
                path.cubicTo(12, 3, 13, 4, 13, 5.5f); path.lineTo(13, 15.5f); path.cubicTo(13, 16.3f, 12.5f, 16.8f, 12, 16.8f);
                path.cubicTo(11.5f, 16.8f, 11, 16.3f, 11, 15.5f); path.lineTo(11, 7); c.drawPath(path, p); break;
            case "bookmark": poly(c, true, 6.5f, 3.5f, 17.5f, 3.5f, 17.5f, 20.5f, 12, 16, 6.5f, 20.5f); break;
            case "header": rr(c, 5, 3, 19, 21, 1.5f); ln(c, 8, 7, 16, 7); ln(c, 8, 17, 16, 17); p.setAlpha(110); ln(c, 8, 11, 16, 11); ln(c, 8, 13.5f, 14, 13.5f); p.setAlpha(255); break;
            case "hash": ln(c, 9.5f, 4, 7.5f, 20); ln(c, 16.5f, 4, 14.5f, 20); ln(c, 5, 9, 19.5f, 9); ln(c, 4.5f, 15, 19, 15); break;
            case "layers": poly(c, true, 12, 4, 21, 9, 12, 14, 3, 9); poly(c, false, 3, 13, 12, 18, 21, 13); break;
            case "scan":
                poly(c, false, 3, 8, 3, 3, 8, 3); poly(c, false, 16, 3, 21, 3, 21, 8);
                poly(c, false, 21, 16, 21, 21, 16, 21); poly(c, false, 8, 21, 3, 21, 3, 16);
                ln(c, 7, 9, 17, 9); ln(c, 7, 12, 17, 12); ln(c, 7, 15, 13, 15); break;
            case "moon": c.drawPath(moonPath(), p); break;
            case "book":
                poly(c, false, 12, 6, 12, 20); poly(c, true, 3, 5, 9, 5, 12, 7, 12, 20, 9, 18.5f, 3, 18.5f);
                poly(c, true, 21, 5, 15, 5, 12, 7, 12, 20, 15, 18.5f, 21, 18.5f); break;
            case "ruler":
                poly(c, true, 3, 15, 15, 3, 21, 9, 9, 21);
                ln(c, 7, 11, 9, 13); ln(c, 10, 8, 12.5f, 10.5f); ln(c, 13, 5, 15, 7); break;
            case "bucket":
                rr(c, 4, 4, 20, 20, 2); p.setAlpha(110); fill(); rr(c, 4, 12, 20, 20, 2); p.setAlpha(255); break;
            case "zap": poly(c, true, 13, 3, 5, 13.5f, 11.5f, 13.5f, 10.5f, 21, 19, 10.5f, 12.5f, 10.5f); break;
            case "sign":
                poly(c, false, 14.5f, 5, 19, 9.5f, 9, 19.5f, 4.5f, 19.5f, 4.5f, 15, 14.5f, 5);
                ln(c, 12.5f, 7, 17, 11.5f); ln(c, 12, 21, 20, 21); break;
            case "shield":
                poly(c, true, 12, 3, 19.5f, 6, 19.5f, 11.5f, 12, 21, 4.5f, 11.5f, 4.5f, 6);
                poly(c, false, 8.5f, 12, 11, 14.5f, 15.5f, 9.5f); break;
            case "export":
                poly(c, false, 9, 4, 5, 4, 5, 20, 19, 20, 19, 15); ln(c, 11, 13, 20, 4); poly(c, false, 14, 4, 20, 4, 20, 10); break;
            default: c.drawCircle(12, 12, 6, p);
        }
    }

    private static android.graphics.Path moonPath() {
        android.graphics.Path a = new android.graphics.Path();
        a.addCircle(12, 12, 8, android.graphics.Path.Direction.CW);
        android.graphics.Path b = new android.graphics.Path();
        b.addCircle(16.5f, 8.5f, 7, android.graphics.Path.Direction.CW);
        a.op(b, android.graphics.Path.Op.DIFFERENCE);
        return a;
    }
}
