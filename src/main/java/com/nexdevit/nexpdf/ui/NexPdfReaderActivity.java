package com.nexdevit.nexpdf.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.nexdevit.nexpdf.NexPdfJni;
import com.nexdevit.nexpdf.PageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The ready-made NexPDF reader (SDK UI component). Configure it with the shared UI configuration
 * JSON (sdks/ui-config/schema.json): pass it with {@link #intent} / {@link #EXTRA_CONFIG}, bundle it
 * as assets/nexpdf_ui_config.json, or override {@link #loadConfig()}. Events reach
 * {@link #setEventListener}. The screen follows the usual mobile PDF-SDK layout:
 * a top bar whose title switches modes (Viewer, Annotations, Content Editor, Forms, Redaction),
 * thumbnails / search / more actions on the right, a continuous page canvas with a page-number
 * pill, and a bottom toolbar per mode (scrolling tools + fixed Style / Undo / Redo group).
 */
public class NexPdfReaderActivity extends Activity {
    // ── Public API ─────────────────────────────────────────────────────────
    /** Intent extra: the UI configuration JSON (sdks/ui-config/schema.json). */
    public static final String EXTRA_CONFIG = "com.nexdevit.nexpdf.ui.CONFIG";

    /**
     * Intent extra (boolean): return the document when the reader closes. Start the reader with
     * {@code startActivityForResult}; on finish it sets {@code RESULT_OK} with {@link #RESULT_MODIFIED}
     * and, when the document was changed, {@link #RESULT_PATH} (the saved PDF, written to the app's
     * cache directory; the caller owns that file and should delete it once read) and
     * {@link #RESULT_NAME}. A document opened with a password is returned still protected by it.
     * Without this extra the reader sets no result.
     */
    public static final String EXTRA_RETURN_DOCUMENT = "com.nexdevit.nexpdf.ui.RETURN_DOCUMENT";
    /** Result extra (boolean): the document was changed in the reader. */
    public static final String RESULT_MODIFIED = "com.nexdevit.nexpdf.ui.MODIFIED";
    /** Result extra (String): absolute path of the saved PDF; present only when {@link #RESULT_MODIFIED} is true. */
    public static final String RESULT_PATH = "com.nexdevit.nexpdf.ui.PATH";
    /** Result extra (String): the document's file name. */
    public static final String RESULT_NAME = "com.nexdevit.nexpdf.ui.NAME";

    /** Reader events: documentLoaded, documentChanged, modeChanged, pageChanged, customItemTapped. */
    public interface EventListener { void onEvent(String type, org.json.JSONObject data); }

    private static EventListener eventListener;

    /** Receives the events of every reader (main thread). Pass null to stop. */
    public static void setEventListener(EventListener l) { eventListener = l; }

    private static java.lang.ref.WeakReference<NexPdfReaderActivity> current;

    /** Closes the reader that is on screen, if any (used by the React Native and Flutter bridges). */
    public static void closeCurrent() {
        NexPdfReaderActivity a = current != null ? current.get() : null;
        if (a != null) a.runOnUiThread(a::finish);
    }

    /** An intent that opens {@code document} (content: or file: URI, may be null) with {@code configJson}. */
    public static Intent intent(android.content.Context ctx, Uri document, String configJson) {
        Intent i = new Intent(ctx, NexPdfReaderActivity.class);
        if (document != null) {
            i.setAction(Intent.ACTION_VIEW);
            i.setData(document);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        if (configJson != null) i.putExtra(EXTRA_CONFIG, configJson);
        return i;
    }

    /** The configuration: the intent extra, else assets/nexpdf_ui_config.json, else the defaults. Override to supply one in code. */
    protected NexPdfUIConfig loadConfig() {
        String json = getIntent() != null ? getIntent().getStringExtra(EXTRA_CONFIG) : null;
        if (json == null) {
            try (InputStream is = getAssets().open("nexpdf_ui_config.json")) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                json = bos.toString("UTF-8");
            } catch (java.io.IOException ignored) { /* no bundled configuration */ }
        }
        return NexPdfUIConfig.parseOrEmpty(json);
    }

    /** The configuration this reader shows. */
    protected NexPdfUIConfig ui = NexPdfUIConfig.empty();

    private void emit(String type, Object... kv) {
        EventListener l = eventListener;
        if (l == null) return;
        org.json.JSONObject o = new org.json.JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (org.json.JSONException ignored) { }
        runOnUiThread(() -> l.onEvent(type, o));
    }

    private void emitDoc(String type) {
        int n = doc != 0L ? NexPdfJni.pageCount(doc) : 0;
        emit(type, "filename", docName, "pageCount", n, "canUndo", !undoStack.isEmpty(), "canRedo", !redoStack.isEmpty());
    }

    private void customTapped(String id) { emit("customItemTapped", "id", id, "mode", mode, "page", currentPage + 1); }

    // ── Palette (sober, professional; dark and accent from the configuration) ──
    private static int C_ACCENT = 0xFF2557D6;
    private static int C_ACCENT_SOFT = 0xFFE4ECFC;
    private static int C_BAR = 0xFFFBFCFE;
    private static int C_CANVAS = 0xFFE9ECF0;
    private static int C_TEXT = 0xFF262B33;
    private static int C_TEXT2 = 0xFF6A717D;
    private static int C_DISABLED = 0xFFB4BAC3;
    private static int C_DIVIDER = 0x1A000000;
    private static int C_SURFACE = 0xFFFFFFFF;
    private static int C_SURFACE2 = 0xFFF3F5F8;
    private static final int C_DANGER = 0xFFD92D20;
    private static final String[] DEFAULT_SWATCHES = {"#E5484D", "#F5A524", "#FACC15", "#30A46C", "#2557D6", "#8E4EC6", "#1F2328", "#FFFFFF"};
    private static String[] SWATCHES = DEFAULT_SWATCHES;
    private boolean dark = false;

    private static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) * (1 - t) + Color.red(b) * t), g = (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
            bl = (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t);
        return Color.rgb(r, g, bl);
    }

    /** Theme, accent and palette from the configuration; call before the views are built. */
    private void applyLook() {
        String tm = ui.themeMode;
        int night = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        dark = "dark".equals(tm) || ("system".equals(tm) && night == android.content.res.Configuration.UI_MODE_NIGHT_YES);
        if (dark) {
            C_BAR = 0xFF1C1B19; C_CANVAS = 0xFF0E0D0C; C_TEXT = 0xFFEFECE7; C_TEXT2 = 0xFFBDB7AE; C_DISABLED = 0xFF5A5650;
            C_DIVIDER = 0x26FFFFFF; C_SURFACE = 0xFF211F1D; C_SURFACE2 = 0xFF2A2825; C_ACCENT = 0xFF7B96FF;
        } else {
            C_BAR = 0xFFFBFCFE; C_CANVAS = 0xFFE9ECF0; C_TEXT = 0xFF262B33; C_TEXT2 = 0xFF6A717D; C_DISABLED = 0xFFB4BAC3;
            C_DIVIDER = 0x1A000000; C_SURFACE = 0xFFFFFFFF; C_SURFACE2 = 0xFFF3F5F8; C_ACCENT = 0xFF2557D6;
        }
        if (ui.accentColor != null) C_ACCENT = dark ? blend(ui.accentColor, Color.WHITE, 0.3f) : ui.accentColor;
        C_ACCENT_SOFT = blend(C_ACCENT, C_SURFACE, dark ? 0.82f : 0.88f);
        if (ui.colorPalette != null) {
            SWATCHES = new String[ui.colorPalette.size()];
            for (int i = 0; i < SWATCHES.length; i++) SWATCHES[i] = hex(ui.colorPalette.get(i));
        } else SWATCHES = DEFAULT_SWATCHES;
        if (dark) setTheme(android.R.style.Theme_Material_NoActionBar);
    }

    private int alertTheme() {
        return dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    private String initialMode() {
        if (ui.initialMode != null && ui.modeAllowed(ui.initialMode) && java.util.Arrays.asList(MODES).contains(ui.initialMode)) return ui.initialMode;
        if (ui.modeAllowed(VIEWER)) return VIEWER;
        for (String m : MODES) if (ui.modeAllowed(m)) return m;
        return VIEWER;
    }

    private List<String> allowedModes() {
        List<String> out = ui.orderedModes(MODES);
        if (out.isEmpty()) out.add(VIEWER);
        return out;
    }

    private int lastEmittedPage = -1;

    private static final int REQ_OPEN = 1001;
    private static final int REQ_SAVE = 1002;

    private static final String VIEWER = "viewer", ANNOT = "annotations", CONTENT = "content", FORMS = "forms", REDACT = "redaction";
    private static final String[] MODES = {VIEWER, ANNOT, CONTENT, FORMS, REDACT};
    private static final String[] MODE_ICONS = {"eye", "ink", "edittext", "f_checkbox", "redact"};

    private static final String[] ANNOT_TOOLS = {"Select", "Note", "Highlight", "Underline", "Squiggly", "StrikeOut", "Ink", "InkHL",
        "Circle", "Square", "Arrow", "Line", "Polygon", "Cloud", "FreeText", "Callout", "Stamp", "Signature"};
    private static final String[] FORM_TOOLS = {"text", "checkbox", "radio", "listbox", "combobox", "signature", "button", "barcode"};

    // ── Document state ─────────────────────────────────────────────────────
    private long doc = 0L;
    private String docName = "NexPDF.pdf";
    /** The file exactly as opened, so signatures can be verified over the original bytes. */
    private byte[] openedBytes;
    private int currentPage = 0;
    private String mode = VIEWER;
    private String annotTool = null;
    private String formTool = null;
    private String contentTool = null;
    private boolean redactArmed = false;
    private boolean redactWhite = false;
    /** Stamp text chosen from annotationsConfig.stamps. */
    private String stampLabel = null;
    private final Map<String, float[]> styles = new HashMap<>(); // tool -> {argb, opacity, width}
    private final ArrayDeque<Snapshot> undoStack = new ArrayDeque<>();
    private final ArrayDeque<Snapshot> redoStack = new ArrayDeque<>();
    private byte[] pendingSave;
    /** Password the document was opened with (memory only), so copies of it can be reopened. */
    private volatile String docPassword;
    /** The document differs from the file that was opened. */
    private boolean docModified;
    /** The document is what a fresh start would open again (the launching intent's file, or the sample). */
    private boolean docFromLaunch;
    /** The document's bytes at {@link #savedVersion}: one serialization per version, shared by undo, the render copy and saved state. */
    private byte[] savedBytes;
    private int savedVersion = -1;

    // ── Views ──────────────────────────────────────────────────────────────
    private int insetTop, insetBottom;
    private LinearLayout topHost, bottomHost;
    private LinearLayout topBar, searchBar;
    private TextView titleView, subtitleView, pageIndicator, searchCounter;
    private EditText searchInput;
    private LinearLayout toolStrip, fixedTools;
    private ImageView undoBtn, redoBtn, styleBtn;
    private ZoomScrollView pageScroll;
    private LinearLayout pagesColumn;
    private final List<PdfPageTouchView> pageViews = new ArrayList<>();
    /** Form fields edited on each page, laid over the page view (same index). */
    private final List<FormFieldOverlay> fieldLayers = new ArrayList<>();
    private final List<Boolean> rendered = new ArrayList<>();
    private boolean chromeHidden = false;

    private FrameLayout gridOverlay;
    private boolean gridEditing = false;
    private final TreeSet<Integer> gridSelection = new TreeSet<>();

    private final Map<Integer, List<PdfPageTouchView.AnnotBox>> annotsByPage = new HashMap<>();
    private PdfPageTouchView.AnnotBox selectedAnnot;
    private int selectedAnnotPage = -1;
    private android.widget.PopupWindow annotMenu;
    private final Map<Integer, List<PdfPageTouchView.PdfBox>> hitsByPage = new HashMap<>();
    private final List<int[]> hitOrder = new ArrayList<>(); // {page, indexOnPage}
    private int hitIdx = -1;

    // ── i18n ───────────────────────────────────────────────────────────────
    private Map<String, String> strings;

    private String t(String key) {
        String v = strings.get(key);
        return v != null ? v : key;
    }

    private void loadStrings() {
        String lang = ui.language != null ? ui.language : Locale.getDefault().getLanguage();
        if (!"en".equals(lang) && !"pt".equals(lang) && !"es".equals(lang) && !ui.strings.containsKey(lang)) lang = Locale.getDefault().getLanguage();
        int col = "pt".equals(lang) ? 2 : "es".equals(lang) ? 3 : 1;
        strings = new HashMap<>();
        for (String[] row : I18N) strings.put(row[0], row[col]);
        Map<String, String> over = ui.strings.get(lang);
        if (over != null) strings.putAll(over);
    }

    private static final String[][] I18N = {
        {"viewer", "Viewer", "Leitura", "Lector"},
        {"annotations", "Annotations", "Anotações", "Anotaciones"},
        {"content", "Content Editor", "Editar conteúdo", "Editor de contenido"},
        {"forms", "Forms", "Formulários", "Formularios"},
        {"redaction", "Redaction", "Ocultação", "Redacción"},
        {"modes", "Mode", "Modo", "Modo"},
        {"thumbnails", "Pages", "Páginas", "Páginas"},
        {"search", "Search", "Pesquisar", "Buscar"},
        {"search_hint", "Search in document", "Pesquisar no documento", "Buscar en el documento"},
        {"more", "More", "Mais", "Más"},
        {"undo", "Undo", "Desfazer", "Deshacer"},
        {"redo", "Redo", "Refazer", "Rehacer"},
        {"style", "Style", "Estilo", "Estilo"},
        {"color", "Color", "Cor", "Color"},
        {"opacity", "Opacity", "Opacidade", "Opacidad"},
        {"thickness", "Thickness", "Espessura", "Grosor"},
        {"Select", "Select", "Selecionar", "Seleccionar"},
        {"moved", "Annotation moved", "Anotação movida", "Anotación movida"},
        {"deleted", "Annotation deleted", "Anotação eliminada", "Anotación eliminada"},
        {"hint_select", "Tap an annotation to select it, drag to move it", "Toque numa anotação para a selecionar e arraste para a mover", "Toca una anotación para seleccionarla y arrástrala para moverla"},
        {"Note", "Note", "Nota", "Nota"},
        {"Highlight", "Highlight", "Realçar", "Resaltar"},
        {"Underline", "Underline", "Sublinhar", "Subrayar"},
        {"Squiggly", "Squiggly", "Ondulado", "Ondulado"},
        {"StrikeOut", "Strikethrough", "Rasurar", "Tachar"},
        {"Ink", "Pen", "Caneta", "Lápiz"},
        {"InkHL", "Marker", "Marcador", "Marcador"},
        {"Circle", "Ellipse", "Elipse", "Elipse"},
        {"Square", "Rectangle", "Retângulo", "Rectángulo"},
        {"Arrow", "Arrow", "Seta", "Flecha"},
        {"Line", "Line", "Linha", "Línea"},
        {"Polygon", "Polygon", "Polígono", "Polígono"},
        {"Cloud", "Cloud", "Nuvem", "Nube"},
        {"FreeText", "Text box", "Caixa de texto", "Cuadro de texto"},
        {"Callout", "Callout", "Chamada", "Llamada"},
        {"Stamp", "Stamp", "Carimbo", "Sello"},
        {"Signature", "Signature", "Assinatura", "Firma"},
        {"sig_hand", "Sign with finger or pen", "Assinar com o dedo ou caneta", "Firmar con el dedo o lápiz"},
        {"sig_title", "Signatures", "Assinaturas", "Firmas"},
        {"sig_new", "Create signature", "Criar assinatura", "Crear firma"},
        {"sig_draw", "Draw your signature", "Desenhe a sua assinatura", "Dibuja tu firma"},
        {"sig_here", "Sign here", "Assine aqui", "Firme aquí"},
        {"sig_clear", "Clear", "Limpar", "Borrar"},
        {"sig_save", "Save", "Guardar", "Guardar"},
        {"sig_place", "Tap the page where the signature goes", "Toque na página onde quer a assinatura", "Toca la página donde va la firma"},
        {"sig_delete", "Delete this signature?", "Eliminar esta assinatura?", "¿Eliminar esta firma?"},
        {"sig_saved_list", "Tap a signature to use it, hold to delete it", "Toque numa assinatura para a usar; mantenha premido para a eliminar", "Toca una firma para usarla; mantén pulsado para eliminarla"},
        {"sig_added", "Signature added", "Assinatura adicionada", "Firma añadida"},
        {"text", "Text field", "Campo de texto", "Campo de texto"},
        {"checkbox", "Check box", "Caixa de seleção", "Casilla"},
        {"radio", "Radio button", "Botão de opção", "Botón de opción"},
        {"listbox", "List box", "Lista", "Lista"},
        {"combobox", "Combo box", "Lista pendente", "Desplegable"},
        {"signature", "Signature field", "Campo de assinatura", "Campo de firma"},
        {"button", "Push button", "Botão", "Botón"},
        {"barcode", "Barcode", "Código de barras", "Código de barras"},
        {"edit_text", "Edit text", "Editar texto", "Editar texto"},
        {"add_text", "Add text", "Adicionar texto", "Añadir texto"},
        {"mark_redact", "Mark area", "Marcar área", "Marcar área"},
        {"fill_black", "Black fill", "Preenchimento preto", "Relleno negro"},
        {"fill_white", "White fill", "Preenchimento branco", "Relleno blanco"},
        {"redact_title", "Apply redaction?", "Aplicar ocultação?", "¿Aplicar redacción?"},
        {"redact_msg", "Text, images and drawings in the marked area are removed from the file, not just covered. Saved copies cannot recover them.",
            "Texto, imagens e desenhos na área marcada são removidos do ficheiro, não apenas tapados. As cópias guardadas não os recuperam.",
            "El texto, las imágenes y los dibujos del área marcada se eliminan del archivo, no solo se cubren. Las copias guardadas no los recuperan."},
        {"redact_apply", "Redact", "Ocultar", "Redactar"},
        {"redacted", "Area redacted", "Área ocultada", "Área redactada"},
        {"find_redact", "Find & redact", "Procurar e ocultar", "Buscar y redactar"},
        {"redacted_n", "{n} area(s) redacted", "{n} área(s) ocultada(s)", "{n} área(s) redactada(s)"},
        {"rd_text", "Text…", "Texto…", "Texto…"},
        {"rd_text_hint", "Text to remove", "Texto a remover", "Texto a eliminar"},
        {"rd_regex", "Regular expression…", "Expressão regular…", "Expresión regular…"},
        {"rd_email", "Emails", "Emails", "Correos"},
        {"rd_phone", "Phone numbers", "Telefones", "Teléfonos"},
        {"rd_credit-card", "Card numbers", "Cartões", "Tarjetas"},
        {"rd_iban", "IBANs", "IBAN", "IBAN"},
        {"rd_pt-nif", "NIF (PT)", "NIF", "NIF (PT)"},
        {"rd_us-ssn", "US SSNs", "SSN (EUA)", "SSN (EE. UU.)"},
        {"rd_ipv4", "IP addresses", "Endereços IP", "Direcciones IP"},
        {"rd_url", "URLs", "URLs", "URLs"},
        {"rd_date", "Dates", "Datas", "Fechas"},
        {"cancel", "Cancel", "Cancelar", "Cancelar"},
        {"apply", "Apply", "Aplicar", "Aplicar"},
        {"place", "Place", "Colocar", "Colocar"},
        {"ok", "OK", "OK", "Aceptar"},
        {"edit", "Edit", "Editar", "Editar"},
        {"done", "Done", "Concluir", "Listo"},
        {"select_all", "Select all", "Selec. tudo", "Selec. todo"},
        {"page_editor", "Page editor", "Editor de páginas", "Editor de páginas"},
        {"insert", "Insert", "Inserir", "Insertar"},
        {"duplicate", "Duplicate", "Duplicar", "Duplicar"},
        {"rotate", "Rotate", "Rodar", "Girar"},
        {"reverse", "Reverse", "Inverter", "Invertir"},
        {"delete", "Delete", "Eliminar", "Eliminar"},
        {"delete_title", "Delete pages?", "Eliminar páginas?", "¿Eliminar páginas?"},
        {"delete_msg", "%d page(s) will be removed from the document.", "Serão removidas %d página(s) do documento.", "Se eliminarán %d página(s) del documento."},
        {"keep_one", "A document needs at least one page", "O documento precisa de pelo menos uma página", "El documento necesita al menos una página"},
        {"open", "Open file", "Abrir ficheiro", "Abrir archivo"},
        {"doc_info", "Document info", "Informação do documento", "Información del documento"},
        {"save_as", "Save a copy", "Guardar cópia", "Guardar copia"},
        {"security", "Save with password", "Guardar com palavra-passe", "Guardar con contraseña"},
        {"watermark", "Watermark", "Marca de água", "Marca de agua"},
        {"pdfa", "Convert to PDF/A", "Converter para PDF/A", "Convertir a PDF/A"},
        {"export_docx", "Export to Word", "Exportar para Word", "Exportar a Word"},
        {"night", "Night reading", "Leitura noturna", "Lectura nocturna"},
        {"reflow", "Reflow reading", "Leitura em refusão", "Lectura adaptada"},
        {"reflow_failed", "Could not reflow this document", "Não foi possível refundir este documento", "No se pudo adaptar este documento"},
        {"image_stamp", "Image stamp", "Carimbo de imagem", "Sello de imagen"},
        {"image_stamp_added", "Image stamp added — select it to move", "Carimbo de imagem adicionado — selecione-o para mover", "Sello de imagen añadido — selecciónelo para moverlo"},
        {"background", "Page background", "Fundo da página", "Fondo de página"},
        {"bg_current_only", "Current page only", "Só a página atual", "Solo la página actual"},
        {"bg_cream", "Cream", "Creme", "Crema"},
        {"bg_grey", "Light grey", "Cinzento claro", "Gris claro"},
        {"bg_blue", "Light blue", "Azul claro", "Azul claro"},
        {"bg_green", "Light green", "Verde claro", "Verde claro"},
        {"bg_image", "Picture…", "Imagem…", "Imagen…"},
        {"bg_remove", "Remove background", "Remover fundo", "Quitar fondo"},
        {"bg_applied", "Background applied", "Fundo aplicado", "Fondo aplicado"},
        {"bg_removed", "Background removed", "Fundo removido", "Fondo quitado"},
        {"measure", "Measure", "Medir", "Medir"},
        {"measure_distance", "Measure distance", "Medir distância", "Medir distancia"},
        {"measure_area", "Measure area (rectangle)", "Medir área (retângulo)", "Medir área (rectángulo)"},
        {"measure_unit", "Unit", "Unidade", "Unidad"},
        {"measure_saved", "Stored measurements", "Medições guardadas", "Mediciones guardadas"},
        {"measure_none", "No measurements stored yet", "Ainda não há medições guardadas", "Aún no hay mediciones guardadas"},
        {"measure_hint_line", "Drag between two points", "Arraste entre dois pontos", "Arrastre entre dos puntos"},
        {"measure_hint_box", "Drag a rectangle over the area", "Arraste um retângulo sobre a área", "Arrastre un rectángulo sobre el área"},
        {"measure_result", "Measurement saved in the PDF", "Medição guardada no PDF", "Medición guardada en el PDF"},
        {"ocr", "Recognize text (OCR)", "Reconhecer texto (OCR)", "Reconocer texto (OCR)"},
        {"ocr_help", "Reads the text of scanned pages and makes the document searchable. Works offline.", "Lê o texto de páginas digitalizadas e torna o documento pesquisável. Funciona offline.", "Lee el texto de páginas escaneadas y hace el documento buscable. Funciona sin conexión."},
        {"ocr_all", "All pages", "Todas as páginas", "Todas las páginas"},
        {"ocr_current", "Current page", "Página atual", "Página actual"},
        {"ocr_force", "Also pages that already have text", "Também páginas que já têm texto", "También páginas que ya tienen texto"},
        {"ocr_copy", "Copy text", "Copiar texto", "Copiar texto"},
        {"ocr_copied", "Text copied", "Texto copiado", "Texto copiado"},
        {"ocr_run", "Recognize", "Reconhecer", "Reconocer"},
        {"ocr_working", "Recognizing text…", "A reconhecer texto…", "Reconociendo texto…"},
        {"ocr_done", "%1$d words on %2$d page(s)", "%1$d palavras em %2$d página(s)", "%1$d palabras en %2$d página(s)"},
        {"ocr_nothing", "Nothing to recognize: %d page(s) already have text", "Nada a reconhecer: %d página(s) já têm texto", "Nada que reconocer: %d página(s) ya tienen texto"},
        {"export_xlsx", "Export to Excel", "Exportar para Excel", "Exportar a Excel"},
        {"export_pptx", "Export to PowerPoint", "Exportar para PowerPoint", "Exportar a PowerPoint"},
        {"office_converted", "Converted to PDF", "Convertido para PDF", "Convertido a PDF"},
        {"office_failed", "Could not convert this Office file", "Não foi possível converter este ficheiro Office", "No se pudo convertir este archivo de Office"},
        {"ebook_failed", "Could not convert this e-book", "Não foi possível converter este livro digital", "No se pudo convertir este libro electrónico"},
        {"pdfa_msg", "The document is converted to the PDF/A-2b archival standard.", "O documento é convertido para o padrão de arquivo PDF/A-2b.", "El documento se convierte al estándar de archivo PDF/A-2b."},
        {"pdfa_done", "Converted to PDF/A-2b", "Convertido para PDF/A-2b", "Convertido a PDF/A-2b"},
        {"watermark_text", "Watermark text", "Texto da marca de água", "Texto de la marca de agua"},
        {"watermark_default", "CONFIDENTIAL", "CONFIDENCIAL", "CONFIDENCIAL"},
        {"watermark_done", "Watermark added", "Marca de água adicionada", "Marca de agua añadida"},
        {"password", "Password", "Palavra-passe", "Contraseña"},
        {"password_confirm", "Confirm password", "Confirmar palavra-passe", "Confirmar contraseña"},
        {"password_short", "Use at least 6 characters", "Use pelo menos 6 caracteres", "Usa al menos 6 caracteres"},
        {"password_mismatch", "Passwords do not match", "As palavras-passe não coincidem", "Las contraseñas no coinciden"},
        {"security_msg", "A copy encrypted with AES-256 is saved. The open document stays unchanged.",
            "É guardada uma cópia cifrada com AES-256. O documento aberto não é alterado.",
            "Se guarda una copia cifrada con AES-256. El documento abierto no cambia."},
        {"saved", "Saved", "Guardado", "Guardado"},
        {"save_failed", "Could not save the file", "Não foi possível guardar o ficheiro", "No se pudo guardar el archivo"},
        {"open_failed", "Could not open this PDF (damaged or password-protected)", "Não foi possível abrir este PDF (danificado ou protegido)", "No se pudo abrir este PDF (dañado o protegido)"},
        {"action_failed", "The action could not be completed", "Não foi possível concluir a ação", "No se pudo completar la acción"},
        {"nothing", "Nothing to undo", "Nada para desfazer", "Nada que deshacer"},
        {"info_file", "File", "Ficheiro", "Archivo"},
        {"info_pages", "Pages", "Páginas", "Páginas"},
        {"info_size", "Page size", "Tamanho da página", "Tamaño de página"},
        {"info_engine", "Engine", "Motor", "Motor"},
        {"info_memory", "Memory in use", "Memória em uso", "Memoria en uso"},
        {"text_props", "Text", "Texto", "Texto"},
        {"real_edit_hint", "Edits the page's own text. The original font is kept when it has every character; otherwise the closest standard font is used.",
            "Edita o texto da própria página. Mantém o tipo de letra original quando tem todos os caracteres; caso contrário usa o tipo de letra padrão mais próximo.",
            "Edita el texto de la propia página. Conserva la fuente original si tiene todos los caracteres; si no, usa la fuente estándar más parecida."},
        {"content_moved", "Moved", "Movido", "Movido"},
        {"font_family", "Font", "Tipo de letra", "Fuente"},
        {"move_drag", "Move (drag on the page)", "Mover (arrastar na página)", "Mover (arrastrar en la página)"},
        {"move_hint", "Drag the outlined item to its new place", "Arraste o item destacado para o novo local", "Arrastre el elemento resaltado a su nuevo lugar"},
        {"image", "Image", "Imagem", "Imagen"},
        {"image_size", "Size", "Tamanho", "Tamaño"},
        {"replace_image", "Replace image", "Substituir imagem", "Reemplazar imagen"},
        {"image_replaced", "Image replaced", "Imagem substituída", "Imagen reemplazada"},
        {"font_size", "Font size", "Tamanho", "Tamaño"},
        {"bold", "Bold", "Negrito", "Negrita"},
        {"italic", "Italic", "Itálico", "Cursiva"},
        {"new_text", "New text", "Novo texto", "Texto nuevo"},
        {"note_default", "Note", "Nota", "Nota"},
        {"license_missing", "No NexPDF license: view-only mode", "Sem licença NexPDF: modo só de leitura", "Sin licencia NexPDF: modo solo lectura"},
        {"license_required", "This feature needs a NexPDF license", "Esta funcionalidade precisa de uma licença NexPDF", "Esta función necesita una licencia NexPDF"},
        {"note_hint", "Write a comment…", "Escreva um comentário…", "Escribe un comentario…"},
        {"stamp_default", "APPROVED", "APROVADO", "APROBADO"},
        {"hint_annot", "Pick a tool, then tap or drag on the page", "Escolha uma ferramenta e toque ou arraste na página", "Elige una herramienta y toca o arrastra en la página"},
        {"hint_form", "Tap or drag on the page to place the field", "Toque ou arraste na página para colocar o campo", "Toca o arrastra en la página para colocar el campo"},
        {"hint_content", "Tap a highlighted text block to edit it", "Toque num bloco de texto destacado para o editar", "Toca un bloque de texto resaltado para editarlo"},
        {"hint_redact", "Drag over the area to remove", "Arraste sobre a área a remover", "Arrastra sobre el área a eliminar"},
        {"pw_title", "Password required", "Palavra-passe necessária", "Contraseña necesaria"},
        {"pw_msg", "“%s” is password protected. Enter the password to open it.", "“%s” está protegido. Introduza a palavra-passe para o abrir.", "“%s” está protegido. Introduce la contraseña para abrirlo."},
        {"pw_wrong", "Incorrect password. Try again.", "Palavra-passe incorreta. Tente novamente.", "Contraseña incorrecta. Inténtalo de nuevo."},
        {"pw_open", "Open", "Abrir", "Abrir"},
        {"pw_remove", "Remove password", "Remover palavra-passe", "Quitar contraseña"},
        {"pw_remove_msg", "Copies saved from now on open without a password and without restrictions.", "As cópias guardadas a partir de agora abrem sem palavra-passe e sem restrições.", "Las copias guardadas a partir de ahora se abren sin contraseña ni restricciones."},
        {"pw_owner", "Owner password", "Palavra-passe de proprietário", "Contraseña de propietario"},
        {"pw_removed", "Password removed", "Palavra-passe removida", "Contraseña quitada"},
        {"attachments", "Attachments", "Anexos", "Adjuntos"},
        {"att_add", "Attach a file", "Anexar ficheiro", "Adjuntar archivo"},
        {"att_none", "This document has no attachments", "Este documento não tem anexos", "Este documento no tiene adjuntos"},
        {"att_hint", "Tap to save a copy, hold to delete", "Toque para guardar uma cópia; mantenha premido para eliminar", "Toca para guardar una copia; mantén pulsado para eliminar"},
        {"att_delete", "Delete attachment?", "Eliminar anexo?", "¿Eliminar adjunto?"},
        {"att_added", "File attached", "Ficheiro anexado", "Archivo adjuntado"},
        {"att_page", "Page %d", "Página %d", "Página %d"},
        {"bookmarks", "Bookmarks", "Marcadores", "Marcadores"},
        {"bookmark_add", "Add bookmark for this page", "Adicionar marcador nesta página", "Añadir marcador en esta página"},
        {"bookmark_title", "Bookmark title", "Título do marcador", "Título del marcador"},
        {"bookmark_page", "Page %d", "Página %d", "Página %d"},
        {"bookmarks_empty", "No bookmarks yet", "Ainda não há marcadores", "Aún no hay marcadores"},
        {"bookmark_delete", "Delete bookmark?", "Eliminar marcador?", "¿Eliminar marcador?"},
        {"properties", "Properties", "Propriedades", "Propiedades"},
        {"meta_title", "Title", "Título", "Título"},
        {"meta_author", "Author", "Autor", "Autor"},
        {"meta_subject", "Subject", "Assunto", "Asunto"},
        {"meta_keywords", "Keywords", "Palavras-chave", "Palabras clave"},
        {"header_footer", "Header & footer", "Cabeçalho e rodapé", "Encabezado y pie"},
        {"header", "Header", "Cabeçalho", "Encabezado"},
        {"footer", "Footer", "Rodapé", "Pie de página"},
        {"footer_default", "Page {page} of {total}", "Página {page} de {total}", "Página {page} de {total}"},
        {"header_footer_msg", "{page} and {total} are replaced by the page number and page count.", "{page} e {total} são substituídos pelo número da página e pelo total.", "{page} y {total} se sustituyen por el número de página y el total."},
        {"bates", "Bates numbering", "Numeração Bates", "Numeración Bates"},
        {"bates_prefix", "Prefix", "Prefixo", "Prefijo"},
        {"bates_start", "Start number", "Número inicial", "Número inicial"},
        {"bates_digits", "Digits", "Dígitos", "Dígitos"},
        {"flatten", "Flatten", "Achatar", "Aplanar"},
        {"flatten_msg", "Annotations and form fields become part of the page and can no longer be edited.", "As anotações e os campos de formulário passam a fazer parte da página e deixam de poder ser editados.", "Las anotaciones y los campos de formulario pasan a formar parte de la página y ya no se pueden editar."},
        {"flatten_done", "Flattened: %d item(s)", "Achatado: %d elemento(s)", "Aplanado: %d elemento(s)"},
        {"optimize", "Optimize", "Otimizar", "Optimizar"},
        {"optimize_done", "%d stream(s) compressed, %d object(s) removed", "%d fluxo(s) comprimido(s), %d objeto(s) removido(s)", "%d flujo(s) comprimido(s), %d objeto(s) eliminado(s)"},
        {"sign", "Sign digitally", "Assinar digitalmente", "Firmar digitalmente"},
        {"sign_name", "Signer name", "Nome do signatário", "Nombre del firmante"},
        {"sign_reason", "Reason", "Motivo", "Motivo"},
        {"sign_location", "Location", "Local", "Ubicación"},
        {"sign_msg", "Signs with your certificate (.p12 / .pfx) and saves a PAdES copy. Without a certificate a self-signed test certificate is used, which other readers show as untrusted.",
            "Assina com o seu certificado (.p12 / .pfx) e guarda uma cópia PAdES. Sem certificado é usado um certificado de teste autoassinado, que outros leitores mostram como não fidedigno.",
            "Firma con su certificado (.p12 / .pfx) y guarda una copia PAdES. Sin certificado se usa uno de prueba autofirmado, que otros lectores muestran como no fiable."},
        {"sign_cert_none", "Certificate: self-signed (test)", "Certificado: autoassinado (teste)", "Certificado: autofirmado (prueba)"},
        {"sign_cert_pick", "Choose certificate…", "Escolher certificado…", "Elegir certificado…"},
        {"sign_password", "Certificate password", "Palavra-passe do certificado", "Contraseña del certificado"},
        {"sign_bad_password", "Incorrect password", "Palavra-passe incorreta", "Contraseña incorrecta"},
        {"sign_bad_cert", "This file is not a valid certificate", "Este ficheiro não é um certificado válido", "Este archivo no es un certificado válido"},
        {"sign_visible", "Visible signature (uses your handwritten signature)", "Assinatura visível (usa a sua assinatura manuscrita)", "Firma visible (usa su firma manuscrita)"},
        {"sign_tsa", "Add trusted timestamp (TSA)", "Adicionar carimbo temporal (TSA)", "Añadir sello de tiempo (TSA)"},
        {"sign_tsa_url", "Timestamp server (http://)", "Servidor de carimbo temporal (http://)", "Servidor de sello de tiempo (http://)"},
        {"sign_ltv", "Long-term validation (embed OCSP/CRL)", "Validação a longo prazo (incluir OCSP/CRL)", "Validación a largo plazo (incluir OCSP/CRL)"},
        {"sign_working", "Signing…", "A assinar…", "Firmando…"},
        {"sign_done", "Signed as %s", "Assinado como %s", "Firmado como %s"},
        {"sign_ap_text", "Digitally signed by {name}\nDate: {date}\nReason: {reason}\nLocation: {location}",
            "Assinado digitalmente por {name}\nData: {date}\nMotivo: {reason}\nLocal: {location}",
            "Firmado digitalmente por {name}\nFecha: {date}\nMotivo: {reason}\nUbicación: {location}"},
        {"sig_time", "Signed", "Assinado", "Firmado"},
        {"sig_tsa", "Timestamp", "Carimbo temporal", "Sello de tiempo"},
        {"sig_tsa_ok", "valid", "válido", "válido"},
        {"sig_tsa_bad", "invalid", "inválido", "no válido"},
        {"sig_chain", "%d certificate(s)", "%d certificado(s)", "%d certificado(s)"},
        {"sig_chain_ok", "chain verified", "cadeia verificada", "cadena verificada"},
        {"sig_chain_bad", "chain not verified", "cadeia não verificada", "cadena no verificada"},
        {"sig_self_signed", "self-signed", "autoassinado", "autofirmado"},
        {"sig_revocation", "Revocation", "Revogação", "Revocación"},
        {"rev_good", "not revoked", "não revogado", "no revocado"},
        {"rev_revoked", "REVOKED", "REVOGADO", "REVOCADO"},
        {"rev_unknown", "unknown", "desconhecida", "desconocida"},
        {"rev_not_checked", "not checked", "não verificada", "no comprobada"},
        {"sig_partial", "The document was extended after this signature.", "O documento foi acrescentado depois desta assinatura.", "El documento se amplió después de esta firma."},
        {"sig_add_ltv", "Add long-term validation (LTV)", "Adicionar validação a longo prazo (LTV)", "Añadir validación a largo plazo (LTV)"},
        {"sign_save", "Sign and save", "Assinar e guardar", "Firmar y guardar"},
        {"signatures", "Signatures", "Assinaturas", "Firmas"},
        {"signatures_none", "This file has no digital signatures", "Este ficheiro não tem assinaturas digitais", "Este archivo no tiene firmas digitales"},
        {"sig_valid", "Valid signature", "Assinatura válida", "Firma válida"},
        {"sig_invalid", "Invalid signature: the document was changed after signing", "Assinatura inválida: o documento foi alterado depois de assinado", "Firma no válida: el documento cambió tras la firma"},
        {"sig_level", "Level", "Nível", "Nivel"},
        {"sig_saved_hint", "Signatures are checked on the file as it was opened.", "As assinaturas são verificadas no ficheiro tal como foi aberto.", "Las firmas se comprueban en el archivo tal como se abrió."},
        {"export_xfdf", "Export annotations (XFDF)", "Exportar anotações (XFDF)", "Exportar anotaciones (XFDF)"},
        {"fill_fields", "Fill fields", "Preencher campos", "Rellenar campos"},
        {"calculated", "calculated", "calculado", "calculado"},
        {"no_fields", "This document has no form fields.", "Este documento não tem campos de formulário.", "Este documento no tiene campos de formulario."},
        {"export_fdf", "Export form data (FDF)", "Exportar dados do formulário (FDF)", "Exportar datos del formulario (FDF)"},
        {"export_form_xfdf", "Export form data (XFDF)", "Exportar dados do formulário (XFDF)", "Exportar datos del formulario (XFDF)"},
        {"import_form", "Import form data (FDF, XFDF, JSON)", "Importar dados do formulário (FDF, XFDF, JSON)", "Importar datos del formulario (FDF, XFDF, JSON)"},
        {"form_imported", "{n} fields imported", "{n} campos importados", "{n} campos importados"},
        {"sig_add_title", "Add signature", "Adicionar assinatura", "Añadir firma"},
        {"sig_tab_draw", "Draw", "Desenhar", "Dibujar"},
        {"sig_tab_image", "Image", "Imagem", "Imagen"},
        {"sig_tab_type", "Type", "Escrever", "Escribir"},
        {"sig_type_hint", "Type your name", "Escreva o seu nome", "Escribe tu nombre"},
        {"sig_choose_image", "Choose image", "Escolher imagem", "Elegir imagen"},
        {"sig_drop_paper", "Remove white background", "Remover fundo branco", "Quitar fondo blanco"},
        {"sig_field_added", "Signature added to the field", "Assinatura adicionada ao campo", "Firma añadida al campo"},
        {"field_other", "Other…", "Outro…", "Otro…"},
    };

    // ── Lifecycle ──────────────────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ui = loadConfig();
        applyLook();
        super.onCreate(savedInstanceState);
        current = new java.lang.ref.WeakReference<>(this);
        PdfPageTouchView.night = ui.nightMode != null ? ui.nightMode : getSharedPreferences("nexpdf", MODE_PRIVATE).getBoolean("night", false);
        loadStrings();
        setupWindow();
        initStyles();
        // License bound to this app's package name (assets/nexpdf_license.xml).
        int lic = com.nexdevit.nexpdf.NexPdfLicense.initialize(this);
        if (lic < 0) {
            String why = NexPdfJni.lastError();
            toast(t("license_missing") + (why.isEmpty() ? "" : " (" + why + ")"));
        }
        stateId = savedInstanceState != null ? savedInstanceState.getString(STATE_ID) : null;
        if (stateId == null) stateId = java.util.UUID.randomUUID().toString();
        pruneCache();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_CANVAS);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));

        topHost = new LinearLayout(this);
        topHost.setOrientation(LinearLayout.VERTICAL);
        topHost.setBackgroundColor(C_BAR);
        topHost.setElevation(dp(2));
        buildTopBar();
        buildSearchBar();
        topHost.addView(topBar, new LinearLayout.LayoutParams(-1, dp(56)));
        topHost.addView(searchBar, new LinearLayout.LayoutParams(-1, dp(56)));
        column.addView(topHost, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);
        pageScroll = new ZoomScrollView(this);
        pagesColumn = new LinearLayout(this);
        pagesColumn.setOrientation(LinearLayout.VERTICAL);
        pagesColumn.setPadding(dp(10), dp(10), dp(10), dp(72));
        pageScroll.addView(pagesColumn, new FrameLayout.LayoutParams(-1, -2));
        // Pinch to zoom (1×–5×); pages are rendered again at the new size when the pinch ends.
        pageScroll.setListener(new ZoomScrollView.Listener() {
            @Override public void onViewportChanged() { onPagesScrolled(); }
            @Override public void onZoomCommitted(float zoom) { refreshAllPages(); }
            @Override public void onSingleTap() {
                // A tap on a form field (or one that ended field editing) is not a chrome toggle.
                if (VIEWER.equals(mode) && !fieldGesture) toggleChrome();
            }
        });
        content.addView(pageScroll, new FrameLayout.LayoutParams(-1, -1));

        pageIndicator = new TextView(this);
        pageIndicator.setTextColor(Color.WHITE);
        pageIndicator.setTextSize(12.5f);
        pageIndicator.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pageIndicator.setPadding(dp(12), dp(5), dp(12), dp(5));
        pageIndicator.setBackground(round(0xB3202328, dp(14)));
        FrameLayout.LayoutParams pip = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        pip.bottomMargin = dp(16);
        content.addView(pageIndicator, pip);
        pageIndicator.setOnClickListener(v -> openGoToPage());
        loadingView = new android.widget.ProgressBar(this);
        loadingView.setIndeterminate(true);
        loadingView.setVisibility(View.GONE);
        content.addView(loadingView, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        column.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        bottomHost = new LinearLayout(this);
        bottomHost.setOrientation(LinearLayout.VERTICAL);
        bottomHost.setBackgroundColor(C_BAR);
        bottomHost.setElevation(dp(8));
        bottomHost.addView(buildBottomToolbar(), new LinearLayout.LayoutParams(-1, dp(56)));
        column.addView(bottomHost, new LinearLayout.LayoutParams(-1, -2));

        gridOverlay = new FrameLayout(this);
        gridOverlay.setVisibility(View.GONE);
        gridOverlay.setBackgroundColor(C_CANVAS);
        gridOverlay.setClickable(true);
        root.addView(gridOverlay, new FrameLayout.LayoutParams(-1, -1));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            insetTop = insets.getSystemWindowInsetTop();
            insetBottom = insets.getSystemWindowInsetBottom();
            topHost.setPadding(0, insetTop, 0, 0);
            bottomHost.setPadding(0, 0, 0, insetBottom);
            gridOverlay.setPadding(0, insetTop, 0, insetBottom);
            ((FrameLayout.LayoutParams) pageIndicator.getLayoutParams()).bottomMargin =
                dp(16) + (bottomHost.getVisibility() == View.VISIBLE ? 0 : insetBottom);
            pageIndicator.requestLayout();
            return insets.consumeSystemWindowInsets();
        });

        setContentView(root);
        setMode(initialMode());

        if (savedInstanceState != null) {
            restorePage = savedInstanceState.getInt(STATE_PAGE, -1);
            restoreMode = savedInstanceState.getString(STATE_MODE);
        }
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_HAS_FILE) && stateFile().isFile()) {
            // Recreated (process death, a configuration change the reader does not handle): the
            // edited document comes back from the copy written in onSaveInstanceState.
            String name = savedInstanceState.getString(STATE_NAME, docName);
            boolean modified = savedInstanceState.getBoolean(STATE_MODIFIED);
            File f = stateFile();
            openAsync(() -> {
                byte[] raw = readFile(f);
                return raw == null ? Opened.failed("open_failed") : openRaw(raw, name, false);
            }, false, modified);
        } else if (!openFromIntent(getIntent(), true)) {
            openSample();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openFromIntent(intent, false);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_ID, stateId);
        out.putString(STATE_NAME, docName);
        out.putInt(STATE_PAGE, currentPage);
        out.putString(STATE_MODE, mode);
        out.putBoolean(STATE_MODIFIED, docModified);
        // An unchanged document is opened again from the launching intent (or is the sample).
        if (doc == 0L || (!docModified && docFromLaunch)) return;
        File f = stateFile();
        if (stateWrittenVersion != docVersion || !f.isFile()) {
            byte[] bytes = currentBytes();
            if (bytes == null || !writeFile(f, bytes)) return;
            stateWrittenVersion = docVersion;
        }
        out.putBoolean(STATE_HAS_FILE, true);
    }

    /** With {@link #EXTRA_RETURN_DOCUMENT}, hands the (edited) document back to the caller. */
    @Override
    public void finish() {
        Intent in = getIntent();
        if (in != null && in.getBooleanExtra(EXTRA_RETURN_DOCUMENT, false) && !resultDelivered) {
            resultDelivered = true;
            Intent data = new Intent();
            data.putExtra(RESULT_NAME, docName);
            boolean modified = docModified && doc != 0L;
            if (modified) {
                byte[] bytes = currentBytes();
                File dir = new File(getCacheDir(), "nexpdf-results");
                File f = new File(dir, baseName().replaceAll("[^A-Za-z0-9._ -]", "_") + "-" + System.currentTimeMillis() + ".pdf");
                if (bytes != null && writeFile(f, bytes)) data.putExtra(RESULT_PATH, f.getAbsolutePath());
                else modified = false;
            }
            data.putExtra(RESULT_MODIFIED, modified);
            setResult(RESULT_OK, data);
        }
        super.finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) {
            emit("closed", "filename", docName);
            File state = stateFile();
            ioExec.execute(state::delete);
        }
        if (current != null && current.get() == this) current = null;
        openTicket++;
        if (doc != 0L) { NexPdfJni.free(doc); doc = 0L; }
        renderGen++;
        renderExec.execute(() -> { if (renderDoc != 0L) { NexPdfJni.free(renderDoc); renderDoc = 0L; } });
        renderExec.shutdown();
        worker.shutdown();
        clearHistory(undoStack);
        clearHistory(redoStack);
        File undoDir = undoDir();
        ioExec.execute(() -> deleteTree(undoDir));
        ioExec.shutdown();
    }

    // ── Background work, saved state and cache files ───────────────────────
    private static final String STATE_ID = "nexpdf.state.id", STATE_NAME = "nexpdf.state.name", STATE_PAGE = "nexpdf.state.page",
        STATE_MODE = "nexpdf.state.mode", STATE_MODIFIED = "nexpdf.state.modified", STATE_HAS_FILE = "nexpdf.state.file";
    /** Names this reader's saved-state copy and undo directory; kept across recreation. */
    private String stateId;
    private int stateWrittenVersion = -1;
    private boolean resultDelivered;
    /** Page and mode to show once a restored document is open (-1 / null: none). */
    private int restorePage = -1;
    private String restoreMode;
    private android.widget.ProgressBar loadingView;
    /** Bumps on every open, so a slower earlier open cannot replace a later one. */
    private int openTicket = 0;

    /** Opening, conversion, OCR, signing, reflow: never on the main thread, never on the main thread's document. */
    private final java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread th = new Thread(r, "nexpdf-work");
        th.setPriority(Thread.NORM_PRIORITY - 1);
        return th;
    });
    /** Undo snapshots and cache housekeeping (file writes off the main thread, in order). */
    private final java.util.concurrent.ExecutorService ioExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "nexpdf-io"));

    private File stateFile() { return new File(new File(getCacheDir(), "nexpdf-state"), stateId + ".pdf"); }

    private File undoDir() { return new File(new File(getCacheDir(), "nexpdf-undo"), stateId); }

    private static boolean writeFile(File f, byte[] bytes) {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File tmp = new File(f.getPath() + ".tmp");
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(tmp)) {
            os.write(bytes);
            os.getFD().sync();
        } catch (java.io.IOException e) {
            tmp.delete();
            return false;
        }
        return tmp.renameTo(f) || (f.delete() && tmp.renameTo(f));
    }

    private static byte[] readFile(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            return readAll(in);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    /** Removes saved-state copies and undo snapshots left behind by readers that were killed (older than two days). */
    private void pruneCache() {
        File cache = getCacheDir();
        ioExec.execute(() -> {
            long cutoff = System.currentTimeMillis() - 2L * 24 * 3600 * 1000;
            for (String sub : new String[] {"nexpdf-state", "nexpdf-undo"}) {
                File[] kids = new File(cache, sub).listFiles();
                if (kids == null) continue;
                for (File k : kids) if (k.lastModified() < cutoff) deleteTree(k);
            }
        });
    }

    private void showLoading(boolean on) {
        if (loadingView != null) loadingView.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** The result of opening a file off the main thread; the handle is owned by whoever receives it. */
    private static final class Opened {
        long handle;
        byte[] raw;
        String name;
        String password;
        String error;
        boolean needsPassword, converted;

        static Opened failed(String errorKey) { Opened o = new Opened(); o.error = errorKey; return o; }

        void release() { if (handle != 0L) { NexPdfJni.free(handle); handle = 0L; } }
    }

    /**
     * Opens or converts {@code raw} (worker thread). Word / Excel / PowerPoint files, EPUB /
     * FictionBook / XPS books, CBZ comics and pictures become PDFs.
     */
    private static Opened openRaw(byte[] raw, String name, boolean convert) {
        Opened o = new Opened();
        o.raw = raw;
        o.name = name;
        int dot = name.lastIndexOf('.');
        String pdfName = (dot > 0 ? name.substring(0, dot) : name) + ".pdf";
        boolean book = convert && com.nexdevit.nexpdf.ZipKind.isBook(raw);
        if (book || (convert && com.nexdevit.nexpdf.ZipKind.isZip(raw))) {
            long h = book ? NexPdfJni.openEbook(raw) : NexPdfJni.openOffice(raw);
            if (h == 0L) return Opened.failed(book ? "ebook_failed" : "office_failed");
            o.handle = h;
            o.raw = NexPdfJni.saveBytes(h);
            o.name = pdfName;
            o.converted = true;
            return o;
        }
        long h = NexPdfJni.openBytes(raw);
        if (h == 0L) {
            if ("password required".equals(NexPdfJni.lastError())) { o.needsPassword = true; return o; }
            return Opened.failed("open_failed");
        }
        o.handle = h;
        if (convert && isPicture(raw)) {
            // JPEG / PNG / TIFF: the core made a PDF with one page per picture.
            o.raw = NexPdfJni.saveBytes(h);
            o.name = pdfName;
        }
        return o;
    }

    /** Runs {@code open} on the worker and adopts its document on the main thread. */
    private void openAsync(java.util.concurrent.Callable<Opened> open, boolean fromLaunch, boolean modified) {
        int ticket = ++openTicket;
        showLoading(true);
        worker.execute(() -> {
            Opened o;
            try { o = open.call(); } catch (Throwable t) { o = Opened.failed("open_failed"); }
            Opened res = o;
            runOnUiThread(() -> {
                if (isDestroyed() || ticket != openTicket) { res.release(); return; }
                showLoading(false);
                finishOpen(res, fromLaunch, modified);
            });
        });
    }

    private void finishOpen(Opened o, boolean fromLaunch, boolean modified) {
        if (o.needsPassword) {
            if (doc == 0L) openSample();
            askPassword(o.raw, o.name, false, fromLaunch, modified);
            return;
        }
        if (o.handle == 0L) {
            toast(t(o.error != null ? o.error : "open_failed"));
            if (doc == 0L) openSample();
            return;
        }
        adoptDocument(o.handle, o.raw, o.name, o.password);
        docFromLaunch = fromLaunch;
        docModified = modified;
        if (restoreMode != null) { setMode(restoreMode); restoreMode = null; }
        if (restorePage >= 0) { currentPage = restorePage; restorePage = -1; }
        buildPages();
        emitDoc("documentLoaded");
        if (o.converted) toast(t("office_converted"));
    }

    /** The bundled sample: generated from HTML, or the packaged PDF when HTML conversion is not licensed. */
    private void openSample() {
        long h = NexPdfJni.fromHtml(sampleHtml());
        byte[] raw = null;
        if (h != 0L) NexPdfJni.addBlankPage(h);
        else {
            try (InputStream in = getAssets().open("sample.pdf")) { raw = readAll(in); } catch (java.io.IOException ignored) { }
            h = raw != null ? NexPdfJni.openBytes(raw) : 0L;
        }
        adoptDocument(h, raw, "NexPDF.pdf", null);
        docFromLaunch = true;
        if (restoreMode != null) { setMode(restoreMode); restoreMode = null; }
        if (restorePage >= 0) { currentPage = restorePage; restorePage = -1; }
        buildPages();
        emitDoc("documentLoaded");
    }

    /** The document's bytes at the current version (serialized at most once per version); null on failure. */
    private byte[] currentBytes() {
        if (savedBytes == null || savedVersion != docVersion) {
            byte[] b = doc != 0L ? NexPdfJni.saveBytes(doc) : null;
            if (b == null || b.length == 0) return null;
            savedBytes = b;
            savedVersion = docVersion;
        }
        return savedBytes;
    }

    /** Opens a copy of the document from its bytes, with its password when it has one (any thread). */
    private static long reopen(byte[] bytes, String password) {
        if (bytes == null) return 0L;
        long h = NexPdfJni.openBytes(bytes);
        if (h == 0L && password != null) h = NexPdfJni.openBytesWithPassword(bytes, password);
        return h;
    }

    /**
     * Runs {@code work} on the worker with a private copy of the document (freed afterwards) and
     * passes its result to {@code done} on the main thread, unless the reader is gone. The main
     * thread's document is never touched off the main thread, so it can be freed or replaced at any time.
     */
    private <T> void onCopy(java.util.function.LongFunction<T> work, java.util.function.Consumer<T> done) {
        byte[] bytes = currentBytes();
        String pw = docPassword;
        worker.execute(() -> {
            long copy = reopen(bytes, pw);
            T r = null;
            try { if (copy != 0L) r = work.apply(copy); }
            catch (RuntimeException ignored) { }
            finally { if (copy != 0L) NexPdfJni.free(copy); }
            T res = r;
            runOnUiThread(() -> { if (!isDestroyed()) done.accept(res); });
        });
    }

    // ── Undo snapshots (kept on disk, not in memory) ───────────────────────
    private static final int UNDO_MAX_STEPS = 25;
    /** Snapshot bytes kept for undo and redo together; the newest step is always kept. */
    private static final long UNDO_MAX_BYTES = 192L * 1024 * 1024;

    /** One document state for undo / redo: written to the cache directory off the main thread. */
    private final class Snapshot {
        private volatile byte[] mem;
        private final File file;
        final long size;
        private volatile boolean dropped;

        Snapshot(byte[] bytes) {
            mem = bytes;
            size = bytes.length;
            file = new File(undoDir(), java.util.UUID.randomUUID().toString() + ".pdf");
            ioExec.execute(() -> {
                if (dropped) return;
                if (writeFile(file, bytes)) mem = null; // the main thread's savedBytes may still hold the array
                if (dropped) file.delete();
            });
        }

        byte[] read() {
            byte[] m = mem;
            return m != null ? m : readFile(file);
        }

        void drop() {
            dropped = true;
            mem = null;
            try { ioExec.execute(file::delete); } catch (java.util.concurrent.RejectedExecutionException e) { file.delete(); }
        }
    }

    private void pushUndo(byte[] before) {
        if (before == null) return;
        undoStack.push(new Snapshot(before));
        clearHistory(redoStack);
        trimHistory();
    }

    private void trimHistory() {
        long total = 0;
        for (Snapshot s : undoStack) total += s.size;
        for (Snapshot s : redoStack) total += s.size;
        while (undoStack.size() > 1 && (undoStack.size() > UNDO_MAX_STEPS || total > UNDO_MAX_BYTES)) {
            Snapshot s = undoStack.removeLast();
            total -= s.size;
            s.drop();
        }
    }

    private void clearHistory(ArrayDeque<Snapshot> stack) {
        for (Snapshot s : stack) s.drop();
        stack.clear();
    }

    /** The document changed: new version, rendered again, reported as modified. */
    private void documentEdited() {
        docModified = true;
        markDocChanged();
    }

    @Override
    public void onBackPressed() {
        if (gridOverlay.getVisibility() == View.VISIBLE) { closeGrid(); return; }
        if (searchBar.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        if (!mode.equals(initialMode()) && ui.modeAllowed(VIEWER)) { setMode(VIEWER); return; }
        super.onBackPressed();
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (Build.VERSION.SDK_INT >= 23 && !dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26 && !dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(flags);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void initStyles() {
        for (String tool : ANNOT_TOOLS) {
            if ("Select".equals(tool)) continue;
            String c = "#E5484D";
            float op = 1f, width = 2f;
            switch (tool) {
                case "Highlight": c = "#F8C45A"; op = 0.5f; break;
                case "Underline": c = "#5B6CF0"; break;
                case "StrikeOut": c = "#E5372B"; break;
                case "Squiggly": c = "#2FB344"; break;
                case "InkHL": c = "#F8C45A"; op = 0.4f; width = 10f; break;
                case "Ink": c = "#2557D6"; width = 2.5f; break;
                case "Note": c = "#E5372B"; break;
                case "FreeText": case "Callout": c = "#1F2328"; break;
                case "Stamp": c = "#30A46C"; break;
                case "Signature": c = "#1D1B18"; break;
                default: break;
            }
            int argb = Color.parseColor(c);
            if (ui.defaultColor != null) argb = ui.defaultColor | 0xFF000000;
            if (ui.defaultOpacity != null) op = ("Highlight".equals(tool) || "InkHL".equals(tool)) ? Math.min(op, ui.defaultOpacity) : ui.defaultOpacity;
            // Then the integrator's preset, then what the user last picked.
            NexPdfUIConfig.Preset p = ui.presets.get(NexPdfUIConfig.annotationId(tool));
            if (p != null) {
                if (p.color != null) argb = p.color;
                if (p.opacity != null) op = p.opacity;
                if (p.width != null) width = p.width;
            }
            if (ui.rememberStyles) {
                android.content.SharedPreferences sp = getSharedPreferences("nexpdf_styles", MODE_PRIVATE);
                if (sp.contains(tool + ".color")) {
                    argb = sp.getInt(tool + ".color", argb);
                    op = sp.getFloat(tool + ".opacity", op);
                    width = sp.getFloat(tool + ".width", width);
                }
            }
            styles.put(tool, new float[]{argb, op, width});
        }
    }

    /** Saves the style the user picked for {@code tool} (see annotationsConfig.rememberStyles). */
    private void rememberStyle(String tool) {
        float[] st = styles.get(tool);
        if (!ui.rememberStyles || st == null) return;
        getSharedPreferences("nexpdf_styles", MODE_PRIVATE).edit()
            .putInt(tool + ".color", (int) st[0]).putFloat(tool + ".opacity", st[1]).putFloat(tool + ".width", st[2]).apply();
    }

    // ── Top bar ────────────────────────────────────────────────────────────
    private void buildTopBar() {
        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), 0, dp(4), 0);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(8), dp(4), dp(8), dp(4));
        titleBox.setBackground(ripple(false));
        boolean switcher = !ui.hidden("modeSwitcher") && allowedModes().size() > 1;
        if (switcher) titleBox.setOnClickListener(v -> openModeSheet());

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleView = new TextView(this);
        titleView.setTextColor(C_TEXT);
        titleView.setTextSize(17f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setSingleLine(true);
        titleRow.addView(titleView);
        ImageView chev = new ImageView(this);
        chev.setImageDrawable(new Icon("chevdown", C_TEXT2));
        if (switcher) titleRow.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));
        titleBox.addView(titleRow);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(C_TEXT2);
        subtitleView.setTextSize(12f);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        titleBox.addView(subtitleView);

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        topBar.addView(titleBox, tlp);
        // Keep the tap target to the text width, not the whole row.
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        if (!ui.hidden("pages")) topBar.addView(iconButton("thumbs", t("thumbnails"), v -> openGrid(false)));
        if (!ui.hidden("search")) topBar.addView(iconButton("search", t("search"), v -> openSearch()));
        for (NexPdfUIConfig.CustomItem item : ui.customItems("top", null)) {
            ImageView b = iconButton(NexPdfUIConfig.icon(item.icon), item.title, v -> customTapped(item.id));
            b.setTag("custom." + item.id);
            topBar.addView(b);
        }
        if (!ui.hidden("more")) topBar.addView(iconButton("more", t("more"), v -> openMoreSheet()));
    }

    private void updateTitle() {
        titleView.setText(t(mode));
        subtitleView.setText(docName);
    }

    // ── Search bar (replaces the top bar while open) ───────────────────────
    private void buildSearchBar() {
        searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(dp(4), 0, dp(4), 0);
        searchBar.setVisibility(View.GONE);
        searchBar.addView(iconButton("back", t("cancel"), v -> closeSearch()));

        searchInput = new EditText(this);
        searchInput.setHint(t("search_hint"));
        searchInput.setSingleLine(true);
        searchInput.setTextSize(16f);
        searchInput.setTextColor(C_TEXT);
        searchInput.setHintTextColor(C_TEXT2);
        searchInput.setBackground(null);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                runSearch();
                hideKeyboard();
                return true;
            }
            return false;
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, -2, 1f));

        searchCounter = new TextView(this);
        searchCounter.setTextColor(C_TEXT2);
        searchCounter.setTextSize(13f);
        searchCounter.setPadding(dp(6), 0, dp(4), 0);
        searchBar.addView(searchCounter);
        searchBar.addView(iconButton("up", "↑", v -> stepSearch(-1)));
        searchBar.addView(iconButton("down", "↓", v -> stepSearch(1)));
    }

    private void openSearch() {
        topBar.setVisibility(View.GONE);
        searchBar.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void closeSearch() {
        hideKeyboard();
        searchBar.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        hitsByPage.clear();
        hitOrder.clear();
        hitIdx = -1;
        searchCounter.setText("");
        applyOverlays();
    }

    private void runSearch() {
        String q = searchInput.getText().toString().trim();
        hitsByPage.clear();
        hitOrder.clear();
        hitIdx = -1;
        if (!q.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(NexPdfJni.searchJson(doc, q));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    int page = o.getInt("page");
                    List<PdfPageTouchView.PdfBox> list = hitsByPage.get(page);
                    if (list == null) { list = new ArrayList<>(); hitsByPage.put(page, list); }
                    hitOrder.add(new int[]{page, list.size()});
                    list.add(new PdfPageTouchView.PdfBox((float) o.getDouble("llx"), (float) o.getDouble("lly"),
                        (float) o.getDouble("urx"), (float) o.getDouble("ury"), o.optString("context", ""), 12f));
                }
            } catch (Exception ex) {
                toast(t("action_failed"));
            }
        }
        if (hitOrder.isEmpty()) {
            searchCounter.setText(q.isEmpty() ? "" : "0/0");
            applyOverlays();
        } else {
            hitIdx = 0;
            focusHit();
        }
    }

    private void stepSearch(int delta) {
        if (hitOrder.isEmpty()) return;
        hitIdx = (hitIdx + delta + hitOrder.size()) % hitOrder.size();
        focusHit();
    }

    private void focusHit() {
        searchCounter.setText((hitIdx + 1) + "/" + hitOrder.size());
        applyOverlays();
        int[] h = hitOrder.get(hitIdx);
        PdfPageTouchView v = pageViews.get(h[0]);
        PdfPageTouchView.PdfBox box = hitsByPage.get(h[0]).get(h[1]);
        PageView pv = PageView.of(doc, h[0]);
        int yInPage = (int) pv.rectToView(v.getWidth() / pv.width, box.llx, box.lly, box.urx, box.ury)[1];
        pageScroll.smoothScrollTo(pageScroll.getScrollX(), Math.max(0, pageTop(h[0]) + yInPage - pageScroll.getHeight() / 3));
    }

    // ── Bottom toolbar ─────────────────────────────────────────────────────
    private View buildBottomToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        toolStrip = new LinearLayout(this);
        toolStrip.setGravity(Gravity.CENTER_VERTICAL);
        toolStrip.setPadding(dp(6), 0, dp(6), 0);
        hs.addView(toolStrip);
        bar.addView(hs, new LinearLayout.LayoutParams(0, -1, 1f));

        View div = new View(this);
        div.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(1), dp(24));
        dlp.setMargins(dp(4), 0, dp(4), 0);
        bar.addView(div, dlp);

        fixedTools = new LinearLayout(this);
        fixedTools.setGravity(Gravity.CENTER_VERTICAL);
        fixedTools.setPadding(0, 0, dp(6), 0);
        styleBtn = iconButton("tune", t("style"), v -> openStyleSheet());
        undoBtn = iconButton("undo", t("undo"), v -> undo());
        redoBtn = iconButton("redo", t("redo"), v -> redo());
        fixedTools.addView(styleBtn);
        if (!ui.hidden("undo")) fixedTools.addView(undoBtn);
        if (!ui.hidden("redo")) fixedTools.addView(redoBtn);
        bar.addView(fixedTools);
        return bar;
    }

    private void rebuildTools() {
        toolStrip.removeAllViews();
        switch (mode) {
            case ANNOT:
                for (String tool : ui.orderedAnnotationTools(ANNOT_TOOLS)) {
                    ImageView b = toolButton(annotIcon(tool), t(tool), tool.equals(annotTool), v -> {
                        if ("Signature".equals(tool) && !tool.equals(annotTool)) { openSignatureSheet(); return; }
                        annotTool = tool.equals(annotTool) || "Select".equals(tool) ? "Select" : tool;
                        clearAnnotSelection();
                        onToolChanged("Select".equals(annotTool) ? t("hint_select") : t("hint_annot"));
                    });
                    if (tool.equals(annotTool)) ((Icon) b.getDrawable()).setColor(C_ACCENT);
                    toolStrip.addView(b);
                }
                break;
            case FORMS:
                if (!ui.hidden("menu.formsData")) toolStrip.addView(toolButton("edittext", t("fill_fields"), false, v -> openFillFields()));
                for (String f : ui.orderedFormTools(FORM_TOOLS)) {
                    toolStrip.addView(toolButton("f_" + f, t(f), f.equals(formTool), v -> {
                        formTool = f.equals(formTool) ? null : f;
                        onToolChanged(t("hint_form"));
                    }));
                }
                break;
            case CONTENT:
                toolStrip.addView(toolButton("edittext", t("edit_text"), "edit".equals(contentTool), v -> {
                    contentTool = "edit".equals(contentTool) ? null : "edit";
                    onToolChanged(t("hint_content"));
                }));
                toolStrip.addView(toolButton("addtext", t("add_text"), "add".equals(contentTool), v -> {
                    contentTool = "add".equals(contentTool) ? null : "add";
                    onToolChanged(t("hint_form"));
                }));
                break;
            case REDACT:
                toolStrip.addView(toolButton("redact", t("mark_redact"), redactArmed, v -> {
                    redactArmed = !redactArmed;
                    onToolChanged(t("hint_redact"));
                }));
                View gap = new View(this);
                toolStrip.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
                toolStrip.addView(toolButton("fillblack", t("fill_black"), !redactWhite, v -> { redactWhite = false; rebuildTools(); }));
                toolStrip.addView(toolButton("fillwhite", t("fill_white"), redactWhite, v -> { redactWhite = true; rebuildTools(); }));
                View gap2 = new View(this);
                toolStrip.addView(gap2, new LinearLayout.LayoutParams(dp(12), 1));
                toolStrip.addView(toolButton("search", t("find_redact"), false, v -> openFindRedact()));
                break;
            default:
                break;
        }
        List<NexPdfUIConfig.CustomItem> custom = ui.customItems("toolbar", mode);
        if (!custom.isEmpty() && toolStrip.getChildCount() > 0) toolStrip.addView(new View(this), new LinearLayout.LayoutParams(dp(12), 1));
        for (NexPdfUIConfig.CustomItem item : custom) {
            ImageView b = toolButton(NexPdfUIConfig.icon(item.icon), item.title, false, v -> customTapped(item.id));
            b.setTag("custom." + item.id);
            toolStrip.addView(b);
        }
        boolean styleable = ANNOT.equals(mode) && annotTool != null && !"Select".equals(annotTool);
        styleBtn.setVisibility(ANNOT.equals(mode) ? View.VISIBLE : View.GONE);
        setEnabledLook(styleBtn, styleable);
        updateUndoButtons();
    }

    private void onToolChanged(String hint) {
        rebuildTools();
        syncTouchState();
        boolean active = (annotTool != null && !"Select".equals(annotTool)) || formTool != null || contentTool != null || redactArmed;
        if (active) toast(hint);
        if (CONTENT.equals(mode)) applyOverlays();
    }

    private static String annotIcon(String tool) {
        switch (tool) {
            case "Select": return "select";
            case "Signature": return "sign";
            case "Note": return "note";
            case "Highlight": return "highlight";
            case "Underline": return "underline";
            case "Squiggly": return "squiggly";
            case "StrikeOut": return "strikeout";
            case "Ink": return "ink";
            case "InkHL": return "marker";
            case "Circle": return "circle";
            case "Square": return "square";
            case "Arrow": return "arrow";
            case "Line": return "line";
            case "Polygon": return "polygon";
            case "Cloud": return "cloud";
            case "FreeText": return "freetext";
            case "Callout": return "callout";
            default: return "stamp";
        }
    }

    // ── Modes ──────────────────────────────────────────────────────────────
    private void setMode(String m) {
        if (!ui.modeAllowed(m)) m = initialMode();
        boolean changed = !m.equals(mode);
        mode = m;
        clearAnnotSelection();
        annotTool = ANNOT.equals(m) ? "Select" : null;
        formTool = null;
        contentTool = CONTENT.equals(m) ? "edit" : null;
        redactArmed = false;
        if (chromeHidden) toggleChrome();
        bottomHost.setVisibility(VIEWER.equals(m) && ui.customItems("toolbar", VIEWER).isEmpty() ? View.GONE : View.VISIBLE);
        if (bottomHost.getParent() != null) bottomHost.getRootView().requestApplyInsets();
        updateTitle();
        rebuildTools();
        syncTouchState();
        applyOverlays();
        if (changed) emit("modeChanged", "mode", m);
    }

    private void openModeSheet() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog[] holder = new Dialog[1];
        for (String m : allowedModes()) {
            int i = java.util.Arrays.asList(MODES).indexOf(m);
            boolean sel = m.equals(mode);
            LinearLayout row = sheetRow(MODE_ICONS[i], t(m), sel ? C_ACCENT : C_TEXT, v -> { holder[0].dismiss(); setMode(m); });
            row.addView(radioDot(sel));
            list.addView(row);
        }
        holder[0] = sheet(t("modes"), list);
        holder[0].show();
    }

    private View radioDot(boolean on) {
        View dot = new View(this) {
            final Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float r = getWidth() / 2f;
                pp.setStyle(Paint.Style.STROKE);
                pp.setStrokeWidth(dp(2));
                pp.setColor(on ? C_ACCENT : C_DISABLED);
                c.drawCircle(r, r, r - dp(2), pp);
                if (on) { pp.setStyle(Paint.Style.FILL); c.drawCircle(r, r, r - dp(6), pp); }
            }
        };
        dot.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        return dot;
    }

    /** Viewer tap: hide the bars for reading. The status-bar strip stays so pages never slide under it. */
    private void toggleChrome() {
        chromeHidden = !chromeHidden;
        boolean searching = searchBar.getVisibility() == View.VISIBLE;
        if (!searching) topBar.setVisibility(chromeHidden ? View.GONE : View.VISIBLE);
        if (!VIEWER.equals(mode)) bottomHost.setVisibility(chromeHidden ? View.GONE : View.VISIBLE);
    }

    // ── Pages ──────────────────────────────────────────────────────────────
    private void buildPages() {
        for (FormFieldOverlay layer : fieldLayers) layer.discard();
        pagesColumn.removeAllViews();
        pageViews.clear();
        fieldLayers.clear();
        rendered.clear();
        wantedPages.clear();
        requestedVersion.clear();
        renderGen++;
        int n = doc != 0L ? Math.max(0, NexPdfJni.pageCount(doc)) : 0;
        for (int i = 0; i < n; i++) {
            final int page = i;
            PdfPageTouchView v = new PdfPageTouchView(this);
            v.setPageData(null, PageView.of(doc, i));
            v.setListener(new PdfPageTouchView.TouchListener() {
                @Override public void onInkFinished(String coords) { handleInk(page, coords); }
                @Override public void onBoxAction(float a, float b, float c, float d, boolean tap) { handleBox(page, a, b, c, d, tap); }
                @Override public void onContentBlockTapped(PdfPageTouchView.PdfBox block) {
                    if (block.image) openImageSheet(page, block); else openTextSheet(page, block, true);
                }
                @Override public void onContentBlockMoved(PdfPageTouchView.PdfBox b, float dx, float dy) {
                    if (b.id == null) return;
                    boolean ok = b.image
                        ? mutate(page, () -> NexPdfJni.transformImage(doc, page, b.id, b.llx + dx, b.lly + dy, b.urx + dx, b.ury + dy))
                        : mutate(page, () -> NexPdfJni.editText(doc, page, b.id, String.format(Locale.ROOT, "{\"dx\":%.2f,\"dy\":%.2f}", dx, dy)));
                    if (ok) toast(t("content_moved"));
                }
                @Override public void onLineFinished(float x1, float y1, float x2, float y2) { handleLine(page, x1, y1, x2, y2); }
                @Override public void onAnnotTapped(PdfPageTouchView.AnnotBox a) { onAnnotSelected(page, a); }
                @Override public void onNoteTapped(PdfPageTouchView.AnnotBox a) { openNoteDialog(page, a, null); }
                @Override public void onAnnotMoved(PdfPageTouchView.AnnotBox a, float dx, float dy) {
                    clearAnnotSelection();
                    if (mutate(page, () -> NexPdfJni.moveAnnotation(doc, a.num, a.gen, dx, dy))) toast(t("moved"));
                }
            });
            // The page and, over it, its form fields (edited in place).
            FrameLayout holder = new FrameLayout(this);
            holder.setClipChildren(false);
            holder.addView(v, new FrameLayout.LayoutParams(-1, -2));
            FormFieldOverlay fields = new FormFieldOverlay(this, v, fieldHost);
            fields.setAccent(C_ACCENT);
            holder.addView(fields, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(10);
            pagesColumn.addView(holder, lp);
            pageViews.add(v);
            fieldLayers.add(fields);
            rendered.add(false);
        }
        currentPage = Math.max(0, Math.min(currentPage, n - 1));
        updateIndicator();
        syncTouchState();
        updateTitle();
        pagesColumn.post(() -> {
            scrollToPage(currentPage, false);
            onPagesScrolled();
        });
    }

    private void onPagesScrolled() {
        if (annotMenu != null) clearAnnotSelection();
        int sy = pageScroll.getScrollY();
        int h = pageScroll.getHeight();
        int center = sy + h / 2;
        for (int i = 0; i < pageViews.size(); i++) {
            PdfPageTouchView v = pageViews.get(i);
            int top = pageTop(i), bottom = top + v.getHeight();
            if (top <= center && bottom + dp(10) >= center) currentPage = i;
            if (i == pageViews.size() - 1 && currentPage != lastEmittedPage) {
                lastEmittedPage = currentPage;
                emit("pageChanged", "page", currentPage + 1, "pageCount", pageViews.size());
            }
            boolean near = bottom >= sy - h && top <= sy + 2 * h;
            if (near && !rendered.get(i)) renderPage(i);
            else if (!near && bottom < sy - 3 * h || top > sy + 4 * h) {
                if (rendered.get(i)) { v.clearBitmap(); rendered.set(i, false); wantedPages.remove(i); }
            }
        }
        updateIndicator();
    }

    /*
     * Pages render on a background thread from a private copy of the document (reopened from the
     * saved bytes after each change, with the document's password when it has one), so the main
     * thread never shares the native document with it and scrolling stays smooth. If the copy
     * cannot be opened, pages render synchronously.
     */
    private final java.util.concurrent.ExecutorService renderExec =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread th = new Thread(r, "nexpdf-render");
            th.setPriority(Thread.NORM_PRIORITY - 1);
            return th;
        });
    /** Pages whose render is still wanted (evicted pages are dropped from the queue). */
    private final java.util.Set<Integer> wantedPages = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Main thread: bumps on every document change; {@link #snapshotVersion} is the copy's. */
    private int docVersion = 0, snapshotVersion = -1;
    /** Bumps when the page views are rebuilt, so late results for old views are dropped. */
    private volatile int renderGen = 0;
    private boolean renderCopyFailed = false;
    /** Render thread only. */
    private long renderDoc = 0L;

    /** Main thread: the document version each page's latest render was asked for. */
    private final Map<Integer, Integer> requestedVersion = new HashMap<>();

    private void markDocChanged() { docVersion++; }

    /** Queues a new render copy when the document changed since the last one; false when no copy can be made. */
    private boolean ensureRenderCopy() {
        if (!renderCopyFailed && snapshotVersion != docVersion) {
            byte[] bytes = currentBytes();
            if (bytes == null) renderCopyFailed = true;
            else {
                snapshotVersion = docVersion;
                String pw = docPassword;
                renderExec.execute(() -> {
                    if (renderDoc != 0L) NexPdfJni.free(renderDoc);
                    renderDoc = reopen(bytes, pw);
                });
            }
        }
        return !renderCopyFailed;
    }

    private void renderPage(int i) {
        PdfPageTouchView v = pageViews.get(i);
        PageView pv = PageView.of(doc, i);
        double pw = pv.width, ph = pv.height;
        int widthPx = v.getWidth() > 0 ? v.getWidth() : getResources().getDisplayMetrics().widthPixels - dp(20);
        // Sharp at the current zoom, but at most 3072 px on the long side (memory).
        double dpi = Math.max(48, Math.min(widthPx * 72.0 / pw, 3072 * 72.0 / Math.max(pw, ph)));
        rendered.set(i, true);
        applyOverlay(i);
        ensureRenderCopy();
        if (renderCopyFailed) {
            byte[] png = NexPdfJni.renderPagePng(doc, i, dpi);
            v.setPageData(png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null, pv);
            return;
        }
        final int gen = renderGen, ver = docVersion;
        requestedVersion.put(i, ver);
        wantedPages.add(i);
        renderExec.execute(() -> {
            if (gen != renderGen || !wantedPages.contains(i)) return;
            if (renderDoc == 0L) {
                runOnUiThread(() -> {
                    if (renderCopyFailed || isDestroyed()) return;
                    renderCopyFailed = true;
                    refreshAllPages();
                });
                return;
            }
            byte[] png = NexPdfJni.renderPagePng(renderDoc, i, dpi);
            Bitmap bmp = png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
            runOnUiThread(() -> {
                // Only a newer render of this same page makes this one stale. An edit elsewhere
                // (a later docVersion) re-renders only the pages it touched, so dropping every
                // older result would leave the other pages that were still queued blank (MOB-13).
                Integer want = requestedVersion.get(i);
                if (isDestroyed() || gen != renderGen || want == null || want != ver || i >= pageViews.size() || !rendered.get(i)) return;
                pageViews.get(i).setPageData(bmp, pv);
                applyOverlay(i);
            });
        });
    }

    private void refreshPage(int i) {
        if (i >= 0 && i < pageViews.size()) renderPage(i);
    }

    private void refreshAllPages() {
        for (int i = 0; i < rendered.size(); i++) rendered.set(i, false);
        onPagesScrolled();
    }

    private void applyOverlays() {
        for (int i = 0; i < pageViews.size(); i++) applyOverlay(i);
    }

    private void applyOverlay(int i) {
        PdfPageTouchView v = pageViews.get(i);
        List<PdfPageTouchView.PdfBox> hits = hitsByPage.get(i);
        int active = -1;
        if (hitIdx >= 0 && hitIdx < hitOrder.size() && hitOrder.get(hitIdx)[0] == i) active = hitOrder.get(hitIdx)[1];
        v.setSearchHits(hits != null ? hits : new ArrayList<>(), active);

        List<PdfPageTouchView.PdfBox> blocks = new ArrayList<>();
        if (CONTENT.equals(mode) && "edit".equals(contentTool) && rendered.get(i)) {
            try {
                JSONArray arr = new JSONArray(NexPdfJni.pageContentJson(doc, i));
                for (int k = 0; k < arr.length(); k++) {
                    JSONObject o = arr.getJSONObject(k);
                    JSONArray r = o.getJSONArray("rect");
                    PdfPageTouchView.PdfBox b = new PdfPageTouchView.PdfBox((float) r.getDouble(0), (float) r.getDouble(1),
                        (float) r.getDouble(2), (float) r.getDouble(3), o.optString("text", ""), (float) o.optDouble("size", 12.0));
                    b.id = o.getString("id");
                    b.image = "image".equals(o.optString("kind"));
                    b.color = o.optString("color", "#1F2328");
                    b.family = o.optString("family", "Helvetica");
                    b.bold = o.optBoolean("bold");
                    b.italic = o.optBoolean("italic");
                    blocks.add(b);
                }
            } catch (Exception ignored) { }
        }
        v.setContentBlocks(blocks);

        boolean select = ANNOT.equals(mode) && "Select".equals(annotTool);
        List<PdfPageTouchView.AnnotBox> pageAnnots = select && rendered.get(i) ? loadAnnots(i) : null;
        v.setSelectMode(select, pageAnnots, selectedAnnotPage == i ? selectedAnnot : null);
        List<PdfPageTouchView.AnnotBox> notes = null;
        if (!select && rendered.get(i) && !FORMS.equals(mode) && !REDACT.equals(mode) && !CONTENT.equals(mode)) {
            notes = new ArrayList<>();
            for (PdfPageTouchView.AnnotBox a : loadAnnots(i)) if ("Text".equals(a.kind)) notes.add(a);
        }
        v.setNotes(notes);

        if (i < fieldLayers.size()) fieldLayers.get(i).setFields(fieldsEditable() && rendered.get(i) ? formFields() : null, i);
    }

    // ── Form fields on the page ────────────────────────────────────────────
    private List<FormField> formFieldsCache;
    private int formFieldsVersion = -1;
    /** The current gesture started on a form field (or ended field editing): no chrome toggle. */
    private boolean fieldGesture = false;

    /** The document's fields, read again after every change. */
    private List<FormField> formFields() {
        if (formFieldsCache == null || formFieldsVersion != docVersion) {
            formFieldsVersion = docVersion;
            String json = null;
            try { json = NexPdfJni.formFieldsJson(doc); } catch (RuntimeException ignored) { }
            formFieldsCache = FormField.parse(json);
        }
        return formFieldsCache;
    }

    /** Fields are filled on the page in the viewer, and in Forms mode when no tool is armed. */
    private boolean fieldsEditable() {
        if (ui.readOnly || measureKind != null || doc == 0L) return false;
        return VIEWER.equals(mode) || (FORMS.equals(mode) && formTool == null);
    }

    /** Ends text-field editing (its value is committed) and hides the keyboard. */
    private void releaseFieldFocus() {
        View f = getCurrentFocus();
        if (!(f instanceof EditText) || !(f.getParent() instanceof FormFieldOverlay)) return;
        pagesColumn.setFocusableInTouchMode(true);
        pagesColumn.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        // A touch outside the field being edited ends the editing (and commits the value).
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            fieldGesture = false; // a field view sets it again while it handles this touch
            View f = getCurrentFocus();
            if (f instanceof EditText && f.getParent() instanceof FormFieldOverlay) {
                int[] at = new int[2];
                f.getLocationOnScreen(at);
                float x = e.getRawX() - at[0], y = e.getRawY() - at[1];
                if (x < 0 || y < 0 || x > f.getWidth() || y > f.getHeight()) {
                    fieldGesture = true;
                    releaseFieldFocus();
                }
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private final FormFieldOverlay.Host fieldHost = new FormFieldOverlay.Host() {
        @Override public void onTextCommitted(FormField f, String value) {
            if (doc == 0L || isDestroyed()) return;
            fillField(f, value);
        }

        @Override public void onToggle(FormField f, FormField.Widget w) {
            if (f.isCheckbox()) {
                fillField(f, f.isOn(w) ? "false" : "true");
            } else if (f.isRadio() && w.onState != null && !f.isOn(w)) {
                fillField(f, w.onState);
            }
        }

        @Override public void onChoice(FormField f, View anchor) { openFieldChoice(f, anchor); }

        @Override public void onSignature(FormField f) {
            if (f.signed) { showSignatures(); return; }
            openFieldSignature(f);
        }

        @Override public void onFieldTouched() { fieldGesture = true; }
    };

    /** Sets a field (scripts and calculations run in the core) and re-renders every page. */
    private boolean fillField(FormField f, String value) {
        return mutate(-1, () -> NexPdfJni.fillFormField(doc, f.name, value));
    }

    /** Combo boxes: a popup under the field; list boxes: a single or multiple choice dialog. */
    private void openFieldChoice(FormField f, View anchor) {
        List<String> labels = new ArrayList<>();
        for (FormField.Option o : f.options) labels.add(o.text);
        if (f.combo && !f.multiSelect) {
            if (f.editable) labels.add(t("field_other"));
            android.widget.ListPopupWindow pop = new android.widget.ListPopupWindow(this);
            pop.setAnchorView(anchor);
            pop.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
            pop.setWidth(Math.max(anchor.getWidth(), dp(200)));
            pop.setModal(true);
            pop.setOnItemClickListener((parent, view, pos, id) -> {
                pop.dismiss();
                if (pos < f.options.size()) {
                    fillField(f, f.options.get(pos).value);
                } else {
                    EditText in = new EditText(this);
                    in.setSingleLine(true);
                    in.setText(f.value);
                    in.selectAll();
                    alert().setTitle(f.name).setView(padded(in))
                        .setPositiveButton(t("apply"), (x, w) -> fillField(f, in.getText().toString()))
                        .setNegativeButton(t("cancel"), null).show();
                }
            });
            pop.show();
            return;
        }
        String[] items = labels.toArray(new String[0]);
        if (f.multiSelect) {
            boolean[] checked = new boolean[items.length];
            for (int k = 0; k < items.length; k++) checked[k] = f.values.contains(f.options.get(k).value);
            alert().setTitle(f.name)
                .setMultiChoiceItems(items, checked, (d, which, on) -> checked[which] = on)
                .setPositiveButton(t("apply"), (d, w) -> {
                    JSONArray picked = new JSONArray();
                    for (int k = 0; k < items.length; k++) if (checked[k]) picked.put(f.options.get(k).value);
                    String json;
                    try { json = new JSONObject().put(f.name, picked).toString(); } catch (org.json.JSONException ex) { return; }
                    mutate(-1, () -> NexPdfJni.importFormJson(doc, json) > 0);
                })
                .setNegativeButton(t("cancel"), null)
                .show();
        } else {
            int sel = -1;
            for (int k = 0; k < f.options.size(); k++) if (f.options.get(k).value.equals(f.value)) sel = k;
            alert().setTitle(f.name)
                .setSingleChoiceItems(items, sel, (d, which) -> {
                    d.dismiss();
                    fillField(f, f.options.get(which).value);
                })
                .setNegativeButton(t("cancel"), null)
                .show();
        }
    }

    private static final int REQ_SIG_IMAGE = 49;
    private java.util.function.Consumer<Bitmap> pendingSigImage;

    /** "Add signature" (Draw / Image / Type) for a signature field; the picture goes into the field unsigned. */
    private void openFieldSignature(FormField f) {
        SignatureDialog.show(this, f.name, this::t, C_ACCENT, done -> {
            pendingSigImage = done;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_SIG_IMAGE);
        }, bmp -> {
            byte[] rgba = SignatureImages.rgba(bmp);
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (mutate(-1, () -> NexPdfJni.setSignatureAppearance(doc, f.name, rgba, w, h))) toast(t("sig_field_added"));
        });
    }

    private List<PdfPageTouchView.AnnotBox> loadAnnots(int page) {
        List<PdfPageTouchView.AnnotBox> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(NexPdfJni.annotationsJson(doc, page));
            for (int k = 0; k < arr.length(); k++) {
                JSONObject o = arr.getJSONObject(k);
                PdfPageTouchView.AnnotBox ab = new PdfPageTouchView.AnnotBox(o.getInt("num"), o.getInt("gen"), o.optString("kind"),
                    new PdfPageTouchView.PdfBox((float) o.getDouble("llx"), (float) o.getDouble("lly"),
                        (float) o.getDouble("urx"), (float) o.getDouble("ury"), o.optString("contents"), 12f));
                ab.color = o.optString("color", null);
                list.add(ab);
            }
        } catch (Exception ignored) { }
        annotsByPage.put(page, list);
        return list;
    }

    private void onAnnotSelected(int page, PdfPageTouchView.AnnotBox a) {
        if (a == null) { clearAnnotSelection(); return; }
        int prev = selectedAnnotPage;
        selectedAnnot = a;
        selectedAnnotPage = page;
        if (prev >= 0 && prev != page && prev < pageViews.size()) applyOverlay(prev);
        applyOverlay(page);
        if ("Text".equals(a.kind)) openNoteDialog(page, a, null);
        else showAnnotMenu(page, a);
    }

    private void clearAnnotSelection() {
        if (annotMenu != null) { annotMenu.dismiss(); annotMenu = null; }
        int prev = selectedAnnotPage;
        selectedAnnot = null;
        selectedAnnotPage = -1;
        if (prev >= 0 && prev < pageViews.size()) applyOverlay(prev);
    }

    /** Small floating action bar above the selected annotation. */
    private void showAnnotMenu(int page, PdfPageTouchView.AnnotBox a) {
        if (annotMenu != null) annotMenu.dismiss();
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(round(0xF0202328, dp(10)));
        bar.setElevation(dp(6));
        TextView del = new TextView(this);
        del.setText(t("delete"));
        del.setTextColor(Color.WHITE);
        del.setTextSize(14f);
        del.setGravity(Gravity.CENTER_VERTICAL);
        del.setPadding(dp(10), dp(6), dp(12), dp(6));
        del.setCompoundDrawablePadding(dp(6));
        Icon trash = new Icon("trash", Color.WHITE);
        trash.setBounds(0, 0, dp(18), dp(18));
        del.setCompoundDrawables(trash, null, null, null);
        del.setBackground(ripple(false));
        del.setOnClickListener(v -> {
            clearAnnotSelection();
            if (mutate(page, () -> NexPdfJni.removeAnnotation(doc, page, a.num, a.gen))) toast(t("deleted"));
        });
        bar.addView(del);
        annotMenu = new android.widget.PopupWindow(bar, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false);
        annotMenu.setOutsideTouchable(false);
        annotMenu.setElevation(dp(6));

        PdfPageTouchView v = pageViews.get(page);
        PageView pv = PageView.of(doc, page);
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        float[] vr = pv.rectToView(v.getWidth() / pv.width, a.box.llx, a.box.lly, a.box.urx, a.box.ury);
        int x = loc[0] + (int) vr[0];
        int top = loc[1] + (int) vr[1];
        bar.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int y = top - bar.getMeasuredHeight() - dp(10);
        if (y < insetTop + dp(60)) y = loc[1] + (int) vr[3] + dp(10);
        annotMenu.showAtLocation(v, Gravity.NO_GRAVITY, Math.max(dp(8), x), y);
    }

    private void updateIndicator() {
        pageIndicator.setText((currentPage + 1) + " / " + pageViews.size());
    }

    /** Top of page {@code i} in the page column (pages sit in a holder with their form fields). */
    private int pageTop(int i) {
        View v = pageViews.get(i);
        View holder = v.getParent() instanceof View ? (View) v.getParent() : v;
        return holder == pagesColumn ? v.getTop() : holder.getTop() + v.getTop();
    }

    private void scrollToPage(int i, boolean smooth) {
        if (i < 0 || i >= pageViews.size()) return;
        int y = Math.max(0, pageTop(i) - dp(10));
        if (smooth) pageScroll.smoothScrollTo(pageScroll.getScrollX(), y); else pageScroll.scrollTo(pageScroll.getScrollX(), y);
        currentPage = i;
        updateIndicator();
    }

    private void openGoToPage() {
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setText(String.valueOf(currentPage + 1));
        in.selectAll();
        alert().setTitle(t("info_pages") + " (1–" + pageViews.size() + ")")
            .setView(padded(in))
            .setPositiveButton(t("ok"), (d, w) -> {
                try { scrollToPage(Integer.parseInt(in.getText().toString().trim()) - 1, true); } catch (NumberFormatException ignored) { }
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    // ── Touch → document edits ─────────────────────────────────────────────
    private void syncTouchState() {
        boolean interactive = (ANNOT.equals(mode) && annotTool != null && !"Select".equals(annotTool))
            || (FORMS.equals(mode) && formTool != null)
            || (CONTENT.equals(mode) && "add".equals(contentTool))
            || (REDACT.equals(mode) && redactArmed)
            || measureKind != null;
        boolean ink = ANNOT.equals(mode) && ("Ink".equals(annotTool) || "InkHL".equals(annotTool));
        boolean contentEdit = CONTENT.equals(mode) && "edit".equals(contentTool);
        float[] st = annotTool != null ? styles.get(annotTool) : null;
        int color = st != null ? (int) st[0] : C_ACCENT;
        float strokePx = st != null ? Math.max(3f, st[2] * 2.2f) : 6f;
        boolean line = (ANNOT.equals(mode) && ("Line".equals(annotTool) || "Arrow".equals(annotTool))) || "distance".equals(measureKind);
        if (measureKind != null) ink = false;
        // Double tap zooms unless a tool or a selection takes taps on the page.
        if (pageScroll != null) pageScroll.setDoubleTapEnabled(!interactive && !contentEdit && !(ANNOT.equals(mode) && "Select".equals(annotTool)));
        for (PdfPageTouchView v : pageViews) {
            v.setInteractionState(interactive, ink, contentEdit, REDACT.equals(mode), color, strokePx);
            v.setLineMode(line);
        }
        if (!pageViews.isEmpty()) applyOverlays();
    }

    private void handleLine(int page, float x1, float y1, float x2, float y2) {
        if ("distance".equals(measureKind)) { finishMeasure(page, new float[]{x1, y1, x2, y2}); return; }
        float[] st = styles.get(annotTool);
        String kind = annotTool;
        mutate(page, () -> NexPdfJni.addLine(doc, page, kind, hex((int) st[0]), st[1], st[2], x1, y1, x2, y2));
    }

    private void handleInk(int page, String coords) {
        float[] st = styles.get(annotTool);
        mutate(page, () -> NexPdfJni.addInk(doc, page, hex((int) st[0]), st[2], st[1], coords));
    }

    private void handleBox(int page, float llx, float lly, float urx, float ury, boolean tap) {
        // Sizes and clamping are worked out in display points (as the page is shown, rotation
        // included), then mapped back to PDF user space.
        PageView pv = PageView.of(doc, page);
        double pw = pv.width, ph = pv.height;
        float[] vr = pv.rectToView(1, llx, lly, urx, ury);
        if ("area".equals(measureKind)) {
            if (tap) { toast(t("measure_hint_box")); return; }
            finishMeasure(page, new float[]{llx, lly, urx, lly, urx, ury, llx, ury});
            return;
        }
        if (ANNOT.equals(mode) && "Signature".equals(annotTool)) { placeSignature(page, (vr[0] + vr[2]) / 2, (vr[1] + vr[3]) / 2); return; }
        if (ANNOT.equals(mode) && ("Note".equals(annotTool) || "Stamp".equals(annotTool))) {
            // Icons and stamps keep a fixed size: anchor them where the gesture started.
            tap = true;
        }
        if (tap) {
            float w = 140f, h = 28f;
            if (ANNOT.equals(mode)) {
                if ("Note".equals(annotTool)) { w = 24f; h = 24f; }
                else if ("Stamp".equals(annotTool)) { w = 120f; h = 36f; }
                else if ("Circle".equals(annotTool) || "Square".equals(annotTool) || "Polygon".equals(annotTool) || "Cloud".equals(annotTool)) { w = 90f; h = 70f; }
                else if ("Line".equals(annotTool) || "Arrow".equals(annotTool)) { w = 100f; h = 40f; }
            } else if (FORMS.equals(mode) && ("checkbox".equals(formTool) || "radio".equals(formTool))) {
                w = 18f; h = 18f;
            } else if (REDACT.equals(mode)) {
                return; // redaction needs an explicit dragged area
            }
            float cx = (vr[0] + vr[2]) / 2, cy = (vr[1] + vr[3]) / 2;
            vr[0] = (float) Math.max(0, Math.min(pw - w, cx - w / 2));
            vr[1] = (float) Math.max(0, Math.min(ph - h, cy - h / 2));
            vr[2] = (float) Math.min(pw, vr[0] + w);
            vr[3] = (float) Math.min(ph, vr[1] + h);
        } else {
            if (vr[2] - vr[0] < 10f) vr[2] = (float) Math.min(pw, vr[0] + 80f);
            if (vr[3] - vr[1] < 12f) vr[3] = (float) Math.min(ph, vr[1] + 16f);
        }
        double[] pr = pv.rectToPdf(1, vr[0], vr[1], vr[2], vr[3]);
        final float a = (float) pr[0], b = (float) pr[1], c = (float) pr[2], d = (float) pr[3];

        switch (mode) {
            case ANNOT: {
                if ("FreeText".equals(annotTool) || "Callout".equals(annotTool)) { openFreeTextDialog(page, a, b, c, d); return; }
                if ("Note".equals(annotTool)) { openNoteDialog(page, null, new float[]{a, b, c, d}); return; }
                float[] st = styles.get(annotTool);
                String kind = annotTool;
                String contents = "Stamp".equals(annotTool) ? (stampLabel != null ? stampLabel : ui.stamps != null ? ui.stamps.get(0) : t("stamp_default")) : "";
                mutate(page, () -> NexPdfJni.addAnnotation(doc, page, kind, hex((int) st[0]), st[1], contents, a, b, c, d));
                break;
            }
            case FORMS: {
                String name = formTool + "_" + Long.toString(System.currentTimeMillis() % 100000, 36);
                mutate(page, () -> NexPdfJni.addFormField(doc, page, formTool, name, a, b, c, d));
                break;
            }
            case CONTENT:
                openTextSheet(page, new PdfPageTouchView.PdfBox(a, b, Math.max(c, a + 160f), d, t("new_text"), 14f), false);
                break;
            case REDACT:
                alert().setTitle(t("redact_title"))
                    .setMessage(t("redact_msg"))
                    .setPositiveButton(t("redact_apply"), (dlg, w) -> {
                        if (mutate(page, () -> NexPdfJni.applyRedaction(doc, page, a, b, c, d, redactWhite))) toast(t("redacted"));
                    })
                    .setNegativeButton(t("cancel"), null)
                    .show();
                break;
            default:
                break;
        }
    }

    private static final String[] REDACT_PATTERNS = {"email", "phone", "credit-card", "iban", "pt-nif", "us-ssn", "ipv4", "url", "date"};

    /** Redaction by text, regular expression or a built-in sensitive-data pattern. */
    private void openFindRedact() {
        String[] labels = new String[REDACT_PATTERNS.length + 2];
        labels[0] = t("rd_text");
        labels[1] = t("rd_regex");
        for (int i = 0; i < REDACT_PATTERNS.length; i++) labels[i + 2] = t("rd_" + REDACT_PATTERNS[i]);
        alert().setTitle(t("find_redact")).setItems(labels, (dlg, which) -> {
            if (which >= 2) { confirmRedactMatches(REDACT_PATTERNS[which - 2], 2, labels[which]); return; }
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint(which == 0 ? t("rd_text_hint") : "[A-Z]{3}-\\d+");
            FrameLayout box = new FrameLayout(this);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(input);
            alert().setTitle(labels[which]).setView(box)
                .setPositiveButton(t("redact_apply"), (d2, w2) -> {
                    String q = input.getText().toString().trim();
                    if (!q.isEmpty()) confirmRedactMatches(q, which, q);
                })
                .setNegativeButton(t("cancel"), null).show();
        }).setNegativeButton(t("cancel"), null).show();
    }

    private void confirmRedactMatches(String query, int mode, String label) {
        alert().setTitle(t("redact_title")).setMessage(label + "\n\n" + t("redact_msg"))
            .setPositiveButton(t("redact_apply"), (dlg, w) -> {
                final int[] n = {0};
                boolean ok = mutate(-1, () -> (n[0] = NexPdfJni.redactMatches(doc, query, mode, redactWhite)) >= 0);
                if (!ok) return;
                if (n[0] == 0 && !undoStack.isEmpty()) { undoStack.pop().drop(); updateUndoButtons(); }
                toast(t("redacted_n").replace("{n}", String.valueOf(n[0])));
            })
            .setNegativeButton(t("cancel"), null).show();
    }

    private static final String[] NOTE_COLORS = {"#E5372B", "#F97316", "#F8C45A", "#2FB344", "#5B6CF0", "#9333EA"};

    /**
     * Note card: "Note" title, free text, and colour + delete actions at the bottom.
     * {@code existing == null} creates a new note with its top-left corner at (x, top).
     */
    /** {@code newRect}: PDF rect {llx, lly, urx, ury} of a new note (null when editing {@code existing}). */
    private void openNoteDialog(int page, PdfPageTouchView.AnnotBox existing, float[] newRect) {
        if (annotMenu != null) { annotMenu.dismiss(); annotMenu = null; }
        final String[] col = {existing != null && existing.color != null && existing.color.startsWith("#") ? existing.color
            : hex((int) styles.get("Note")[0])};
        final String original = existing != null && existing.box.text != null ? existing.box.text : "";
        android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusableInTouchMode(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_SURFACE);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(2), Color.parseColor(col[0]));
        card.setBackground(bg);

        TextView title = new TextView(this);
        title.setText(t("note_default"));
        title.setTextColor(C_TEXT);
        title.setTextSize(18f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        title.setPadding(dp(16), dp(14), dp(16), dp(4));
        card.addView(title);

        EditText input = new EditText(this);
        input.setText(original);
        input.setSelection(original.length());
        input.setHint(t("note_hint"));
        input.setBackground(null);
        input.setTextSize(16f);
        input.setTextColor(C_TEXT);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinHeight(dp(140));
        input.setPadding(dp(18), dp(6), dp(18), dp(6));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        card.addView(input, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout swatches = new LinearLayout(this);
        swatches.setGravity(Gravity.END);
        swatches.setPadding(dp(16), 0, dp(16), dp(4));
        swatches.setVisibility(View.GONE);
        card.addView(swatches);

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(8), 0, dp(10), dp(10));
        android.widget.ImageView styleBtn = new android.widget.ImageView(this);
        styleBtn.setImageDrawable(new Icon("note", 0xFF444444));
        styleBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        styleBtn.setBackground(ripple(true));
        styleBtn.setContentDescription(t("color"));
        android.widget.ImageView delBtn = new android.widget.ImageView(this);
        delBtn.setImageDrawable(new Icon("trash", 0xFF444444));
        delBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        delBtn.setBackground(ripple(true));
        delBtn.setContentDescription(t("delete"));
        footer.addView(styleBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));
        footer.addView(delBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));
        card.addView(footer);

        for (String c : NOTE_COLORS) {
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(Color.parseColor(c));
            d.setStroke(dp(c.equalsIgnoreCase(col[0]) ? 3 : 1), c.equalsIgnoreCase(col[0]) ? C_ACCENT : 0x33000000);
            dot.setBackground(d);
            dot.setOnClickListener(v -> {
                col[0] = c;
                bg.setStroke(dp(2), Color.parseColor(c));
                for (int k = 0; k < swatches.getChildCount(); k++) {
                    GradientDrawable g = (GradientDrawable) swatches.getChildAt(k).getBackground();
                    boolean on = NOTE_COLORS[k].equalsIgnoreCase(c);
                    g.setStroke(dp(on ? 3 : 1), on ? C_ACCENT : 0x33000000);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.leftMargin = dp(10);
            swatches.addView(dot, lp);
        }
        styleBtn.setOnClickListener(v -> swatches.setVisibility(swatches.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

        final boolean[] deleted = {false};
        delBtn.setOnClickListener(v -> {
            deleted[0] = true;
            dlg.dismiss();
            if (existing != null && mutate(page, () -> NexPdfJni.removeAnnotation(doc, page, existing.num, existing.gen))) toast(t("deleted"));
        });
        final String startCol = col[0];
        dlg.setOnDismissListener(di -> {
            clearAnnotSelection();
            if (deleted[0]) return;
            String text = input.getText().toString().trim();
            if (existing == null) {
                float[] r = newRect;
                mutate(page, () -> NexPdfJni.addAnnotation(doc, page, "Text", col[0], 1f, text, r[0], r[1], r[2], r[3]));
            } else if (!text.equals(original.trim()) || !col[0].equalsIgnoreCase(startCol)) {
                PdfPageTouchView.PdfBox b = existing.box;
                mutate(page, () -> NexPdfJni.removeAnnotation(doc, page, existing.num, existing.gen)
                    && NexPdfJni.addAnnotation(doc, page, "Text", col[0], 1f, text, b.llx, b.lly, b.urx, b.ury));
            }
        });
        dlg.setContentView(card);
        dlg.setCanceledOnTouchOutside(true);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(40), dp(380)), ViewGroup.LayoutParams.WRAP_CONTENT);
            // New note: type straight away. Existing note: read first, keyboard only when the text is tapped.
            w.setSoftInputMode((existing == null ? WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dlg.show();
        if (existing == null) input.requestFocus();
        else card.requestFocus();
    }

    private void openFreeTextDialog(int page, float llx, float lly, float urx, float ury) {
        EditText input = new EditText(this);
        input.setHint(t("new_text"));
        alert().setTitle(t(annotTool))
            .setView(padded(input))
            .setPositiveButton(t("place"), (d, w) -> {
                String text = input.getText().toString();
                if (text.trim().isEmpty()) return;
                float[] st = styles.get(annotTool);
                String kind = annotTool;
                mutate(page, () -> NexPdfJni.addAnnotation(doc, page, kind, hex((int) st[0]), st[1], text, llx, lly, urx, ury));
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    // ── Undo / redo (document snapshots) ───────────────────────────────────
    /** Runs a document edit with an undo snapshot; page < 0 re-renders every page. */
    /*
     * The state before an edit is the document's bytes at the current version, which the render
     * copy has usually serialized already (currentBytes), so an edit costs one serialization, not
     * two. Snapshots go to the cache directory off the main thread and the history is capped by
     * steps and bytes (UNDO_MAX_STEPS, UNDO_MAX_BYTES), instead of 25 full copies in memory.
     */
    private boolean mutate(int page, java.util.function.BooleanSupplier op) {
        byte[] before = currentBytes();
        boolean ok;
        try { ok = op.getAsBoolean(); } catch (RuntimeException ex) { ok = false; }
        if (!ok) {
            String why = NexPdfJni.lastError();
            // A failed edit may have changed part of the document: drop the cached bytes.
            markDocChanged();
            toast(why.contains("license") ? t("license_required") : why.isEmpty() ? t("action_failed") : why);
            return false;
        }
        pushUndo(before);
        documentEdited();
        if (page >= 0) refreshPage(page); else refreshAllPages();
        updateUndoButtons();
        emitDoc("documentChanged");
        return true;
    }

    /** Same as {@link #mutate} for edits that change the page list. */
    private boolean mutateStructure(java.util.function.BooleanSupplier op) {
        byte[] before = currentBytes();
        boolean ok;
        try { ok = op.getAsBoolean(); } catch (RuntimeException ex) { ok = false; }
        if (!ok) { markDocChanged(); toast(t("action_failed")); buildPages(); return false; }
        pushUndo(before);
        documentEdited();
        buildPages();
        updateUndoButtons();
        emitDoc("documentChanged");
        return true;
    }

    private void undo() { swapState(undoStack, redoStack); }
    private void redo() { swapState(redoStack, undoStack); }

    private void swapState(ArrayDeque<Snapshot> from, ArrayDeque<Snapshot> to) {
        if (from.isEmpty()) { toast(t("nothing")); return; }
        byte[] current = currentBytes();
        byte[] target = from.peek().read();
        // Protected documents stay protected in their snapshots: reopen with the password.
        long h = reopen(target, docPassword);
        if (h == 0L) { toast(t("action_failed")); return; }
        from.pop().drop();
        if (current != null) { to.push(new Snapshot(current)); trimHistory(); }
        NexPdfJni.free(doc);
        doc = h;
        documentEdited();
        savedBytes = target;
        savedVersion = docVersion;
        int keep = currentPage;
        buildPages();
        currentPage = Math.min(keep, pageViews.size() - 1);
        pagesColumn.post(() -> scrollToPage(currentPage, false));
        updateUndoButtons();
        emitDoc("documentChanged");
    }

    private void updateUndoButtons() {
        if (undoBtn == null) return;
        setEnabledLook(undoBtn, !undoStack.isEmpty());
        setEnabledLook(redoBtn, !redoStack.isEmpty());
    }

    // ── Style sheet (annotation properties) ────────────────────────────────
    private void openStyleSheet() {
        if (annotTool == null) return;
        final String tool = annotTool;
        float[] st = styles.get(tool);
        boolean hasWidth = "Ink".equals(tool) || "InkHL".equals(tool);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(8));

        View preview = new View(this) {
            final Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                pp.setColor((int) st[0]);
                pp.setAlpha((int) (st[1] * 255));
                pp.setStrokeCap(Paint.Cap.ROUND);
                pp.setStrokeWidth(dp(Math.max(2, (int) (hasWidth ? st[2] * 1.5f : 6))));
                float cy = getHeight() / 2f;
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(dp(24), cy + dp(8));
                path.cubicTo(getWidth() * 0.35f, cy - dp(22), getWidth() * 0.6f, cy + dp(26), getWidth() - dp(24), cy - dp(8));
                pp.setStyle(Paint.Style.STROKE);
                c.drawPath(path, pp);
            }
        };
        preview.setBackground(round(C_SURFACE2, dp(10)));
        box.addView(preview, new LinearLayout.LayoutParams(-1, dp(80)));

        box.addView(label(t("color")));
        LinearLayout sw = new LinearLayout(this);
        sw.setGravity(Gravity.CENTER_VERTICAL);
        List<View> dots = new ArrayList<>();
        for (String hexColor : SWATCHES) {
            int col = Color.parseColor(hexColor);
            View dot = new View(this);
            dot.setBackground(swatch(col, col == (int) st[0]));
            dot.setContentDescription(hexColor);
            dot.setOnClickListener(v -> {
                st[0] = col;
                for (int k = 0; k < dots.size(); k++) dots.get(k).setBackground(swatch(Color.parseColor(SWATCHES[k]), k == dots.indexOf(v)));
                preview.invalidate();
                syncTouchState();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
            lp.rightMargin = dp(10);
            sw.addView(dot, lp);
            dots.add(dot);
        }
        HorizontalScrollView hsw = new HorizontalScrollView(this);
        hsw.setHorizontalScrollBarEnabled(false);
        hsw.addView(sw);
        box.addView(hsw);
        if ("Stamp".equals(tool) && ui.stamps != null) {
            box.addView(label(t("Stamp")));
            LinearLayout chips = new LinearLayout(this);
            for (String label : ui.stamps) {
                TextView chip = new TextView(this);
                chip.setText(label);
                boolean on = label.equals(stampLabel != null ? stampLabel : ui.stamps.get(0));
                chip.setTextColor(on ? Color.WHITE : C_TEXT);
                chip.setBackground(round(on ? C_ACCENT : C_SURFACE2, dp(14)));
                chip.setPadding(dp(12), dp(6), dp(12), dp(6));
                chip.setOnClickListener(v -> {
                    stampLabel = label;
                    for (int k = 0; k < chips.getChildCount(); k++) {
                        TextView o = (TextView) chips.getChildAt(k);
                        boolean sel = o == v;
                        o.setTextColor(sel ? Color.WHITE : C_TEXT);
                        o.setBackground(round(sel ? C_ACCENT : C_SURFACE2, dp(14)));
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(8);
                chips.addView(chip, lp);
            }
            HorizontalScrollView hc = new HorizontalScrollView(this);
            hc.setHorizontalScrollBarEnabled(false);
            hc.addView(chips);
            box.addView(hc);
        }

        box.addView(slider(t("opacity"), 10, 100, Math.round(st[1] * 100), "%", val -> { st[1] = val / 100f; preview.invalidate(); }));
        if (hasWidth) box.addView(slider(t("thickness"), 1, 20, Math.round(st[2]), " pt", val -> { st[2] = val; preview.invalidate(); syncTouchState(); }));

        Dialog styleSheet = sheet(t(tool), box);
        styleSheet.setOnDismissListener(d -> rememberStyle(tool));
        styleSheet.show();
    }

    private interface IntSink { void accept(int v); }

    private View slider(String name, int min, int max, int value, String unit, IntSink sink) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        TextView l = label(name);
        head.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = label(value + unit);
        val.setTextColor(C_TEXT);
        head.addView(val);
        wrap.addView(head);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { val.setText((p + min) + unit); sink.accept(p + min); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        wrap.addView(sb);
        return wrap;
    }

    // ── Content editor text sheet ──────────────────────────────────────────
    private static final String[] FAMILIES = {"Helvetica", "Times", "Courier"};

    private void openTextSheet(int page, PdfPageTouchView.PdfBox block, boolean replace) {
        boolean real = replace && block.id != null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(8));

        EditText textIn = new EditText(this);
        textIn.setText(block.text);
        textIn.setTextSize(16f);
        textIn.setMinLines(2);
        textIn.setBackground(outlined());
        textIn.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(textIn);
        if (real) {
            TextView hint = new TextView(this);
            hint.setText(t("real_edit_hint"));
            hint.setTextColor(C_TEXT2);
            hint.setTextSize(12.5f);
            hint.setPadding(0, dp(6), 0, 0);
            box.addView(hint);
        }

        int parsedColor;
        try { parsedColor = Color.parseColor(real ? block.color : "#1F2328"); } catch (IllegalArgumentException e) { parsedColor = Color.parseColor("#1F2328"); }
        final int initColor = parsedColor;
        final int[] color = {initColor};
        box.addView(label(t("color")));
        LinearLayout sw = new LinearLayout(this);
        List<View> dots = new ArrayList<>();
        for (String hexColor : SWATCHES) {
            int col = Color.parseColor(hexColor);
            if (col == Color.WHITE) continue;
            View dot = new View(this);
            dot.setBackground(swatch(col, col == color[0]));
            dot.setOnClickListener(v -> {
                color[0] = col;
                for (View o : dots) o.setBackground(swatch((Integer) o.getTag(), o == v));
            });
            dot.setTag(col);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
            lp.rightMargin = dp(10);
            sw.addView(dot, lp);
            dots.add(dot);
        }
        box.addView(sw);

        int initSize = Math.max(6, Math.min(72, Math.round(block.size)));
        final int[] size = {initSize};
        box.addView(slider(t("font_size"), 6, 72, initSize, " pt", v -> size[0] = v));

        box.addView(label(t("font_family")));
        android.widget.RadioGroup fam = new android.widget.RadioGroup(this);
        fam.setOrientation(LinearLayout.HORIZONTAL);
        int famIdx = Math.max(0, java.util.Arrays.asList(FAMILIES).indexOf(real ? block.family : "Helvetica"));
        for (int k = 0; k < FAMILIES.length; k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(FAMILIES[k]);
            rb.setButtonTintList(ColorStateList.valueOf(C_ACCENT));
            fam.addView(rb);
            if (k == famIdx) rb.setChecked(true);
        }
        box.addView(fam);

        LinearLayout styleRow = new LinearLayout(this);
        CheckBox bold = new CheckBox(this);
        bold.setText(t("bold"));
        bold.setChecked(real && block.bold);
        bold.setButtonTintList(ColorStateList.valueOf(C_ACCENT));
        CheckBox italic = new CheckBox(this);
        italic.setText(t("italic"));
        italic.setChecked(real && block.italic);
        italic.setButtonTintList(ColorStateList.valueOf(C_ACCENT));
        styleRow.addView(bold);
        styleRow.addView(italic);
        box.addView(styleRow);

        Dialog[] d = new Dialog[1];
        box.addView(primaryButton(t("apply"), v -> {
            d[0].dismiss();
            String txt = textIn.getText().toString();
            int checked = 0;
            for (int k = 0; k < fam.getChildCount(); k++) if (((android.widget.RadioButton) fam.getChildAt(k)).isChecked()) checked = k;
            String family = FAMILIES[checked];
            JSONObject o = new JSONObject();
            try {
                o.put("text", txt);
                if (real) {
                    // Only what changed, so the original font is kept when possible.
                    if (size[0] != initSize) o.put("size", size[0]);
                    if (color[0] != initColor) o.put("color", hex(color[0]));
                    boolean restyle = checked != famIdx || bold.isChecked() != block.bold || italic.isChecked() != block.italic;
                    if (restyle) { o.put("family", family); o.put("bold", bold.isChecked()); o.put("italic", italic.isChecked()); }
                } else {
                    o.put("x", block.llx);
                    o.put("y", block.ury - size[0]);
                    o.put("size", size[0]);
                    o.put("color", hex(color[0]));
                    o.put("family", family);
                    o.put("bold", bold.isChecked());
                    o.put("italic", italic.isChecked());
                }
            } catch (org.json.JSONException ignored) { }
            if (real) mutate(page, () -> NexPdfJni.editText(doc, page, block.id, o.toString()));
            else if (!txt.trim().isEmpty()) mutate(page, () -> NexPdfJni.addPageText(doc, page, o.toString()));
        }));
        if (real) {
            box.addView(sheetRow("move", t("move_drag"), C_ACCENT, v -> { d[0].dismiss(); startMoving(page, block); }));
            box.addView(sheetRow("trash", t("delete"), 0xFFD92D20, v -> {
                d[0].dismiss();
                mutate(page, () -> NexPdfJni.deleteContent(doc, page, block.id));
            }));
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        d[0] = sheet(t("text_props"), sv);
        d[0].show();
    }

    private void startMoving(int page, PdfPageTouchView.PdfBox block) {
        if (page < 0 || page >= pageViews.size()) return;
        pageViews.get(page).setMovingBlock(block);
        toast(t("move_hint"));
    }

    // ── Page images ────────────────────────────────────────────────────────
    private static final int REQ_IMAGE = 46;
    private int pendingImagePage = -1;
    private String pendingImageId;

    private void openImageSheet(int page, PdfPageTouchView.PdfBox block) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        final int[] pct = {100};
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setPadding(dp(20), 0, dp(20), 0);
        pad.addView(slider(t("image_size"), 20, 300, 100, " %", v -> pct[0] = v));
        pad.addView(primaryButton(t("apply"), v -> {
            d[0].dismiss();
            if (pct[0] == 100) return;
            // Scales around the top-left corner, keeping the aspect ratio.
            float k = pct[0] / 100f, w = (block.urx - block.llx) * k, h = (block.ury - block.lly) * k;
            mutate(page, () -> NexPdfJni.transformImage(doc, page, block.id, block.llx, block.ury - h, block.llx + w, block.ury));
        }));
        box.addView(pad);
        box.addView(sheetRow("move", t("move_drag"), C_ACCENT, v -> { d[0].dismiss(); startMoving(page, block); }));
        box.addView(sheetRow("image", t("replace_image"), C_ACCENT, v -> {
            d[0].dismiss();
            pendingImagePage = page;
            pendingImageId = block.id;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_IMAGE);
        }));
        box.addView(sheetRow("trash", t("delete"), 0xFFD92D20, v -> {
            d[0].dismiss();
            mutate(page, () -> NexPdfJni.deleteContent(doc, page, block.id));
        }));
        d[0] = sheet(t("image"), box);
        d[0].show();
    }

    // ── Viewer extras: night reading, reflow, image stamps, background, measurements ──────
    private static final int REQ_STAMP = 47;
    private static final int REQ_BG = 48;
    private String measureKind = null;
    private boolean bgCurrentOnly = false;

    private void toggleNight() {
        PdfPageTouchView.night = !PdfPageTouchView.night;
        getSharedPreferences("nexpdf", MODE_PRIVATE).edit().putBoolean("night", PdfPageTouchView.night).apply();
        for (PdfPageTouchView v : pageViews) v.invalidate();
    }

    private void openReflow() {
        toast(t("reflow") + "…");
        // On a private copy: the reader may edit, replace or free its document meanwhile.
        onCopy(copy -> NexPdfJni.reflowHtml(copy, "{\"images\":true,\"title\":\"\"}"), html -> {
            if (html == null || html.isEmpty()) { toast(t("reflow_failed")); return; }
            showReflow(html);
        });
    }

    private void showReflow(String html) {
        Dialog d = new Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(6), dp(6), dp(6));
        TextView title = new TextView(this);
        title.setText(t("reflow"));
        title.setTextSize(16f);
        title.setTextColor(C_TEXT);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        android.webkit.WebView web = new android.webkit.WebView(this);
        web.getSettings().setJavaScriptEnabled(false);
        web.getSettings().setAllowFileAccess(false);
        android.content.SharedPreferences prefs = getSharedPreferences("nexpdf", MODE_PRIVATE);
        int[] zoom = {prefs.getInt("reflow_zoom", 100)};
        boolean[] dark = {PdfPageTouchView.night};
        Runnable load = () -> {
            String page = dark[0] ? html.replace("</head>", "<style>body{background:#151515!important;color:#e6e3dc!important}img{filter:brightness(.85)}</style></head>") : html;
            web.setBackgroundColor(dark[0] ? 0xFF151515 : 0xFFFBFAF7);
            web.loadDataWithBaseURL(null, page, "text/html", "utf-8", null);
        };
        web.getSettings().setTextZoom(zoom[0]);
        String[][] buttons = {{"A−", "-"}, {"A+", "+"}, {"☾", "n"}, {"✕", "x"}};
        for (String[] b : buttons) {
            TextView btn = new TextView(this);
            btn.setText(b[0]);
            btn.setTextSize(17f);
            btn.setTextColor(C_ACCENT);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(12), dp(8), dp(12), dp(8));
            btn.setOnClickListener(v -> {
                switch (b[1]) {
                    case "-": zoom[0] = Math.max(70, zoom[0] - 10); break;
                    case "+": zoom[0] = Math.min(220, zoom[0] + 10); break;
                    case "n": dark[0] = !dark[0]; load.run(); return;
                    default: d.dismiss(); return;
                }
                web.getSettings().setTextZoom(zoom[0]);
                prefs.edit().putInt("reflow_zoom", zoom[0]).apply();
            });
            bar.addView(btn);
        }
        root.addView(bar);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));
        load.run();
        d.setContentView(root);
        d.show();
    }

    private void pickStampImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_STAMP);
    }

    /** Decodes an image scaled to at most {@code maxSide} pixels. */
    private Bitmap decodeScaled(Uri uri, int maxSide) throws java.io.IOException {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            Bitmap bmp = BitmapFactory.decodeStream(is);
            if (bmp == null) throw new java.io.IOException("not an image");
            float k = Math.min(1f, (float) maxSide / Math.max(bmp.getWidth(), bmp.getHeight()));
            int w = Math.max(1, Math.round(bmp.getWidth() * k)), h = Math.max(1, Math.round(bmp.getHeight() * k));
            return Bitmap.createScaledBitmap(bmp, w, h, true);
        }
    }

    private void onStampImage(Uri uri) {
        try {
            Bitmap bmp = decodeScaled(uri, 1200);
            int w = bmp.getWidth(), h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            byte[] rgba = new byte[w * h * 4];
            for (int i = 0, j = 0; i < px.length; i++) {
                int c = px[i];
                rgba[j++] = (byte) (c >> 16); rgba[j++] = (byte) (c >> 8); rgba[j++] = (byte) c; rgba[j++] = (byte) (c >>> 24);
            }
            int page = currentPage;
            // Centred on the page as displayed, upright on screen; then mapped to PDF space.
            PageView pv = PageView.of(doc, page);
            double pw = pv.width, ph = pv.height;
            double sw = pw * 0.4, sh = sw * h / w;
            if (sh > ph * 0.5) { sh = ph * 0.5; sw = sh * w / h; }
            double[] r = pv.rectToPdf(1, (pw - sw) / 2, (ph - sh) / 2, (pw + sw) / 2, (ph + sh) / 2);
            if (mutate(page, () -> NexPdfJni.addImageStamp(doc, page, r[0], r[1], r[2], r[3], rgba, w, h, 1.0))) toast(t("image_stamp_added"));
        } catch (Exception e) {
            toast(t("action_failed"));
        }
    }

    private String bgPagesJson() {
        return bgCurrentOnly ? "[" + currentPage + "]" : "[]";
    }

    private void openBackgroundSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.widget.CheckBox only = new android.widget.CheckBox(this);
        only.setText(t("bg_current_only"));
        only.setChecked(bgCurrentOnly);
        only.setPadding(dp(8), dp(4), dp(8), dp(4));
        only.setOnCheckedChangeListener((b, on) -> bgCurrentOnly = on);
        box.addView(only);
        Dialog[] d = new Dialog[1];
        String[][] colours = {{"bg_cream", "#FBF4E2"}, {"bg_grey", "#EEEEEE"}, {"bg_blue", "#E8F0FB"}, {"bg_green", "#EAF5EA"}};
        for (String[] c : colours) {
            LinearLayout row = sheetRow("bucket", t(c[0]), C_TEXT, v -> {
                d[0].dismiss();
                String json = "{\"color\":\"" + c[1] + "\",\"pages\":" + bgPagesJson() + "}";
                if (mutate(bgCurrentOnly ? currentPage : -1, () -> NexPdfJni.setPageBackground(doc, json, null, 0, 0) > 0)) toast(t("bg_applied"));
            });
            box.addView(row);
        }
        box.addView(sheetRow("image", t("bg_image"), C_ACCENT, v -> {
            d[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, REQ_BG);
        }));
        box.addView(sheetRow("trash", t("bg_remove"), 0xFFD92D20, v -> {
            d[0].dismiss();
            if (mutate(bgCurrentOnly ? currentPage : -1, () -> NexPdfJni.removePageBackground(doc, bgPagesJson()) >= 0)) toast(t("bg_removed"));
        }));
        d[0] = sheet(t("background"), box);
        d[0].show();
    }

    private void onBackgroundImage(Uri uri) {
        try {
            Bitmap bmp = decodeScaled(uri, 2000);
            int w = bmp.getWidth(), h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            byte[] rgb = new byte[w * h * 3];
            for (int i = 0, j = 0; i < px.length; i++) {
                int c = px[i], a = c >>> 24;
                rgb[j++] = (byte) ((((c >> 16) & 0xFF) * a + 255 * (255 - a)) / 255);
                rgb[j++] = (byte) ((((c >> 8) & 0xFF) * a + 255 * (255 - a)) / 255);
                rgb[j++] = (byte) (((c & 0xFF) * a + 255 * (255 - a)) / 255);
            }
            String json = "{\"fit\":\"cover\",\"opacity\":0.35,\"pages\":" + bgPagesJson() + "}";
            if (mutate(bgCurrentOnly ? currentPage : -1, () -> NexPdfJni.setPageBackground(doc, json, rgb, w, h) > 0)) toast(t("bg_applied"));
        } catch (Exception e) {
            toast(t("action_failed"));
        }
    }

    private static final String[][] UNITS = {{"mm", "0.3527778"}, {"cm", "0.03527778"}, {"in", "0.01388889"}, {"pt", "1"}};

    private String[] measureUnit() {
        String u = getSharedPreferences("nexpdf", MODE_PRIVATE).getString("measure_unit", "mm");
        for (String[] x : UNITS) if (x[0].equals(u)) return x;
        return UNITS[0];
    }

    private void openMeasureSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        box.addView(sheetRow("line", t("measure_distance"), C_ACCENT, v -> { d[0].dismiss(); startMeasure("distance"); }));
        box.addView(sheetRow("square", t("measure_area"), C_ACCENT, v -> { d[0].dismiss(); startMeasure("area"); }));
        box.addView(sheetRow("tune", t("measure_unit") + ": " + measureUnit()[0], C_TEXT, v -> {
            String cur = measureUnit()[0];
            int k = 0;
            for (int i = 0; i < UNITS.length; i++) if (UNITS[i][0].equals(cur)) k = (i + 1) % UNITS.length;
            getSharedPreferences("nexpdf", MODE_PRIVATE).edit().putString("measure_unit", UNITS[k][0]).apply();
            d[0].dismiss();
            openMeasureSheet();
        }));
        TextView head = new TextView(this);
        head.setText(t("measure_saved"));
        head.setTextColor(C_TEXT2);
        head.setTextSize(13f);
        head.setPadding(dp(16), dp(14), dp(16), dp(4));
        box.addView(head);
        int n = 0;
        try {
            JSONArray arr = new JSONArray(NexPdfJni.measurementsJson(doc));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                int page = o.getInt("page");
                String icon = "area".equals(o.optString("kind")) ? "square" : "line";
                box.addView(sheetRow(icon, o.optString("text") + "  ·  p. " + (page + 1), C_TEXT, v -> { d[0].dismiss(); scrollToPage(page, true); }));
                n++;
            }
        } catch (Exception ignored) { }
        if (n == 0) {
            TextView none = new TextView(this);
            none.setText(t("measure_none"));
            none.setTextColor(C_TEXT2);
            none.setPadding(dp(16), dp(4), dp(16), dp(12));
            box.addView(none);
        }
        d[0] = sheet(t("measure"), box);
        d[0].show();
    }

    private void startMeasure(String kind) {
        measureKind = kind;
        syncTouchState();
        toast(t("distance".equals(kind) ? "measure_hint_line" : "measure_hint_box"));
    }

    private void finishMeasure(int page, float[] xy) {
        String kind = measureKind;
        measureKind = null;
        syncTouchState();
        String[] unit = measureUnit();
        StringBuilder pts = new StringBuilder();
        for (int i = 0; i + 1 < xy.length; i += 2) {
            if (pts.length() > 0) pts.append(',');
            pts.append(String.format(Locale.ROOT, "[%.2f,%.2f]", xy[i], xy[i + 1]));
        }
        String json = String.format(Locale.ROOT, "{\"kind\":\"%s\",\"points\":[%s],\"unit\":\"%s\",\"per_point\":%s,\"color\":\"#2F54D6\"}", kind, pts, unit[0], unit[1]);
        String[] out = new String[1];
        if (mutate(page, () -> (out[0] = NexPdfJni.addMeasurement(doc, page, json)) != null)) {
            String text = "";
            try { text = new JSONObject(out[0]).optString("text"); } catch (Exception ignored) { }
            alert().setTitle(t("measure_result")).setMessage(text).setPositiveButton("OK", null).show();
        }
    }

    private void onReplacementImage(Uri uri) {
        int page = pendingImagePage;
        String id = pendingImageId;
        pendingImageId = null;
        if (id == null) return;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is);
            if (bmp == null) throw new java.io.IOException("not an image");
            float k = Math.min(1f, 2400f / Math.max(bmp.getWidth(), bmp.getHeight()));
            int w = Math.max(1, Math.round(bmp.getWidth() * k)), h = Math.max(1, Math.round(bmp.getHeight() * k));
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, w, h, true);
            int[] px = new int[w * h];
            scaled.getPixels(px, 0, w, 0, 0, w, h);
            byte[] rgb = new byte[w * h * 3];
            for (int i = 0, j = 0; i < px.length; i++) {
                int c = px[i], a = (c >>> 24);
                // Transparent pixels are composited on white.
                rgb[j++] = (byte) ((((c >> 16) & 0xFF) * a + 255 * (255 - a)) / 255);
                rgb[j++] = (byte) ((((c >> 8) & 0xFF) * a + 255 * (255 - a)) / 255);
                rgb[j++] = (byte) (((c & 0xFF) * a + 255 * (255 - a)) / 255);
            }
            if (mutate(page, () -> NexPdfJni.replaceImage(doc, page, id, rgb, w, h))) toast(t("image_replaced"));
        } catch (Exception e) {
            toast(t("action_failed"));
        }
    }

    // ── Thumbnails / page editor overlay ───────────────────────────────────
    private void openGrid(boolean edit) {
        gridEditing = edit;
        gridSelection.clear();
        if (edit) gridSelection.add(currentPage);
        renderGrid();
        gridOverlay.setVisibility(View.VISIBLE);
    }

    private void closeGrid() {
        gridOverlay.setVisibility(View.GONE);
        gridOverlay.removeAllViews();
        gridGen++;
    }

    /** Thumbnails of the document at {@link #thumbsVersion} (main thread). */
    private final android.util.LruCache<Integer, Bitmap> thumbs =
        new android.util.LruCache<Integer, Bitmap>((int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 8)) {
            @Override protected int sizeOf(Integer key, Bitmap b) { return b.getByteCount(); }
        };
    private int thumbsVersion = -1;
    /** Bumps when the grid is rebuilt or closed, so queued thumbnails for old cells are skipped. */
    private volatile int gridGen = 0;

    /**
     * Shows page {@code i}'s thumbnail in {@code iv}: from the cache, else rendered on the render
     * thread from the render copy (decoded there too), so opening the grid or toggling a selection
     * never renders on the main thread.
     */
    private void loadThumb(int i, int maxDim, ImageView iv) {
        if (thumbsVersion != docVersion) { thumbs.evictAll(); thumbsVersion = docVersion; }
        Bitmap cached = thumbs.get(i);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        if (!ensureRenderCopy()) {
            byte[] png = NexPdfJni.renderThumbPng(doc, i, maxDim);
            Bitmap b = png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
            if (b != null) { thumbs.put(i, b); iv.setImageBitmap(b); }
            return;
        }
        final int gen = gridGen, ver = docVersion;
        renderExec.execute(() -> {
            if (gen != gridGen || renderDoc == 0L) return;
            byte[] png = NexPdfJni.renderThumbPng(renderDoc, i, maxDim);
            Bitmap b = png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
            if (b == null) return;
            runOnUiThread(() -> {
                if (isDestroyed() || ver != docVersion) return;
                if (thumbsVersion == ver) thumbs.put(i, b);
                if (gen == gridGen) iv.setImageBitmap(b);
            });
        });
    }

    private void renderGrid() {
        gridOverlay.removeAllViews();
        gridGen++;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(C_BAR);
        bar.setElevation(dp(2));
        bar.setPadding(dp(4), 0, dp(8), 0);
        bar.addView(iconButton("close", t("cancel"), v -> closeGrid()));
        TextView title = new TextView(this);
        title.setText(gridEditing ? t("page_editor") : t("thumbnails"));
        title.setTextColor(C_TEXT);
        title.setTextSize(17f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(8), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        if (gridEditing) {
            bar.addView(textButton(t("select_all"), v -> {
                if (gridSelection.size() == pageViews.size()) gridSelection.clear();
                else for (int i = 0; i < pageViews.size(); i++) gridSelection.add(i);
                renderGrid();
            }));
            bar.addView(textButton(t("done"), v -> { gridEditing = false; renderGrid(); }));
        } else {
            bar.addView(textButton(t("edit"), v -> { gridEditing = true; gridSelection.clear(); gridSelection.add(currentPage); renderGrid(); }));
        }
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));

        ScrollView sv = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        int columns = getResources().getDisplayMetrics().widthPixels > dp(600) ? 5 : 3;
        grid.setColumnCount(columns);
        grid.setPadding(dp(8), dp(12), dp(8), dp(12));
        int cellW = (getResources().getDisplayMetrics().widthPixels - dp(16)) / columns;
        int thumbMax = Math.min(400, cellW);
        for (int i = 0; i < pageViews.size(); i++) {
            final int idx = i;
            boolean sel = gridEditing ? gridSelection.contains(i) : i == currentPage;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(8), dp(6), dp(8), dp(6));

            FrameLayout frame = new FrameLayout(this);
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(Color.WHITE);
            fb.setCornerRadius(dp(3));
            fb.setStroke(dp(sel ? 2 : 1), sel ? C_ACCENT : 0x22000000);
            frame.setBackground(fb);
            frame.setPadding(dp(sel ? 2 : 1), dp(sel ? 2 : 1), dp(sel ? 2 : 1), dp(sel ? 2 : 1));
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            PageView tpv = PageView.of(doc, i);
            iv.setMinimumHeight((int) (cellW * Math.min(2.0, tpv.height / Math.max(1.0, tpv.width))) - dp(16));
            loadThumb(i, thumbMax, iv);
            frame.addView(iv, new FrameLayout.LayoutParams(-1, -2));
            if (gridEditing) {
                View badge = new View(this) {
                    final Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    @Override protected void onDraw(Canvas c) {
                        float r = getWidth() / 2f;
                        pp.setStyle(Paint.Style.FILL);
                        pp.setColor(sel ? C_ACCENT : 0xCCFFFFFF);
                        c.drawCircle(r, r, r - dp(1), pp);
                        pp.setStyle(Paint.Style.STROKE);
                        pp.setStrokeWidth(dp(1.5f));
                        pp.setColor(sel ? C_ACCENT : C_DISABLED);
                        c.drawCircle(r, r, r - dp(1), pp);
                    }
                };
                if (sel) {
                    Icon check = new Icon("check", Color.WHITE);
                    badge.setForeground(check);
                    badge.setPadding(dp(3), dp(3), dp(3), dp(3));
                }
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END);
                blp.setMargins(0, dp(6), dp(6), 0);
                frame.addView(badge, blp);
            }
            cell.addView(frame, new LinearLayout.LayoutParams(-1, -2));

            TextView num = new TextView(this);
            num.setText(String.valueOf(i + 1));
            num.setTextSize(12f);
            num.setTextColor(sel ? C_ACCENT : C_TEXT2);
            num.setGravity(Gravity.CENTER);
            num.setPadding(0, dp(6), 0, 0);
            cell.addView(num);

            cell.setOnClickListener(v -> {
                if (gridEditing) {
                    if (!gridSelection.remove(idx)) gridSelection.add(idx);
                    renderGrid();
                } else {
                    closeGrid();
                    scrollToPage(idx, false);
                    onPagesScrolled();
                }
            });
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = cellW;
            grid.addView(cell, glp);
        }
        sv.addView(grid);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        if (gridEditing) {
            LinearLayout actions = new LinearLayout(this);
            actions.setBackgroundColor(C_BAR);
            actions.setElevation(dp(8));
            boolean any = !gridSelection.isEmpty();
            actions.addView(labeledAction("plus", t("insert"), true, v -> {
                mutateStructure(() -> NexPdfJni.addBlankPage(doc));
                renderGrid();
            }));
            actions.addView(labeledAction("copy", t("duplicate"), any, v -> {
                List<Integer> sel = new ArrayList<>(gridSelection);
                Collections.reverse(sel);
                mutateStructure(() -> { boolean ok = true; for (int p : sel) ok &= NexPdfJni.duplicatePage(doc, p); return ok; });
                renderGrid();
            }));
            actions.addView(labeledAction("rotate", t("rotate"), any, v -> {
                List<Integer> sel = new ArrayList<>(gridSelection);
                mutateStructure(() -> { boolean ok = true; for (int p : sel) ok &= NexPdfJni.rotatePage(doc, p, 90); return ok; });
                renderGrid();
            }));
            actions.addView(labeledAction("reverse", t("reverse"), true, v -> {
                mutateStructure(() -> NexPdfJni.reversePages(doc));
                gridSelection.clear();
                renderGrid();
            }));
            actions.addView(labeledAction("trash", t("delete"), any, v -> confirmDeletePages()));
            col.addView(actions, new LinearLayout.LayoutParams(-1, dp(64)));
        }
        gridOverlay.addView(col, new FrameLayout.LayoutParams(-1, -1));
    }

    private void confirmDeletePages() {
        int n = gridSelection.size();
        if (n >= pageViews.size()) { toast(t("keep_one")); return; }
        alert().setTitle(t("delete_title"))
            .setMessage(String.format(Locale.getDefault(), t("delete_msg"), n))
            .setPositiveButton(t("delete"), (d, w) -> {
                List<Integer> sel = new ArrayList<>(gridSelection.descendingSet());
                mutateStructure(() -> { boolean ok = true; for (int p : sel) ok &= NexPdfJni.deletePage(doc, p); return ok; });
                gridSelection.clear();
                renderGrid();
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    // ── More menu ──────────────────────────────────────────────────────────
    private void openMoreSheet() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        Object[][] items = {
            {"folder", t("open"), "open", false, (Runnable) this::openPicker},
            {"pages", t("page_editor"), "pageEditor", true, (Runnable) () -> openGrid(true)},
            {"bookmark", t("bookmarks"), "outline", false, (Runnable) this::openBookmarks},
            {"paperclip", t("attachments"), "attachments", false, (Runnable) this::openAttachments},
            {"info", t("doc_info"), "info", false, (Runnable) this::showDocInfo},
            {"tune", t("properties"), "properties", true, (Runnable) this::openPropertiesDialog},
            {"save", t("save_as"), "share", false, (Runnable) () -> startSave(currentBytes(), docName, "application/pdf")},
            {"lock", t("security"), "security", true, (Runnable) this::openSecurityDialog},
            {"unlock", t("pw_remove"), "security", true, (Runnable) this::confirmRemovePassword},
            {"signature", t("sig_hand"), "handSignature", true, (Runnable) () -> { if (!ANNOT.equals(mode)) setMode(ANNOT); openSignatureSheet(); }},
            {"sign", t("sign"), "digitalSign", true, (Runnable) this::openSignDialog},
            {"shield", t("signatures"), "signatures", false, (Runnable) this::showSignatures},
            {"watermark", t("watermark"), "watermark", true, (Runnable) this::openWatermarkDialog},
            {"header", t("header_footer"), "headerFooter", true, (Runnable) this::openHeaderFooterDialog},
            {"hash", t("bates"), "bates", true, (Runnable) this::openBatesDialog},
            {"layers", t("flatten"), "flatten", true, (Runnable) this::confirmFlatten},
            {"zap", t("optimize"), "compress", true, (Runnable) this::runOptimize},
            {"moon", t("night"), "nightMode", false, (Runnable) this::toggleNight},
            {"book", t("reflow"), "reflow", false, (Runnable) this::openReflow},
            {"ruler", t("measure"), "measure", true, (Runnable) this::openMeasureSheet},
            {"image", t("image_stamp"), "imageStamp", true, (Runnable) this::pickStampImage},
            {"bucket", t("background"), "background", true, (Runnable) this::openBackgroundSheet},
            {"scan", t("ocr"), "ocr", true, (Runnable) this::openOcrDialog},
            {"archive", t("pdfa"), "pdfa", true, (Runnable) this::confirmPdfA},
            {"docx", t("export_docx"), "export", false, (Runnable) () -> startSave(NexPdfJni.toDocx(doc), baseName() + ".docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document")},
            {"docx", t("export_xlsx"), "export", false, (Runnable) () -> startSave(NexPdfJni.toXlsx(doc), baseName() + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")},
            {"docx", t("export_pptx"), "export", false, (Runnable) () -> startSave(NexPdfJni.toPptx(doc), baseName() + ".pptx",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation")},
            {"export", t("export_xfdf"), "export", false, (Runnable) this::exportXfdf},
        };
        boolean prot = isProtected();
        for (Object[] it : items) {
            if ("unlock".equals(it[0]) && !prot) continue;
            String id = (String) it[2];
            if (ui.hidden("menu." + id) || (("open".equals(id) || "share".equals(id)) && ui.hidden(id))) continue;
            if ((Boolean) it[3] && ui.readOnly) continue;
            if ("imageStamp".equals(id) && !ui.annotationToolAllowed("ImageStamp")) continue;
            Runnable r = (Runnable) it[4];
            list.addView(sheetRow((String) it[0], (String) it[1], C_TEXT, v -> { d[0].dismiss(); r.run(); }));
        }
        for (NexPdfUIConfig.CustomItem item : ui.customItems("more", null)) {
            LinearLayout row = sheetRow(NexPdfUIConfig.icon(item.icon), item.title, C_TEXT, v -> { d[0].dismiss(); customTapped(item.id); });
            row.setTag("custom." + item.id);
            list.addView(row);
        }
        d[0] = sheet(null, list);
        d[0].show();
    }

    private void showDocInfo() {
        double pw = NexPdfJni.pageWidth(doc, currentPage), ph = NexPdfJni.pageHeight(doc, currentPage);
        String size = String.format(Locale.getDefault(), "%.0f × %.0f mm", pw / 72 * 25.4, ph / 72 * 25.4);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(8));
        String[][] rows = {
            {t("info_file"), docName},
            {t("info_pages"), String.valueOf(pageViews.size())},
            {t("info_size"), size},
            {t("info_engine"), "NexPDF " + NexPdfJni.version()},
            {t("info_memory"), (NexPdfJni.memoryUsageBytes(doc) / 1024) + " KB"},
        };
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, dp(10), 0, dp(10));
            TextView k = new TextView(this);
            k.setText(r[0]);
            k.setTextColor(C_TEXT2);
            k.setTextSize(14f);
            row.addView(k, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = new TextView(this);
            v.setText(r[1]);
            v.setTextColor(C_TEXT);
            v.setTextSize(14f);
            v.setGravity(Gravity.END);
            row.addView(v, new LinearLayout.LayoutParams(0, -2, 1.4f));
            box.addView(row);
        }
        sheet(t("doc_info"), box).show();
    }

    // ── Bookmarks ──────────────────────────────────────────────────────────
    private void openBookmarks() {
        org.json.JSONArray tree;
        try { tree = new org.json.JSONArray(NexPdfJni.outlinesJson(doc)); } catch (Exception e) { tree = new org.json.JSONArray(); }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        final org.json.JSONArray root = tree;
        if (root.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText(t("bookmarks_empty"));
            empty.setTextColor(C_TEXT2);
            empty.setTextSize(14f);
            empty.setPadding(dp(20), dp(12), dp(20), dp(12));
            list.addView(empty);
        } else {
            addBookmarkRows(list, root, root, 0, d);
        }
        list.addView(sheetRow("plus", t("bookmark_add"), C_ACCENT, v -> { d[0].dismiss(); promptAddBookmark(root); }));
        d[0] = sheet(t("bookmarks"), list);
        d[0].show();
    }

    private void addBookmarkRows(LinearLayout list, org.json.JSONArray root, org.json.JSONArray level, int depth, Dialog[] d) {
        for (int i = 0; i < level.length(); i++) {
            org.json.JSONObject o = level.optJSONObject(i);
            if (o == null) continue;
            final int idx = i;
            int page = o.optInt("page", -1);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20 + depth * 18), 0, dp(20), 0);
            row.setBackground(ripple(false));
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(new Icon("bookmark", depth == 0 ? C_ACCENT : C_TEXT2));
            row.addView(iv, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView tv = new TextView(this);
            tv.setText(o.optString("title"));
            tv.setTextColor(C_TEXT);
            tv.setTextSize(depth == 0 ? 15f : 14f);
            tv.setSingleLine(true);
            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tv.setPadding(dp(14), 0, dp(8), 0);
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView pg = new TextView(this);
            pg.setText(page >= 0 ? String.valueOf(page + 1) : "");
            pg.setTextColor(C_TEXT2);
            pg.setTextSize(13f);
            row.addView(pg);
            row.setOnClickListener(v -> { d[0].dismiss(); if (page >= 0 && page < pageViews.size()) scrollToPage(page, true); });
            row.setOnLongClickListener(v -> {
                alert().setTitle(t("bookmark_delete"))
                    .setMessage(o.optString("title"))
                    .setPositiveButton(t("delete"), (x, w) -> {
                        level.remove(idx);
                        d[0].dismiss();
                        mutate(currentPage, () -> NexPdfJni.setOutlinesJson(doc, root.toString()));
                    })
                    .setNegativeButton(t("cancel"), null)
                    .show();
                return true;
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, dp(48)));
            org.json.JSONArray kids = o.optJSONArray("children");
            if (kids != null) addBookmarkRows(list, root, kids, depth + 1, d);
        }
    }

    private void promptAddBookmark(org.json.JSONArray root) {
        EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(String.format(Locale.getDefault(), t("bookmark_page"), currentPage + 1));
        in.selectAll();
        alert().setTitle(t("bookmark_title"))
            .setView(padded(in))
            .setPositiveButton(t("ok"), (x, w) -> {
                String title = in.getText().toString().trim();
                if (title.isEmpty()) return;
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("title", title);
                    o.put("page", currentPage);
                    root.put(o);
                } catch (org.json.JSONException e) { return; }
                if (mutate(currentPage, () -> NexPdfJni.setOutlinesJson(doc, root.toString()))) openBookmarks();
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    // ── Properties ─────────────────────────────────────────────────────────
    private void openPropertiesDialog() {
        org.json.JSONObject m;
        try { m = new org.json.JSONObject(NexPdfJni.metadataJson(doc)); } catch (Exception e) { m = new org.json.JSONObject(); }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        String[] keys = {"title", "author", "subject", "keywords"};
        EditText[] fields = new EditText[keys.length];
        for (int i = 0; i < keys.length; i++) {
            fields[i] = labeledField(box, t("meta_" + keys[i]), m.isNull(keys[i]) ? "" : m.optString(keys[i]));
        }
        alert().setTitle(t("properties"))
            .setView(padded(box))
            .setPositiveButton(t("apply"), (x, w) -> mutate(-1, () -> NexPdfJni.setMetadata(doc,
                fields[0].getText().toString().trim(), fields[1].getText().toString().trim(),
                fields[2].getText().toString().trim(), fields[3].getText().toString().trim())))
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private EditText labeledField(LinearLayout box, String label, String value) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(C_TEXT2);
        l.setTextSize(12.5f);
        l.setPadding(0, dp(8), 0, 0);
        box.addView(l);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(value);
        e.setTextSize(15f);
        box.addView(e);
        return e;
    }

    // ── Page marks ─────────────────────────────────────────────────────────
    private void openHeaderFooterDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText header = labeledField(box, t("header"), "");
        EditText footer = labeledField(box, t("footer"), t("footer_default"));
        TextView hint = new TextView(this);
        hint.setText(t("header_footer_msg"));
        hint.setTextColor(C_TEXT2);
        hint.setTextSize(12.5f);
        box.addView(hint);
        alert().setTitle(t("header_footer"))
            .setView(padded(box))
            .setPositiveButton(t("apply"), (x, w) -> {
                String h = header.getText().toString().trim(), f = footer.getText().toString().trim();
                if (h.isEmpty() && f.isEmpty()) return;
                mutate(-1, () -> NexPdfJni.addHeaderFooter(doc, h.isEmpty() ? null : h, f.isEmpty() ? null : f, 0));
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private void openBatesDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText prefix = labeledField(box, t("bates_prefix"), "DOC-");
        EditText start = labeledField(box, t("bates_start"), "1");
        start.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText digits = labeledField(box, t("bates_digits"), "6");
        digits.setInputType(InputType.TYPE_CLASS_NUMBER);
        alert().setTitle(t("bates"))
            .setView(padded(box))
            .setPositiveButton(t("apply"), (x, w) -> {
                long st;
                int dg;
                try { st = Long.parseLong(start.getText().toString().trim()); dg = Integer.parseInt(digits.getText().toString().trim()); }
                catch (NumberFormatException e) { toast(t("action_failed")); return; }
                int dgc = Math.max(1, Math.min(dg, 12));
                mutate(-1, () -> NexPdfJni.addBates(doc, prefix.getText().toString(), st, dgc));
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private void confirmFlatten() {
        alert().setTitle(t("flatten"))
            .setMessage(t("flatten_msg"))
            .setPositiveButton(t("flatten"), (x, w) -> {
                int[] n = {0};
                boolean ok = mutate(-1, () -> {
                    int a = NexPdfJni.flattenAnnotations(doc, -1);
                    if (a < 0) return false;
                    int f = NexPdfJni.flattenForms(doc);
                    // Documents without a form are fine; anything else is a real failure.
                    if (f < 0 && !NexPdfJni.lastError().toLowerCase(Locale.ROOT).contains("acroform")) return false;
                    n[0] = a + Math.max(f, 0);
                    return true;
                });
                if (ok) toast(String.format(Locale.getDefault(), t("flatten_done"), n[0]));
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    /** OCR (built-in engine, offline): adds a searchable text layer to scanned pages. */
    private void openOcrDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView help = new TextView(this);
        help.setText(t("ocr_help"));
        help.setTextColor(C_TEXT2);
        help.setTextSize(14f);
        box.addView(help);
        android.widget.RadioGroup scope = new android.widget.RadioGroup(this);
        android.widget.RadioButton all = new android.widget.RadioButton(this);
        all.setText(t("ocr_all"));
        all.setId(View.generateViewId());
        android.widget.RadioButton cur = new android.widget.RadioButton(this);
        cur.setText(t("ocr_current"));
        cur.setId(View.generateViewId());
        scope.addView(all);
        scope.addView(cur);
        scope.check(all.getId());
        box.addView(scope);
        android.widget.CheckBox force = new android.widget.CheckBox(this);
        force.setText(t("ocr_force"));
        box.addView(force);
        alert().setTitle(t("ocr")).setView(box)
            .setNegativeButton(t("cancel"), null)
            .setPositiveButton(t("ocr_run"), (d, w) -> runOcr(cur.isChecked() ? currentPage : -1, force.isChecked()))
            .show();
    }

    private void runOcr(int page, boolean force) {
        byte[] before = currentBytes();
        if (before == null) { toast(t("action_failed")); return; }
        String pw = docPassword;
        int startVersion = docVersion;
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("engine", "builtin");
            o.put("force", force);
            if (page >= 0) o.put("pages", new org.json.JSONArray().put(page));
        } catch (org.json.JSONException ignored) { }
        AlertDialog wait = alert().setMessage(t("ocr_working")).setCancelable(false).show();
        // Recognition takes a few seconds per page: work on a copy off the UI thread, then swap.
        worker.execute(() -> {
            long copy = reopen(before, pw);
            String report = copy == 0L ? null : NexPdfJni.ocrJson(copy, o.toString());
            String why = NexPdfJni.lastError();
            runOnUiThread(() -> {
                // The reader is gone, or its document was replaced meanwhile: the copy is not wanted.
                if (isDestroyed() || docVersion != startVersion) {
                    if (copy != 0L) NexPdfJni.free(copy);
                    if (!isDestroyed()) { wait.dismiss(); toast(t("action_failed")); }
                    return;
                }
                wait.dismiss();
                if (report == null || report.isEmpty()) {
                    if (copy != 0L) NexPdfJni.free(copy);
                    toast(why.contains("license") ? t("license_required") : t("action_failed") + (why.isEmpty() ? "" : ": " + why));
                    return;
                }
                int pages = 0, words = 0, skipped = 0;
                StringBuilder text = new StringBuilder();
                try {
                    org.json.JSONObject r = new org.json.JSONObject(report);
                    pages = r.optInt("pages");
                    words = r.optInt("words");
                    skipped = r.optInt("skipped");
                    org.json.JSONArray arr = r.optJSONArray("text");
                    for (int i = 0; arr != null && i < arr.length(); i++) {
                        if (text.length() > 0) text.append("\n\n");
                        text.append(arr.optString(i));
                    }
                } catch (org.json.JSONException ignored) { }
                if (pages == 0) {
                    NexPdfJni.free(copy);
                    toast(String.format(Locale.getDefault(), t("ocr_nothing"), skipped));
                    return;
                }
                pushUndo(before);
                NexPdfJni.free(doc);
                doc = copy;
                documentEdited();
                int keep = currentPage;
                buildPages();
                currentPage = Math.min(keep, pageViews.size() - 1);
                pagesColumn.post(() -> scrollToPage(currentPage, false));
                updateUndoButtons();
                emitDoc("documentChanged");
                String title = String.format(Locale.getDefault(), t("ocr_done"), words, pages);
                TextView tv = new TextView(this);
                tv.setText(text.toString().trim());
                tv.setTextIsSelectable(true);
                tv.setTextColor(C_TEXT);
                tv.setTextSize(14f);
                tv.setPadding(dp(20), dp(8), dp(20), dp(8));
                android.widget.ScrollView sv = new android.widget.ScrollView(this);
                sv.addView(tv);
                String all = text.toString().trim();
                alert().setTitle(title).setView(sv)
                    .setNeutralButton(t("ocr_copy"), (d, w) -> {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("OCR", all));
                        toast(t("ocr_copied"));
                    })
                    .setPositiveButton(t("done"), null)
                    .show();
            });
        });
    }

    private void runOptimize() {
        String[] report = {""};
        if (!mutate(-1, () -> { report[0] = NexPdfJni.optimize(doc); return !report[0].isEmpty(); })) return;
        try {
            org.json.JSONObject r = new org.json.JSONObject(report[0]);
            toast(String.format(Locale.getDefault(), t("optimize_done"), r.optInt("streams_compressed"), r.optInt("objects_pruned")));
        } catch (org.json.JSONException e) {
            toast(t("saved"));
        }
    }

    // ── Signatures ─────────────────────────────────────────────────────────
    private static final int REQ_CERT = 45;
    private byte[] pendingCert;
    private TextView pendingCertLabel;

    private void openSignDialog() {
        android.content.SharedPreferences prefs = getSharedPreferences("nexpdf", MODE_PRIVATE);
        pendingCert = null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView msg = new TextView(this);
        msg.setText(t("sign_msg"));
        msg.setTextColor(C_TEXT2);
        msg.setTextSize(13.5f);
        box.addView(msg);
        TextView certLabel = new TextView(this);
        certLabel.setText(t("sign_cert_none"));
        certLabel.setTextColor(C_TEXT);
        certLabel.setTextSize(14f);
        certLabel.setPadding(0, dp(12), 0, dp(4));
        box.addView(certLabel);
        pendingCertLabel = certLabel;
        box.addView(textButton(t("sign_cert_pick"), v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_CERT);
        }));
        EditText password = labeledField(box, t("sign_password"), "");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText name = labeledField(box, t("sign_name"), prefs.getString("sign.name", ""));
        EditText reason = labeledField(box, t("sign_reason"), prefs.getString("sign.reason", ""));
        EditText location = labeledField(box, t("sign_location"), prefs.getString("sign.location", ""));
        CheckBox visible = new CheckBox(this);
        visible.setText(t("sign_visible"));
        visible.setChecked(prefs.getBoolean("sign.visible", true));
        box.addView(visible);
        CheckBox tsa = new CheckBox(this);
        tsa.setText(t("sign_tsa"));
        tsa.setChecked(prefs.getBoolean("sign.tsa", false));
        box.addView(tsa);
        EditText tsaUrl = labeledField(box, t("sign_tsa_url"), prefs.getString("sign.tsaUrl", "http://timestamp.digicert.com"));
        CheckBox ltv = new CheckBox(this);
        ltv.setText(t("sign_ltv"));
        ltv.setChecked(prefs.getBoolean("sign.ltv", false));
        box.addView(ltv);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(padded(box));
        AlertDialog dlg = alert().setTitle(t("sign"))
            .setView(sv)
            .setPositiveButton(t("sign_save"), null)
            .setNegativeButton(t("cancel"), null)
            .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pw = password.getText().toString();
            String who = name.getText().toString().trim();
            String cn = "";
            if (pendingCert != null) {
                String info = NexPdfJni.pkcs12InfoJson(pendingCert, pw);
                if (info == null || info.isEmpty()) {
                    String why = NexPdfJni.lastError();
                    if (why.contains("license")) { toast(t("license_required")); return; }
                    password.setError(why.toLowerCase(Locale.ROOT).contains("password") ? t("sign_bad_password") : t("sign_bad_cert"));
                    return;
                }
                try { cn = new org.json.JSONObject(info).optString("common_name"); } catch (org.json.JSONException ignored) { }
            } else if (who.isEmpty()) { name.setError(t("sign_name")); return; }
            String r = reason.getText().toString().trim(), l = location.getText().toString().trim();
            String url = tsaUrl.getText().toString().trim();
            prefs.edit().putString("sign.name", who).putString("sign.reason", r).putString("sign.location", l)
                .putBoolean("sign.visible", visible.isChecked()).putBoolean("sign.tsa", tsa.isChecked())
                .putString("sign.tsaUrl", url).putBoolean("sign.ltv", ltv.isChecked()).apply();
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                if (!who.isEmpty()) o.put("name", who);
                if (!r.isEmpty()) o.put("reason", r);
                if (!l.isEmpty()) o.put("location", l);
                if (tsa.isChecked() && !url.isEmpty()) o.put("tsa_url", url);
                if (ltv.isChecked()) o.put("ltv", true);
                if (visible.isChecked()) o.put("appearance", visibleAppearance());
            } catch (org.json.JSONException ignored) { }
            byte[] cert = pendingCert;
            String label = cn.isEmpty() ? who : cn;
            dlg.dismiss();
            AlertDialog wait = alert().setMessage(t("sign_working")).setCancelable(false).show();
            // TSA and OCSP/CRL go over the network: keep it off the UI thread, on a private copy
            // (the reader's own document may be edited or freed meanwhile).
            onCopy(copy -> {
                byte[] signed = NexPdfJni.signPkcs12(copy, cert, pw, o.toString());
                return new Object[] {signed, NexPdfJni.lastError()};
            }, res -> {
                wait.dismiss();
                byte[] signed = res != null ? (byte[]) res[0] : null;
                String why = res != null ? (String) res[1] : "";
                if (signed == null || signed.length == 0) {
                    toast(why.contains("license") ? t("license_required") : t("action_failed") + (why.isEmpty() ? "" : ": " + why));
                    return;
                }
                toast(String.format(Locale.getDefault(), t("sign_done"), label));
                // Written byte-for-byte: re-saving through the document handle would break the signature.
                startSave(signed, baseName() + "-signed.pdf", "application/pdf");
            });
        }));
        dlg.show();
    }

    /** Box at the bottom right of the current page with the first saved handwritten signature. */
    private org.json.JSONObject visibleAppearance() throws org.json.JSONException {
        PageView pv = PageView.of(doc, currentPage);
        double pw = pv.width, ph = pv.height;
        double w = Math.min(230, pw - 72), h = 70, m = 36;
        // Bottom right of the page as displayed (display points), mapped to PDF space.
        double[] r = pv.rectToPdf(1, pw - m - w, ph - m - h, pw - m, ph - m);
        org.json.JSONObject ap = new org.json.JSONObject();
        ap.put("page", currentPage);
        ap.put("rect", new org.json.JSONArray().put(r[0]).put(r[1]).put(r[2]).put(r[3]));
        ap.put("text", t("sign_ap_text"));
        org.json.JSONArray sigs = savedSignatures();
        org.json.JSONObject hand = sigs.length() > 0 ? sigs.optJSONObject(0) : null;
        org.json.JSONArray strokes = hand == null ? null : hand.optJSONArray("s");
        if (strokes != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < strokes.length(); i++) {
                org.json.JSONArray st = strokes.optJSONArray(i);
                if (st == null || st.length() < 2) continue;
                if (sb.length() > 0) sb.append('|');
                for (int k = 0; k + 1 < st.length(); k += 2) {
                    if (k > 0) sb.append(';');
                    sb.append(String.format(Locale.ROOT, "%.4f,%.4f", st.optDouble(k), st.optDouble(k + 1)));
                }
            }
            if (sb.length() > 0) ap.put("ink", sb.toString());
        }
        return ap;
    }

    private void onCertPicked(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new java.io.IOException("no stream");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = is.read(buf)) > 0; ) bos.write(buf, 0, n);
            pendingCert = bos.toByteArray();
            if (pendingCertLabel != null) pendingCertLabel.setText(displayName(uri));
        } catch (Exception e) {
            toast(t("sign_bad_cert"));
        }
    }

    private void showSignatures() {
        if (openedBytes == null) { toast(t("signatures_none")); return; }
        org.json.JSONArray sigs;
        try { sigs = new org.json.JSONArray(NexPdfJni.verifySignaturesJson(openedBytes)); }
        catch (Exception e) {
            String why = NexPdfJni.lastError();
            toast(why.contains("license") ? t("license_required") : t("signatures_none"));
            return;
        }
        if (sigs.length() == 0) { toast(t("signatures_none")); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(8));
        for (int i = 0; i < sigs.length(); i++) {
            org.json.JSONObject s = sigs.optJSONObject(i);
            if (s == null) continue;
            boolean ok = s.optBoolean("digest_ok") && s.optBoolean("signature_ok");
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.TOP);
            row.setPadding(0, dp(10), 0, dp(10));
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(new Icon(ok ? "check" : "shield", ok ? 0xFF2F9E44 : 0xFFD92D20));
            row.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(14), 0, 0, 0);
            TextView who = new TextView(this);
            who.setText(s.optString("signer"));
            who.setTextColor(C_TEXT);
            who.setTextSize(15f);
            who.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            col.addView(who);
            TextView st = new TextView(this);
            String level = s.isNull("level") ? "" : " · " + t("sig_level") + " " + s.optString("level");
            st.setText((ok ? t("sig_valid") : t("sig_invalid")) + level);
            st.setTextColor(ok ? 0xFF2F9E44 : 0xFFD92D20);
            st.setTextSize(13f);
            col.addView(st);
            StringBuilder d = new StringBuilder();
            if (!s.isNull("signing_time")) d.append(t("sig_time")).append(": ").append(s.optString("signing_time")).append('\n');
            if (s.optBoolean("timestamp")) {
                d.append(t("sig_tsa")).append(": ").append(s.optBoolean("timestamp_ok") ? t("sig_tsa_ok") : t("sig_tsa_bad"));
                if (!s.isNull("timestamp_time")) d.append(" · ").append(s.optString("timestamp_time"));
                if (!s.optString("timestamp_authority").isEmpty()) d.append(" · ").append(s.optString("timestamp_authority"));
                d.append('\n');
            }
            org.json.JSONArray chain = s.optJSONArray("chain");
            int nc = chain == null ? 0 : chain.length();
            d.append(String.format(Locale.getDefault(), t("sig_chain"), nc)).append(" · ")
                .append(s.optBoolean("self_signed") ? t("sig_self_signed") : s.optBoolean("chain_ok") ? t("sig_chain_ok") : t("sig_chain_bad")).append('\n');
            d.append(t("sig_revocation")).append(": ").append(t("rev_" + s.optString("revocation", "not_checked"))).append('\n');
            d.append(s.optString("algorithm"));
            if (!s.optBoolean("covers_whole_document")) d.append('\n').append(t("sig_partial"));
            TextView det = new TextView(this);
            det.setText(d.toString().trim());
            det.setTextColor(C_TEXT2);
            det.setTextSize(12.5f);
            det.setPadding(0, dp(4), 0, 0);
            col.addView(det);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            box.addView(row);
        }
        TextView hint = new TextView(this);
        hint.setText(t("sig_saved_hint"));
        hint.setTextColor(C_TEXT2);
        hint.setTextSize(12.5f);
        box.addView(hint);
        if (sigs.length() > 0) box.addView(sheetRow("shield", t("sig_add_ltv"), C_ACCENT, v -> addLtvToOpened()));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        sheet(t("signatures"), sv).show();
    }

    private void addLtvToOpened() {
        byte[] src = openedBytes;
        AlertDialog wait = alert().setMessage(t("sign_working")).setCancelable(false).show();
        worker.execute(() -> {
            byte[] out = NexPdfJni.addLtv(src);
            String why = NexPdfJni.lastError();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                wait.dismiss();
                if (out == null || out.length == 0) { toast(t("action_failed") + (why.isEmpty() ? "" : ": " + why)); return; }
                startSave(out, baseName() + "-ltv.pdf", "application/pdf");
            });
        });
    }

    private void exportXfdf() {
        String xfdf = NexPdfJni.exportXfdf(doc);
        if (xfdf.isEmpty()) {
            String why = NexPdfJni.lastError();
            toast(why.contains("license") ? t("license_required") : t("action_failed"));
            return;
        }
        startSave(xfdf.getBytes(java.nio.charset.StandardCharsets.UTF_8), baseName() + ".xfdf", "application/vnd.adobe.xfdf");
    }

    // ── Handwritten signature (finger / stylus) ────────────────────────────
    private org.json.JSONObject pendingSignature;

    private org.json.JSONArray savedSignatures() {
        try { return new org.json.JSONArray(getSharedPreferences("nexpdf", MODE_PRIVATE).getString("signatures", "[]")); }
        catch (org.json.JSONException e) { return new org.json.JSONArray(); }
    }

    private void storeSignatures(org.json.JSONArray arr) {
        getSharedPreferences("nexpdf", MODE_PRIVATE).edit().putString("signatures", arr.toString()).apply();
    }

    /** List of saved signatures plus "Create signature". */
    private void openSignatureSheet() {
        org.json.JSONArray sigs = savedSignatures();
        if (sigs.length() == 0) { openSignaturePad(); return; }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        TextView hint = new TextView(this);
        hint.setText(t("sig_saved_list"));
        hint.setTextColor(C_TEXT2);
        hint.setTextSize(13f);
        hint.setPadding(dp(20), 0, dp(20), dp(8));
        list.addView(hint);
        for (int i = 0; i < sigs.length(); i++) {
            org.json.JSONObject sig = sigs.optJSONObject(i);
            if (sig == null) continue;
            final int idx = i;
            View preview = new View(this) {
                @Override protected void onDraw(Canvas c) {
                    SignaturePadView.drawSaved(c, sig, new android.graphics.RectF(dp(12), dp(8), getWidth() - dp(12), getHeight() - dp(8)));
                }
            };
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setStroke(dp(1), 0xFFE2E4E8);
            bg.setCornerRadius(dp(10));
            preview.setBackground(bg);
            preview.setOnClickListener(v -> { d[0].dismiss(); armSignature(sig); });
            preview.setOnLongClickListener(v -> {
                alert().setTitle(t("sig_delete"))
                    .setPositiveButton(t("delete"), (x, w) -> {
                        org.json.JSONArray now = savedSignatures();
                        now.remove(idx);
                        storeSignatures(now);
                        d[0].dismiss();
                        openSignatureSheet();
                    })
                    .setNegativeButton(t("cancel"), null)
                    .show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(84));
            lp.setMargins(dp(20), dp(4), dp(20), dp(6));
            list.addView(preview, lp);
        }
        list.addView(sheetRow("plus", t("sig_new"), C_ACCENT, v -> { d[0].dismiss(); openSignaturePad(); }));
        d[0] = sheet(t("sig_title"), list);
        d[0].show();
    }

    private void openSignaturePad() {
        Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF4F5F7);
        root.setPadding(0, insetTop, 0, insetBottom);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), 0, dp(12), 0);
        bar.setBackgroundColor(Color.WHITE);
        bar.addView(iconButton("close", t("cancel"), v -> dlg.dismiss()));
        TextView title = new TextView(this);
        title.setText(t("sig_draw"));
        title.setTextColor(C_TEXT);
        title.setTextSize(17f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(8), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView save = new TextView(this);
        save.setText(t("sig_save"));
        save.setTextColor(Color.WHITE);
        save.setTextSize(15f);
        save.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        save.setPadding(dp(18), dp(8), dp(18), dp(8));
        save.setBackground(round(C_ACCENT, dp(18)));
        bar.addView(save);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));

        SignaturePadView pad = new SignaturePadView(this, t("sig_here"));
        FrameLayout padWrap = new FrameLayout(this);
        padWrap.setPadding(dp(16), dp(16), dp(16), dp(8));
        GradientDrawable card = new GradientDrawable();
        card.setColor(Color.WHITE);
        card.setCornerRadius(dp(12));
        card.setStroke(dp(1), 0xFFE2E4E8);
        pad.setBackground(card);
        padWrap.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        root.addView(padWrap, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Colour dots, thickness and clear.
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(dp(16), dp(4), dp(16), dp(12));
        int[] colors = {0xFF1D1B18, 0xFF2557D6, 0xFFE5372B};
        List<View> dots = new ArrayList<>();
        for (int c : colors) {
            View dot = new View(this);
            dot.setBackground(round(c, dp(14)));
            dot.setOnClickListener(v -> {
                pad.setInkColor(c);
                for (View o : dots) { o.setScaleX(o == v ? 1.25f : 1f); o.setScaleY(o == v ? 1.25f : 1f); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.rightMargin = dp(14);
            tools.addView(dot, lp);
            dots.add(dot);
        }
        dots.get(0).setScaleX(1.25f);
        dots.get(0).setScaleY(1.25f);
        SeekBar thick = new SeekBar(this);
        thick.setMax(8);
        thick.setProgress(2);
        thick.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int v, boolean user) { pad.setStrokeWidthPx(dp(1) * (1.6f + v * 0.5f)); }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        tools.addView(thick, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView clear = new TextView(this);
        clear.setText(t("sig_clear"));
        clear.setTextColor(C_ACCENT);
        clear.setTextSize(15f);
        clear.setPadding(dp(12), dp(8), dp(4), dp(8));
        clear.setOnClickListener(v -> pad.clear());
        tools.addView(clear);
        root.addView(tools);

        save.setOnClickListener(v -> {
            if (pad.isEmpty()) { toast(t("sig_here")); return; }
            try {
                org.json.JSONObject sig = pad.export();
                org.json.JSONArray all = savedSignatures();
                all.put(sig);
                while (all.length() > 6) all.remove(0);
                storeSignatures(all);
                dlg.dismiss();
                armSignature(sig);
            } catch (org.json.JSONException e) {
                toast(t("action_failed"));
            }
        });
        dlg.setContentView(root);
        dlg.show();
    }

    /** Selects the signature tool with {@code sig}; the next tap on a page places it. */
    private void armSignature(org.json.JSONObject sig) {
        pendingSignature = sig;
        annotTool = "Signature";
        clearAnnotSelection();
        onToolChanged(t("sig_place"));
    }

    /** Places the armed signature centred on display point (x, y) (points, top-left origin). */
    private void placeSignature(int page, float x, float y) {
        if (pendingSignature == null) { openSignatureSheet(); return; }
        PageView pv = PageView.of(doc, page);
        double pw = pv.width, ph = pv.height;
        double aspect = Math.max(0.3, pendingSignature.optDouble("a", 3));
        float w = 150f, h = (float) (w / aspect);
        if (h > 70f) { h = 70f; w = (float) (h * aspect); }
        float left = (float) Math.max(4, Math.min(pw - w - 4, x - w / 2));
        float top = (float) Math.max(4, Math.min(ph - h - 4, y - h / 2));
        String[] ink = SignaturePadView.toPdfStrokes(pendingSignature, pv, left, top, w, h);
        String color = pendingSignature.optString("c", "#1D1B18");
        double width = Double.parseDouble(ink[1]);
        if (mutate(page, () -> NexPdfJni.addInkSignature(doc, page, color, width, ink[0]))) {
            toast(t("sig_added"));
            // Back to selection so the signature can be dragged into place.
            annotTool = "Select";
            onToolChanged(t("hint_select"));
        }
    }

    // ── Attachments ────────────────────────────────────────────────────────
    private static final int REQ_ATTACH = 43;
    private static final int REQ_FORMDATA = 44;

    // ── Form filling (keystroke / validate / calculate scripts run in the core) ──
    private void openFillFields() {
        org.json.JSONArray fields;
        try { fields = new org.json.JSONArray(NexPdfJni.formFieldsJson(doc)); }
        catch (Exception ex) {
            String why = NexPdfJni.lastError();
            toast(why.contains("license") ? t("license_required") : t("action_failed"));
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] d = new Dialog[1];
        int shown = 0;
        for (int i = 0; i < fields.length(); i++) {
            org.json.JSONObject f = fields.optJSONObject(i);
            if (f == null) continue;
            String kind = f.optString("kind");
            if ("signature".equals(kind) && !f.optBoolean("signed") && !f.optBoolean("read_only")) {
                FormField sf = FormField.parse(f);
                shown++;
                box.addView(sheetRow("f_signature", sf.name + "   ·   " + t("sig_add_title"), C_TEXT, v -> { d[0].dismiss(); openFieldSignature(sf); }));
                continue;
            }
            if ("button".equals(kind) || "signature".equals(kind)) continue;
            shown++;
            String name = f.optString("name");
            boolean calc = f.optBoolean("calculated") || f.optBoolean("read_only");
            String value = f.isNull("value") ? "" : String.valueOf(f.opt("value"));
            if (f.opt("value") instanceof org.json.JSONArray) {
                org.json.JSONArray arr = f.optJSONArray("value");
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < arr.length(); k++) { if (k > 0) sb.append(", "); sb.append(arr.optString(k)); }
                value = sb.toString();
            }
            String shownValue = f.optString("display", value);
            if ("checkbox".equals(kind)) shownValue = f.optBoolean("value") ? "✓" : "—";
            String label = name + "   ·   " + (shownValue.isEmpty() ? "—" : shownValue) + (calc ? "   (" + t("calculated") + ")" : "");
            String raw = value;
            box.addView(sheetRow("checkbox".equals(kind) ? "f_checkbox" : "radio".equals(kind) ? "f_radio" : "f_text", label, calc ? C_TEXT2 : C_TEXT, v -> {
                if (calc) { toast(t("calculated")); return; }
                if ("checkbox".equals(kind)) {
                    boolean next = !f.optBoolean("value");
                    if (mutate(-1, () -> NexPdfJni.fillFormField(doc, name, next ? "true" : "false"))) { d[0].dismiss(); openFillFields(); }
                    return;
                }
                EditText in = new EditText(this);
                in.setSingleLine(true);
                in.setText(raw);
                in.selectAll();
                alert().setTitle(name).setView(padded(in))
                    .setPositiveButton(t("apply"), (x, w) -> {
                        String nv = in.getText().toString();
                        if (mutate(-1, () -> NexPdfJni.fillFormField(doc, name, nv))) { d[0].dismiss(); openFillFields(); }
                    })
                    .setNegativeButton(t("cancel"), null).show();
            }));
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(t("no_fields"));
            empty.setTextColor(C_TEXT2);
            empty.setPadding(dp(20), dp(8), dp(20), dp(12));
            box.addView(empty);
        }
        box.addView(sheetRow("export", t("export_fdf"), C_ACCENT, v -> { d[0].dismiss(); exportFormData(true); }));
        box.addView(sheetRow("export", t("export_form_xfdf"), C_ACCENT, v -> { d[0].dismiss(); exportFormData(false); }));
        box.addView(sheetRow("plus", t("import_form"), C_ACCENT, v -> {
            d[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_FORMDATA);
        }));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        d[0] = sheet(t("fill_fields"), sv);
        d[0].show();
    }

    private void exportFormData(boolean fdf) {
        String pdfName = baseName() + ".pdf";
        byte[] data = fdf ? NexPdfJni.exportFormFdf(doc, pdfName)
            : NexPdfJni.exportFormXfdf(doc, pdfName).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (data == null || data.length == 0) {
            String why = NexPdfJni.lastError();
            toast(why.contains("license") ? t("license_required") : t("action_failed"));
            return;
        }
        startSave(data, baseName() + (fdf ? ".fdf" : ".xfdf"), fdf ? "application/vnd.fdf" : "application/vnd.adobe.xfdf");
    }

    private void importFormData(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new java.io.IOException("no stream");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = is.read(buf)) > 0; ) bos.write(buf, 0, n);
            byte[] data = bos.toByteArray();
            String text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
            final int[] count = {0};
            boolean ok = mutate(-1, () -> {
                if (text.startsWith("%FDF-")) count[0] = NexPdfJni.importFormFdf(doc, data);
                else if (text.trim().startsWith("{")) count[0] = NexPdfJni.importFormJson(doc, text);
                else count[0] = NexPdfJni.importFormXfdf(doc, text);
                return count[0] >= 0;
            });
            if (ok) toast(t("form_imported").replace("{n}", String.valueOf(count[0])));
        } catch (Exception ex) {
            toast(t("action_failed"));
        }
    }

    private void openAttachments() {
        org.json.JSONArray list;
        try { list = new org.json.JSONArray(NexPdfJni.attachmentsJson(doc)); } catch (Exception e) { list = new org.json.JSONArray(); }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Dialog[] d = new Dialog[1];
        TextView hint = new TextView(this);
        hint.setText(list.length() == 0 ? t("att_none") : t("att_hint"));
        hint.setTextColor(C_TEXT2);
        hint.setTextSize(13.5f);
        hint.setPadding(dp(20), dp(4), dp(20), dp(8));
        box.addView(hint);
        for (int i = 0; i < list.length(); i++) {
            org.json.JSONObject a = list.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name");
            boolean onPage = !a.isNull("page");
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), dp(8), dp(20), dp(8));
            row.setBackground(ripple(false));
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(new Icon("paperclip", C_TEXT2));
            row.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(16), 0, 0, 0);
            TextView n = new TextView(this);
            n.setText(name);
            n.setTextColor(C_TEXT);
            n.setTextSize(15f);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            col.addView(n);
            TextView meta = new TextView(this);
            String sub = humanSize(a.optLong("size"));
            if (onPage) sub += " · " + String.format(Locale.getDefault(), t("att_page"), a.optInt("page") + 1);
            if (!a.isNull("description")) sub += " · " + a.optString("description");
            meta.setText(sub);
            meta.setTextColor(C_TEXT2);
            meta.setTextSize(12.5f);
            col.addView(meta);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            String mime = a.isNull("mime") ? "application/octet-stream" : a.optString("mime");
            row.setOnClickListener(v -> {
                d[0].dismiss();
                byte[] data = NexPdfJni.attachmentData(doc, name);
                if (data == null) { toast(t("action_failed")); return; }
                startSave(data, name, mime);
            });
            if (!onPage) row.setOnLongClickListener(v -> {
                alert().setTitle(t("att_delete")).setMessage(name)
                    .setPositiveButton(t("delete"), (x, w) -> { d[0].dismiss(); mutate(-1, () -> NexPdfJni.removeAttachment(doc, name)); })
                    .setNegativeButton(t("cancel"), null).show();
                return true;
            });
            box.addView(row);
        }
        box.addView(sheetRow("plus", t("att_add"), C_ACCENT, v -> {
            d[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_ATTACH);
        }));
        d[0] = sheet(t("attachments"), box);
        d[0].show();
    }

    private static String humanSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.getDefault(), "%.1f KB", b / 1024.0);
        return String.format(Locale.getDefault(), "%.1f MB", b / (1024.0 * 1024));
    }

    private void attachUri(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new java.io.IOException("no stream");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = is.read(buf)) > 0; ) bos.write(buf, 0, n);
            String name = displayName(uri);
            String mime = getContentResolver().getType(uri);
            byte[] data = bos.toByteArray();
            if (mutate(-1, () -> NexPdfJni.addAttachment(doc, name, data, mime, null))) toast(t("att_added"));
        } catch (Exception ex) {
            toast(t("action_failed"));
        }
    }

    private void openWatermarkDialog() {
        EditText in = new EditText(this);
        in.setText(t("watermark_default"));
        in.selectAll();
        alert().setTitle(t("watermark_text"))
            .setView(padded(in))
            .setPositiveButton(t("apply"), (d, w) -> {
                String text = in.getText().toString().trim();
                if (text.isEmpty()) return;
                if (mutate(-1, () -> NexPdfJni.addWatermark(doc, text))) toast(t("watermark_done"));
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private void confirmPdfA() {
        alert().setTitle(t("pdfa"))
            .setMessage(t("pdfa_msg"))
            .setPositiveButton(t("apply"), (d, w) -> { if (mutate(-1, () -> NexPdfJni.convertPdfA(doc))) toast(t("pdfa_done")); })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private void openSecurityDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView msg = new TextView(this);
        msg.setText(t("security_msg"));
        msg.setTextColor(C_TEXT2);
        msg.setTextSize(14f);
        box.addView(msg);
        EditText pw1 = passwordField(t("password"));
        EditText pw2 = passwordField(t("password_confirm"));
        box.addView(pw1);
        box.addView(pw2);
        AlertDialog dlg = alert().setTitle(t("security"))
            .setView(padded(box))
            .setPositiveButton(t("save_as"), null)
            .setNegativeButton(t("cancel"), null)
            .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = pw1.getText().toString(), b = pw2.getText().toString();
            if (a.length() < 6) { pw1.setError(t("password_short")); return; }
            if (!a.equals(b)) { pw2.setError(t("password_mismatch")); return; }
            dlg.dismiss();
            saveEncryptedCopy(a);
        }));
        dlg.show();
    }

    /** Encrypts a throw-away copy so the document on screen stays editable. */
    private void saveEncryptedCopy(String password) {
        byte[] plain = currentBytes();
        long copy = reopen(plain, docPassword);
        if (copy == 0L) { toast(t("action_failed")); return; }
        try {
            if (!NexPdfJni.encryptAes256(copy, password, password)) { toast(t("action_failed")); return; }
            startSave(NexPdfJni.saveBytes(copy), baseName() + "-protected.pdf", "application/pdf");
        } finally {
            NexPdfJni.free(copy);
        }
    }

    // ── File I/O ───────────────────────────────────────────────────────────
    private void openPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/epub+zip", "application/x-fictionbook+xml", "application/x-cbz", "application/vnd.comicbook+zip",
            "application/vnd.ms-xpsdocument", "application/oxps",
            "image/jpeg", "image/png", "image/tiff"});
        startActivityForResult(i, REQ_OPEN);
    }

    private void startSave(byte[] bytes, String name, String mime) {
        if (bytes == null || bytes.length == 0) { toast(t("save_failed")); return; }
        pendingSave = bytes;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, REQ_SAVE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SIG_IMAGE) {
            java.util.function.Consumer<Bitmap> done = pendingSigImage;
            pendingSigImage = null;
            Bitmap bmp = null;
            if (res == RESULT_OK && data != null && data.getData() != null) {
                try { bmp = decodeScaled(data.getData(), SignatureImages.MAX_SIDE); } catch (Exception e) { toast(t("action_failed")); }
            }
            if (done != null) done.accept(bmp);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) { pendingSave = null; return; }
        Uri uri = data.getData();
        if (req == REQ_ATTACH) {
            attachUri(uri);
        } else if (req == REQ_FORMDATA) {
            importFormData(uri);
        } else if (req == REQ_IMAGE) {
            onReplacementImage(uri);
        } else if (req == REQ_STAMP) {
            onStampImage(uri);
        } else if (req == REQ_BG) {
            onBackgroundImage(uri);
        } else if (req == REQ_CERT) {
            onCertPicked(uri);
        } else if (req == REQ_OPEN) {
            openUri(uri, false);
        } else if (req == REQ_SAVE && pendingSave != null) {
            try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                if (os == null) throw new java.io.IOException("no stream");
                os.write(pendingSave);
                toast(t("saved"));
            } catch (Exception ex) {
                toast(t("save_failed"));
            } finally {
                pendingSave = null;
            }
        }
    }

    /** Starts opening the intent's document; false when the intent carries none. */
    private boolean openFromIntent(Intent intent, boolean launch) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return false;
        openUri(intent.getData(), launch);
        return true;
    }

    private static boolean isPicture(byte[] b) {
        if (b.length < 4) return false;
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF, b2 = b[2] & 0xFF, b3 = b[3] & 0xFF;
        return (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) || (b0 == 0x89 && b1 == 'P' && b2 == 'N' && b3 == 'G')
            || (b0 == 'I' && b1 == 'I' && b2 == 42 && b3 == 0) || (b0 == 'M' && b1 == 'M' && b2 == 0 && b3 == 42);
    }

    /** Reads, opens and (for Office files, books, comics and pictures) converts {@code uri} off the main thread. */
    private void openUri(Uri uri, boolean launch) {
        android.content.ContentResolver cr = getContentResolver();
        openAsync(() -> {
            byte[] raw;
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) return Opened.failed("open_failed");
                raw = readAll(is);
            }
            return openRaw(raw, displayName(uri), true);
        }, launch, false);
    }

    /** Asks for the password of a protected PDF and opens it. */
    private void askPassword(byte[] raw, String name, boolean wrong, boolean launch, boolean modified) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView msg = new TextView(this);
        msg.setText(String.format(t("pw_msg"), name));
        msg.setTextColor(C_TEXT2);
        msg.setTextSize(14f);
        box.addView(msg);
        if (wrong) {
            TextView err = new TextView(this);
            err.setText(t("pw_wrong"));
            err.setTextColor(0xFFD92D20);
            err.setTextSize(13f);
            err.setPadding(0, dp(6), 0, 0);
            box.addView(err);
        }
        EditText pw = passwordField(t("password"));
        box.addView(pw);
        AlertDialog dlg = alert().setTitle(t("pw_title"))
            .setView(padded(box))
            .setPositiveButton(t("pw_open"), (d, w) -> {
                String password = pw.getText().toString();
                int ticket = ++openTicket;
                showLoading(true);
                worker.execute(() -> {
                    long h = NexPdfJni.openBytesWithPassword(raw, password);
                    String why = NexPdfJni.lastError();
                    runOnUiThread(() -> {
                        if (isDestroyed() || ticket != openTicket) { if (h != 0L) NexPdfJni.free(h); return; }
                        showLoading(false);
                        if (h == 0L) {
                            if ("incorrect password".equals(why)) askPassword(raw, name, true, launch, modified);
                            else toast(t("open_failed"));
                            return;
                        }
                        Opened o = new Opened();
                        o.handle = h;
                        o.raw = raw;
                        o.name = name;
                        o.password = password;
                        finishOpen(o, launch, modified);
                    });
                });
            })
            .setNegativeButton(t("cancel"), null)
            .create();
        dlg.setOnShowListener(x -> { pw.requestFocus(); dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); });
        dlg.show();
    }

    private boolean isProtected() {
        return NexPdfJni.securityJson(doc).contains("\"encrypted\":true");
    }

    private void confirmRemovePassword() {
        alert().setTitle(t("pw_remove"))
            .setMessage(t("pw_remove_msg"))
            .setPositiveButton(t("apply"), (d, w) -> {
                if (NexPdfJni.removePassword(doc, null)) { passwordRemoved(); return; }
                // Opened with the user password: ask for the owner password.
                EditText pw = passwordField(t("pw_owner"));
                alert().setTitle(t("pw_remove"))
                    .setView(padded(pw))
                    .setPositiveButton(t("apply"), (d2, w2) -> {
                        if (NexPdfJni.removePassword(doc, pw.getText().toString())) passwordRemoved();
                        else toast(t("pw_wrong"));
                    })
                    .setNegativeButton(t("cancel"), null)
                    .show();
            })
            .setNegativeButton(t("cancel"), null)
            .show();
    }

    private void passwordRemoved() {
        documentEdited();
        refreshAllPages();
        emitDoc("documentChanged");
        toast(t("pw_removed"));
    }

    /** Makes {@code h} the reader's document (main thread); the caller then calls {@link #buildPages}. */
    private void adoptDocument(long h, byte[] raw, String name, String password) {
        openedBytes = raw;
        if (doc != 0L) NexPdfJni.free(doc);
        doc = h;
        docPassword = password;
        docName = name;
        docModified = false;
        currentPage = 0;
        markDocChanged();
        clearHistory(undoStack);
        clearHistory(redoStack);
        updateUndoButtons();
        hitsByPage.clear();
        hitOrder.clear();
        hitIdx = -1;
        lastEmittedPage = -1;
        if (titleView != null) { setMode(initialMode()); }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String s = c.getString(0);
                if (s != null && !s.isEmpty()) return s;
            }
        } catch (Exception ignored) { }
        String last = uri.getLastPathSegment();
        return last != null ? last : "document.pdf";
    }

    private String baseName() {
        int dot = docName.lastIndexOf('.');
        return dot > 0 ? docName.substring(0, dot) : docName;
    }

    // ── UI building blocks ─────────────────────────────────────────────────
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private static String hex(int argb) { return String.format("#%06X", argb & 0xFFFFFF); }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private GradientDrawable outlined() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_SURFACE);
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), dark ? 0x33FFFFFF : 0x26000000);
        return g;
    }

    private GradientDrawable swatch(int color, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(selected ? 3 : 1), selected ? C_ACCENT : 0x33000000);
        return g;
    }

    private RippleDrawable ripple(boolean oval) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        if (oval) mask.setShape(GradientDrawable.OVAL); else mask.setCornerRadius(dp(8));
        return new RippleDrawable(ColorStateList.valueOf(0x1F000000), null, mask);
    }

    private ImageView iconButton(String icon, String label, View.OnClickListener onClick) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(new Icon(icon, C_TEXT));
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        b.setBackground(ripple(true));
        b.setContentDescription(label);
        if (Build.VERSION.SDK_INT >= 26) b.setTooltipText(label);
        b.setOnClickListener(onClick);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return b;
    }

    private ImageView toolButton(String icon, String label, boolean selected, View.OnClickListener onClick) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(new Icon(icon, selected ? C_ACCENT : C_TEXT));
        b.setPadding(dp(9), dp(9), dp(9), dp(9));
        if (selected) {
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1F000000), round(C_ACCENT_SOFT, dp(8)), null));
        } else {
            b.setBackground(ripple(false));
        }
        b.setContentDescription(label);
        b.setSelected(selected);
        if (Build.VERSION.SDK_INT >= 26) b.setTooltipText(label);
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
        lp.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void setEnabledLook(ImageView b, boolean enabled) {
        b.setEnabled(enabled);
        ((Icon) b.getDrawable()).setColor(enabled ? C_TEXT : C_DISABLED);
    }

    private View labeledAction(String icon, String label, boolean enabled, View.OnClickListener onClick) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(false));
        int col = enabled ? C_TEXT : C_DISABLED;
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, icon.equals("trash") && enabled ? C_DANGER : col));
        b.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(11f);
        tv.setTextColor(icon.equals("trash") && enabled ? C_DANGER : col);
        tv.setPadding(0, dp(3), 0, 0);
        tv.setSingleLine(true);
        b.addView(tv);
        b.setEnabled(enabled);
        if (enabled) b.setOnClickListener(onClick);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
        return b;
    }

    private TextView textButton(String label, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(C_ACCENT);
        tv.setTextSize(15f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        tv.setBackground(ripple(false));
        tv.setOnClickListener(onClick);
        return tv;
    }

    private TextView primaryButton(String label, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15f);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(C_ACCENT, dp(10)), null));
        tv.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView label(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(C_TEXT2);
        tv.setTextSize(13f);
        tv.setPadding(0, dp(14), 0, dp(8));
        return tv;
    }

    private LinearLayout sheetRow(String icon, String label, int color, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), 0, dp(20), 0);
        row.setMinimumHeight(dp(52));
        row.setBackground(ripple(false));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, color == C_TEXT ? C_TEXT2 : color));
        row.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(15.5f);
        tv.setTextColor(color);
        tv.setPadding(dp(18), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(onClick);
        row.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(52)));
        return row;
    }

    /** Bottom sheet: rounded top, drag handle, optional title. */
    private Dialog sheet(String title, View content) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_SURFACE);
        float r = dp(16);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        box.setPadding(0, dp(8), 0, dp(12) + insetBottom);

        View handle = new View(this);
        handle.setBackground(round(0x33000000, dp(2)));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(36), dp(4));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = dp(6);
        box.addView(handle, hl);

        if (title != null) {
            TextView tv = new TextView(this);
            tv.setText(title);
            tv.setTextColor(C_TEXT);
            tv.setTextSize(16f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setPadding(dp(20), dp(8), dp(20), dp(8));
            box.addView(tv);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        box.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(box);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setDimAmount(0.32f);
        }
        return d;
    }

    private AlertDialog.Builder alert() {
        return new AlertDialog.Builder(this, alertTheme());
    }

    private View padded(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(22), dp(8), dp(22), 0);
        f.addView(v);
        return f;
    }

    private EditText passwordField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setSingleLine(true);
        return e;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
    }

    private Toast lastToast;

    private void toast(String msg) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
        lastToast.show();
    }

    private String sampleHtml() {
        return "<h1>NexPDF Mobile</h1>"
            + "<p>This sample document was generated on the device by the NexPDF engine. "
            + "Open the mode menu in the top bar to annotate, edit text, add form fields or redact content.</p>"
            + "<h2>Quarterly summary</h2>"
            + "<p>Revenue grew <b>18%</b> quarter over quarter, driven by enterprise renewals and the new "
            + "self-serve plan. Operating costs stayed flat.</p>"
            + "<table>"
            + "<tr><th>Region</th><th>Q3</th><th>Q4</th><th>Change</th></tr>"
            + "<tr><td>Europe</td><td>1.42 M</td><td>1.71 M</td><td>+20%</td></tr>"
            + "<tr><td>Americas</td><td>2.05 M</td><td>2.36 M</td><td>+15%</td></tr>"
            + "<tr><td>Asia-Pacific</td><td>0.88 M</td><td>1.07 M</td><td>+22%</td></tr>"
            + "</table>"
            + "<h2>Next steps</h2>"
            + "<p>Finalise the pricing review, sign the reseller agreement and publish the annual report.</p>";
    }
}
