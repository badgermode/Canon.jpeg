package com.canonlibrary.app.importer.pdf

import android.content.Context
import android.net.Uri
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.ParsedCollection
import java.io.File
import java.security.MessageDigest

/** Result of reading a PDF: the parsed text plus a content fingerprint used as its stable id. */
data class PdfParseResult(val parsed: ParsedCollection, val fingerprint: String)

class PdfImporter(private val context: Context) {

    private val extractor by lazy { PdfTextExtractor(context) }

    /**
     * Reads a PDF chosen with the system file picker. The file is copied to the app's
     * cache first (PdfBox needs random access) and deleted afterwards; the original
     * PDF is never modified and is not kept.
     */
    fun parse(uri: Uri, fileName: String, onProgress: (Int, Int) -> Unit): PdfParseResult {
        val tmp = File.createTempFile("import", ".pdf", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw ImportFailure("The selected file could not be opened.")
            input.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
            return parseFile(tmp, fileName, digest.digest().joinToString("") { "%02x".format(it) }.take(16), onProgress)
        } finally {
            tmp.delete()
        }
    }

    fun parseFile(file: File, fileName: String, fingerprint: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): PdfParseResult {
        val text = file.inputStream().buffered().use { extractor.extract(it, onProgress) }
        return PdfParseResult(PdfStructureParser().parse(text, fileName), "pdf-$fingerprint")
    }
}
