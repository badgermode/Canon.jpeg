package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.ImportFailure
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Recognises a file's format from its content (magic bytes, the manifest inside ZIP
 * containers, the root element of XML), using the file name only to tell Markdown
 * from plain text.
 */
object FormatDetector {

    private val OLE2 = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
    private val MARKDOWN_EXT = setOf("md", "markdown", "mdown", "mkd", "mkdn")

    fun detect(bytes: ByteArray, fileName: String): DocFormat {
        if (bytes.isEmpty()) throw ImportFailure("The file is empty.")
        if (indexOf(bytes, "%PDF".toByteArray(), 1024) >= 0) return DocFormat.PDF
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() && bytes[2] == 3.toByte() && bytes[3] == 4.toByte()) {
            return zipKind(bytes)
        }
        if (bytes.size >= 8 && (0 until 8).all { bytes[it] == OLE2[it] }) return DocFormat.DOC
        val head = TextDecoding.decode(bytes.copyOf(minOf(bytes.size, 8192))).text.trimStart('﻿', ' ', '\t', '\n')
        if (head.startsWith("{\\rtf")) return DocFormat.RTF
        if (looksBinary(head)) {
            throw ImportFailure(
                "This file is not a text document Gospel can read.",
                listOf("Supported: PDF, EPUB, DOCX, DOC, ODT, RTF, HTML, Markdown, plain text, XML (TEI, OSIS, Zefania) and Gospel's JSON format."),
            )
        }
        if (head.startsWith("{") || head.startsWith("[")) return DocFormat.JSON
        if (head.startsWith("<")) {
            val lower = head.lowercase()
            if (lower.startsWith("<!doctype html") || lower.startsWith("<html")) return DocFormat.HTML
            val root = Regex("<([A-Za-z_][\\w.:-]*)").findAll(lower).map { it.groupValues[1] }
                .firstOrNull { !it.startsWith("!") && it != "?xml" } ?: ""
            return if (root == "html" || root.endsWith(":html")) DocFormat.HTML else DocFormat.XML
        }
        if (fileName.substringAfterLast('.', "").lowercase() in MARKDOWN_EXT) return DocFormat.MARKDOWN
        return DocFormat.TXT
    }

    private fun zipKind(bytes: ByteArray): DocFormat {
        val names = HashSet<String>()
        var mimetype: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                if (e.name == "mimetype") mimetype = zip.readBytes().toString(Charsets.US_ASCII).trim()
            }
        }
        return when {
            mimetype == "application/epub+zip" || "META-INF/container.xml" in names && names.any { it.endsWith(".opf") } -> DocFormat.EPUB
            "word/document.xml" in names -> DocFormat.DOCX
            mimetype == "application/vnd.oasis.opendocument.text" || ("content.xml" in names && "META-INF/manifest.xml" in names) -> DocFormat.ODT
            else -> throw ImportFailure(
                "This is a ZIP archive, but not an EPUB, Word (DOCX) or OpenDocument (ODT) file.",
                listOf("Unpack it and import the document inside."),
            )
        }
    }

    private fun looksBinary(s: String): Boolean {
        if (s.isEmpty()) return false
        val sample = s.take(4000)
        val bad = sample.count { it == '\u0000' || (it < ' ' && it != '\n' && it != '\t' && it != '\u000C') || it == '�' }
        return bad > sample.length * 0.05
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray, within: Int): Int {
        val end = minOf(hay.size - needle.size, within)
        outer@ for (i in 0..end) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
