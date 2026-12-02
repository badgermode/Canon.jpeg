package com.canonlibrary.app.importer

import com.canonlibrary.app.data.db.BlockKind

/**
 * Format-independent result of reading a text for import (from any supported file).
 * Nothing is written to the database until the user has reviewed this and confirmed
 * the import.
 *
 * Collection → works ([ParsedBook]) → sections ([ParsedChapter]) → content blocks
 * ([ParsedVerse]). A block is a numbered verse when the document prints a number for
 * it ([ParsedVerse.printed]); otherwise it is an unnumbered paragraph or stanza and no
 * number is shown for it.
 */
data class ParsedCollection(
    val meta: ParsedMeta,
    val books: List<ParsedBook>,
    val warnings: List<ImportIssue> = emptyList(),
) {
    val chapterCount get() = books.sumOf { it.chapters.size }
    val verseCount get() = books.sumOf { b -> b.chapters.sumOf { it.verses.size } }
    /** Blocks that carry a printed number. */
    val numberedCount get() = books.sumOf { b -> b.chapters.sumOf { c -> c.verses.count { it.printed != null } } }
    val errors get() = warnings.filter { it.severity == Severity.ERROR }
    val canImport get() = errors.isEmpty() && verseCount > 0
}

data class ParsedMeta(
    val id: String? = null,
    val name: String,
    val abbreviation: String? = null,
    val language: String? = null,
    val edition: String? = null,
    val description: String? = null,
    val source: String? = null,
    /**
     * Revision of a built-in text's content (1 when not stated). When a new app version ships
     * a higher revision, the installed copy is brought up to date (see BundledLibrary).
     */
    val revision: Int? = null,
)

data class ParsedBook(
    val name: String,
    val abbreviation: String? = null,
    val chapterLabel: String? = null,
    val intro: String? = null,
    val chapters: List<ParsedChapter>,
    /** Author or attributed author, only when the document states it. */
    val author: String? = null,
)

data class ParsedChapter(
    /** Printed number, or an internal sequence when [numbered] is false. Unique within the book. */
    val number: Int,
    val title: String? = null,
    val intro: String? = null,
    val summary: String? = null,
    val verses: List<ParsedVerse>,
    val commentary: List<ParsedCommentary> = emptyList(),
    /** The heading as printed ("Ode 1.", "CHAPTER IV", "Introduction"); null for plain numbered chapters. */
    val label: String? = null,
    /** "chapter", "ode", "psalm", "homily", "part", "titled" …; null = plain chapter. */
    val kind: String? = null,
    val level: Int = 0,
    val numbered: Boolean = true,
    val page: Int? = null,
)

data class ParsedVerse(
    /** Internal key, unique within the section (the printed number for numbered verses). */
    val label: String,
    val text: String,
    val heading: String? = null,
    val marker: String? = null,
    val tags: List<String> = emptyList(),
    /** The number as printed, shown to the reader; null for an unnumbered paragraph or stanza. */
    val printed: String? = label,
    /** "verse", "paragraph" or "stanza". */
    val kind: String = if (printed != null) BlockKind.VERSE else BlockKind.PARAGRAPH,
    val page: Int? = null,
) {
    /** Numeric part of the printed number ("25a" -> 25); 0 for unnumbered blocks. */
    val number: Int get() = printed?.let { numberOf(it) } ?: 0

    companion object {
        private val LEADING_DIGITS = Regex("^(\\d+)")
        fun numberOf(label: String): Int = LEADING_DIGITS.find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        /** Internal key for the n-th unnumbered block of a section (1-based). */
        fun unnumberedKey(n: Int) = "p$n"
    }
}

data class ParsedCommentary(val from: String, val to: String, val text: String)

enum class Severity { INFO, WARNING, ERROR }

data class ImportIssue(val severity: Severity, val message: String, val location: String? = null) {
    override fun toString() = (location?.let { "$it: " } ?: "") + message
}

/** Thrown when a file cannot be read as a text at all; the message is shown to the user. */
class ImportFailure(message: String, val details: List<String> = emptyList()) : Exception(message)

/**
 * Integrity checks shared by every import path. Problems that would put wrong
 * references or duplicated/missing text into the library are ERRORs and block
 * the import; unusual-but-possible structures are WARNINGs shown for review.
 *
 * Verse numbers are optional: a text of unnumbered paragraphs is as valid as a
 * numbered one. Only printed numbers are checked for sequence.
 */
object CollectionValidator {
    private val NUMERIC = Regex("^\\d+[a-z]?$")
    private val PRINTED = Regex("^\\S{1,16}$")

    fun validate(parsed: ParsedCollection): ParsedCollection {
        val issues = parsed.warnings.toMutableList()
        if (parsed.meta.name.isBlank()) issues += ImportIssue(Severity.ERROR, "The collection has no name.")
        if (parsed.books.isEmpty()) issues += ImportIssue(Severity.ERROR, "No works were found.")
        val seenBooks = HashSet<String>()
        for (book in parsed.books) {
            val bkey = book.name.trim().lowercase()
            if (book.name.isBlank()) issues += ImportIssue(Severity.ERROR, "A work has no name.")
            if (!seenBooks.add(bkey)) {
                issues += ImportIssue(Severity.ERROR, "The name \"${book.name}\" is used for more than one work.")
            }
            if (book.chapters.isEmpty()) {
                issues += ImportIssue(Severity.WARNING, "Has no sections.", book.name)
            }
            val seenChapters = HashSet<Int>()
            var prevChapter = Int.MIN_VALUE
            for (ch in book.chapters) {
                val where = "${book.name} ${ch.label?.trim()?.trimEnd('.') ?: ch.number}"
                if (!seenChapters.add(ch.number)) {
                    issues += ImportIssue(Severity.ERROR, "Section ${ch.number} appears more than once.", book.name)
                }
                if (ch.numbered && ch.number <= prevChapter) {
                    issues += ImportIssue(Severity.WARNING, "${ch.label ?: "Chapter ${ch.number}"} comes after ${prevChapter}.", book.name)
                }
                if (ch.numbered) prevChapter = ch.number
                if (ch.verses.isEmpty() && ch.intro.isNullOrBlank() && ch.summary.isNullOrBlank()) {
                    issues += ImportIssue(Severity.INFO, "Section has no text.", where)
                }
                val seenKeys = HashSet<String>()
                var prev: ParsedVerse? = null
                for (v in ch.verses) {
                    val ref = if (v.printed != null) "$where:${v.printed}" else where
                    if (v.label.isBlank()) issues += ImportIssue(Severity.ERROR, "A block has no key.", ref)
                    if (!seenKeys.add(v.label)) {
                        issues += ImportIssue(Severity.ERROR, "Verse ${v.label} appears more than once.", where)
                    }
                    v.printed?.let { p ->
                        if (!PRINTED.matches(p)) issues += ImportIssue(Severity.ERROR, "Verse number \"$p\" is not a short label.", ref)
                    }
                    if (v.text.isBlank()) {
                        issues += ImportIssue(Severity.ERROR, "Verse has no text.", ref)
                    }
                    val pp = prev?.printed
                    val vp = v.printed
                    if (pp != null && vp != null && NUMERIC.matches(pp) && NUMERIC.matches(vp)) {
                        val order = compareLabels(pp, vp)
                        if (order >= 0) {
                            issues += ImportIssue(Severity.WARNING, "Verse $vp follows verse $pp.", where)
                        } else if (ParsedVerse.numberOf(vp) > ParsedVerse.numberOf(pp) + 1) {
                            issues += ImportIssue(Severity.WARNING, "Numbering skips from $pp to $vp.", where)
                        }
                    } else if (pp == null && vp != null && prev == null && NUMERIC.matches(vp) && ParsedVerse.numberOf(vp) > 1) {
                        issues += ImportIssue(Severity.INFO, "First verse is $vp.", where)
                    }
                    if (vp != null || prev == null) prev = v
                }
                for (c in ch.commentary) {
                    if (c.from !in seenKeys || c.to !in seenKeys) {
                        issues += ImportIssue(Severity.WARNING, "A note for ${c.from}–${c.to} refers to a block that does not exist and will be skipped.", where)
                    }
                }
            }
        }
        if (parsed.verseCount == 0) issues += ImportIssue(Severity.ERROR, "No text was found.")
        return parsed.copy(warnings = issues.distinct())
    }

    /** Orders labels like 1 < 2 < 2a < 2b < 3. */
    fun compareLabels(a: String, b: String): Int {
        val na = ParsedVerse.numberOf(a)
        val nb = ParsedVerse.numberOf(b)
        if (na != nb) return na.compareTo(nb)
        return a.dropWhile { it.isDigit() }.compareTo(b.dropWhile { it.isDigit() })
    }
}
