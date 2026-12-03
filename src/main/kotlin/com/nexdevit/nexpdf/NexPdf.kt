package com.nexdevit.nexpdf.android

import com.nexdevit.nexpdf.NexPdfDocument
import java.io.Closeable

/**
 * NexPDF Android Kotlin SDK (PDF Viewer, Rendering & Conversion) backed by libnexpdf_ffi.so (ARM64/x86_64).
 * Every other C function is an extension in NexPdfGenerated.kt (failures throw
 * `com.nexdevit.nexpdf.NexPdfException`); [document] is the Java object with the same API.
 */
class NexPdfAndroidDocument private constructor(private val inner: NexPdfDocument) : Closeable {
    val pageCount: Int get() = inner.pageCount()
    /** The native handle, for `NexPdfJni` calls. */
    val handle: Long get() = inner.handle()
    /** The Java document (every C function as a method). */
    val document: NexPdfDocument get() = inner
    fun pageText(pageIndex: Int): String = inner.pageText(pageIndex)
    fun searchJson(query: String): String = inner.searchJson(query)
    fun toMarkdown(): String = inner.toMarkdown()
    fun toJson(): String = inner.toJson()
    fun toDocx(): ByteArray = inner.toDocx()
    fun renderPagePng(pageIndex: Int, dpi: Double = 150.0): ByteArray = inner.renderPagePng(pageIndex, dpi)
    fun saveBytes(): ByteArray = inner.saveBytes()
    /** Linearized ("Fast Web View") PDF bytes. */
    fun saveLinearized(): ByteArray = inner.saveLinearized()
    /** `{"labels":[…],"ranges":[{"start","style","prefix","first"}]}`. */
    fun pageLabelsJson(): String = inner.pageLabelsJson()
    fun setPageLabelsJson(rangesJson: String): Boolean = inner.setPageLabelsJson(rangesJson)
    /** Compacts internal buffers; the approximate number of bytes reclaimed. */
    fun trimMemory(): Long = inner.trimMemory()
    /** External signing, step 1: this document with an empty signature (then [externalSignatureData]). */
    fun prepareExternalSignature(cert: ByteArray, optionsJson: String? = null): ByteArray =
        inner.prepareExternalSignature(cert, optionsJson)

    /** Fills this PDF's form fields and text placeholders from [dataJson]; the number filled, or -1. */
    fun fillTemplate(dataJson: String, optionsJson: String? = null): Int = inner.fillTemplate(dataJson, optionsJson)
    /** PAdES document time-stamp from `tsa_url` (B-LTA with `"ltv":true`). */
    fun addDocumentTimestamp(optionsJson: String): ByteArray = inner.addDocumentTimestamp(optionsJson)
    fun prepareDocumentTimestamp(optionsJson: String? = null): ByteArray = inner.prepareDocumentTimestamp(optionsJson)
    fun replyToAnnotation(pageIndex: Int, num: Int, gen: Int, author: String, text: String): Int =
        inner.replyToAnnotation(pageIndex, num, gen, author, text)
    fun annotationRepliesJson(pageIndex: Int, num: Int, gen: Int): String = inner.annotationRepliesJson(pageIndex, num, gen)
    fun setAnnotationState(pageIndex: Int, num: Int, gen: Int, author: String, state: String): Int =
        inner.setAnnotationState(pageIndex, num, gen, author, state)
    /** Tables of [pageIndex] (-1 = every page) as JSON. */
    fun extractTablesJson(pageIndex: Int = -1, optionsJson: String? = null): String = inner.extractTablesJson(pageIndex, optionsJson)
    fun extractKeyValuesJson(optionsJson: String? = null): String = inner.extractKeyValuesJson(optionsJson)
    fun extractionPromptJson(schemaJson: String, optionsJson: String? = null): String = inner.extractionPromptJson(schemaJson, optionsJson)
    fun extractionValidateJson(schemaJson: String, answerJson: String): String = inner.extractionValidateJson(schemaJson, answerJson)
    fun classifyJson(labelsJson: String): String = inner.classifyJson(labelsJson)
    fun xfaInfoJson(): String = inner.xfaInfoJson()
    fun xfaExportData(format: String? = null): String = inner.xfaExportData(format)
    fun xfaImportData(data: String, format: String? = null): Int = inner.xfaImportData(data, format)
    fun xfaToAcroform(): Int = inner.xfaToAcroform()
    fun xfaFlatten(): Int = inner.xfaFlatten()
    fun xfaRemove(): Int = inner.xfaRemove()
    /** Word-level changes from this (old) document to [newer]. */
    fun compareTextJson(newer: NexPdfAndroidDocument, optionsJson: String? = null): String = inner.compareTextJson(newer.inner, optionsJson)
    fun compareAnnotate(newer: NexPdfAndroidDocument, optionsJson: String? = null): ByteArray = inner.compareAnnotate(newer.inner, optionsJson)
    fun readBarcodesJson(pageIndex: Int = -1, optionsJson: String? = null): String = inner.readBarcodesJson(pageIndex, optionsJson)
    fun addBarcode(pageIndex: Int, llx: Double, lly: Double, urx: Double, ury: Double, format: String, text: String): Boolean =
        inner.addBarcode(pageIndex, llx, lly, urx, ury, format, text)
    fun validatePdfaJson(level: String? = null): String = inner.validatePdfaJson(level)
    fun validatePdfuaJson(): String = inner.validatePdfuaJson()
    fun convertPdfaLevel(level: String? = null): Boolean = inner.convertPdfaLevel(level)
    override fun close() = inner.close()

    companion object {
        /** Wraps a Java document (used by the generated extensions). */
        fun wrap(document: NexPdfDocument): NexPdfAndroidDocument = NexPdfAndroidDocument(document)
        /** PDF or pictures; Office files, EPUB / FictionBook / XPS books and CBZ comics are converted. */
        fun openBytes(bytes: ByteArray, password: String? = null): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.openBytes(bytes, password))
        fun openEbook(bytes: ByteArray): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.openEbook(bytes))
        fun openOffice(bytes: ByteArray): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.openOffice(bytes))
        fun fromHtml(html: String): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.fromHtml(html))
        /** Word template + JSON data -> PDF. */
        fun fromDocxTemplate(template: ByteArray, dataJson: String?, optionsJson: String? = null): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.fromDocxTemplate(template, dataJson, optionsJson))
        /** HTML template + JSON data -> PDF. */
        fun fromHtmlTemplate(html: String, dataJson: String?, optionsJson: String? = null): NexPdfAndroidDocument =
            NexPdfAndroidDocument(NexPdfDocument.fromHtmlTemplate(html, dataJson, optionsJson))
        fun fillDocxTemplate(template: ByteArray, dataJson: String?): ByteArray = NexPdfDocument.fillDocxTemplate(template, dataJson)
        fun readBarcodesImageJson(image: ByteArray, optionsJson: String? = null): String =
            NexPdfDocument.readBarcodesImageJson(image, optionsJson)
        /** External signing, step 2: the bytes the HSM / card / KMS signs. */
        fun externalSignatureData(prepared: ByteArray, cert: ByteArray): ByteArray =
            NexPdfDocument.externalSignatureData(prepared, cert)
        /** External signing, step 3: the signed PDF (algorithm 0 = RSA SHA-256, 1 = ECDSA SHA-256). */
        fun completeExternalSignature(
            prepared: ByteArray,
            cert: ByteArray,
            signature: ByteArray,
            algorithm: Int = 0,
            optionsJson: String? = null,
        ): ByteArray = NexPdfDocument.completeExternalSignature(prepared, cert, signature, algorithm, optionsJson)
    }
}
