package com.nexdevit.nexpdf.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexdevit.nexpdf.PageView
import com.nexdevit.nexpdf.ui.FormField
import com.nexdevit.nexpdf.ui.SignatureImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A light Jetpack Compose PDF viewer (the full editor is [com.nexdevit.nexpdf.ui.NexPdfReaderActivity]):
 * - **Page**: the page with its AcroForm fields filled in place ([NexPdfFormPage]), signature fields
 *   signed with [NexPdfSignatureDialog], page by page (‹ / ›).
 * - **Annotate**: tap the page to add a note, a rectangle, an ellipse or a stamp there.
 * - **Pages**: thumbnails with multi-select; insert a blank page, duplicate, rotate, reverse, delete.
 *
 * Every control acts on [document]. Pages and thumbnails render off the main thread; all native
 * calls on [document] are serialized on the document object, so pass each document to one viewer.
 */
@Composable
fun NexPdfViewerScreen(document: NexPdfAndroidDocument) {
    var mode by remember { mutableStateOf(ViewerMode.Page) }
    var currentPage by remember { mutableStateOf(0) }
    var selectedTool by remember { mutableStateOf(AnnotTool.Note) }
    var selectedPages by remember { mutableStateOf(setOf(0)) }
    // Bumps on every document change: pages and thumbnails are rendered again, the fields re-read.
    var docVersion by remember { mutableStateOf(0) }
    var pageCount by remember { mutableStateOf(1) }
    var signingField by remember { mutableStateOf<FormField?>(null) }
    val context = LocalContext.current
    val darkNavy = Color(0xFF1C233A)

    LaunchedEffect(document, docVersion) {
        pageCount = withContext(Dispatchers.Default) { document.locked { document.pageCount } }.coerceAtLeast(0)
        if (currentPage >= pageCount) currentPage = (pageCount - 1).coerceAtLeast(0)
        selectedPages = selectedPages.filter { it < pageCount }.toSet()
    }

    /** Runs one document change on the main thread (under the document lock) and reports failures. */
    fun edit(label: String, change: () -> Unit) {
        runCatching { document.locked(change) }
            .onSuccess { docVersion++ }
            .onFailure {
                docVersion++ // a failed multi-page change may have applied part of it
                Toast.makeText(context, it.message ?: "$label failed", Toast.LENGTH_SHORT).show()
            }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF1F5F9))) {
        Row(
            modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ViewerMode.values().forEach { m ->
                TextButton(onClick = { mode = m }) {
                    Text(m.label, fontWeight = if (mode == m) FontWeight.Bold else FontWeight.Normal)
                }
            }
            Spacer(Modifier.weight(1f))
            if (mode != ViewerMode.Pages) {
                TextButton(onClick = { currentPage-- }, enabled = currentPage > 0) { Text("‹") }
                Text("${currentPage + 1} / $pageCount", fontSize = 13.sp)
                TextButton(onClick = { currentPage++ }, enabled = currentPage < pageCount - 1) { Text("›") }
            }
        }

        if (mode == ViewerMode.Pages) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items((0 until pageCount).toList(), key = { it }) { idx ->
                    val selected = selectedPages.contains(idx)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .border(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF2563EB) else Color.LightGray, RoundedCornerShape(6.dp))
                            .background(Color.White)
                            .clickable { selectedPages = if (selected) selectedPages - idx else selectedPages + idx }
                            .padding(8.dp)
                    ) {
                        PageThumbnail(document, idx, docVersion, Modifier.fillMaxWidth().height(110.dp))
                        Text("${idx + 1}", fontSize = 12.sp)
                    }
                }
            }
            val sel = selectedPages.sortedDescending()
            Row(
                modifier = Modifier.fillMaxWidth().background(darkNavy).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DockAction("Insert", true) { edit("Insert") { document.document.addBlankPage() } }
                DockAction("Duplicate", sel.isNotEmpty()) { edit("Duplicate") { sel.forEach { document.document.duplicatePage(it) } } }
                DockAction("Rotate", sel.isNotEmpty()) { edit("Rotate") { sel.forEach { document.document.rotatePage(it, 90) } } }
                DockAction("Reverse", pageCount > 1) {
                    edit("Reverse") { document.document.reversePages() }
                    selectedPages = selectedPages.map { pageCount - 1 - it }.toSet()
                }
                DockAction("Delete", sel.isNotEmpty() && sel.size < pageCount) {
                    edit("Delete") { sel.forEach { document.document.deletePage(it) } }
                    selectedPages = emptySet()
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                NexPdfFormPage(
                    document = document,
                    pageIndex = currentPage,
                    version = docVersion,
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    onChanged = { docVersion++ },
                    onSignatureField = { signingField = it },
                    onPageTapAt = { x: Double, y: Double ->
                        val page = currentPage
                        val t = selectedTool
                        edit(t.label) {
                            document.document.addAnnotation(page, t.kind, t.color, 1.0, t.contents,
                                x - t.w / 2, y - t.h / 2, x + t.w / 2, y + t.h / 2)
                        }
                    }.takeIf { mode == ViewerMode.Annotate },
                )
                if (mode == ViewerMode.Annotate) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(darkNavy)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AnnotTool.values().forEach { tool ->
                            TextButton(onClick = { selectedTool = tool }) {
                                Text(tool.label, color = if (selectedTool == tool) Color(0xFF60A5FA) else Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    signingField?.let { field ->
        NexPdfSignatureDialog(
            title = field.name,
            onDismiss = { signingField = null },
            onDone = { bmp ->
                signingField = null
                edit("Signature") { document.setSignatureAppearance(field.name, SignatureImages.rgba(bmp), bmp.width, bmp.height) }
            },
        )
    }
}

private enum class ViewerMode(val label: String) { Page("Page"), Annotate("Annotate"), Pages("Pages") }

/** Tap tools: the annotation kind, its size in PDF units (centred on the tap) and colour. */
private enum class AnnotTool(val label: String, val kind: String, val w: Double, val h: Double, val color: String, val contents: String) {
    Note("Note", "Text", 24.0, 24.0, "#F8C45A", ""),
    Rectangle("Rectangle", "Square", 90.0, 70.0, "#E5484D", ""),
    Ellipse("Ellipse", "Circle", 90.0, 70.0, "#2557D6", ""),
    Stamp("Stamp", "Stamp", 120.0, 36.0, "#30A46C", "APPROVED"),
}

@Composable
private fun DockAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(label, color = if (enabled) Color.White else Color(0x66FFFFFF), fontSize = 11.sp)
    }
}

/** Every native call on one document goes through its lock: renders run off the main thread. */
internal inline fun <T> NexPdfAndroidDocument.locked(block: () -> T): T = synchronized(this) { block() }

/** A page thumbnail, rendered and decoded off the main thread. */
@Composable
private fun PageThumbnail(document: NexPdfAndroidDocument, pageIndex: Int, version: Int, modifier: Modifier) {
    var thumb by remember(document, pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(document, pageIndex, version) {
        thumb = withContext(Dispatchers.Default) {
            runCatching {
                val png = document.locked { document.document.renderThumbPng(pageIndex, 240) }
                BitmapFactory.decodeByteArray(png, 0, png.size)
            }.getOrNull()
        }
    }
    Box(modifier.background(Color(0xFFF8FAFC)), contentAlignment = Alignment.Center) {
        thumb?.let { Image(it.asImageBitmap(), contentDescription = "Page ${pageIndex + 1}", modifier = Modifier.fillMaxSize()) }
    }
}

private val FieldFill = Color(0x332F7BF5)
private val FieldStroke = Color(0x802F7BF5)
private val FieldAccent = Color(0xFF2557D6)

/** What [NexPdfFormPage] shows for one page at one document version (computed off the main thread). */
private class RenderedPage(val index: Int, val version: Int, val view: PageView, val bitmap: Bitmap?, val fields: List<FormField>)

/**
 * One page with its AcroForm fields filled in place: text fields are edited on the page
 * (font size, colour, alignment, password, max length, multi-line from the field), check boxes and
 * radio buttons toggle on tap, combo boxes open a menu and list boxes a choice dialog. Signature
 * fields call [onSignatureField] (show [NexPdfSignatureDialog]). Pinch to zoom; the fields follow.
 * Every change calls [onChanged]; bump [version] then so the page and the values are read again.
 * The page is rendered off the main thread (the previous render stays until the new one is ready).
 * [onPageTapAt] gets taps on the page in PDF user space; [onPageTap] any tap.
 */
@Composable
fun NexPdfFormPage(
    document: NexPdfAndroidDocument,
    pageIndex: Int,
    version: Int,
    modifier: Modifier = Modifier,
    onChanged: () -> Unit,
    onSignatureField: (FormField) -> Unit,
    onPageTap: () -> Unit = {},
    onPageTapAt: ((x: Double, y: Double) -> Unit)? = null,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    var rendered by remember(document) { mutableStateOf<RenderedPage?>(null) }
    LaunchedEffect(document, pageIndex, version) {
        rendered = withContext(Dispatchers.Default) {
            runCatching {
                document.locked {
                    val pv = document.document.pageView(pageIndex)
                    val png = document.renderPagePng(pageIndex, 144.0)
                    val fields = runCatching { FormField.parse(document.formFieldsJson()) }.getOrDefault(emptyList())
                        .filter { it.editableInPlace() }
                    Triple(pv, png, fields)
                }.let { (pv, png, fields) ->
                    RenderedPage(pageIndex, version, pv, png?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }, fields)
                }
            }.getOrNull()
        }
    }
    var scale by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    fun fill(f: FormField, value: String) {
        runCatching { document.locked { document.fillFormField(f.name, value) } }
            .onSuccess { onChanged() }
            .onFailure { Toast.makeText(context, it.message ?: "Could not set ${f.name}", Toast.LENGTH_SHORT).show() }
    }

    fun fillList(f: FormField, values: List<String>) {
        val json = org.json.JSONObject().put(f.name, org.json.JSONArray(values)).toString()
        runCatching { document.locked { document.importFormJson(json) } }
            .onSuccess { onChanged() }
            .onFailure { Toast.makeText(context, it.message ?: "Could not set ${f.name}", Toast.LENGTH_SHORT).show() }
    }

    // Only this page's render: while another page renders, nothing stale is shown under its fields.
    val page = rendered?.takeIf { it.index == pageIndex }
    BoxWithConstraints(
        modifier = modifier.pointerInput(Unit) {
            detectTransformGestures { _, p, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 4f)
                pan = if (scale == 1f) Offset.Zero else pan + p
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (page == null) {
            CircularProgressIndicator(Modifier.size(32.dp))
        } else {
            val pv = page.view
            val aspect = (pv.width / pv.height).toFloat()
            val boxW = constraints.maxWidth.toFloat()
            val boxH = constraints.maxHeight.toFloat()
            val pageW = if (boxW / boxH > aspect) boxH * aspect else boxW
            val pageH = pageW / aspect
            val k = pageW / pv.width                                        // view px per display point
            val ptPx = k * hypot(pv.toDisplay[0], pv.toDisplay[1])            // view px per PDF unit
            val fieldVersion = page.version
            with(density) {
                Box(
                    Modifier
                        .size(pageW.toDp(), pageH.toDp())
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = pan.x, translationY = pan.y)
                        .background(Color.White)
                ) {
                    val bmp = page.bitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "PDF Page",
                            modifier = Modifier.fillMaxSize().pointerInput(pv, k) {
                                detectTapGestures { at ->
                                    focus.clearFocus()
                                    onPageTap()
                                    onPageTapAt?.let { cb ->
                                        val p = pv.toPdf(k.toDouble(), at.x.toDouble(), at.y.toDouble())
                                        cb(p[0], p[1])
                                    }
                                }
                            }
                        )
                    }
                    for (f in page.fields) {
                        for (w in f.widgets) {
                            if (w.page != pageIndex) continue
                            val r = pv.rectToView(k, w.rect())
                            val vw = r[2] - r[0]
                            val vh = r[3] - r[1]
                            if (vw < 1f || vh < 1f) continue
                            val rotated = (f.isText || f.isSignature) && pv.rotation % 180 != 0
                            val bw = if (rotated) vh else vw
                            val bh = if (rotated) vw else vh
                            val place = Modifier
                                .offset { IntOffset((r[0] + vw / 2 - bw / 2).roundToInt(), (r[1] + vh / 2 - bh / 2).roundToInt()) }
                                .size(bw.toDp(), bh.toDp())
                                .rotate(if (f.isText || f.isSignature) pv.rotation.toFloat() else 0f)
                            key(f.name, w.num, w.gen) {
                                when {
                                    f.isText -> TextFieldBox(f, fieldVersion, ptPx, bh, place) { fill(f, it) }
                                    f.isCheckbox || f.isRadio -> ToggleBox(f, w, place) { fill(f, it) }
                                    f.isChoice -> ChoiceBox(f, place, { fill(f, it) }, { fillList(f, it) })
                                    f.isSignature -> SignatureBox(f, place) { onSignatureField(f) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextFieldBox(f: FormField, version: Int, ptPx: Double, boxH: Float, modifier: Modifier, commit: (String) -> Unit) {
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    var text by remember(f.name, version) { mutableStateOf(f.value) }
    var focused by remember { mutableStateOf(false) }
    val px = when {
        f.fontSize > 0 -> (f.fontSize * ptPx).toFloat()
        f.multiline -> (12 * ptPx).toFloat()
        else -> boxH * 0.62f
    }.coerceIn(1f, maxOf(1f, boxH * 0.9f))
    val align = when {
        f.align == "center" || f.comb -> TextAlign.Center
        f.align == "right" -> TextAlign.End
        else -> TextAlign.Start
    }
    val padPx = (2 * ptPx).toFloat()
    with(density) {
        BasicTextField(
            value = text,
            onValueChange = { text = if (f.maxLen > 0) it.take(f.maxLen) else it },
            singleLine = !f.multiline,
            // Unfocused, the rendered page shows the value: the box stays see-through.
            textStyle = TextStyle(
                color = if (focused) Color(f.textColor) else Color.Transparent,
                fontSize = px.toSp(),
                textAlign = align,
            ),
            visualTransformation = if (f.password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (f.password) KeyboardType.Password else KeyboardType.Text,
                imeAction = if (f.multiline) ImeAction.Default else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = modifier
                .background(if (focused) Color.White else FieldFill)
                .border(if (focused) 2.dp else 1.dp, if (focused) FieldAccent else FieldStroke)
                .onFocusChanged { st ->
                    if (focused && !st.isFocused && text != f.value) commit(text)
                    focused = st.isFocused
                },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxSize().padding(horizontal = padPx.toDp(), vertical = if (f.multiline) padPx.toDp() else 0.dp),
                    contentAlignment = if (f.multiline) Alignment.TopStart else Alignment.CenterStart,
                ) { inner() }
            },
        )
    }
}

@Composable
private fun ToggleBox(f: FormField, w: FormField.Widget, modifier: Modifier, fill: (String) -> Unit) {
    val shape: Shape = if (f.isRadio) CircleShape else RectangleShape
    Box(
        modifier
            .background(FieldFill, shape)
            .border(1.dp, FieldStroke, shape)
            .clickable {
                if (f.isCheckbox) fill(if (f.isOn(w)) "false" else "true")
                else if (w.onState != null && !f.isOn(w)) fill(w.onState)
            }
    )
}

@Composable
private fun ChoiceBox(f: FormField, modifier: Modifier, fill: (String) -> Unit, fillList: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.background(FieldFill).border(1.dp, FieldStroke).clickable { open = true }) {
        if (f.combo && !f.multiSelect) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                f.options.forEach { o ->
                    DropdownMenuItem(text = { Text(o.text) }, onClick = { open = false; fill(o.value) })
                }
            }
        } else if (open) {
            val picked = remember { mutableStateListOf<String>().apply { addAll(f.values) } }
            AlertDialog(
                onDismissRequest = { open = false },
                title = { Text(f.name) },
                text = {
                    Column {
                        f.options.forEach { o ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (f.multiSelect) { if (!picked.remove(o.value)) picked.add(o.value) }
                                    else { open = false; fill(o.value) }
                                }.padding(vertical = 4.dp)
                            ) {
                                if (f.multiSelect) Checkbox(checked = o.value in picked, onCheckedChange = null)
                                else RadioButton(selected = o.value == f.value, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(o.text)
                            }
                        }
                    }
                },
                confirmButton = {
                    if (f.multiSelect) TextButton(onClick = { open = false; fillList(picked.toList()) }) { Text("Apply") }
                },
                dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun SignatureBox(f: FormField, modifier: Modifier, onTap: () -> Unit) {
    Box(
        modifier.background(FieldFill).border(1.dp, FieldStroke).clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (!f.hasAppearance) Text("✍ Sign", color = FieldAccent, fontSize = 12.sp, maxLines = 1)
    }
}

/**
 * "Add signature" with Draw (black / blue / indigo ink), Image (system picker; white paper made
 * transparent) and Type (cursive face) tabs. [onDone] gets a transparent bitmap cropped to the
 * signature, ready for `setSignatureAppearance` (see [SignatureImages.rgba]).
 */
@Composable
fun NexPdfSignatureDialog(title: String?, onDismiss: () -> Unit, onDone: (Bitmap) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var ink by remember { mutableStateOf(SignatureImages.INK[0]) }
    val strokes = remember { mutableStateListOf<SnapshotStateList<Offset>>() }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    var picked by remember { mutableStateOf<Bitmap?>(null) }
    var dropPaper by remember { mutableStateOf(true) }
    var typed by remember { mutableStateOf("") }
    val strokePx = with(LocalDensity.current) { 2.6.dp.toPx() }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) picked = runCatching { decodeSampled(context, uri, SignatureImages.MAX_SIDE) }.getOrNull()
    }
    val preview = remember(picked, dropPaper) { picked?.let { SignatureImages.fromImage(it, dropPaper) } }

    fun result(): Bitmap? = when (tab) {
        0 -> renderStrokes(strokes, padSize, ink, strokePx)
        1 -> preview
        else -> SignatureImages.typed(typed, SignatureImages.cursive(), ink)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
            Column(Modifier.padding(20.dp)) {
                Text("Add signature", fontSize = 19.sp, fontWeight = FontWeight.Medium)
                if (!title.isNullOrEmpty()) Text(title, fontSize = 13.sp, color = Color(0xFF6A717D), maxLines = 1)
                TabRow(selectedTabIndex = tab, containerColor = Color.White, modifier = Modifier.padding(vertical = 10.dp)) {
                    listOf("Draw", "Image", "Type").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = {
                            tab = i
                            if (i == 1 && picked == null) pickImage.launch("image/*")
                        }, text = { Text(label) })
                    }
                }
                val surface = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFF7F8FA))
                    .border(1.dp, Color(0xFFE2E4E8), RoundedCornerShape(12.dp))
                when (tab) {
                    0 -> Box(surface) {
                        Canvas(
                            Modifier
                                .fillMaxSize()
                                .onSizeChanged { padSize = it }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { strokes.add(mutableStateListOf(it)) },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            strokes.lastOrNull()?.add(change.position)
                                        },
                                    )
                                }
                        ) {
                            for (s in strokes) {
                                if (s.isEmpty()) continue
                                val path = Path().apply {
                                    moveTo(s[0].x, s[0].y)
                                    for (i in 1 until s.size) lineTo(s[i].x, s[i].y)
                                }
                                drawPath(path, Color(ink), style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                        if (strokes.isEmpty()) Text("Sign here", color = Color(0xFF9AA0A8), modifier = Modifier.align(Alignment.Center))
                        TextButton(onClick = { strokes.clear() }, modifier = Modifier.align(Alignment.TopEnd)) { Text("Clear") }
                    }
                    1 -> Column {
                        Box(surface.clickable { pickImage.launch("image/*") }, contentAlignment = Alignment.Center) {
                            val p = preview
                            if (p != null) Image(p.asImageBitmap(), contentDescription = "Signature image", modifier = Modifier.fillMaxSize().padding(12.dp))
                            else Text("Choose image", color = FieldAccent)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = dropPaper, onCheckedChange = { dropPaper = it })
                            Text("Remove white background", fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { pickImage.launch("image/*") }) { Text("Choose image") }
                        }
                    }
                    else -> Column {
                        Box(surface, contentAlignment = Alignment.Center) {
                            Text(
                                typed,
                                fontFamily = FontFamily.Cursive,
                                fontSize = 40.sp,
                                color = Color(ink),
                                maxLines = 1,
                            )
                        }
                        OutlinedTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            placeholder = { Text("Type your name") },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
                if (tab != 1) {
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        SignatureImages.INK.forEach { c ->
                            val size = if (c == ink) 30.dp else 24.dp
                            Box(Modifier.size(size).clip(CircleShape).background(Color(c)).clickable { ink = c })
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val out = result()
                        if (out == null) Toast.makeText(context, "Add a signature first", Toast.LENGTH_SHORT).show()
                        else onDone(out)
                    }) { Text("Done") }
                }
            }
        }
    }
}

/** The drawn strokes on a transparent bitmap of the pad's size, cropped to the ink. */
private fun renderStrokes(strokes: List<List<Offset>>, size: IntSize, ink: Int, widthPx: Float): Bitmap? {
    if (strokes.isEmpty() || size.width <= 0 || size.height <= 0) return null
    val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = widthPx
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    for (s in strokes) {
        if (s.isEmpty()) continue
        val path = android.graphics.Path()
        path.moveTo(s[0].x, s[0].y)
        if (s.size == 1) path.lineTo(s[0].x + 0.5f, s[0].y)
        for (i in 1 until s.size) path.lineTo(s[i].x, s[i].y)
        canvas.drawPath(path, paint)
    }
    return SignatureImages.trim(bmp, widthPx.roundToInt())
}

/** Decodes [uri] with a power-of-two sample size so the longer side is near [maxSide]. */
private fun decodeSampled(context: android.content.Context, uri: Uri, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}
