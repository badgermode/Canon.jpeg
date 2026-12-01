package com.canonlibrary.app.importer.analysis

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.importer.CollectionValidator
import com.canonlibrary.app.importer.ImportIssue
import com.canonlibrary.app.importer.ParsedBook
import com.canonlibrary.app.importer.ParsedChapter
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.ParsedCommentary
import com.canonlibrary.app.importer.ParsedMeta
import com.canonlibrary.app.importer.ParsedVerse
import com.canonlibrary.app.importer.doc.DocFormat
import com.canonlibrary.app.importer.doc.DocParagraph

enum class Confidence { HIGH, MEDIUM, LOW }

/** How a work's text is divided into blocks. */
enum class Numbering {
    /** The document prints verse numbers: each number begins a block that shows it. */
    VERSES,
    /** No verse numbers: the document's own paragraphs and stanzas are the blocks. */
    PARAGRAPHS,
}

/** One content block of the preview: a numbered verse, or an unnumbered paragraph or stanza. */
data class DraftBlock(
    val key: String,
    /** The number as printed; null for unnumbered blocks (no number is ever shown for them). */
    val printed: String?,
    val kind: String,
    val text: String,
    /** A minor heading printed before this block. */
    val heading: String? = null,
    val page: Int? = null,
    val notes: List<String> = emptyList(),
)

/** The original material of a section, kept so it can be divided again (verses ↔ paragraphs). */
sealed interface SourceItem {
    data class Para(val p: DocParagraph) : SourceItem
    data class Minor(val text: String) : SourceItem
}

data class DraftSection(
    /** The heading as printed ("Ode 1.", "CHAPTER V.", "Introduction"); null if the text had none. */
    val label: String?,
    /** "chapter", "ode", "psalm", "part", "titled" … or "text" for undivided text. */
    val kind: String,
    /** The number printed in the heading, if any. */
    val number: Int?,
    /** A title printed after the number ("Chapter 4: The Fall" → "The Fall"). */
    val title: String?,
    val level: Int,
    val page: Int?,
    val content: List<SourceItem>,
    val blocks: List<DraftBlock>,
    /** The blocks were corrected by hand (re-dividing the work would discard that). */
    val edited: Boolean = false,
) {
    /** Name shown in the preview and used for references. */
    fun displayName(index: Int): String = when {
        label != null && number != null && kind != SectionKind.TITLED && kind != SectionKind.TEXT ->
            HeadingPatterns.noun(kind) + " " + number + (title?.let { " · $it" } ?: "")
        label != null -> label.trim().trimEnd('.', ':')
        else -> "Section ${index + 1}"
    }
}

data class DraftWork(
    val name: String,
    val author: String? = null,
    val intro: String? = null,
    val sections: List<DraftSection>,
    val numbering: Numbering,
    /** Whether the document printed verse numbers in this work (the analyser's finding). */
    val versesDetected: Boolean,
)

data class AnalysisReport(
    val confidence: Confidence,
    val reasons: List<String>,
    /** Plain description of the structure, e.g. "1 work · 42 sections (Ode 1–42) · numbered verses". */
    val structure: String,
    val footnotes: Int,
    val hierarchy: Boolean,
    val issues: List<ImportIssue>,
)

data class ImportDraft(
    val name: String,
    /** Translator or edition line as printed ("translated by J. Rendel Harris"). */
    val edition: String?,
    val language: String?,
    val fileName: String,
    val format: DocFormat,
    val works: List<DraftWork>,
    val report: AnalysisReport,
    /** Footnote texts by id, for re-dividing sections. */
    val notes: Map<String, String> = emptyMap(),
) {
    val sectionCount get() = works.sumOf { it.sections.size }
    val blockCount get() = works.sumOf { w -> w.sections.sumOf { it.blocks.size } }
    val numberedCount get() = works.sumOf { w -> w.sections.sumOf { s -> s.blocks.count { it.printed != null } } }

    /** The reviewed draft as the library's import model. */
    fun toParsed(id: String?, abbreviation: String? = null): ParsedCollection {
        val books = works.map { w ->
            val kinds = w.sections.map { it.kind }.toSet()
            val numberedChapters = w.numbering == Numbering.VERSES && kinds == setOf(SectionKind.CHAPTER) &&
                w.sections.all { it.number != null } && w.sections.map { it.number }.toSet().size == w.sections.size
            val noun = kinds.singleOrNull()?.takeIf { it != SectionKind.TITLED && it != SectionKind.TEXT && it != SectionKind.CHAPTER }?.let { HeadingPatterns.noun(it) }
            // internal keys: the printed number where it is unique, otherwise a sequence above them
            val printedNumbers = w.sections.mapNotNull { it.number }
            val unique = printedNumbers.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
            var next = (printedNumbers.maxOrNull() ?: 0) + 1
            val chapters = w.sections.map { s ->
                val printedKey = s.number?.takeIf { it in unique }
                val key = printedKey ?: next++
                val plain = numberedChapters
                ParsedChapter(
                    number = key,
                    title = s.title,
                    verses = s.blocks.map { b ->
                        ParsedVerse(label = b.key, text = b.text, heading = b.heading, printed = b.printed, kind = b.kind, page = b.page)
                    },
                    commentary = s.blocks.flatMap { b -> b.notes.map { ParsedCommentary(b.key, b.key, it) } },
                    label = if (plain || s.kind == SectionKind.TEXT) null else s.label ?: s.displayName(0),
                    kind = when {
                        plain -> null
                        s.kind == SectionKind.TEXT && w.numbering == Numbering.VERSES -> null // a single numbered chapter: "Philemon 1:3"
                        else -> s.kind
                    },
                    level = s.level,
                    numbered = printedKey != null,
                    page = s.page,
                )
            }
            ParsedBook(name = w.name, chapterLabel = noun, intro = w.intro, chapters = chapters, author = w.author)
        }
        val meta = ParsedMeta(id = id, name = name, abbreviation = abbreviation, language = language, edition = edition, source = fileName)
        return CollectionValidator.validate(ParsedCollection(meta, books, report.issues))
    }

    // ---- corrections ---------------------------------------------------------------------------

    fun renameCollection(n: String) = copy(name = n)

    fun renameWork(w: Int, n: String) = editWork(w) { it.copy(name = n) }

    fun renameSection(w: Int, s: Int, label: String) = editSection(w, s) {
        val m = HeadingPatterns.match(label, allowBare = false)
        it.copy(label = label, number = m?.number ?: it.number.takeIf { _ -> m == null && it.kind != SectionKind.TITLED }, title = m?.title,
            kind = m?.kind ?: if (it.kind == SectionKind.TEXT) SectionKind.TITLED else it.kind)
    }

    /** Changes a section's type ("chapter" → "ode"); with [sameKind], also every other section of the work that had the same type. */
    fun setSectionKind(w: Int, s: Int, kind: String, sameKind: Boolean = false): ImportDraft = editWork(w) { work ->
        val old = work.sections.getOrNull(s)?.kind ?: return@editWork work
        work.copy(sections = work.sections.mapIndexed { i, x -> if (i == s || (sameKind && x.kind == old)) x.copy(kind = kind) else x })
    }

    fun setLevel(w: Int, s: Int, level: Int) = editSection(w, s) { it.copy(level = level.coerceIn(0, 4)) }

    /** Removes a section and its text (for a table of contents or other matter that is not part of the work). */
    fun removeSection(w: Int, s: Int): ImportDraft = editWork(w) { work ->
        if (s !in work.sections.indices) work else work.copy(sections = work.sections.take(s) + work.sections.drop(s + 1))
    }

    /** Makes section [s] the first section of a new work named after it; a heading with no text of its own becomes just the name. */
    fun startWorkAt(w: Int, s: Int): ImportDraft {
        val work = works.getOrNull(w) ?: return this
        if (s <= 0 || s >= work.sections.size) return this
        val head = work.sections[s]
        val rest = work.sections.drop(s).let { if (head.blocks.isEmpty()) it.drop(1) else it }
        if (rest.isEmpty()) return this
        val base = rest.minOf { it.level }
        val created = DraftWork(
            name = head.displayName(s),
            sections = rest.map { it.copy(level = it.level - base) },
            numbering = work.numbering,
            versesDetected = work.versesDetected,
        )
        return copy(works = works.take(w) + work.copy(sections = work.sections.take(s)) + created + works.drop(w + 1))
    }

    /** Joins work [w] onto the end of the work before it: its name becomes a heading and its sections are nested under it. */
    fun joinWithPreviousWork(w: Int): ImportDraft {
        if (w <= 0 || w >= works.size) return this
        val prev = works[w - 1]
        val cur = works[w]
        val introBlocks = cur.intro?.split(Regex("\n\\s*\n"))?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.map { DraftBlock(key = "", printed = null, kind = BlockKind.PARAGRAPH, text = it) }.orEmpty()
        val heading = DraftSection(
            label = cur.name, kind = SectionKind.TITLED, number = null, title = null, level = 0,
            page = cur.sections.firstOrNull()?.page, content = emptyList(), blocks = renumber(introBlocks), edited = introBlocks.isNotEmpty(),
        )
        val nested = cur.sections.map { it.copy(level = (it.level + 1).coerceAtMost(4)) }
        val joined = prev.copy(sections = prev.sections + heading + nested)
        return copy(works = works.take(w - 1) + joined + works.drop(w + 1))
    }

    /** Starts a new section at block [b] of section [s]. */
    fun splitSection(w: Int, s: Int, b: Int, label: String): ImportDraft = editWork(w) { work ->
        val sec = work.sections[s]
        if (b <= 0 || b >= sec.blocks.size) return@editWork work
        val first = sec.copy(blocks = renumber(sec.blocks.take(b)), content = emptyList(), edited = true)
        val m = HeadingPatterns.match(label, allowBare = false)
        val second = DraftSection(label, m?.kind ?: SectionKind.TITLED, m?.number, m?.title, sec.level, sec.blocks[b].page, emptyList(), renumber(sec.blocks.drop(b)), edited = true)
        work.copy(sections = work.sections.take(s) + first + second + work.sections.drop(s + 1))
    }

    /** Joins section [s] with the one after it; the second heading is kept as a heading inside the text. */
    fun mergeWithNext(w: Int, s: Int): ImportDraft = editWork(w) { work ->
        if (s + 1 >= work.sections.size) return@editWork work
        val a = work.sections[s]
        val b = work.sections[s + 1]
        val bBlocks = b.blocks.mapIndexed { i, blk -> if (i == 0 && b.label != null) blk.copy(heading = listOfNotNull(b.label.trim(), blk.heading).joinToString(" · ")) else blk }
        val merged = a.copy(blocks = renumber(a.blocks + bBlocks), content = a.content + listOfNotNull(b.label?.let { SourceItem.Minor(it) }) + b.content, edited = a.edited || b.edited)
        work.copy(sections = work.sections.take(s) + merged + work.sections.drop(s + 2))
    }

    /** Re-divides a work's sections as numbered verses or as the document's paragraphs. */
    fun setNumbering(w: Int, mode: Numbering): ImportDraft = editWork(w) { work ->
        work.copy(numbering = mode, sections = work.sections.map { sec ->
            if (sec.content.isEmpty()) sec else sec.copy(blocks = Segmenter.segment(sec.content, mode, notes).blocks, edited = false)
        })
    }

    /** Joins block [b] with the one after it. */
    fun mergeBlocks(w: Int, s: Int, b: Int): ImportDraft = editSection(w, s) { sec ->
        if (b + 1 >= sec.blocks.size) return@editSection sec
        val x = sec.blocks[b]
        val y = sec.blocks[b + 1]
        val sep = if (x.kind == BlockKind.STANZA || y.kind == BlockKind.STANZA) "\n" else " "
        val joined = x.copy(text = x.text + sep + (y.printed?.let { "$it " } ?: "") + y.text, notes = x.notes + y.notes)
        sec.copy(blocks = renumber(sec.blocks.take(b) + joined + sec.blocks.drop(b + 2)), edited = true)
    }

    /** Splits block [b] at character [at]; a number printed at the split point becomes the new block's number. */
    fun splitBlock(w: Int, s: Int, b: Int, at: Int): ImportDraft = editSection(w, s) { sec ->
        val x = sec.blocks[b]
        if (at <= 0 || at >= x.text.length) return@editSection sec
        val head = x.text.substring(0, at).trimEnd()
        var tail = x.text.substring(at).trimStart()
        var printed: String? = null
        Regex("^(\\d{1,3}[a-z]?)\\.?\\s+").find(tail)?.let { m ->
            if (x.printed != null) { printed = m.groupValues[1]; tail = tail.substring(m.range.last + 1) }
        }
        if (head.isEmpty() || tail.isEmpty()) return@editSection sec
        val first = x.copy(text = head)
        val second = DraftBlock(key = "", printed = printed, kind = if (printed != null) BlockKind.VERSE else x.kind, text = tail, page = x.page)
        sec.copy(blocks = renumber(sec.blocks.take(b) + first + second + sec.blocks.drop(b + 1)), edited = true)
    }

    private fun editWork(w: Int, f: (DraftWork) -> DraftWork): ImportDraft =
        copy(works = works.mapIndexed { i, x -> if (i == w) f(x) else x })

    private fun editSection(w: Int, s: Int, f: (DraftSection) -> DraftSection): ImportDraft =
        editWork(w) { work -> work.copy(sections = work.sections.mapIndexed { i, x -> if (i == s) f(x) else x }) }

    companion object {
        /** Internal keys after an edit: printed numbers where unique, "p1", "p2" … for unnumbered blocks. */
        fun renumber(blocks: List<DraftBlock>): List<DraftBlock> {
            val used = HashSet<String>()
            var unnumbered = 0
            return blocks.map { b ->
                val key = if (b.printed != null) {
                    var k = b.printed.lowercase()
                    var n = 2
                    while (!used.add(k)) k = "${b.printed.lowercase()}~${n++}"
                    k
                } else {
                    var k = ParsedVerse.unnumberedKey(++unnumbered)
                    while (!used.add(k)) k = ParsedVerse.unnumberedKey(++unnumbered)
                    k
                }
                b.copy(key = key)
            }
        }
    }
}
