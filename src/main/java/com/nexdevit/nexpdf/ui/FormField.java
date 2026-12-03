package com.nexdevit.nexpdf.ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One AcroForm field as {@code formFieldsJson} reports it, with what an in-place editor needs:
 * its widgets (one rectangle per page placement), text flags, alignment, font size and colour,
 * choice options and the signature state. Shared by the reader activity and the Compose viewer.
 */
public final class FormField {
    /** One widget (the field's box on a page), rect in PDF user space. */
    public static final class Widget {
        public final int num, gen, page;
        public final double llx, lly, urx, ury;
        /** Export value of a check box / radio widget, or null. */
        public final String onState;

        Widget(int num, int gen, int page, double llx, double lly, double urx, double ury, String onState) {
            this.num = num; this.gen = gen; this.page = page;
            this.llx = llx; this.lly = lly; this.urx = urx; this.ury = ury;
            this.onState = onState;
        }

        public double[] rect() { return new double[]{llx, lly, urx, ury}; }
    }

    /** A choice option: export value and displayed text. */
    public static final class Option {
        public final String value, text;
        Option(String value, String text) { this.value = value; this.text = text; }
        @Override public String toString() { return text; }
    }

    public String name = "", kind = "text";
    /** The value as text ("" when none); multi-select lists also fill {@link #values}. */
    public String value = "";
    public final List<String> values = new ArrayList<>();
    public boolean readOnly, required, calculated;
    public final List<Widget> widgets = new ArrayList<>();
    // choice
    public boolean combo, editable, multiSelect;
    public final List<Option> options = new ArrayList<>();
    // display
    public String align = "left";
    /** Font size in points; 0 = auto. */
    public double fontSize;
    /** ARGB text colour. */
    public int textColor = 0xFF000000;
    // text
    public boolean multiline, password, comb;
    public int maxLen;
    // signature
    public boolean signed, hasAppearance;

    public boolean isText() { return "text".equals(kind); }
    public boolean isCheckbox() { return "checkbox".equals(kind); }
    public boolean isRadio() { return "radio".equals(kind); }
    public boolean isChoice() { return "choice".equals(kind); }
    public boolean isSignature() { return "signature".equals(kind); }

    /** Whether the user may change the value in place. */
    public boolean editableInPlace() {
        if (readOnly) return false;
        if (isSignature()) return !signed;
        if (isText()) return !calculated;
        return isCheckbox() || isRadio() || isChoice();
    }

    /** Whether the check box / radio widget {@code w} is on. */
    public boolean isOn(Widget w) {
        if (isCheckbox()) {
            if ("true".equalsIgnoreCase(value)) return true;
            return w.onState != null && !value.isEmpty() && w.onState.equals(value);
        }
        return isRadio() && w.onState != null && w.onState.equals(value);
    }

    /** The displayed text of the option whose export value is {@code v} (or {@code v}). */
    public String optionText(String v) {
        for (Option o : options) if (o.value.equals(v)) return o.text;
        return v;
    }

    /** Parses {@code formFieldsJson}; null or malformed input gives an empty list. */
    public static List<FormField> parse(String json) {
        if (json == null || json.isEmpty()) return Collections.emptyList();
        List<FormField> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(parse(o));
            }
        } catch (Exception e) {
            return Collections.emptyList();
        }
        return out;
    }

    static FormField parse(JSONObject o) {
        FormField f = new FormField();
        f.name = o.optString("name", "");
        f.kind = o.optString("kind", "text");
        Object v = o.opt("value");
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int k = 0; k < a.length(); k++) f.values.add(a.optString(k));
            f.value = f.values.isEmpty() ? "" : f.values.get(0);
        } else if (v != null && v != JSONObject.NULL) {
            f.value = String.valueOf(v);
            if (!f.value.isEmpty()) f.values.add(f.value);
        }
        f.readOnly = o.optBoolean("read_only");
        f.required = o.optBoolean("required");
        f.calculated = o.optBoolean("calculated");
        JSONArray ws = o.optJSONArray("widgets");
        int fieldPage = o.optInt("page", 0);
        if (ws != null) {
            for (int k = 0; k < ws.length(); k++) {
                JSONObject w = ws.optJSONObject(k);
                if (w == null) continue;
                String on = w.isNull("on_state") ? null : w.optString("on_state", null);
                f.widgets.add(new Widget(w.optInt("num"), w.optInt("gen"), w.optInt("page", fieldPage),
                    w.optDouble("llx"), w.optDouble("lly"), w.optDouble("urx"), w.optDouble("ury"), on));
            }
        }
        f.combo = o.optBoolean("combo");
        f.editable = o.optBoolean("editable");
        f.multiSelect = o.optBoolean("multi_select");
        JSONArray opts = o.optJSONArray("options");
        if (opts != null) {
            for (int k = 0; k < opts.length(); k++) {
                Object e = opts.opt(k);
                if (e instanceof JSONObject) {
                    JSONObject oo = (JSONObject) e;
                    String val = oo.optString("value", "");
                    f.options.add(new Option(val, oo.optString("text", val)));
                } else if (e != null) {
                    f.options.add(new Option(String.valueOf(e), String.valueOf(e)));
                }
            }
        }
        f.align = o.optString("align", "left");
        f.fontSize = o.isNull("font_size") ? 0 : o.optDouble("font_size", 0);
        if (Double.isNaN(f.fontSize) || f.fontSize < 0) f.fontSize = 0;
        String c = o.optString("text_color", "");
        if (c.length() == 7 && c.charAt(0) == '#') {
            try { f.textColor = 0xFF000000 | Integer.parseInt(c.substring(1), 16); } catch (NumberFormatException ignored) { }
        }
        f.multiline = o.optBoolean("multiline");
        f.password = o.optBoolean("password");
        f.comb = o.optBoolean("comb");
        f.maxLen = o.optInt("max_len", 0);
        f.signed = o.optBoolean("signed");
        f.hasAppearance = o.optBoolean("has_appearance");
        return f;
    }
}
