package com.nexdevit.nexpdf.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.OverScroller;

/**
 * The page area: a two-dimensional scroll view whose single child (the column of pages) can be
 * zoomed with a pinch, from 1× (pages fit the width) to {@link #MAX_ZOOM}.
 *
 * The child is laid out at the zoomed width, so page views keep exact touch coordinates and are
 * re-rendered sharp once a pinch ends. With an editing tool active, a page view takes one finger
 * (it calls requestDisallowInterceptTouchEvent); a second finger still zooms and pans, the same
 * as on iOS. A double tap toggles between 1× and {@link #DOUBLE_TAP_ZOOM} when no editing tool
 * is active ({@link #setDoubleTapEnabled}).
 */
final class ZoomScrollView extends FrameLayout {
    static final float MAX_ZOOM = 5f;
    static final float DOUBLE_TAP_ZOOM = 2.5f;

    interface Listener {
        /** The visible area moved (scroll or zoom). */
        void onViewportChanged();
        /** A pinch ended at a new zoom: time to render the pages again at the new size. */
        void onZoomCommitted(float zoom);
        /** A single tap that is not the start of a double tap (double tap enabled only). */
        void onSingleTap();
    }

    private final OverScroller scroller;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private boolean doubleTapEnabled = true;
    private ValueAnimator zoomAnim;
    private final int touchSlop, minFling, maxFling;
    private VelocityTracker velocity;
    private Listener listener;

    private float zoom = 1f;
    private float committedZoom = 1f;
    /** Content point (unzoomed px) to keep under a screen point after the next layout. */
    private float anchorX = Float.NaN, anchorY, anchorScreenX, anchorScreenY;

    // Gesture state.
    private boolean dragging, multiTouch;
    private float lastX, lastY, downX, downY;
    private int activePointer = -1;

    ZoomScrollView(Context ctx) {
        super(ctx);
        setClipChildren(true);
        setWillNotDraw(false);
        scroller = new OverScroller(ctx);
        ViewConfiguration vc = ViewConfiguration.get(ctx);
        touchSlop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity();
        maxFling = vc.getScaledMaximumFlingVelocity();
        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                setZoomAround(zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) { commitZoom(); }
        });
        scaleDetector.setQuickScaleEnabled(false);
        tapDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (listener != null) listener.onSingleTap();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                animateZoom(zoom > 1.2f ? 1f : DOUBLE_TAP_ZOOM, e.getX(), e.getY());
                return true;
            }
        });
    }

    /** Double tap to zoom; off while an editing tool takes taps on the page. */
    void setDoubleTapEnabled(boolean on) { doubleTapEnabled = on; }

    /** Animates to zoom {@code target}, keeping the content under (focusX, focusY) in place. */
    void animateZoom(float target, float focusX, float focusY) {
        if (zoomAnim != null) zoomAnim.cancel();
        scroller.forceFinished(true);
        zoomAnim = ValueAnimator.ofFloat(zoom, Math.max(1f, Math.min(MAX_ZOOM, target)));
        zoomAnim.setDuration(240);
        zoomAnim.setInterpolator(new DecelerateInterpolator());
        zoomAnim.addUpdateListener(a -> setZoomAround((float) a.getAnimatedValue(), focusX, focusY));
        zoomAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { commitZoom(); }
        });
        zoomAnim.start();
    }

    void setListener(Listener l) { listener = l; }

    float getZoom() { return zoom; }

    /** Sets the zoom, keeping the content under (focusX, focusY) — view coordinates — in place. */
    void setZoomAround(float z, float focusX, float focusY) {
        z = Math.max(1f, Math.min(MAX_ZOOM, z));
        if (Math.abs(z - zoom) < 0.0005f) return;
        // A zoom still waiting for its layout has not moved the scroll position yet.
        float sx = Float.isNaN(anchorX) ? getScrollX() : anchorX * zoom - anchorScreenX;
        float sy = Float.isNaN(anchorX) ? getScrollY() : anchorY * zoom - anchorScreenY;
        anchorX = (sx + focusX) / zoom;
        anchorY = (sy + focusY) / zoom;
        anchorScreenX = focusX;
        anchorScreenY = focusY;
        zoom = z;
        requestLayout();
    }

    /** Back to 1× (fit width), keeping the vertical position. */
    void resetZoom() {
        if (zoom == 1f) return;
        setZoomAround(1f, 0, getHeight() / 2f);
        commitZoom();
    }

    private void commitZoom() {
        if (Math.abs(zoom - committedZoom) < 0.01f) return;
        committedZoom = zoom;
        // Wait for the layout at the final zoom, then let the host render sharper pages.
        post(() -> { if (listener != null) listener.onZoomCommitted(zoom); });
    }

    // ── Layout ────────────────────────────────────────────────────────────

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthSpec), getDefaultSize(getSuggestedMinimumHeight(), heightSpec));
        if (getChildCount() == 0) return;
        View c = getChildAt(0);
        int w = Math.round(getMeasuredWidth() * zoom);
        c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (getChildCount() == 0) return;
        View c = getChildAt(0);
        c.layout(0, 0, c.getMeasuredWidth(), c.getMeasuredHeight());
        if (!Float.isNaN(anchorX)) {
            int x = Math.round(anchorX * zoom - anchorScreenX), y = Math.round(anchorY * zoom - anchorScreenY);
            anchorX = Float.NaN;
            scrollTo(x, y);
        } else {
            scrollTo(getScrollX(), getScrollY()); // re-clamp
        }
    }

    private int maxScrollX() { return getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getWidth() - getWidth()); }
    private int maxScrollY() { return getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getHeight() - getHeight()); }

    @Override
    public void scrollTo(int x, int y) {
        super.scrollTo(Math.max(0, Math.min(maxScrollX(), x)), Math.max(0, Math.min(maxScrollY(), y)));
    }

    // ── Keeping a focused descendant (a form field being edited) on screen ──

    /** Scrolls so {@code r} (content coordinates) is visible with a small margin; true if it scrolled. */
    private boolean scrollIntoView(android.graphics.Rect r, boolean immediate) {
        int margin = Math.round(16 * getResources().getDisplayMetrics().density);
        int dx = 0, dy = 0;
        int left = getScrollX(), top = getScrollY(), right = left + getWidth(), bottom = top + getHeight();
        if (r.bottom + margin > bottom) dy = r.bottom + margin - bottom;
        if (r.top - margin < top + dy) dy = r.top - margin - top;
        if (r.right + margin > right) dx = r.right + margin - right;
        if (r.left - margin < left + dx) dx = r.left - margin - left;
        if (dx == 0 && dy == 0) return false;
        if (immediate) scrollTo(left + dx, top + dy); else smoothScrollTo(left + dx, top + dy);
        return true;
    }

    @Override
    public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rect, boolean immediate) {
        android.graphics.Rect r = new android.graphics.Rect(rect);
        r.offset(child.getLeft() - child.getScrollX(), child.getTop() - child.getScrollY());
        return scrollIntoView(r, immediate);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // The keyboard came up (adjustResize): keep the field being edited above it.
        View focused = findFocus();
        if (focused != null && focused != this && h < oldh) {
            post(() -> {
                if (!focused.isAttachedToWindow()) return;
                android.graphics.Rect r = new android.graphics.Rect();
                focused.getDrawingRect(r);
                offsetDescendantRectToMyCoords(focused, r);
                scrollIntoView(r, false);
            });
        }
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (listener != null) listener.onViewportChanged();
    }

    void smoothScrollTo(int x, int y) {
        scroller.forceFinished(true);
        x = Math.max(0, Math.min(maxScrollX(), x));
        y = Math.max(0, Math.min(maxScrollY(), y));
        scroller.startScroll(getScrollX(), getScrollY(), x - getScrollX(), y - getScrollY(), 300);
        postInvalidateOnAnimation();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), scroller.getCurrY());
            postInvalidateOnAnimation();
        }
    }

    // ── Touch ─────────────────────────────────────────────────────────────

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        // A new touch stops a running zoom animation (before the detector may start another).
        if (act == MotionEvent.ACTION_DOWN && zoomAnim != null) zoomAnim.cancel();
        // Taps are watched here, before the pages see them, so they never consume them.
        if (doubleTapEnabled) tapDetector.onTouchEvent(e);
        if (act == MotionEvent.ACTION_DOWN) {
            multiTouch = false;
            if (!scroller.isFinished()) scroller.forceFinished(true);
        }
        // A second finger always belongs to zoom and pan, even over an editing tool: cancel
        // the child's gesture (a stroke in progress is dropped) and take the rest ourselves.
        if (act == MotionEvent.ACTION_POINTER_DOWN && !multiTouch) {
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel); // may reach our own onTouchEvent: set the flag after
            cancel.recycle();
            multiTouch = true;
            startDrag(e);
        }
        if (multiTouch) return onTouchEvent(e);
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                activePointer = e.getPointerId(0);
                dragging = false;
                trackVelocity(e);
                return false;
            case MotionEvent.ACTION_MOVE: {
                trackVelocity(e);
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > touchSlop) {
                    dragging = true;
                    lastX = e.getX();
                    lastY = e.getY();
                    return true;
                }
                return false;
            }
            default:
                return dragging;
        }
    }

    private void startDrag(MotionEvent e) {
        int idx = e.getActionIndex();
        activePointer = e.getPointerId(idx);
        lastX = e.getX(idx);
        lastY = e.getY(idx);
        dragging = true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        trackVelocity(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                activePointer = e.getPointerId(0);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                startDrag(e);
                return true;
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = e.getActionIndex();
                if (e.getPointerId(idx) == activePointer) {
                    int other = idx == 0 ? 1 : 0;
                    activePointer = e.getPointerId(other);
                    lastX = e.getX(other);
                    lastY = e.getY(other);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                int idx = e.findPointerIndex(activePointer);
                if (idx < 0) idx = 0;
                float x = e.getX(idx), y = e.getY(idx);
                if (!dragging && Math.hypot(x - downX, y - downY) > touchSlop) dragging = true;
                if (dragging && !scaleDetector.isInProgress()) {
                    scrollBy(Math.round(lastX - x), Math.round(lastY - y));
                }
                lastX = x;
                lastY = y;
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (dragging && velocity != null && !scaleDetector.isInProgress()) {
                    velocity.computeCurrentVelocity(1000, maxFling);
                    int vx = Math.round(-velocity.getXVelocity(activePointer)), vy = Math.round(-velocity.getYVelocity(activePointer));
                    if (Math.abs(vx) > minFling || Math.abs(vy) > minFling) {
                        scroller.fling(getScrollX(), getScrollY(), vx, vy, 0, maxScrollX(), 0, maxScrollY());
                        postInvalidateOnAnimation();
                    }
                }
                endGesture();
                return true;
            case MotionEvent.ACTION_CANCEL:
                endGesture();
                return true;
            default:
                return true;
        }
    }

    private void trackVelocity(MotionEvent e) {
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
    }

    private void endGesture() {
        dragging = false;
        multiTouch = false;
        if (velocity != null) { velocity.recycle(); velocity = null; }
    }
}
