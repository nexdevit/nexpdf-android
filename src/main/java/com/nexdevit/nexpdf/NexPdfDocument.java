package com.nexdevit.nexpdf;

import java.io.Closeable;

/**
 * An open document: a small object API over {@link NexPdfJni}'s handle-based calls.
 *
 * <pre>{@code
 * try (NexPdfDocument doc = NexPdfDocument.openBytes(bytes)) {
 *     byte[] png = doc.renderPagePng(0, 144);
 *     byte[] out = doc.saveBytes();
 * }
 * }</pre>
 *
 * For calls not wrapped here, pass {@link #handle()} to {@link NexPdfJni}.
 * Not thread-safe: use one document from one thread at a time.
 */
public final class NexPdfDocument implements Closeable {
    private long handle;

    private NexPdfDocument(long handle) {
        this.handle = handle;
    }

    private static NexPdfDocument wrap(long handle, String what) {
        if (handle == 0L) {
            String err = NexPdfJni.lastError();
            throw new IllegalArgumentException(err == null || err.isEmpty() ? "could not open " + what : err);
        }
        return new NexPdfDocument(handle);
    }

    /** Opens PDF bytes, or JPEG / PNG / TIFF pictures (one page each). */
    public static NexPdfDocument openBytes(byte[] bytes) {
        return wrap(NexPdfJni.openBytes(bytes), "document");
    }

    /** Converts DOCX / XLSX / PPTX bytes to a new PDF. */
    public static NexPdfDocument openOffice(byte[] bytes) {
        return wrap(NexPdfJni.openOffice(bytes), "Office document");
    }

    /** Lays out HTML as a new PDF. */
    public static NexPdfDocument fromHtml(String html) {
        return wrap(NexPdfJni.fromHtml(html), "HTML");
    }

    /** The native handle, for {@link NexPdfJni} calls. */
    public long handle() {
        if (handle == 0L) throw new IllegalStateException("document is closed");
        return handle;
    }

    public int pageCount() {
        return NexPdfJni.pageCount(handle());
    }

    /** Displayed page width in points: the crop box (clipped to the media box), after /Rotate and /UserUnit. */
    public double pageWidth(int pageIndex) {
        return NexPdfJni.pageWidth(handle(), pageIndex);
    }

    /** Displayed page height in points: the crop box (clipped to the media box), after /Rotate and /UserUnit. */
    public double pageHeight(int pageIndex) {
        return NexPdfJni.pageHeight(handle(), pageIndex);
    }

    /**
     * How the page is displayed (crop box, rotation, user unit) and the PDF &lt;-&gt; display transform.
     * Use it for every screen/PDF coordinate conversion. Never null: falls back to an unrotated
     * page of {@link #pageWidth} x {@link #pageHeight} at the origin.
     */
    public PageView pageView(int pageIndex) {
        return PageView.of(handle(), pageIndex);
    }

    public byte[] renderPagePng(int pageIndex, double dpi) {
        return NexPdfJni.renderPagePng(handle(), pageIndex, dpi);
    }

    public String pageText(int pageIndex) {
        return NexPdfJni.extractPageText(handle(), pageIndex);
    }

    public String toMarkdown() {
        return NexPdfJni.extractMarkdown(handle());
    }

    public String toJson() {
        return NexPdfJni.toJson(handle());
    }

    public byte[] toDocx() {
        return NexPdfJni.toDocx(handle());
    }

    /**
     * Finds {@code query}; a JSON array of {@code {page, context, llx, lly, urx, ury}}: the 0-based page,
     * the surrounding text and the match rectangle in PDF points (origin bottom-left).
     */
    public String searchJson(String query) {
        return NexPdfJni.searchJson(handle(), query);
    }

    /** The document, with all changes, as PDF bytes. */
    public byte[] saveBytes() {
        return NexPdfJni.saveBytes(handle());
    }

    public boolean isClosed() {
        return handle == 0L;
    }

    @Override
    public void close() {
        if (handle != 0L) {
            NexPdfJni.free(handle);
            handle = 0L;
        }
    }
}
