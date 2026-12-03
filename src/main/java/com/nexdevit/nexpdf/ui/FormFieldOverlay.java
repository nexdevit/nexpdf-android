package com.nexdevit.nexpdf.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import com.nexdevit.nexpdf.PageView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Form fields edited on the page: one view per widget, laid over a {@link PdfPageTouchView} in
 * its coordinate space (so it follows zoom and page rotation). Text fields are {@link EditText}s
 * styled like the field (font size, colour, alignment, password, max length, multi-line); check
 * boxes and radio buttons toggle on tap; choice and signature fields hand the tap to the
 * {@link Host}. Unfocused fields are a light-blue translucent box over the page's own rendering
 * of the value; a focused text field turns opaque with a border while it is edited.
 *
 * Touches outside the widgets fall through to the page view underneath.
 */
@SuppressLint("ViewConstructor")
public final class FormFieldOverlay extends ViewGroup {
    /** What the overlay asks of its host. Values follow {@code fillFormField}. */
    public interface Host {
        /** A text field lost focus (or Done) with a changed value. */
        void onTextCommitted(FormField field, String value);
        /** A check box or radio widget was tapped. */
        void onToggle(FormField field, FormField.Widget widget);
        /** A combo box or list box was tapped; {@code anchor} is its view. */
        void onChoice(FormField field, View anchor);
        /** A signature field was tapped. */
        void onSignature(FormField field);
        /** Any field was touched (the host can ignore the same tap elsewhere). */
        default void onFieldTouched() { }
    }

    static final int FILL = 0x332F7BF5;          // light blue, translucent
    static final int FILL_STROKE = 0x802F7BF5;
    static final int FOCUS_FILL = 0xFFFFFFFF;
    static final int REQUIRED_STROKE = 0xCCD92D20;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final class Entry {
        final String key;
        FormField field;
        FormField.Widget widget;
        String shownValue;
        Entry(String key) { this.key = key; }
    }

    private final PdfPageTouchView page;
    private final Host host;
    private final Map<String, View> byKey = new HashMap<>();
    private final float density;
    private int accent = 0xFF2557D6;
    private boolean updating;

    public FormFieldOverlay(Context ctx, PdfPageTouchView page, Host host) {
        super(ctx);
        this.page = page;
        this.host = host;
        this.density = ctx.getResources().getDisplayMetrics().density;
        setClipChildren(true);
        setWillNotDraw(true);
        // Same Z as the page (which has an elevation for its shadow), drawn after it.
        setElevation(page.getElevation());
    }

    public void setAccent(int color) { accent = color; }

    /**
     * Shows the widgets of {@code fields} that sit on page {@code pageIndex} (null hides every
     * field). Views are kept per widget, so a field being edited keeps its focus and text.
     */
    public void setFields(List<FormField> fields, int pageIndex) {
        if (updating) return;
        updating = true;
        try {
            Map<String, View> keep = new HashMap<>();
            if (fields != null) {
                for (FormField f : fields) {
                    if (!f.editableInPlace() && !(f.isSignature() && f.signed)) continue;
                    if ("button".equals(f.kind)) continue;
                    for (FormField.Widget w : f.widgets) {
                        if (w.page != pageIndex || w.urx - w.llx < 0.5 || w.ury - w.lly < 0.5) continue;
                        String key = f.kind + ":" + f.name + "#" + w.num + "." + w.gen;
                        View v = byKey.remove(key);
                        if (v == null) v = create(key, f);
                        bind(v, f, w);
                        keep.put(key, v);
                    }
                }
            }
            for (View gone : byKey.values()) {
                if (gone.hasFocus()) commitIfChanged(gone);
                gone.setOnFocusChangeListener(null);
                removeView(gone);
            }
            byKey.clear();
            byKey.putAll(keep);
            for (View v : keep.values()) if (v.getParent() == null) addView(v);
            requestLayout();
        } finally {
            updating = false;
        }
    }

    /** Drops every field view without committing (the document behind them is going away). */
    public void discard() {
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).setOnFocusChangeListener(null);
        removeAllViews();
        byKey.clear();
    }

    /** Whether a text field of this overlay is being edited. */
    public boolean isEditing() {
        View f = getFocusedChild();
        return f instanceof EditText;
    }

    private static Entry entry(View v) { return (Entry) v.getTag(); }

    // ── Views ────────────────────────────────────────────────────────────

    private View create(String key, FormField f) {
        Entry e = new Entry(key);
        View v;
        if (f.isText()) {
            EditText t = new EditText(getContext());
            t.setIncludeFontPadding(false);
            t.setMinHeight(0);
            t.setMinimumHeight(0);
            t.setMinWidth(0);
            t.setMinimumWidth(0);
            t.setBackground(box(FILL, FILL_STROKE, false));
            t.setHighlightColor(0x552F7BF5);
            t.setOnFocusChangeListener((view, has) -> {
                styleText((EditText) view, has);
                if (!has) commitIfChanged(view);
            });
            t.setOnEditorActionListener((view, action, ev) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
                view.clearFocus(); // commits through the focus listener
                return true;
            });
            v = t;
        } else if (f.isSignature()) {
            TextView s = new TextView(getContext());
            s.setGravity(Gravity.CENTER);
            s.setTextColor(accent);
            s.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            s.setMaxLines(1);
            s.setOnClickListener(view -> host.onSignature(entry(view).field));
            v = s;
        } else {
            v = new View(getContext());
            v.setOnClickListener(view -> {
                Entry en = entry(view);
                if (en.field.isChoice()) host.onChoice(en.field, view);
                else host.onToggle(en.field, en.widget);
            });
        }
        v.setTag(e);
        v.setOnTouchListener((view, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) host.onFieldTouched();
            return false;
        });
        return v;
    }

    private void bind(View v, FormField f, FormField.Widget w) {
        Entry e = entry(v);
        boolean first = e.field == null;
        boolean valueChanged = first || !e.field.value.equals(f.value) || !e.field.values.equals(f.values);
        e.field = f;
        e.widget = w;
        v.setContentDescription(f.name);
        if (v instanceof EditText) {
            EditText t = (EditText) v;
            if (first) configureText(t, f);
            // The page shows the committed value; keep what the user is typing.
            if (!t.hasFocus() && (valueChanged || e.shownValue == null)) {
                t.setText(f.value);
                e.shownValue = f.value;
            }
            styleText(t, t.hasFocus());
        } else if (v instanceof TextView) { // signature
            TextView s = (TextView) v;
            s.setText(f.signed || f.hasAppearance ? "" : "\u270D");
            s.setBackground(box(f.signed ? 0x1430A46C : FILL, f.signed ? 0x6630A46C : FILL_STROKE, false));
        } else {
            boolean oval = f.isRadio();
            int stroke = f.required && f.value.isEmpty() && !f.isCheckbox() ? REQUIRED_STROKE : FILL_STROKE;
            v.setBackground(box(FILL, stroke, oval));
        }
    }

    /** Input type, lines, max length and alignment: the field's flags do not change. */
    private static void configureText(EditText t, FormField f) {
        int type = InputType.TYPE_CLASS_TEXT;
        if (f.multiline) type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        if (f.password) type |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        if (t.getInputType() != type) t.setInputType(type);
        if (f.multiline) {
            t.setSingleLine(false);
            t.setHorizontallyScrolling(false);
            t.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        } else {
            t.setSingleLine(true);
            t.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        }
        if (f.password) t.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        t.setFilters(f.maxLen > 0 ? new InputFilter[]{new InputFilter.LengthFilter(f.maxLen)} : new InputFilter[0]);
        // Comb fields: one character per cell, approximated by centring.
        int h = "center".equals(f.align) || f.comb ? Gravity.CENTER_HORIZONTAL : "right".equals(f.align) ? Gravity.END : Gravity.START;
        t.setGravity(h | (f.multiline ? Gravity.TOP : Gravity.CENTER_VERTICAL));
    }

    private void styleText(EditText t, boolean focused) {
        Entry e = entry(t);
        FormField f = e.field;
        boolean required = f.required && t.getText().length() == 0;
        if (focused) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(FOCUS_FILL);
            g.setStroke(Math.max(1, Math.round(2 * density)), accent);
            t.setBackground(g);
            t.setTextColor(f.textColor);
            t.setHintTextColor(0x66000000);
        } else {
            t.setBackground(box(FILL, required ? REQUIRED_STROKE : FILL_STROKE, false));
            // The rendered page shows the value: the box stays see-through.
            t.setTextColor(Color.TRANSPARENT);
        }
    }

    private GradientDrawable box(int fill, int stroke, boolean oval) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setStroke(Math.max(1, Math.round(density)), stroke);
        return g;
    }

    private void commitIfChanged(View v) {
        if (!(v instanceof EditText)) return;
        Entry e = entry(v);
        if (e == null || e.field == null) return;
        String text = ((EditText) v).getText().toString();
        if (text.equals(e.field.value)) return;
        FormField f = e.field;
        e.shownValue = text;
        // Posted: the host re-renders, which rebinds this overlay; never do that inside a focus change.
        MAIN.post(() -> host.onTextCommitted(f, text));
    }

    // ── Layout: PDF rect → view rect (zoom and rotation via the page's PageView) ──

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? page.getMeasuredHeight() : MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        PageView pv = page.pageView();
        double k = Math.max(1, w) / Math.max(1.0, pv.width);
        double scale = k * Math.hypot(pv.toDisplay[0], pv.toDisplay[1]); // px per PDF unit
        boolean sideways = pv.rotation % 180 != 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            Entry e = entry(c);
            float[] r = pv.rectToView(k, e.widget.rect());
            int cw = Math.max(1, Math.round(r[2] - r[0])), ch = Math.max(1, Math.round(r[3] - r[1]));
            if (sideways && c instanceof TextView) { int s = cw; cw = ch; ch = s; }
            if (c instanceof TextView) sizeText((TextView) c, e.field, scale, ch);
            c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
        }
    }

    private void sizeText(TextView t, FormField f, double scale, int boxH) {
        float px;
        if (f.isSignature()) px = boxH * 0.45f;
        else if (f.fontSize > 0) px = (float) (f.fontSize * scale);
        else if (f.multiline) px = (float) (12 * scale);
        else px = boxH * 0.62f; // auto size: fill the box height
        px = Math.max(1f, Math.min(px, Math.max(1f, boxH * 0.9f)));
        if (Math.abs(t.getTextSize() - px) > 0.25f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        int padH = Math.max(0, (int) Math.round(2 * scale));
        int padV = f.multiline ? padH : 0;
        if (t.getPaddingLeft() != padH || t.getPaddingTop() != padV) t.setPadding(padH, padV, padH, padV);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        PageView pv = page.pageView();
        double k = Math.max(1, getWidth()) / Math.max(1.0, pv.width);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            float[] rr = pv.rectToView(k, entry(c).widget.rect());
            float cx = (rr[0] + rr[2]) / 2f, cy = (rr[1] + rr[3]) / 2f;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            int left = Math.round(cx - cw / 2f), top = Math.round(cy - ch / 2f);
            c.layout(left, top, left + cw, top + ch);
            // Text reads the way the page shows it.
            c.setRotation(c instanceof TextView ? pv.rotation : 0);
        }
    }

    @Override
    public boolean shouldDelayChildPressedState() { return false; }

    /** The widgets currently shown (for tests and accessibility tooling). */
    public List<View> fieldViews() {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) out.add(getChildAt(i));
        return out;
    }
}
