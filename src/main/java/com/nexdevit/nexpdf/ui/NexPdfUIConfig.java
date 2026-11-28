package com.nexdevit.nexpdf.ui;

import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The NexPDF UI configuration: the same JSON on Web, iOS, Android, Flutter and React Native
 * (sdks/ui-config/schema.json). Every key is optional; unknown keys and ids are ignored.
 */
public final class NexPdfUIConfig {
    /** A button the host app adds (location: top, toolbar or more). */
    public static final class CustomItem {
        public final String id, title, icon, location;
        public final List<String> modes; // null = every mode
        CustomItem(String id, String title, String icon, String location, List<String> modes) {
            this.id = id; this.title = title; this.icon = icon; this.location = location; this.modes = modes;
        }
    }

    private final JSONObject root;

    // Resolved values.
    public final String initialMode;
    public final List<String> availableModes; // null = all
    public final boolean readOnly;
    public final Set<String> hiddenItems;
    public final List<CustomItem> customItems;
    public final Set<String> annotationTools; // null = all
    public final Set<String> formTools;       // null = all
    /** Schema tool ids in the configured order (null = built-in order). */
    public final List<String> annotationToolOrder, formToolOrder;
    /** Starting style per tool id ({@code ink}, {@code highlight}, …). */
    public final Map<String, Preset> presets;
    /** Each tool remembers the last style the user picked. */
    public final boolean rememberStyles;
    public final Integer defaultColor;
    public final Float defaultOpacity;
    public final List<Integer> colorPalette;
    public final Float defaultFontSize;
    public final List<String> stamps;
    public final Boolean nightMode;
    public final String themeMode;   // system, light, dark or null
    public final Integer accentColor;
    public final String language;    // null = device
    /** language → (key → text): strings overrides plus extra languages. */
    public final Map<String, Map<String, String>> strings;
    public final Map<String, String> languageNames;

    private NexPdfUIConfig(JSONObject o) {
        root = o;
        JSONObject mc = o.optJSONObject("modeConfig"), tc = o.optJSONObject("toolbarConfig"), ac = o.optJSONObject("annotationsConfig"),
            fc = o.optJSONObject("formsConfig"), rc = o.optJSONObject("readerConfig"), gc = o.optJSONObject("globalConfig");
        initialMode = str(mc, "initialMode");
        availableModes = list(mc, "availableModes");
        readOnly = mc != null && mc.optBoolean("readOnly", false);
        List<String> hidden = list(tc, "hiddenItems");
        hiddenItems = hidden == null ? Collections.emptySet() : new HashSet<>(hidden);
        List<CustomItem> items = new ArrayList<>();
        JSONArray ci = tc == null ? null : tc.optJSONArray("customItems");
        if (ci != null) for (int i = 0; i < ci.length(); i++) {
            JSONObject it = ci.optJSONObject(i);
            if (it == null) continue;
            String id = str(it, "id"), title = str(it, "title");
            if (id == null || title == null) continue;
            String loc = str(it, "location");
            items.add(new CustomItem(id, title, str(it, "icon"), loc == null ? "more" : loc, list(it, "modes")));
        }
        customItems = Collections.unmodifiableList(items);
        List<String> at = list(ac, "availableTools");
        annotationTools = at == null ? null : new HashSet<>(at);
        annotationToolOrder = at;
        List<String> ft = list(fc, "availableTools");
        formTools = ft == null ? null : new HashSet<>(ft);
        formToolOrder = ft;
        Map<String, Preset> pre = new HashMap<>();
        JSONObject pj = ac == null ? null : ac.optJSONObject("presets");
        if (pj != null) for (Iterator<String> k = pj.keys(); k.hasNext(); ) {
            String id = k.next();
            JSONObject p = pj.optJSONObject(id);
            if (p == null) continue;
            Integer c = color(str(p, "color"));
            pre.put(id, new Preset(c == null ? null : c | 0xFF000000,
                p.has("opacity") ? (float) Math.max(0.05, Math.min(1, p.optDouble("opacity", 1))) : null,
                p.has("width") ? (float) Math.max(0.5, Math.min(40, p.optDouble("width", 2))) : null,
                p.has("fontSize") ? (float) Math.max(4, Math.min(96, p.optDouble("fontSize", 12))) : null));
        }
        presets = pre;
        rememberStyles = ac == null || ac.optBoolean("rememberStyles", true);
        defaultColor = color(str(ac, "defaultColor"));
        defaultOpacity = ac != null && ac.has("defaultOpacity") ? (float) Math.max(0.05, Math.min(1, ac.optDouble("defaultOpacity", 1))) : null;
        List<Integer> pal = new ArrayList<>();
        List<String> palS = list(ac, "colorPalette");
        if (palS != null) for (String s : palS) { Integer c = color(s); if (c != null) pal.add(c); }
        colorPalette = pal.isEmpty() ? null : pal;
        defaultFontSize = ac != null && ac.has("defaultFontSize") ? (float) Math.max(4, Math.min(96, ac.optDouble("defaultFontSize", 12))) : null;
        List<String> st = new ArrayList<>();
        List<String> stS = list(ac, "stamps");
        if (stS != null) for (String s : stS) { s = s.trim(); if (!s.isEmpty()) st.add(s.length() > 40 ? s.substring(0, 40) : s); }
        stamps = st.isEmpty() ? null : st;
        nightMode = rc != null && rc.has("nightMode") ? rc.optBoolean("nightMode") : null;
        themeMode = str(gc, "themeMode");
        accentColor = color(str(gc, "accentColor"));
        String lang = str(gc, "language");
        language = lang == null || "system".equals(lang) ? null : lang;
        Map<String, Map<String, String>> s = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        JSONObject langs = gc == null ? null : gc.optJSONObject("languages");
        if (langs != null) for (Iterator<String> k = langs.keys(); k.hasNext(); ) {
            String code = k.next();
            JSONObject def = langs.optJSONObject(code);
            if (def == null) continue;
            names.put(code, def.optString("name", code));
            s.put(code, map(def.optJSONObject("strings")));
        }
        JSONObject over = gc == null ? null : gc.optJSONObject("strings");
        if (over != null) for (Iterator<String> k = over.keys(); k.hasNext(); ) {
            String code = k.next();
            Map<String, String> m = s.containsKey(code) ? s.get(code) : new HashMap<>();
            m.putAll(map(over.optJSONObject(code)));
            s.put(code, m);
        }
        strings = s;
        languageNames = names;
    }

    /** The style an annotation tool starts with; null fields keep the built-in value. */
    public static final class Preset {
        public final Integer color;
        public final Float opacity, width, fontSize;
        Preset(Integer color, Float opacity, Float width, Float fontSize) {
            this.color = color; this.opacity = opacity; this.width = width; this.fontSize = fontSize;
        }
    }

    /** The defaults (everything shown). */
    public static NexPdfUIConfig empty() { return new NexPdfUIConfig(new JSONObject()); }

    /** Parses configuration JSON; throws on invalid JSON. */
    public static NexPdfUIConfig parse(String json) throws JSONException {
        return new NexPdfUIConfig(new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json));
    }

    /** Parses configuration JSON, falling back to the defaults when it is invalid. */
    public static NexPdfUIConfig parseOrEmpty(String json) {
        try { return parse(json); } catch (JSONException e) { return empty(); }
    }

    public String toJson() { return root.toString(); }

    // ── Queries used by the reader ─────────────────────────────────────────

    /** A built-in item (toolbar id or "menu.&lt;id&gt;") is hidden. */
    public boolean hidden(String id) {
        if (hiddenItems.contains(id)) return true;
        if (readOnly && (id.equals("undo") || id.equals("redo") || id.equals("open") || id.equals("menu.open")
            || id.equals("pages") || id.equals("menu.pageEditor"))) return true;
        return false;
    }

    public boolean modeAllowed(String mode) {
        if (readOnly) return "viewer".equals(mode);
        return availableModes == null || availableModes.isEmpty() || availableModes.contains(mode);
    }

    private static final Map<String, String> ANNOT_IDS = new HashMap<>();
    static {
        String[][] m = {{"Note", "note"}, {"Highlight", "highlight"}, {"Underline", "underline"}, {"Squiggly", "squiggly"},
            {"StrikeOut", "strikeout"}, {"Ink", "ink"}, {"InkHL", "inkHighlight"}, {"Circle", "circle"}, {"Square", "square"},
            {"Arrow", "arrow"}, {"Line", "line"}, {"Polygon", "polygon"}, {"Cloud", "cloud"}, {"FreeText", "freetext"},
            {"Callout", "callout"}, {"Stamp", "stamp"}, {"Signature", "signature"}, {"ImageStamp", "image"}};
        for (String[] r : m) ANNOT_IDS.put(r[0], r[1]);
    }

    /** The schema id of a reader tool key ("InkHL" → "inkHighlight"). */
    public static String annotationId(String key) {
        String id = ANNOT_IDS.get(key);
        return id != null ? id : key;
    }

    /**
     * Reader tool keys to show, in the configured order ({@code availableTools}), with "Select"
     * first; {@code builtIn} when no list is configured.
     */
    public List<String> orderedAnnotationTools(String[] builtIn) {
        List<String> out = new ArrayList<>();
        if (annotationToolOrder == null) { Collections.addAll(out, builtIn); return out; }
        for (String k : builtIn) if ("Select".equals(k)) out.add(k);
        for (String id : annotationToolOrder) for (String k : builtIn) if (!"Select".equals(k) && annotationId(k).equals(id)) out.add(k);
        return out;
    }

    /** Form tools in the configured order. */
    public List<String> orderedFormTools(String[] builtIn) {
        List<String> out = new ArrayList<>();
        if (formToolOrder == null) { Collections.addAll(out, builtIn); return out; }
        for (String id : formToolOrder) for (String k : builtIn) if (k.equals(id)) out.add(k);
        return out;
    }

    /** Modes in the configured order. */
    public List<String> orderedModes(String[] builtIn) {
        List<String> out = new ArrayList<>();
        if (readOnly || availableModes == null || availableModes.isEmpty()) {
            for (String m : builtIn) if (modeAllowed(m)) out.add(m);
            return out;
        }
        for (String m : availableModes) for (String b : builtIn) if (b.equals(m)) out.add(b);
        return out;
    }

    public boolean annotationToolAllowed(String key) {
        if ("Select".equals(key) || annotationTools == null) return true;
        String id = ANNOT_IDS.get(key);
        return annotationTools.contains(id != null ? id : key);
    }

    public boolean formToolAllowed(String key) { return formTools == null || formTools.contains(key); }

    public List<CustomItem> customItems(String location, String mode) {
        List<CustomItem> out = new ArrayList<>();
        for (CustomItem c : customItems) {
            if (!c.location.equals(location)) continue;
            if (mode != null && c.modes != null && !c.modes.contains(mode)) continue;
            out.add(c);
        }
        return out;
    }

    /** Icon name (Icon.java) for a custom item; the shared names map onto the built-in set. */
    static String icon(String name) {
        if (name == null) return "plus";
        switch (name) {
            case "send": case "share": case "upload": return "export";
            case "check": return "check";
            case "info": case "help": return "info";
            case "star": case "flag": case "bookmark": return "bookmark";
            case "download": return "save";
            case "mail": return "note";
            case "settings": return "tune";
            case "link": return "paperclip";
            default: return name;
        }
    }

    // ── JSON helpers ───────────────────────────────────────────────────────
    private static String str(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return null;
        String s = o.optString(k, null);
        return s == null || s.isEmpty() ? null : s;
    }

    private static List<String> list(JSONObject o, String k) {
        JSONArray a = o == null ? null : o.optJSONArray(k);
        if (a == null) return null;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) { String s = a.optString(i, null); if (s != null) out.add(s); }
        return out;
    }

    private static Map<String, String> map(JSONObject o) {
        Map<String, String> m = new HashMap<>();
        if (o != null) for (Iterator<String> k = o.keys(); k.hasNext(); ) { String key = k.next(); m.put(key, o.optString(key)); }
        return m;
    }

    private static Integer color(String hex) {
        if (hex == null || !hex.matches("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) return null;
        try { return Color.parseColor(hex.length() == 9 ? "#" + hex.substring(7) + hex.substring(1, 7) : hex); } catch (IllegalArgumentException e) { return null; }
    }
}
