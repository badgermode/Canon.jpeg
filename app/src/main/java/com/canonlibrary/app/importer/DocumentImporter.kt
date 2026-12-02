package com.canonlibrary.app.importer

import android.content.Context
import android.net.Uri
import com.canonlibrary.app.importer.analysis.ImportDraft
import com.canonlibrary.app.importer.analysis.StructureAnalyzer
import com.canonlibrary.app.importer.doc.DocExtractor
import com.canonlibrary.app.importer.doc.DocFormat
import com.canonlibrary.app.importer.doc.DocxExtractor
import com.canonlibrary.app.importer.doc.EpubExtractor
import com.canonlibrary.app.importer.doc.FormatDetector
import com.canonlibrary.app.importer.doc.HtmlExtractor
import com.canonlibrary.app.importer.doc.MarkdownExtractor
import com.canonlibrary.app.importer.doc.OdtExtractor
import com.canonlibrary.app.importer.doc.PdfLayoutReader
import com.canonlibrary.app.importer.doc.Progress
import com.canonlibrary.app.importer.doc.RtfExtractor
import com.canonlibrary.app.importer.doc.SourceDocument
import com.canonlibrary.app.importer.doc.TextDecoding
import com.canonlibrary.app.importer.doc.TxtExtractor
import com.canonlibrary.app.importer.doc.XmlExtractor
import com.canonlibrary.app.importer.pdf.PdfStructureParser
import com.canonlibrary.app.importer.pdf.PdfTextExtractor
import java.io.File
import java.security.MessageDigest

/**
 * Reads any supported file into an [ImportDraft] for review: detects the format from
 * the content, runs that format's own extractor, then the structure analyser. Nothing is
 * written to the library here. Long work reports progress through [Progress], which is
 * also where a cancelled import stops.
 */
class DocumentImporter(private val context: Context) {

    data class Result(val draft: ImportDraft, val id: String, val format: DocFormat)

    /** Reads a file chosen with the system file picker (copied to the cache first, then deleted). */
    fun read(uri: Uri, fileName: String, progress: Progress = Progress.NONE): Result {
        val tmp = File.createTempFile("import", ".bin", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: throw ImportFailure("The selected file could not be opened.")
            var copied = 0L
            input.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                        copied += n
                        if (copied > MAX_BYTES) throw tooLarge()
                    }
                }
            }
            return readFile(tmp, fileName, digest.digest().joinToString("") { "%02x".format(it) }.take(16), progress)
        } finally {
            tmp.delete()
        }
    }

    fun readFile(file: File, fileName: String, fingerprint: String = fingerprintOf(file), progress: Progress = Progress.NONE): Result {
        if (file.length() > MAX_BYTES) throw tooLarge()
        val bytes = file.readBytes()
        val format = FormatDetector.detect(bytes, fileName)
        progress.report(0, 0)
        val source: SourceDocument = try {
            when (format) {
                DocFormat.PDF -> readPdf(file, fileName, progress)
                DocFormat.TXT -> TxtExtractor.extract(bytes, fileName)
                DocFormat.MARKDOWN -> MarkdownExtractor.extract(bytes, fileName)
                DocFormat.HTML -> HtmlExtractor.extract(bytes, fileName)
                DocFormat.EPUB -> EpubExtractor.extract(bytes, fileName, progress)
                DocFormat.DOCX -> DocxExtractor.extract(bytes, fileName, progress)
                DocFormat.ODT -> OdtExtractor.extract(bytes, fileName, progress)
                DocFormat.RTF -> RtfExtractor.extract(bytes, fileName)
                DocFormat.XML -> XmlExtractor.extract(bytes, fileName, progress)
                DocFormat.DOC -> DocExtractor.extract(bytes, fileName, progress)
                DocFormat.JSON -> {
                    val parsed = JsonImporter.parse(TextDecoding.decode(bytes).text, fallbackName = fileName.substringBeforeLast('.'))
                    SourceDocument(DocFormat.JSON, fileName, blocks = emptyList(), preParsed = parsed)
                }
            }
        } catch (e: ImportFailure) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw ImportFailure("This file is too large to process on this phone.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ImportFailure("This ${format.label} file could not be read. It may be damaged.", listOfNotNull(e.message))
        }
        val draft = StructureAnalyzer.analyze(source)
        val id = source.preParsed?.meta?.id ?: "${format.name.lowercase()}-$fingerprint"
        return Result(draft, id, format)
    }

    private fun readPdf(file: File, fileName: String, progress: Progress): SourceDocument {
        val text = file.inputStream().buffered().use { PdfTextExtractor(context).extract(it) { d, t -> progress.report(d, t) } }
        val pages = text.pages
        val chars = pages.sumOf { p -> p.lines.sumOf { l -> l.text.count { !it.isWhitespace() } } }
        if (pages.isNotEmpty() && text.imageOnlyPages >= maxOf(1, pages.size / 2) && chars < pages.size * 200) {
            throw ImportFailure(
                "This PDF consists of scanned page images, so it has no text to read.",
                listOf(
                    "${text.imageOnlyPages} of ${pages.size} pages are images without a text layer.",
                    "Gospel does not include text recognition (OCR): the engines that run on a phone either send usage data to their maker or are too unreliable for scripture.",
                    "Run the PDF through an OCR program first (many PDF tools offer \"Recognise text\"), then import the result, or import the text as EPUB, DOCX, TXT or JSON.",
                ),
            )
        }
        if (chars < 50) throw ImportFailure("No readable text was found in this PDF.")
        // Bibles with clear verse markers (labels, superscript, small or bold numbers) are read by
        // the verse parser, which reproduces such layouts exactly; everything else by the layout reader.
        val parser = PdfStructureParser()
        val legacy = try { parser.parse(text, fileName) } catch (e: ImportFailure) { null }
        val stats = parser.stats
        if (legacy != null && stats != null && stats.strongMarkers >= 10 && !stats.plainOnly && legacy.canImport) {
            return SourceDocument(DocFormat.PDF, fileName, blocks = emptyList(), preParsed = legacy)
        }
        return PdfLayoutReader.read(text, fileName)
    }

    companion object {
        const val MAX_BYTES = 200L * 1024 * 1024

        private fun tooLarge() = ImportFailure("This file is larger than 200 MB, too large to import on a phone.")

        fun fingerprintOf(file: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = ins.read(buf); if (n < 0) break; d.update(buf, 0, n) }
            }
            return d.digest().joinToString("") { "%02x".format(it) }.take(16)
        }
    }
}
