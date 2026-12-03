package com.nexdevit.nexpdf.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * "Add signature" dialog with Draw / Image / Type tabs, as in the usual mobile PDF SDKs. Done
 * hands back a transparent bitmap cropped to the signature (for {@code setSignatureAppearance}).
 */
public final class SignatureDialog {
    /** Opens the system image picker and calls back with the decoded picture (or null). */
    public interface ImagePicker {
        void pick(Consumer<Bitmap> onPicked);
    }

    private static final String DRAW = "draw", IMAGE = "image", TYPE = "type";

    private final Activity act;
    private final Function<String, String> t;
    private final int accent;
    private final ImagePicker picker;
    private final Consumer<Bitmap> onDone;
    private final float density;

    private Dialog dialog;
    private String tab = DRAW;
    private int ink = SignatureImages.INK[0];
    private SignaturePadView pad;
    private EditText typed;
    private TextView typedPreview;
    private ImageView imagePreview;
    private CheckBox dropPaper;
    private Bitmap picked;
    private View drawPanel, imagePanel, typePanel, colorRow;
    private final List<TextView> tabViews = new ArrayList<>();
    private final List<View> dots = new ArrayList<>();

    private SignatureDialog(Activity act, Function<String, String> t, int accent, ImagePicker picker, Consumer<Bitmap> onDone) {
        this.act = act;
        this.t = t;
        this.accent = accent;
        this.picker = picker;
        this.onDone = onDone;
        this.density = act.getResources().getDisplayMetrics().density;
    }

    /**
     * Shows the dialog. {@code title} is shown in the header (e.g. the field name; null for
     * "Add signature"); {@code strings} maps keys (sig_add_title, sig_tab_draw, …) to text.
     */
    public static Dialog show(Activity act, String title, Function<String, String> strings, int accent,
                              ImagePicker picker, Consumer<Bitmap> onDone) {
        return new SignatureDialog(act, strings, accent, picker, onDone).build(title);
    }

    private int dp(float v) { return Math.round(v * density); }

    private Dialog build(String title) {
        dialog = new Dialog(act, android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(12));
        GradientDrawable card = new GradientDrawable();
        card.setColor(Color.WHITE);
        card.setCornerRadius(dp(16));
        root.setBackground(card);

        TextView head = new TextView(act);
        head.setText(t.apply("sig_add_title"));
        head.setTextColor(0xFF262B33);
        head.setTextSize(19f);
        head.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(head);
        if (title != null && !title.isEmpty()) {
            TextView sub = new TextView(act);
            sub.setText(title);
            sub.setTextColor(0xFF6A717D);
            sub.setTextSize(13f);
            sub.setSingleLine(true);
            root.addView(sub);
        }

        // Tabs
        LinearLayout tabs = new LinearLayout(act);
        tabs.setPadding(0, dp(12), 0, dp(10));
        String[][] names = {{DRAW, "sig_tab_draw"}, {IMAGE, "sig_tab_image"}, {TYPE, "sig_tab_type"}};
        for (String[] n : names) {
            TextView tv = new TextView(act);
            tv.setText(t.apply(n[1]));
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(14.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setPadding(0, dp(8), 0, dp(8));
            tv.setTag(n[0]);
            tv.setOnClickListener(v -> selectTab((String) v.getTag()));
            tabs.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
            tabViews.add(tv);
        }
        root.addView(tabs);

        FrameLayout panels = new FrameLayout(act);
        drawPanel = buildDraw();
        imagePanel = buildImage();
        typePanel = buildType();
        panels.addView(drawPanel, new FrameLayout.LayoutParams(-1, -1));
        panels.addView(imagePanel, new FrameLayout.LayoutParams(-1, -1));
        panels.addView(typePanel, new FrameLayout.LayoutParams(-1, -1));
        root.addView(panels, new LinearLayout.LayoutParams(-1, dp(220)));

        // Ink colours (Draw and Type)
        LinearLayout colors = new LinearLayout(act);
        colors.setGravity(Gravity.CENTER_VERTICAL);
        colors.setPadding(0, dp(12), 0, 0);
        for (int c : SignatureImages.INK) {
            View dot = new View(act);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            dot.setBackground(g);
            dot.setContentDescription(String.format("#%06X", c & 0xFFFFFF));
            dot.setOnClickListener(v -> setInk(c, v));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.rightMargin = dp(16);
            colors.addView(dot, lp);
            dots.add(dot);
        }
        colorRow = colors;
        root.addView(colors);

        // Cancel / Done
        LinearLayout buttons = new LinearLayout(act);
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, dp(14), 0, 0);
        TextView cancel = button(t.apply("cancel"), false);
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView done = button(t.apply("done"), true);
        done.setOnClickListener(v -> finish());
        buttons.addView(cancel);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.leftMargin = dp(8);
        buttons.addView(done, dl);
        root.addView(buttons);

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(act.getResources().getDisplayMetrics().widthPixels - dp(24), dp(520));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        setInk(ink, dots.get(0));
        selectTab(DRAW);
        dialog.show();
        return dialog;
    }

    private TextView button(String label, boolean primary) {
        TextView b = new TextView(act);
        b.setText(label);
        b.setTextSize(15f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setPadding(dp(18), dp(9), dp(18), dp(9));
        b.setGravity(Gravity.CENTER);
        if (primary) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(accent);
            g.setCornerRadius(dp(18));
            b.setBackground(g);
            b.setTextColor(Color.WHITE);
        } else {
            b.setTextColor(accent);
        }
        return b;
    }

    private GradientDrawable surface() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFF7F8FA);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), 0xFFE2E4E8);
        return g;
    }

    private View buildDraw() {
        FrameLayout f = new FrameLayout(act);
        pad = new SignaturePadView(act, t.apply("sig_here"));
        pad.setBackground(surface());
        pad.setStrokeWidthPx(dp(2.6f));
        f.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        TextView clear = new TextView(act);
        clear.setText(t.apply("sig_clear"));
        clear.setTextColor(accent);
        clear.setTextSize(14f);
        clear.setPadding(dp(12), dp(8), dp(12), dp(8));
        clear.setOnClickListener(v -> pad.clear());
        f.addView(clear, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        return f;
    }

    private View buildImage() {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        imagePreview = new ImageView(act);
        imagePreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imagePreview.setBackground(surface());
        imagePreview.setPadding(dp(12), dp(12), dp(12), dp(12));
        imagePreview.setOnClickListener(v -> pickImage());
        col.addView(imagePreview, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0);
        dropPaper = new CheckBox(act);
        dropPaper.setText(t.apply("sig_drop_paper"));
        dropPaper.setTextSize(13f);
        dropPaper.setChecked(true);
        dropPaper.setOnCheckedChangeListener((b, on) -> showPicked());
        row.addView(dropPaper, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView choose = new TextView(act);
        choose.setText(t.apply("sig_choose_image"));
        choose.setTextColor(accent);
        choose.setTextSize(14f);
        choose.setPadding(dp(12), dp(8), 0, dp(8));
        choose.setOnClickListener(v -> pickImage());
        row.addView(choose);
        col.addView(row);
        return col;
    }

    private View buildType() {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        typedPreview = new TextView(act);
        typedPreview.setTypeface(SignatureImages.cursive());
        typedPreview.setGravity(Gravity.CENTER);
        typedPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f);
        typedPreview.setMaxLines(1);
        typedPreview.setBackground(surface());
        typedPreview.setPadding(dp(12), 0, dp(12), 0);
        col.addView(typedPreview, new LinearLayout.LayoutParams(-1, 0, 1f));
        typed = new EditText(act);
        typed.setHint(t.apply("sig_type_hint"));
        typed.setSingleLine(true);
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        typed.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { typedPreview.setText(s.toString()); }
        });
        col.addView(typed, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    private void selectTab(String which) {
        tab = which;
        for (TextView tv : tabViews) {
            boolean on = which.equals(tv.getTag());
            tv.setTextColor(on ? accent : 0xFF6A717D);
            GradientDrawable g = new GradientDrawable();
            g.setColor(on ? (accent & 0x00FFFFFF) | 0x1F000000 : Color.TRANSPARENT);
            g.setCornerRadius(dp(10));
            tv.setBackground(g);
        }
        drawPanel.setVisibility(DRAW.equals(which) ? View.VISIBLE : View.GONE);
        imagePanel.setVisibility(IMAGE.equals(which) ? View.VISIBLE : View.GONE);
        typePanel.setVisibility(TYPE.equals(which) ? View.VISIBLE : View.GONE);
        colorRow.setVisibility(IMAGE.equals(which) ? View.INVISIBLE : View.VISIBLE);
        if (IMAGE.equals(which) && picked == null) pickImage();
        if (TYPE.equals(which)) typed.requestFocus();
    }

    private void setInk(int color, View dot) {
        ink = color;
        pad.setInkColor(color);
        typedPreview.setTextColor(color);
        for (View d : dots) {
            float s = d == dot ? 1.25f : 1f;
            d.setScaleX(s);
            d.setScaleY(s);
        }
    }

    private void pickImage() {
        if (picker == null) return;
        picker.pick(bmp -> {
            if (bmp == null) return;
            picked = bmp;
            showPicked();
        });
    }

    private void showPicked() {
        if (picked == null) { imagePreview.setImageDrawable(null); return; }
        imagePreview.setImageBitmap(SignatureImages.fromImage(picked, dropPaper.isChecked()));
    }

    private void finish() {
        Bitmap out = null;
        String missing = "sig_here";
        switch (tab) {
            case DRAW:
                out = pad.renderBitmap();
                break;
            case IMAGE:
                out = picked != null ? SignatureImages.fromImage(picked, dropPaper.isChecked()) : null;
                missing = "sig_choose_image";
                break;
            default:
                out = SignatureImages.typed(typed.getText().toString(), SignatureImages.cursive(), ink);
                missing = "sig_type_hint";
                break;
        }
        if (out == null) {
            Toast.makeText(act, t.apply(missing), Toast.LENGTH_SHORT).show();
            return;
        }
        dialog.dismiss();
        onDone.accept(out);
    }
}
