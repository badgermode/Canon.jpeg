package com.canonlibrary.app.importer.analysis

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.ImportIssue
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.Severity
import com.canonlibrary.app.importer.doc.DocBlock
import com.canonlibrary.app.importer.doc.DocBreak
import com.canonlibrary.app.importer.doc.DocFormat
import com.canonlibrary.app.importer.doc.DocHeading
import com.canonlibrary.app.importer.doc.DocParagraph
import com.canonlibrary.app.importer.doc.InlineMark
import com.canonlibrary.app.importer.doc.MarkKind
import com.canonlibrary.app.importer.doc.SourceDocument

/**
 * Divides a text into its parts. Each piece is passed on with how confident the result is.
 *
 * It works from several signals together, never a single pattern:
 *
 *  - **Title, byline, front matter**: the most prominent text before the first section; a
 *    "translated by …" or "by …" line under it; anything else before the first section
 *    becomes the work's introduction (nothing is dropped).
 *  - **Sections**: heading families, i.e. the same structural noun repeated with numbers in
 *    sequence ("Ode 1." … "Ode 42.", "CHAPTER I" …), counted only when the line looks like
 *    a heading (standing apart, centred, larger, bold, or marked as a heading by the format).
 *    Formats with heading levels (EPUB, DOCX, ODT, HTML, Markdown, RTF) also give titled
 *    sections and their hierarchy. A family whose numbering restarts under another
 *    heading is nested under it ("Book II" → "Chapter 1"); several titled works whose
 *    numbering restarts become separate works.
 *  - **Verses**: within each section, [VerseNumbering] decides whether the numbers in the
 *    text are verse numbers. If most sections are convincingly numbered the work is read
 *    as numbered verses; otherwise its paragraphs and stanzas are kept as they are, and
 *    no number is shown.
 *  - **Confidence**: High when sections and numbering are clear, Medium when something
 *    needs a look (irregular numbering, headings recognised only by their typography),
 *    Low when the text has no recognisable structure. The reasons are listed.
 */
object StructureAnalyzer {

    private val BYLINE = Regex(
        "^(?:(translated|edited|compiled|rendered|done into english|englished|arranged|revised)(?:\\s+and\\s+\\w+)?\\s+(?:by|from)\\s+.+|by\\s+[\\p{Lu}].+|attributed to\\s+.+|translation\\s+by\\s+.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val SMALL_WORDS = setOf("of", "the", "and", "a", "an", "in", "on", "to", "for", "by", "with", "at", "from", "or", "nor", "but", "as")

    private class Cand(val index: Int, val text: String, val explicitLevel: Int, val visual: Float, val pattern: HeadingPatterns.Match?, val page: Int?)

    private class Family(val key: String, val members: List<Cand>) {
        val numbers = members.map { it.pattern!!.number }
        val regular: Float get() = if (members.size < 2) 0f else (1 until members.size).count { numbers[it] == numbers[it - 1] + 1 }.toFloat() / (members.size - 1)
        val restarts: Int get() = (1 until members.size).count { numbers[it] <= numbers[it - 1] }
        /** Like [regular], but a sequence that starts again at 1 (in a new work or part) counts as in order. */
        /** Share of steps where the number goes up (a selection of psalms or odes still rises). */
        val increasing: Float get() = if (members.size < 2) 0f else (1 until members.size).count { numbers[it] > numbers[it - 1] }.toFloat() / (members.size - 1)
        val regularAcrossRestarts: Float get() = if (members.size < 2) 0f else
            (1 until members.size).count { numbers[it] == numbers[it - 1] + 1 || numbers[it] == 1 }.toFloat() / (members.size - 1)
    }

    fun analyze(doc: SourceDocument): ImportDraft {
        doc.preParsed?.let { return fromParsed(doc, it) }
        val blocks = doc.blocks.filter { it !is DocBreak && !(it is DocParagraph && it.text.isBlank()) }
        if (blocks.isEmpty()) throw ImportFailure("No text was found in this file.")
        referencePerLine(doc, blocks)?.let { return it }

        val issues = ArrayList<ImportIssue>()
        val reasons = ArrayList<String>()
        doc.warnings.forEach { issues += ImportIssue(Severity.INFO, it) }

        val paras = blocks.filterIsInstance<DocParagraph>()
        val medianProm = weightedMedian(paras.map { it.prominence to it.text.length }).takeIf { it > 0f } ?: 1f
        val bodyBold = paras.sumOf { if (it.bold) it.text.length else 0 } > paras.sumOf { it.text.length } * 0.5

        // ---- 1. heading candidates --------------------------------------------------------------
        val cands = ArrayList<Cand>()
        blocks.forEachIndexed { i, b ->
            when (b) {
                is DocHeading -> cands += Cand(i, b.text.trim(), b.level, 3f + (b.prominence / medianProm - 1f) * 4f, HeadingPatterns.match(b.text), b.page)
                is DocParagraph -> {
                    val t = b.text.trim()
                    if (b.listItem || t.length > 120 || t.count { it == '\n' } > 1) return@forEachIndexed
                    var visual = 0f
                    val prom = b.prominence / medianProm
                    if (prom >= 1.15f) visual += 2f
                    if (b.bold && !bodyBold) visual += 1f
                    if (b.centered) visual += 1.2f
                    if (b.isolated) visual += 0.8f
                    val letters = t.filter { it.isLetter() }
                    if (letters.length >= 3 && letters.all { it.isUpperCase() }) visual += 0.6f
                    if (b.italic && t.length < 80) visual += 0.3f
                    if (t.length > 60 && t.last() in ".;,") visual -= 1f
                    val pattern = HeadingPatterns.match(t, allowBare = visual >= 1.2f)
                    if (visual >= 1.6f || pattern != null && (visual >= 0.8f || pattern.kind != null && t.length <= 40)) {
                        cands += Cand(i, t.replace('\n', ' '), 0, visual, pattern, b.page)
                    }
                }
                else -> Unit
            }
        }

        // ---- 2. heading families ----------------------------------------------------------------
        val families = cands.filter { it.pattern != null }
            .groupBy { c -> c.pattern!!.kind ?: "bare:${c.pattern.style}" }
            .map { (k, v) -> Family(k, v) }
            .filter { f ->
                f.members.size >= 2 && (f.regular >= 0.6f || f.restarts >= 1 && f.regular >= 0.4f ||
                    // "Psalm 3, Psalm 4, Psalm 11 …": a named selection whose numbers rise is a series of sections too
                    !f.key.startsWith("bare:") && f.members.size >= 3 && f.increasing >= 0.85f)
            }
            .filter { f -> !f.key.startsWith("bare:") || f.members.all { it.visual >= 1.6f || it.explicitLevel > 0 } }
        val sectionFamily = families.maxWithOrNull(compareBy<Family>({ it.members.size * (0.5f + it.regular) }, { it.regular }))

        // explicit heading levels (formats that mark headings)
        val explicit = cands.filter { it.explicitLevel > 0 }

        var titleCand: Cand? = null
        val sectionStarts = LinkedHashMap<Int, SectionStart>() // block index -> what starts there
        var workTitles = emptyList<Cand>()
        var structureKind: String
        var sectionRegularity = 1f

        if (sectionFamily != null) {
            structureKind = "family"
            val parents = families.filter { it !== sectionFamily && isParent(it, sectionFamily) }
            val parentIdx = parents.flatMap { it.members }.map { it.index }.toSet()
            for (c in sectionFamily.members) sectionStarts[c.index] = SectionStart(c, level = if (parentIdx.isNotEmpty()) 1 else 0)
            for (p in parents) for (c in p.members) sectionStarts[c.index] = SectionStart(c, level = 0)
            // titled headings ranked above the sections, where section numbering restarts after them → separate works
            val firstSection = sectionStarts.keys.minOrNull() ?: 0
            val above = cands.filter { c -> c.index !in sectionStarts && c.pattern == null && rankAbove(c, sectionFamily.members.first()) }
            workTitles = above.filter { c -> c.index > firstSection && restartsAfter(c.index, sectionFamily) }
            if (workTitles.isNotEmpty()) {
                // the heading before the first section names the first work
                above.lastOrNull { it.index < firstSection }?.let { workTitles = listOf(it) + workTitles }
            }
            val minor = cands.filter { it.index !in sectionStarts && it !in workTitles && it.index > firstSection }
            for (m in minor) sectionStarts.putIfAbsent(m.index, SectionStart(m, level = -1))
            val f = sectionFamily
            // numbering that starts again under each work or part is in order
            sectionRegularity = if (workTitles.isNotEmpty() || parents.isNotEmpty()) f.regularAcrossRestarts else f.regular
            reasons += "Found ${f.members.size} section headings of the form \"${f.members.first().text.take(40)}\"" +
                (if (sectionRegularity >= 0.95f) ", numbered in sequence" + (if (f.restarts > 0) " within each work or part." else ".") else ", with irregular numbering.")
        } else if (explicit.size >= 2) {
            structureKind = "levels"
            val levels = explicit.map { it.explicitLevel }
            val top = levels.minOrNull()!!
            val topCount = levels.count { it == top }
            val firstHeading = explicit.first()
            // a single top-level heading at the start is the title; otherwise top-level headings divide the text
            val sectionLevel = if (topCount == 1 && firstHeading.explicitLevel == top && levels.any { it > top }) {
                titleCand = firstHeading
                levels.filter { it > top }.groupingBy { it }.eachCount().maxByOrNull { (lvl, n) -> n * 10 - lvl }!!.key
            } else top
            val parentsAbove = explicit.filter { it.explicitLevel < sectionLevel && it !== titleCand }
            if (parentsAbove.size >= 2) workTitles = parentsAbove
            for (c in explicit) {
                if (c === titleCand || c in workTitles) continue
                val lvl = when {
                    c.explicitLevel == sectionLevel -> 0
                    c.explicitLevel < sectionLevel -> 0
                    c.explicitLevel == sectionLevel + 1 && explicit.count { it.explicitLevel == sectionLevel + 1 } >= 2 -> 1
                    else -> -1 // a minor heading inside a section
                }
                sectionStarts[c.index] = SectionStart(c, lvl)
            }
            // pattern-free paragraphs that look like headings inside sections: minor headings
            for (c in cands) if (c.explicitLevel == 0 && c.index !in sectionStarts && c !== titleCand && c.visual >= 2.5f) sectionStarts[c.index] = SectionStart(c, -1)
            reasons += "The document marks ${explicit.count { it.explicitLevel == sectionLevel }} headings at one level; they were taken as its sections."
        } else {
            // typography only (PDF, plain text)
            val visual = cands.filter { it.visual >= 2f || it.explicitLevel == 0 && it.visual >= 3f }
            if (visual.size >= 3 || visual.size >= 2 && paras.size > visual.size * 2) {
                structureKind = "visual"
                titleCand = visual.first().takeIf { first ->
                    blocks.take(first.index).none { it is DocParagraph && it.text.length > 200 } &&
                        visual.drop(1).all { it.visual < first.visual + 0.01f } && first.visual > visual.drop(1).maxOf { it.visual }
                }
                for (c in visual) if (c !== titleCand) sectionStarts[c.index] = SectionStart(c, 0)
                reasons += "No numbered headings were found; ${sectionStarts.size} lines that stand apart like headings were taken as section titles."
            } else {
                structureKind = "none"
            }
        }

        // ---- 3. title, byline, front matter ---------------------------------------------------------
        val firstSectionIndex = (sectionStarts.filterValues { it.level >= 0 }.keys + workTitles.map { it.index }).minOrNull() ?: blocks.size
        if (titleCand == null) {
            titleCand = cands.filter { it.index < firstSectionIndex && it.index !in sectionStarts && it !in workTitles }
                .filter { it.pattern == null && !BYLINE.matches(it.text) }
                .maxByOrNull { it.visual - it.index * 0.05f }
                ?: if (workTitles.isEmpty() && structureKind == "none") cands.firstOrNull { it.index <= 2 && it.pattern == null && it.visual >= 2f } else null
        }
        val title = titleCand?.let { tidyTitle(it.text) }
            ?: doc.metaTitle?.let { tidyTitle(it) }
            ?: fileTitle(doc.fileName)
        var edition: String? = null
        var author: String? = doc.metaAuthor
        val front = ArrayList<DocBlock>()
        for (i in 0 until firstSectionIndex) {
            val b = blocks[i]
            if (titleCand != null && i == titleCand!!.index) continue
            val t = (b as? DocParagraph)?.text?.trim() ?: (b as? DocHeading)?.text?.trim() ?: continue
            if (edition == null && author == null && i <= (titleCand?.index ?: 0) + 3 && t.length < 160 && BYLINE.matches(t)) {
                val line = t.trimEnd('.')
                if (line.startsWith("by ", ignoreCase = true)) author = line.substring(3).trim() else edition = line
                continue
            }
            if (edition == null && i <= (titleCand?.index ?: 0) + 3 && t.length < 160 && BYLINE.matches(t)) { edition = t.trimEnd('.'); continue }
            front += b
        }

        // ---- 4. works and sections ------------------------------------------------------------------
        class WorkB(val name: String, val author: String?) {
            val sections = ArrayList<SecB>()
            var intro = ArrayList<DocBlock>()
        }
        val works = ArrayList<WorkB>()
        var work = WorkB(title, author)
        works += work
        var sec: SecB? = null
        val workTitleIdx = workTitles.associateBy { it.index }
        // front matter: a titled heading in it opens a section of its own ("Preface"); loose text is the introduction
        val frontHasHeading = front.any { b -> cands.any { c -> c.index == blocks.indexOf(b) && c.visual >= 2f } }
        if (frontHasHeading) {
            for (b in front) {
                val idx = blocks.indexOf(b)
                val c = cands.firstOrNull { it.index == idx && it.visual >= 2f }
                if (c != null) {
                    sec = SecB(c.text, SectionKind.TITLED, null, null, 0, c.page).also { work.sections += it }
                } else if (b is DocParagraph) {
                    sec?.content?.add(SourceItem.Para(b)) ?: work.intro.add(b)
                }
            }
        } else {
            work.intro.addAll(front.filterIsInstance<DocParagraph>())
        }
        for (i in firstSectionIndex until blocks.size) {
            val b = blocks[i]
            val wt = workTitleIdx[i]
            if (wt != null) {
                if (works.size == 1 && work.sections.isEmpty() && (work.intro.isEmpty() || wt === workTitles.first())) {
                    works.clear()
                    work = WorkB(tidyTitle(wt.text), null).also { works += it }
                    if (front.isNotEmpty() && !frontHasHeading) work.intro.addAll(front.filterIsInstance<DocParagraph>())
                } else {
                    work = WorkB(uniqueName(tidyTitle(wt.text), works.map { it.name }), null).also { works += it }
                }
                sec = null
                continue
            }
            val start = sectionStarts[i]
            if (start != null && start.level >= 0) {
                val p = start.cand.pattern
                val kind = p?.kind ?: if (p != null) SectionKind.CHAPTER else SectionKind.TITLED
                sec = SecB(start.cand.text, kind, p?.number, p?.title, start.level, start.cand.page).also { work.sections += it }
                continue
            }
            if (start != null && start.level < 0) {
                // between a work's title and its first section, a subheading ("THE SECOND SECTION") introduces the work
                if (sec == null && work.sections.isEmpty() && workTitles.isNotEmpty()) {
                    work.intro.add(DocParagraph(start.cand.text, isolated = true, page = start.cand.page))
                    continue
                }
                val s = sec ?: SecB(null, SectionKind.TEXT, null, null, 0, start.cand.page).also { work.sections += it; sec = it }
                s.content += SourceItem.Minor(start.cand.text)
                continue
            }
            when (b) {
                is DocParagraph -> {
                    // in a text of several works, lines between a work's title and its first section introduce the work
                    if (sec == null && work.sections.isEmpty() && workTitles.isNotEmpty()) { work.intro.add(b); continue }
                    val s = sec ?: SecB(null, SectionKind.TEXT, null, null, 0, b.page).also { work.sections += it; sec = it }
                    val title = if (s.number != null && s.title == null && s.content.isEmpty()) sectionTitleLine(b) else null
                    if (title != null) {
                        s.title = title
                        val rest = b.text.substringAfter('\n').trim()
                        if (rest.isNotEmpty()) s.content += SourceItem.Para(b.copy(text = rest, lineBroken = '\n' in rest, marks = emptyList()))
                    } else {
                        s.content += SourceItem.Para(b)
                    }
                }
                is DocHeading -> {
                    val s = sec ?: SecB(null, SectionKind.TEXT, null, null, 0, b.page).also { work.sections += it; sec = it }
                    s.content += SourceItem.Minor(b.text)
                }
                else -> Unit
            }
        }
        // a work with no sections of its own: its whole text is one section
        for (w in works) if (w.sections.isEmpty() && w.intro.isNotEmpty()) {
            w.sections += SecB(null, SectionKind.TEXT, null, null, 0, w.intro.firstOrNull()?.page).also { s ->
                w.intro.filterIsInstance<DocParagraph>().forEach { s.content += SourceItem.Para(it) }
            }
            w.intro.clear()
        }

        // ---- 5. verses or paragraphs, per work --------------------------------------------------------
        var anyVerses = false
        var irregular = 0
        var verseTotal = 0
        val draftWorks = works.filter { it.sections.isNotEmpty() }.map { w ->
            val fits = w.sections.map { s -> Segmenter.fitOf(s.content) }
            val eligible = fits.count { it.candidates.size >= 2 || it.textLength > 300 }
            val numbered = fits.count { it.numbered }
            val numberedText = w.sections.indices.filter { fits[it].numbered }.sumOf { fits[it].textLength }
            val totalText = fits.sumOf { it.textLength }.coerceAtLeast(1)
            val mode = if (eligible > 0 && numbered >= eligible * 0.6 && numberedText >= totalText * 0.5) Numbering.VERSES else Numbering.PARAGRAPHS
            if (numbered > 0) anyVerses = true
            val sections = w.sections.mapIndexed { si, s ->
                val seg = Segmenter.segment(s.content, mode, doc.notes)
                val where = "${w.name}, ${s.label?.trim()?.trimEnd('.') ?: "section ${si + 1}"}"
                seg.fit?.let { fit ->
                    verseTotal += fit.chosen.size
                    if (mode == Numbering.VERSES) {
                        val gaps = fit.gaps
                        if (gaps.isNotEmpty()) { irregular += gaps.size; issues += ImportIssue(Severity.WARNING, "No verse ${gaps.joinToString(", ")} is printed.", where) }
                        fit.misprints.forEach { m -> irregular++; issues += ImportIssue(Severity.WARNING, "Verse number ${m.candidate.printed} is printed where ${m.slot} was expected; kept as printed.", where) }
                        fit.ocrFixes.forEach { m -> issues += ImportIssue(Severity.INFO, "\"${m.candidate.raw}\" is printed with letters for digits; read as verse ${m.candidate.value}.", where) }
                        fit.leftInText.forEach { c -> irregular++; issues += ImportIssue(Severity.INFO, "The number ${c.printed} does not fit the verse sequence and was left in the text.", where) }
                        if (fit.chosen.isEmpty() && s.content.any { it is SourceItem.Para }) issues += ImportIssue(Severity.INFO, "No verse numbers here; its paragraphs were kept as they are.", where)
                    }
                }
                DraftSection(s.label, s.kind, s.number, s.title, s.level, s.page, s.content.toList(), seg.blocks)
            }
            if (mode == Numbering.PARAGRAPHS && numbered > 0) {
                issues += ImportIssue(Severity.WARNING, "$numbered of ${w.sections.size} sections print numbers that could be verse numbers; the text was kept as paragraphs. Switch to numbered verses if they are.", w.name)
            }
            // an unnamed section left without any text (a lone subheading) is dropped when the work has others
            val kept = sections.filterNot { it.label == null && it.kind == SectionKind.TEXT && it.blocks.isEmpty() }.ifEmpty { sections }
            DraftWork(tidyTitle(w.name), w.author, w.intro.filterIsInstance<DocParagraph>().joinToString("\n\n") { it.text }.ifBlank { null }, kept, mode, numbered > 0)
        }
        if (draftWorks.isEmpty()) throw ImportFailure("No text was found in this file.")

        // ---- 6. confidence ---------------------------------------------------------------------------
        val sectionCount = draftWorks.sumOf { it.sections.size }
        val paragraphs = paras.size
        var confidence = Confidence.HIGH
        when (structureKind) {
            "family" -> if (sectionRegularity < 0.9f) { confidence = Confidence.MEDIUM; reasons += "Some section numbers are out of sequence." }
            "levels" -> Unit
            "visual" -> { confidence = Confidence.MEDIUM; reasons += "Section titles were recognised from their typography only." }
            else -> {
                confidence = if (paragraphs > 30) Confidence.LOW else Confidence.MEDIUM
                reasons += if (paragraphs > 30) "No headings were found in a long text: it was kept as one section of ${paragraphs} paragraphs." else "No headings were found: the text was kept as one section."
            }
        }
        val versesMode = draftWorks.any { it.numbering == Numbering.VERSES }
        if (versesMode) {
            val rate = if (verseTotal > 0) irregular.toFloat() / verseTotal else 0f
            reasons += "Verse numbers were found in the text" + if (irregular > 0) " ($irregular irregularities: missing, repeated or misprinted numbers)." else "."
            if (rate > 0.01f && confidence == Confidence.HIGH) confidence = Confidence.MEDIUM
        } else if (anyVerses) {
            if (confidence == Confidence.HIGH) confidence = Confidence.MEDIUM
        } else {
            reasons += "No verse numbers: paragraphs and stanzas are kept as the document has them."
        }
        val garbled = paras.sumOf { p -> p.text.count { it == '�' } }
        if (garbled > 20) { confidence = Confidence.LOW; reasons += "The text contains unreadable characters ($garbled)." }

        val structure = buildString {
            append(if (draftWorks.size == 1) "1 work" else "${draftWorks.size} works")
            append(" · ").append(if (sectionCount == 1) "1 section" else "$sectionCount sections")
            val all = draftWorks.flatMap { it.sections }
            val named = all.filter { it.label != null }
            if (named.size >= 2) append(" (${named.first().displayName(0)} … ${named.last().displayName(0)})")
            append(" · ").append(if (versesMode) "numbered verses" else "paragraphs, no verse numbers")
        }
        val footnotes = draftWorks.sumOf { w -> w.sections.sumOf { s -> s.blocks.sumOf { it.notes.size } } }
        val hierarchy = draftWorks.any { w -> w.sections.any { it.level > 0 } }
        val report = AnalysisReport(confidence, reasons, structure, footnotes, hierarchy, issues)
        val name = if (draftWorks.size == 1) draftWorks.first().name else title
        return ImportDraft(name, edition, doc.language, doc.fileName, doc.format, draftWorks, report, doc.notes)
    }

    private class SectionStart(val cand: Cand, val level: Int)

    /**
     * The first line of a stanza-like block straight after a numbered heading, when it reads like a
     * title ("Psalm 3" followed by "Help when enemies multiply"): short, starting with a capital,
     * without a verse number or closing punctuation, and with more lines below it.
     */
    private fun sectionTitleLine(b: DocParagraph): String? {
        if (!b.lineBroken || '\n' !in b.text || b.marks.isNotEmpty()) return null
        val first = b.text.substringBefore('\n').trim()
        if (first.length !in 3..70 || !first.first().isUpperCase() || first.last() in ".,;:" || first.first().isDigit()) return null
        if (first.split(' ').size > 10) return null
        return first
    }

    private class SecB(val label: String?, val kind: String, val number: Int?, var title: String?, val level: Int, val page: Int?) {
        val content = ArrayList<SourceItem>()
    }

    /** True if [sections]' numbering restarts after each heading of [parent]. */
    private fun isParent(parent: Family, sections: Family): Boolean {
        if (parent.members.size < 2 || sections.restarts == 0) return false
        var ok = 0
        for (p in parent.members) {
            val next = sections.members.firstOrNull { it.index > p.index } ?: continue
            if (next.pattern!!.number <= 1) ok++
        }
        return ok >= parent.members.size * 0.8
    }

    private fun restartsAfter(index: Int, sections: Family): Boolean {
        val next = sections.members.firstOrNull { it.index > index } ?: return false
        val prev = sections.members.lastOrNull { it.index < index } ?: return false
        return next.pattern!!.number <= prev.pattern!!.number
    }

    private fun rankAbove(c: Cand, section: Cand): Boolean = when {
        c.explicitLevel > 0 && section.explicitLevel > 0 -> c.explicitLevel < section.explicitLevel
        else -> c.visual > section.visual + 0.5f
    }

    private fun uniqueName(n: String, taken: List<String>): String {
        if (taken.none { it.equals(n, true) }) return n
        var k = 2
        while (taken.any { it.equals("$n ($k)", true) }) k++
        return "$n ($k)"
    }

    /** "THE ODES OF SOLOMON." → "The Odes of Solomon"; mixed-case titles are kept as printed. */
    fun tidyTitle(raw: String): String {
        val t = raw.replace(Regex("\\s+"), " ").trim().trimEnd('.', ':', ';', ',').trim()
        val letters = t.filter { it.isLetter() }
        if (letters.length < 3 || letters.any { it.isLowerCase() }) return t
        return t.lowercase().split(' ').mapIndexed { i, w ->
            if (i > 0 && w in SMALL_WORDS) w
            else if (HeadingPatterns.roman(w) != null && w.length <= 4 && i > 0) w.uppercase()
            else w.replaceFirstChar { it.uppercase() }
        }.joinToString(" ")
    }

    private fun weightedMedian(xs: List<Pair<Float, Int>>): Float {
        if (xs.isEmpty()) return 1f
        val sorted = xs.sortedBy { it.first }
        val total = sorted.sumOf { it.second.toLong() }
        var acc = 0L
        for ((v, w) in sorted) { acc += w; if (acc * 2 >= total) return v }
        return sorted.last().first
    }

    // ---- texts with the reference on every line ("Genesis 1:1 In the beginning …") ------------------

    private val REF_LINE = Regex("^(?:((?:[1-3]\\s?)?\\p{Lu}[\\p{L}.]+(?:\\s(?:of\\s)?\\p{Lu}[\\p{L}]+)*)\\s+)?(\\d{1,3})[:.](\\d{1,3}[a-z]?)\\s+(.+)$")

    private fun referencePerLine(doc: SourceDocument, blocks: List<DocBlock>): ImportDraft? {
        val lines = blocks.flatMap { b ->
            when (b) {
                is DocParagraph -> b.text.split('\n').map { it.trim() to b.page }
                is DocHeading -> listOf(b.text.trim() to b.page)
                else -> emptyList()
            }
        }.filter { it.first.isNotEmpty() }
        if (lines.size < 5) return null
        val matched = lines.count { REF_LINE.matches(it.first) }
        if (matched < lines.size * 0.8) return null
        data class V(val book: String?, val ch: Int, val v: String, var text: String, val page: Int?)
        val verses = ArrayList<V>()
        var heading: String? = null
        val titleLines = ArrayList<String>()
        for ((l, page) in lines) {
            val m = REF_LINE.matchEntire(l)
            if (m == null) {
                if (verses.isEmpty()) titleLines += l else verses.last().text += " " + l
                continue
            }
            verses += V(m.groupValues[1].ifBlank { null }, m.groupValues[2].toInt(), m.groupValues[3], m.groupValues[4].trim(), page)
        }
        val title = titleLines.firstOrNull()?.let { tidyTitle(it) } ?: doc.metaTitle ?: fileTitle(doc.fileName)
        val issues = ArrayList<ImportIssue>()
        val works = verses.groupBy { it.book ?: title }.map { (book, vs) ->
            val sections = vs.groupBy { it.ch }.map { (ch, cv) ->
                val blocks = ImportDraft.renumber(cv.map { DraftBlock("", it.v, BlockKind.VERSE, it.text, page = it.page) })
                DraftSection("Chapter $ch", SectionKind.CHAPTER, ch, null, 0, cv.first().page, emptyList(), blocks)
            }
            DraftWork(book, null, null, sections, Numbering.VERSES, true)
        }
        heading = null
        val report = AnalysisReport(
            if (matched == lines.size) Confidence.HIGH else Confidence.MEDIUM,
            listOf("Every line begins with its own reference (book chapter:verse), so books, chapters and verses were read from them."),
            "${works.size} ${if (works.size == 1) "book" else "books"} · ${works.sumOf { it.sections.size }} chapters · numbered verses",
            0, false, issues,
        )
        return ImportDraft(title, null, doc.language, doc.fileName, doc.format, works, report, doc.notes)
    }

    // ---- files that state their own structure (OSIS, Zefania, Gospel JSON, Bible PDFs) ---------------

    private fun fromParsed(doc: SourceDocument, p: ParsedCollection): ImportDraft {
        val works = p.books.map { b ->
            val sections = b.chapters.map { c ->
                DraftSection(
                    label = c.label, kind = c.kind ?: SectionKind.CHAPTER, number = if (c.numbered) c.number else null, title = c.title,
                    level = c.level, page = c.page, content = emptyList(),
                    blocks = c.verses.map { v ->
                        DraftBlock(v.label, v.printed, v.kind, v.text, v.heading, v.page, c.commentary.filter { it.from == v.label }.map { it.text })
                    },
                )
            }
            DraftWork(b.name, b.author, b.intro, sections, if (b.chapters.any { c -> c.verses.any { it.printed != null } }) Numbering.VERSES else Numbering.PARAGRAPHS, true)
        }
        val inferred = doc.format == DocFormat.PDF
        val warnings = p.warnings.count { it.severity == Severity.WARNING }
        val confidence = when {
            p.errors.isNotEmpty() -> Confidence.LOW
            inferred && (warnings > 0 || p.warnings.any { "inferred" in it.message }) -> Confidence.MEDIUM
            else -> Confidence.HIGH
        }
        val name = if (p.books.size > 1 && p.meta.name.equals(p.books.first().name, ignoreCase = true)) fileTitle(doc.fileName) else p.meta.name
        val report = AnalysisReport(
            confidence,
            listOf(
                if (inferred) "Verse numbers were recognised from how they are printed (labels, superscript, small or bold numbers), books from their titles and chapters from their headings or numbering."
                else "The file states its own books, chapters and verses; they were kept exactly.",
            ),
            "${works.size} ${if (works.size == 1) "work" else "works"} · ${works.sumOf { it.sections.size }} sections · " +
                if (p.numberedCount > 0) "numbered verses" else "paragraphs",
            p.books.sumOf { b -> b.chapters.sumOf { it.commentary.size } }, works.any { w -> w.sections.any { it.level > 0 } },
            p.warnings,
        )
        return ImportDraft(name, p.meta.edition, p.meta.language, doc.fileName, doc.format, works, report, doc.notes)
    }

    /** A title made from a file name: "odes_of_solomon.pdf" → "Odes of Solomon". */
    fun fileTitle(fileName: String): String {
        val base = fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ").trim()
        if (base.any { it.isUpperCase() }) return tidyTitle(base)
        return base.split(' ').mapIndexed { i, w -> if (i > 0 && w in SMALL_WORDS) w else w.replaceFirstChar { it.uppercase() } }.joinToString(" ")
    }
}

/** Divides a section's material into blocks: numbered verses, or the document's own paragraphs and stanzas. */
object Segmenter {

    class Result(val blocks: List<DraftBlock>, val fit: VerseNumbering.Fit?)

    private class Flat(val text: String, val paraStarts: List<Int>, val paras: List<DocParagraph>, val marks: List<InlineMark>, val headings: List<Pair<Int, String>>)

    private fun flatten(content: List<SourceItem>): Flat {
        val sb = StringBuilder()
        val starts = ArrayList<Int>()
        val paras = ArrayList<DocParagraph>()
        val marks = ArrayList<InlineMark>()
        val headings = ArrayList<Pair<Int, String>>()
        for (item in content) {
            when (item) {
                is SourceItem.Minor -> headings += sb.length to item.text
                is SourceItem.Para -> {
                    if (sb.isNotEmpty()) sb.append('\u2029')
                    starts += sb.length
                    paras += item.p
                    val off = sb.length
                    sb.append(item.p.text)
                    item.p.marks.forEach { marks += it.copy(start = it.start + off, end = it.end + off) }
                }
            }
        }
        return Flat(sb.toString(), starts, paras, marks, headings)
    }

    private val ENDS_SENTENCE = Regex("[.,;:!?\u201D\u2019\"']$")
    private val STARTS_WITH_NUMBER = Regex("^\\(?\\d{1,3}[a-z]?[.)]?\\s")

    /**
     * In numbered text, a short line of its own that reads like a title (a capital first letter,
     * no closing punctuation; a reference in brackets may follow) and is followed by a paragraph
     * that begins with a verse number is a section heading inside the text, such as "Paul's
     * Greeting to Titus (2 Corinthians 8:16–24)". It becomes the next verse's heading rather than
     * part of a verse.
     */
    fun withMinorHeadings(content: List<SourceItem>): List<SourceItem> {
        if (content.size < 2) return content
        return content.mapIndexed { i, item ->
            val p = (item as? SourceItem.Para)?.p ?: return@mapIndexed item
            val t = p.text.trim()
            val next = (content.getOrNull(i + 1) as? SourceItem.Para)?.p?.text?.trim() ?: return@mapIndexed item
            val words = t.substringBefore('(').trim().split(Regex("\\s+"))
            val titleLike = '\n' !in t && t.length in 3..110 && t.first().isUpperCase() && !ENDS_SENTENCE.containsMatchIn(t) &&
                !STARTS_WITH_NUMBER.containsMatchIn("$t ") && words.size in 1..14 && p.marks.isEmpty()
            if (titleLike && STARTS_WITH_NUMBER.containsMatchIn(next)) SourceItem.Minor(t) else item
        }
    }

    fun fitOf(content: List<SourceItem>): VerseNumbering.Fit {
        val f = flatten(withMinorHeadings(content))
        return VerseNumbering.fit(VerseNumbering.candidates(f.text, f.paraStarts.toSet(), f.marks), f.text.length)
    }

    fun segment(content: List<SourceItem>, mode: Numbering, notes: Map<String, String>): Result {
        val f = flatten(if (mode == Numbering.VERSES) withMinorHeadings(content) else content)
        if (f.text.isEmpty()) return Result(emptyList(), null)
        fun paraIndexAt(pos: Int) = f.paraStarts.indexOfLast { it <= pos }.coerceAtLeast(0)
        fun notesIn(from: Int, to: Int) = f.marks.filter { it.kind == MarkKind.NOTE_REF && it.start in from..to }.mapNotNull { m -> m.noteId?.let { notes[it] } }
        // A heading belongs to the block that starts right after it. A heading followed by text that
        // begins no block (a verse number in mid-paragraph) goes with the next block that starts; none is lost.
        fun headingFor(from: Int, @Suppress("UNUSED_PARAMETER") to: Int, taken: MutableSet<Int>): String? {
            val hs = f.headings.withIndex().filter { (i, h) -> i !in taken && h.first <= from }
            hs.forEach { taken += it.index }
            return hs.joinToString(" · ") { it.value.second }.ifBlank { null }
        }
        val takenHeadings = HashSet<Int>()

        if (mode == Numbering.VERSES) {
            val fit = VerseNumbering.fit(VerseNumbering.candidates(f.text, f.paraStarts.toSet(), f.marks), f.text.length)
            if (fit.chosen.isNotEmpty()) {
                val out = ArrayList<DraftBlock>()
                val firstStart = fit.chosen.first().candidate.start
                // text before the first verse: kept as unnumbered paragraphs
                if (firstStart > 0) {
                    var pos = 0
                    for ((i, st) in f.paraStarts.withIndex()) {
                        if (st >= firstStart) break
                        val end = minOf(f.paraStarts.getOrNull(i + 1)?.minus(1) ?: f.text.length, firstStart)
                        val t = f.text.substring(st, end).trim()
                        if (t.isNotEmpty()) {
                            val p = f.paras[i]
                            out += DraftBlock("", null, if (p.lineBroken) BlockKind.STANZA else BlockKind.PARAGRAPH, t,
                                heading = headingFor(st, end, takenHeadings), page = p.page, notes = notesIn(st, end))
                        }
                        pos = end
                    }
                }
                fit.chosen.forEachIndexed { i, ch ->
                    val c = ch.candidate
                    val end = fit.chosen.getOrNull(i + 1)?.candidate?.start ?: f.text.length
                    val raw = f.text.substring(c.textStart.coerceAtMost(end), end)
                    val poetic = (paraIndexAt(c.start)..paraIndexAt(maxOf(c.start, end - 1))).any { f.paras.getOrNull(it)?.lineBroken == true }
                    val text = raw.replace("\u2029", if (poetic) "\n" else " ").trim()
                    if (text.isEmpty()) return@forEachIndexed
                    out += DraftBlock("", c.printed, BlockKind.VERSE, text,
                        heading = headingFor(c.start, end, takenHeadings), page = f.paras[paraIndexAt(c.start)].page, notes = notesIn(c.start, end))
                }
                return Result(ImportDraft.renumber(out), fit)
            }
        }
        // paragraphs and stanzas, as the document has them
        val out = f.paras.mapIndexed { i, p ->
            val st = f.paraStarts[i]
            val end = st + p.text.length
            DraftBlock("", null, if (p.lineBroken) BlockKind.STANZA else BlockKind.PARAGRAPH, p.text.trim(),
                heading = headingFor(st, end, takenHeadings), page = p.page, notes = notesIn(st, end))
        }.filter { it.text.isNotEmpty() }
        val fit = if (mode == Numbering.VERSES) VerseNumbering.fit(VerseNumbering.candidates(f.text, f.paraStarts.toSet(), f.marks), f.text.length) else null
        return Result(ImportDraft.renumber(out), fit)
    }
}
