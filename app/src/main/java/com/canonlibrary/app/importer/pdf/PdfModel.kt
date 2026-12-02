package com.canonlibrary.app.importer.pdf

/** A run of text in one font/size on one line of a PDF page. Coordinates are in points, y downwards. */
data class PdfSpan(
    val text: String,
    val x0: Float,
    val x1: Float,
    val baseline: Float,
    val size: Float,
    val bold: Boolean,
    val italic: Boolean,
    val font: String,
)

data class PdfLine(val page: Int, val spans: List<PdfSpan>) {
    val text: String get() = spans.joinToString("") { it.text }
    val x0: Float get() = spans.minOf { it.x0 }
    val x1: Float get() = spans.maxOf { it.x1 }

    /** Size of the font carrying most of the line's characters. */
    val mainSize: Float
        get() = spans.groupBy { it.size }
            .maxByOrNull { (_, s) -> s.sumOf { it.text.count { c -> !c.isWhitespace() } } }!!.key

    val baseline: Float
        get() = spans.filter { it.size == mainSize }.maxByOrNull { it.text.length }?.baseline ?: spans.first().baseline

    val allBold: Boolean get() = spans.filter { it.text.isNotBlank() }.all { it.bold }
}

data class PdfPage(val index: Int, val width: Float, val height: Float, val lines: List<PdfLine>)

data class PdfDocumentText(
    val title: String?,
    val pages: List<PdfPage>,
    /** Pages that contain images but no extractable text (scanned pages). */
    val imageOnlyPages: Int,
)
