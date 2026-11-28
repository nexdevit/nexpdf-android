package com.nexdevit.nexpdf.android

import com.nexdevit.nexpdf.NexPdfDocument
import java.io.Closeable

/**
 * NexPDF Android Kotlin SDK (PDF Viewer, Rendering & Conversion) backed by libnexpdf_ffi.so (ARM64/x86_64).
 */
class NexPdfAndroidDocument private constructor(private val inner: NexPdfDocument) : Closeable {
    val pageCount: Int get() = inner.pageCount()
    fun toMarkdown(): String = inner.toMarkdown()
    fun toJson(): String = inner.toJson()
    fun toDocx(): ByteArray = inner.toDocx()
    fun renderPagePng(pageIndex: Int, dpi: Double = 150.0): ByteArray = inner.renderPagePng(pageIndex, dpi)
    fun saveBytes(): ByteArray = inner.saveBytes()
    override fun close() = inner.close()

    companion object {
        fun openBytes(bytes: ByteArray): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.openBytes(bytes))
        fun fromHtml(html: String): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.fromHtml(html))
    }
}
