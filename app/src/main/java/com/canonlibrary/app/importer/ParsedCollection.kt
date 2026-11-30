package com.canonlibrary.app.importer

/**
 * Format-independent result of reading a text for import (from JSON or PDF).
 * Nothing is written to the database until the user has reviewed this and
 * confirmed the import.
 */
data class ParsedCollection(
    val meta: ParsedMeta,
    val books: List<ParsedBook>,
    val warnings: List<ImportIssue> = emptyList(),
) {
    val chapterCount get() = books.sumOf { it.chapters.size }
    val verseCount get() = books.sumOf { b -> b.chapters.sumOf { it.verses.size } }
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
)

data class ParsedBook(
    val name: String,
    val abbreviation: String? = null,
    val chapterLabel: String? = null,
    val intro: String? = null,
    val chapters: List<ParsedChapter>,
)

data class ParsedChapter(
    val number: Int,
    val title: String? = null,
    val intro: String? = null,
    val summary: String? = null,
    val verses: List<ParsedVerse>,
    val commentary: List<ParsedCommentary> = emptyList(),
)

data class ParsedVerse(
    val label: String,
    val text: String,
    val heading: String? = null,
    val marker: String? = null,
    val tags: List<String> = emptyList(),
) {
    /** Numeric part of the label ("25a" -> 25). */
    val number: Int get() = numberOf(label)

    companion object {
        private val LEADING_DIGITS = Regex("^(\\d+)")
        fun numberOf(label: String): Int = LEADING_DIGITS.find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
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
 */
object CollectionValidator {
    private val LABEL = Regex("^\\d+[a-z]?$")

    fun validate(parsed: ParsedCollection): ParsedCollection {
        val issues = parsed.warnings.toMutableList()
        if (parsed.meta.name.isBlank()) issues += ImportIssue(Severity.ERROR, "The collection has no name.")
        if (parsed.books.isEmpty()) issues += ImportIssue(Severity.ERROR, "No books were found.")
        val seenBooks = HashSet<String>()
        for (book in parsed.books) {
            val bkey = book.name.trim().lowercase()
            if (book.name.isBlank()) issues += ImportIssue(Severity.ERROR, "A book has no name.")
            if (!seenBooks.add(bkey)) {
                issues += ImportIssue(Severity.ERROR, "The book name \"${book.name}\" appears more than once.")
            }
            if (book.chapters.isEmpty()) {
                issues += ImportIssue(Severity.WARNING, "Book has no chapters.", book.name)
            }
            val seenChapters = HashSet<Int>()
            var prevChapter = Int.MIN_VALUE
            for (ch in book.chapters) {
                val where = "${book.name} ${ch.number}"
                if (!seenChapters.add(ch.number)) {
                    issues += ImportIssue(Severity.ERROR, "Chapter ${ch.number} appears more than once.", book.name)
                }
                if (ch.number <= prevChapter) {
                    issues += ImportIssue(Severity.WARNING, "Chapter ${ch.number} comes after chapter $prevChapter.", book.name)
                }
                prevChapter = ch.number
                if (ch.verses.isEmpty()) {
                    issues += ImportIssue(Severity.INFO, "Chapter has no verses.", where)
                }
                val seenLabels = HashSet<String>()
                var prev: ParsedVerse? = null
                for (v in ch.verses) {
                    val ref = "$where:${v.label}"
                    if (!LABEL.matches(v.label)) {
                        issues += ImportIssue(Severity.ERROR, "Verse label \"${v.label}\" is not a number (optionally followed by a letter).", ref)
                    }
                    if (!seenLabels.add(v.label)) {
                        issues += ImportIssue(Severity.ERROR, "Verse ${v.label} appears more than once.", where)
                    }
                    if (v.text.isBlank()) {
                        issues += ImportIssue(Severity.ERROR, "Verse has no text.", ref)
                    }
                    prev?.let { p ->
                        val order = compareLabels(p.label, v.label)
                        if (order >= 0) {
                            issues += ImportIssue(Severity.WARNING, "Verse ${v.label} follows verse ${p.label}.", where)
                        } else if (v.number > p.number + 1) {
                            issues += ImportIssue(Severity.WARNING, "Numbering skips from ${p.label} to ${v.label}.", where)
                        }
                    } ?: run {
                        if (v.number > 1) issues += ImportIssue(Severity.INFO, "First verse is ${v.label}.", where)
                    }
                    prev = v
                }
                for (c in ch.commentary) {
                    if (c.from !in seenLabels || c.to !in seenLabels) {
                        issues += ImportIssue(Severity.WARNING, "Commentary for ${c.from}–${c.to} refers to a verse that does not exist and will be skipped.", where)
                    }
                }
            }
        }
        if (parsed.verseCount == 0) issues += ImportIssue(Severity.ERROR, "No verses were found.")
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
