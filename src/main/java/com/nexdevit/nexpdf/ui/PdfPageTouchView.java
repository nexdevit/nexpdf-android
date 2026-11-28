package com.nexdevit.nexpdf.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import com.nexdevit.nexpdf.PageView;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive native Android PDF Page Canvas with direct touch gestures:
 * - Freehand finger/S-Pen Ink & Highlight drawing
 * - Single-tap & drag placement for Annotations, Forms & Redactions
 * - Content Editor dashed-blue clickable text blocks
 * - Live yellow/orange search highlights
 */
public final class PdfPageTouchView extends View {
    public static final class PdfBox {
        public final float llx, lly, urx, ury;
        public final String text;
        public final float size;
        /** Page content item id (see NexPdfJni.pageContentJson), or null for plain boxes. */
        public String id;
        public boolean image;
        public String color = "#1F2328", family = "Helvetica";
        public boolean bold, italic;
        public PdfBox(float llx, float lly, float urx, float ury, String text, float size) {
            this.llx = llx; this.lly = lly; this.urx = urx; this.ury = ury;
            this.text = text; this.size = size;
        }
    }

    /** An existing annotation on the page (PDF object number/generation + bounds). */
    public static final class AnnotBox {
        public final int num, gen;
        public final String kind;
        public final PdfBox box;
        /** Annotation colour as "#RRGGBB" (may be null). */
        public String color;
        public AnnotBox(int num, int gen, String kind, PdfBox box) {
            this.num = num; this.gen = gen; this.kind = kind; this.box = box;
        }
    }

    public interface TouchListener {
        void onInkFinished(String pdfCoords);
        void onBoxAction(float llx, float lly, float urx, float ury, boolean isTap);
        void onContentBlockTapped(PdfBox block);
        /** A content item dragged by (dx, dy) PDF points after {@link #setMovingBlock}. */
        default void onContentBlockMoved(PdfBox block, float dx, float dy) { }
        /** Line/arrow drag from (x1,y1) to (x2,y2) in PDF points. */
        default void onLineFinished(float x1, float y1, float x2, float y2) { }
        /** Select tool: an annotation was tapped (null = empty area). */
        default void onAnnotTapped(AnnotBox annot) { }
        /** Select tool: an annotation was dragged by (dx, dy) PDF points. */
        default void onAnnotMoved(AnnotBox annot, float dx, float dy) { }
        /** A note (sticky comment) was tapped outside the Select tool. */
        default void onNoteTapped(AnnotBox note) { }
    }

    private Bitmap bitmap;
    private double pageW = 595.0;
    private double pageH = 842.0;
    /** Crop box, rotation and PDF <-> display transform; every coordinate conversion goes through it. */
    private PageView view = PageView.fallback(595.0, 842.0);
    private boolean inkMode = false;
    private boolean contentEditMode = false;
    private boolean redactionMode = false;
    private boolean interactive = false;
    private int activeColor = Color.parseColor("#2563EB");
    private float inkStrokeWidth = 6f;

    private boolean lineMode = false;
    private boolean selectMode = false;
    private final List<AnnotBox> annots = new ArrayList<>();
    private final List<AnnotBox> notes = new ArrayList<>();
    private AnnotBox noteDown;
    private float noteDownX, noteDownY;
    private AnnotBox selected;
    private AnnotBox dragTarget;
    private boolean movedTarget = false;
    private final Paint selStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<PdfBox> contentBlocks = new ArrayList<>();
    private final List<PdfBox> searchHits = new ArrayList<>();
    private int activeSearchIdx = 0;

    private final Path liveInkPath = new Path();
    private final List<float[]> liveInkPts = new ArrayList<>();
    private float startX, startY, curX, curY;
    private boolean dragging = false;

    private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dragFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dragStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blockStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint searchFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint searchCurFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private TouchListener listener;

    public PdfPageTouchView(Context ctx) {
        super(ctx);
        setBackgroundColor(Color.WHITE);
        setElevation(2f * ctx.getResources().getDisplayMetrics().density);

        inkPaint.setStyle(Paint.Style.STROKE);
        inkPaint.setStrokeCap(Paint.Cap.ROUND);
        inkPaint.setStrokeJoin(Paint.Join.ROUND);

        dragFill.setStyle(Paint.Style.FILL);
        dragStroke.setStyle(Paint.Style.STROKE);
        dragStroke.setStrokeWidth(4f);

        blockStroke.setStyle(Paint.Style.STROKE);
        blockStroke.setColor(Color.parseColor("#2557D6"));
        blockStroke.setStrokeWidth(3f);
        blockStroke.setPathEffect(new DashPathEffect(new float[]{12f, 8f}, 0f));

        float dens = ctx.getResources().getDisplayMetrics().density;
        selStroke.setStyle(Paint.Style.STROKE);
        selStroke.setStrokeWidth(1.6f * dens);
        selStroke.setColor(Color.parseColor("#2557D6"));
        selStroke.setPathEffect(new DashPathEffect(new float[]{6f * dens, 4f * dens}, 0f));
        selFill.setColor(Color.argb(28, 37, 87, 214));
        searchFill.setColor(Color.argb(110, 250, 204, 21));
        searchCurFill.setColor(Color.argb(145, 249, 115, 22));
    }

    public void setListener(TouchListener l) { this.listener = l; }

    /** Night reading: pages drawn inverted with hues kept (white paper becomes dark grey). */
    static boolean night = false;
    private static final Paint NIGHT_PAINT = new Paint(Paint.FILTER_BITMAP_FLAG);
    static {
        android.graphics.ColorMatrix inv = new android.graphics.ColorMatrix(new float[]{
            -0.9f, 0, 0, 0, 235, 0, -0.9f, 0, 0, 235, 0, 0, -0.9f, 0, 235, 0, 0, 0, 1, 0});
        android.graphics.ColorMatrix hue = new android.graphics.ColorMatrix(new float[]{
            -0.574f, 1.43f, 0.144f, 0, 0, 0.426f, 0.43f, 0.144f, 0, 0, 0.426f, 1.43f, -0.856f, 0, 0, 0, 0, 0, 1, 0});
        inv.postConcat(hue);
        NIGHT_PAINT.setColorFilter(new android.graphics.ColorMatrixColorFilter(inv));
    }

    /** Unrotated page at the origin; prefer {@link #setPageData(Bitmap, PageView)}. */
    public void setPageData(Bitmap bmp, double wPt, double hPt) {
        setPageData(bmp, PageView.fallback(Math.max(1.0, wPt), Math.max(1.0, hPt)));
    }

    /** The page raster and how the page is displayed ({@code NexPdfDocument.pageView}). */
    public void setPageData(Bitmap bmp, PageView v) {
        this.bitmap = bmp;
        this.view = v;
        this.pageW = Math.max(1.0, v.width);
        this.pageH = Math.max(1.0, v.height);
        requestLayout();
        invalidate();
    }

    public PageView pageView() { return view; }

    /** View pixels per display point. */
    private double k() { return Math.max(1, getWidth()) / pageW; }

    private float[] toPdfF(float x, float y) {
        double[] p = view.toPdf(k(), x, y);
        return new float[]{(float) p[0], (float) p[1]};
    }

    /** Releases the page raster when the page scrolls far off screen. */
    public void clearBitmap() {
        if (bitmap != null) { bitmap = null; invalidate(); }
    }

    public boolean hasBitmap() { return bitmap != null; }

    public void setInteractionState(boolean interactive, boolean inkMode, boolean contentEdit, boolean redaction, int color, float strokeW) {
        this.interactive = interactive;
        this.inkMode = inkMode;
        this.contentEditMode = contentEdit;
        this.redactionMode = redaction;
        this.activeColor = color;
        this.inkStrokeWidth = strokeW;
        invalidate();
    }

    /** Line/arrow drawing: drags preview a straight line and report both end points. */
    public void setLineMode(boolean on) { lineMode = on; }

    /** Select tool: existing annotations become tappable and draggable. */
    public void setSelectMode(boolean on, List<AnnotBox> pageAnnots, AnnotBox sel) {
        selectMode = on;
        annots.clear();
        if (pageAnnots != null) annots.addAll(pageAnnots);
        selected = sel;
        invalidate();
    }

    /** Notes stay tappable in every mode so they can be read. */
    public void setNotes(List<AnnotBox> pageNotes) {
        notes.clear();
        if (pageNotes != null) notes.addAll(pageNotes);
    }

    private AnnotBox hitNote(float x, float y) {
        float slop = 8f * getResources().getDisplayMetrics().density;
        for (int i = notes.size() - 1; i >= 0; i--) {
            RectF r = pdfToView(notes.get(i).box);
            r.inset(-slop, -slop);
            if (r.contains(x, y)) return notes.get(i);
        }
        return null;
    }

    private AnnotBox hitAnnot(float x, float y) {
        float slop = 10f * getResources().getDisplayMetrics().density;
        for (int i = annots.size() - 1; i >= 0; i--) {
            RectF r = pdfToView(annots.get(i).box);
            r.inset(-slop, -slop);
            if (r.contains(x, y)) return annots.get(i);
        }
        return null;
    }

    private PdfBox movingBlock;
    private boolean movingDrag;

    /** Lets the user drag {@code b} (a content block of this page); a tap elsewhere cancels. */
    public void setMovingBlock(PdfBox b) {
        movingBlock = b;
        movingDrag = false;
        invalidate();
    }

    private boolean onMoveTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                RectF r = pdfToView(movingBlock);
                float slop = 16f * getResources().getDisplayMetrics().density;
                r.inset(-slop, -slop);
                if (!r.contains(x, y)) { movingBlock = null; invalidate(); return false; }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                startX = curX = x;
                startY = curY = y;
                movingDrag = true;
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                curX = x;
                curY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP: {
                PdfBox b = movingBlock;
                movingBlock = null;
                movingDrag = false;
                double[] d = view.deltaToPdf(k(), x - startX, y - startY);
                float dx = (float) d[0], dy = (float) d[1];
                invalidate();
                if ((Math.abs(dx) > 0.5f || Math.abs(dy) > 0.5f) && listener != null) listener.onContentBlockMoved(b, dx, dy);
                return true;
            }
            default:
                movingDrag = false;
                invalidate();
                return true;
        }
    }

    public void setContentBlocks(List<PdfBox> blocks) {
        this.contentBlocks.clear();
        this.contentBlocks.addAll(blocks);
        invalidate();
    }

    public void setSearchHits(List<PdfBox> hits, int activeIdx) {
        this.searchHits.clear();
        this.searchHits.addAll(hits);
        this.activeSearchIdx = activeIdx;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = (int) Math.round(w * (pageH / pageW));
        setMeasuredDimension(Math.max(1, w), Math.max(1, h));
    }

    private RectF pdfToView(PdfBox b) {
        float[] r = view.rectToView(k(), b.llx, b.lly, b.urx, b.ury);
        return new RectF(r[0], r[1], r[2], r[3]);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, new RectF(0, 0, getWidth(), getHeight()), night ? NIGHT_PAINT : null);
        }
        // Search highlights
        for (int i = 0; i < searchHits.size(); i++) {
            canvas.drawRect(pdfToView(searchHits.get(i)), i == activeSearchIdx ? searchCurFill : searchFill);
        }
        // Content Editor dashed blue blocks
        if (contentEditMode) {
            for (PdfBox b : contentBlocks) {
                RectF r = pdfToView(b);
                r.inset(-4f, -3f);
                canvas.drawRect(r, blockStroke);
            }
            if (movingBlock != null) {
                RectF r = pdfToView(movingBlock);
                if (movingDrag) r.offset(curX - startX, curY - startY);
                float pad = 4f * getResources().getDisplayMetrics().density;
                r.inset(-pad, -pad);
                canvas.drawRect(r, selFill);
                canvas.drawRect(r, selStroke);
            }
        }
        // Selected annotation (follows the finger while being dragged)
        if (selectMode && selected != null) {
            RectF r = pdfToView(selected.box);
            if (dragTarget == selected && movedTarget) r.offset(curX - startX, curY - startY);
            float pad = 4f * getResources().getDisplayMetrics().density;
            r.inset(-pad, -pad);
            canvas.drawRect(r, selFill);
            canvas.drawRect(r, selStroke);
        }
        // Live straight line
        if (dragging && lineMode) {
            inkPaint.setColor(activeColor);
            inkPaint.setStrokeWidth(Math.max(4f, inkStrokeWidth));
            canvas.drawLine(startX, startY, curX, curY, inkPaint);
        }
        // Live ink stroke
        if (dragging && inkMode) {
            inkPaint.setColor(activeColor);
            inkPaint.setStrokeWidth(inkStrokeWidth);
            canvas.drawPath(liveInkPath, inkPaint);
        }
        // Live drag box
        if (dragging && !inkMode && !contentEditMode && !lineMode) {
            int col = redactionMode ? Color.parseColor("#D92D20") : Color.parseColor("#2557D6");
            dragFill.setColor(Color.argb(45, Color.red(col), Color.green(col), Color.blue(col)));
            dragStroke.setColor(col);
            RectF r = new RectF(Math.min(startX, curX), Math.min(startY, curY), Math.max(startX, curX), Math.max(startY, curY));
            canvas.drawRect(r, dragFill);
            canvas.drawRect(r, dragStroke);
        }
    }

    private boolean onSelectTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragTarget = hitAnnot(x, y);
                if (dragTarget == null) {
                    super.onTouchEvent(e);
                    return true; // keep the gesture so an empty tap can clear the selection
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                selected = dragTarget;
                startX = curX = x;
                startY = curY = y;
                movedTarget = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragTarget == null) return super.onTouchEvent(e);
                curX = x;
                curY = y;
                if (Math.abs(x - startX) > 12f || Math.abs(y - startY) > 12f) movedTarget = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP: {
                AnnotBox target = dragTarget;
                dragTarget = null;
                if (target == null) {
                    boolean handled = super.onTouchEvent(e);
                    if (listener != null) listener.onAnnotTapped(null);
                    return handled;
                }
                if (movedTarget && listener != null) {
                    double[] d = view.deltaToPdf(k(), x - startX, y - startY);
                    listener.onAnnotMoved(target, (float) d[0], (float) d[1]);
                } else if (listener != null) {
                    listener.onAnnotTapped(target);
                }
                movedTarget = false;
                invalidate();
                return true;
            }
            default:
                dragTarget = null;
                movedTarget = false;
                invalidate();
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // A second finger hands the gesture to the zoom view: drop whatever was in progress.
        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            movingDrag = false;
            dragTarget = null;
            noteDown = null;
            liveInkPath.reset();
            liveInkPts.clear();
            invalidate();
            return super.onTouchEvent(e);
        }
        if (movingBlock != null && onMoveTouch(e)) return true;
        if (selectMode) return onSelectTouch(e);
        // Tapping a note opens it, whatever tool is active.
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            noteDown = hitNote(e.getX(), e.getY());
            if (noteDown != null) { noteDownX = e.getX(); noteDownY = e.getY(); return true; }
        } else if (noteDown != null) {
            if (act == MotionEvent.ACTION_UP) {
                AnnotBox n = noteDown;
                noteDown = null;
                float slop = 12f * getResources().getDisplayMetrics().density;
                if (Math.abs(e.getX() - noteDownX) < slop && Math.abs(e.getY() - noteDownY) < slop && listener != null) listener.onNoteTapped(n);
            } else if (act == MotionEvent.ACTION_CANCEL) {
                noteDown = null;
            }
            return true;
        }
        // Not in an editing tool: behave like a normal view so taps reach the click listener
        // and the parent ScrollView keeps scrolling.
        if (!interactive && !contentEditMode) return super.onTouchEvent(e);
        // Content editing only reacts to taps, so let the ScrollView keep drag gestures.
        if (!contentEditMode && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);

        float x = Math.max(0f, Math.min(getWidth(), e.getX()));
        float y = Math.max(0f, Math.min(getHeight(), e.getY()));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = curX = x;
                startY = curY = y;
                dragging = true;
                if (inkMode) {
                    liveInkPath.reset();
                    liveInkPath.moveTo(x, y);
                    liveInkPts.clear();
                    liveInkPts.add(toPdfF(x, y));
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                curX = x;
                curY = y;
                if (inkMode) {
                    liveInkPath.lineTo(x, y);
                    liveInkPts.add(toPdfF(x, y));
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                dragging = false;
                if (contentEditMode) {
                    if (Math.abs(x - startX) > 18f || Math.abs(y - startY) > 18f) { invalidate(); return true; }
                    float slop = 8f * (float) k();
                    for (PdfBox b : contentBlocks) {
                        RectF r = pdfToView(b);
                        r.inset(-slop, -slop);
                        if (r.contains(x, y)) {
                            if (listener != null) listener.onContentBlockTapped(b);
                            invalidate();
                            return true;
                        }
                    }
                    invalidate();
                    return true;
                }
                if (lineMode) {
                    if (listener != null) {
                        boolean tapOnly = Math.abs(x - startX) < 18f && Math.abs(y - startY) < 18f;
                        float ex = tapOnly ? Math.min(getWidth(), startX + getWidth() * 0.2f) : x;
                        float ey = tapOnly ? startY : y;
                        float[] a = toPdfF(startX, startY), b = toPdfF(ex, ey);
                        listener.onLineFinished(a[0], a[1], b[0], b[1]);
                    }
                    invalidate();
                    return true;
                }
                if (inkMode) {
                    if (liveInkPts.size() >= 2 && listener != null) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < liveInkPts.size(); i++) {
                            if (i > 0) sb.append(';');
                            sb.append(String.format(java.util.Locale.US, "%.2f,%.2f", liveInkPts.get(i)[0], liveInkPts.get(i)[1]));
                        }
                        listener.onInkFinished(sb.toString());
                    }
                    liveInkPath.reset();
                    liveInkPts.clear();
                    invalidate();
                    return true;
                }
                boolean isTap = Math.abs(x - startX) < 18f && Math.abs(y - startY) < 18f;
                double[] r = view.rectToPdf(k(), startX, startY, x, y);
                if (listener != null) listener.onBoxAction((float) r[0], (float) r[1], (float) r[2], (float) r[3], isTap);
                invalidate();
                return true;

            default:
                dragging = false;
                invalidate();
                return false;
        }
    }
}
