package com.canonlibrary.app.importer

import com.canonlibrary.app.data.db.BlockKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Reads the app's JSON import format (see docs/JSON_IMPORT_FORMAT.md).
 *
 * Two layouts are accepted:
 *  - nested:  { "collection": {...}, "books": [ { "name", "chapters": [ { "number", "verses": [...] } ] } ] }
 *  - flat:    { "collection": {...}, "verses": [ { "book", "chapter", "verse", "text" }, ... ] }
 *
 * The file is walked by hand (rather than decoded into classes) so that every
 * problem can be reported with its exact location in plain language.
 */
object JsonImporter {

    private val json = Json { isLenient = true; allowTrailingComma = true; allowComments = true }

    fun parse(text: String, fallbackName: String? = null): ParsedCollection {
        val root = try {
            json.parseToJsonElement(text.removePrefix("﻿"))
        } catch (e: Exception) {
            throw ImportFailure(
                "This file is not valid JSON, so it cannot be imported.",
                listOfNotNull(e.message?.lineSequence()?.firstOrNull()),
            )
        }
        val obj = root as? JsonObject
            ?: throw ImportFailure("The JSON file must contain an object { … } at the top level.")
        val issues = mutableListOf<ImportIssue>()

        val collObj = obj["collection"] as? JsonObject
        val name = collObj?.str("name") ?: obj.str("name") ?: fallbackName
            ?: throw ImportFailure("The file does not say what the collection is called (\"collection\": { \"name\": … }).")
        val meta = ParsedMeta(
            id = collObj?.str("id") ?: obj.str("id"),
            name = name.trim(),
            abbreviation = collObj?.str("abbreviation") ?: obj.str("abbreviation"),
            language = collObj?.str("language") ?: obj.str("language"),
            edition = collObj?.str("edition") ?: obj.str("edition"),
            description = collObj?.str("description") ?: obj.str("description"),
            source = collObj?.str("source") ?: obj.str("source"),
            revision = collObj?.int("revision"),
        )

        val books = when {
            obj["books"] is JsonArray -> parseNested(obj["books"] as JsonArray, issues)
            obj["verses"] is JsonArray -> parseFlat(obj["verses"] as JsonArray, issues)
            else -> throw ImportFailure("The file has neither a \"books\" list nor a \"verses\" list.")
        }
        return CollectionValidator.validate(ParsedCollection(meta, books, issues))
    }

    /**
     * Reads only the `"collection": { … }` object found near the start of [head] (the
     * first few kilobytes of a file), or returns null if it is not there in full.
     */
    fun collectionHeader(head: String): ParsedMeta? {
        val key = head.indexOf("\"collection\"")
        if (key < 0) return null
        val start = head.indexOf('{', key)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in start until head.length) {
            val ch = head[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
            } else when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> if (--depth == 0) { end = i; break }
            }
        }
        if (end < 0) return null
        val obj = try {
            json.parseToJsonElement(head.substring(start, end + 1)) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val name = obj.str("name") ?: return null
        return ParsedMeta(
            id = obj.str("id"),
            name = name.trim(),
            abbreviation = obj.str("abbreviation"),
            language = obj.str("language"),
            edition = obj.str("edition"),
            description = obj.str("description"),
            source = obj.str("source"),
            revision = obj.int("revision"),
        )
    }

    private fun parseNested(arr: JsonArray, issues: MutableList<ImportIssue>): List<ParsedBook> =
        arr.mapIndexedNotNull { bi, el ->
            val where = "books[$bi]"
            val b = el as? JsonObject ?: run {
                issues += ImportIssue(Severity.ERROR, "Each book must be an object.", where); return@mapIndexedNotNull null
            }
            val name = b.str("name") ?: run {
                issues += ImportIssue(Severity.ERROR, "Book has no \"name\".", where); return@mapIndexedNotNull null
            }
            val rawChapters = (b["chapters"] as? JsonArray) ?: run {
                issues += ImportIssue(Severity.ERROR, "Book has no \"chapters\" list.", name)
                return@mapIndexedNotNull ParsedBook(name = name.trim(), chapters = emptyList())
            }
            // Sections known only by a title (no "number") get an internal key above every printed number.
            val printedNumbers = rawChapters.mapNotNull { (it as? JsonObject)?.int("number") }
            var nextKey = (printedNumbers.maxOrNull() ?: 0) + 1
            val chapters = rawChapters.mapIndexedNotNull { ci, cel ->
                val cwhere = "$name, chapters[$ci]"
                val c = cel as? JsonObject ?: run {
                    issues += ImportIssue(Severity.ERROR, "Each chapter must be an object.", cwhere); return@mapIndexedNotNull null
                }
                val label = c.str("label")
                val printedNumber = c.int("number")
                if (printedNumber == null && label == null) {
                    issues += ImportIssue(Severity.ERROR, "Chapter has neither a whole-number \"number\" nor a \"label\".", cwhere)
                    return@mapIndexedNotNull null
                }
                val number = printedNumber ?: nextKey++
                val numbered = (c["numbered"] as? JsonPrimitive)?.booleanOrNull ?: (printedNumber != null)
                var unnumbered = 0
                val verses = (c["verses"] as? JsonArray)?.mapIndexedNotNull { vi, vel ->
                    parseVerse(vel, "$name ${label ?: number}, verses[$vi]", issues) { ParsedVerse.unnumberedKey(++unnumbered) }
                } ?: emptyList()
                val commentary = (c["commentary"] as? JsonArray)?.mapNotNull { cm ->
                    val o = cm as? JsonObject ?: return@mapNotNull null
                    val from = o.label("from") ?: return@mapNotNull null
                    val txt = o.str("text") ?: return@mapNotNull null
                    ParsedCommentary(from, o.label("to") ?: from, txt)
                } ?: emptyList()
                ParsedChapter(
                    number = number,
                    title = c.str("title"),
                    intro = c.str("intro"),
                    summary = c.str("summary"),
                    verses = verses,
                    commentary = commentary,
                    label = label,
                    kind = c.str("kind")?.lowercase(),
                    level = c.int("level")?.coerceIn(0, 6) ?: 0,
                    numbered = numbered,
                    page = c.int("page"),
                )
            }
            ParsedBook(
                name = name.trim(),
                abbreviation = b.str("abbreviation"),
                chapterLabel = b.str("chapterLabel"),
                intro = b.str("intro"),
                chapters = chapters,
                author = b.str("author"),
            )
        }

    /**
     * A verse with a "number" is a numbered verse. Without one it is an unnumbered
     * paragraph or stanza ("kind"), stored under an internal key from [nextKey].
     */
    private fun parseVerse(el: JsonElement, where: String, issues: MutableList<ImportIssue>, nextKey: () -> String): ParsedVerse? {
        val v = el as? JsonObject ?: run {
            issues += ImportIssue(Severity.ERROR, "Each verse must be an object.", where); return null
        }
        val printed = v.label("number") ?: v.label("verse") ?: v.label("n")
        val text = v.str("text") ?: run {
            issues += ImportIssue(Severity.ERROR, "${printed?.let { "Verse $it" } ?: "A paragraph"} has no text.", where); return null
        }
        val tags = when (val t = v["tags"]) {
            is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            is JsonPrimitive -> listOfNotNull(t.takeIf { it.isString }?.content)
            else -> emptyList()
        }
        val kind = v.str("kind")?.lowercase()
            ?: if (printed != null) BlockKind.VERSE else if ('\n' in text.trim()) BlockKind.STANZA else BlockKind.PARAGRAPH
        // "key" keeps the internal key of a block across export and re-import (needed when a
        // document prints the same number twice, so annotations still find their block)
        return ParsedVerse(
            label = v.label("key") ?: printed ?: nextKey(),
            text = text.trim(),
            heading = v.str("heading"),
            marker = v.str("marker"),
            tags = tags,
            printed = printed,
            kind = kind,
            page = v.int("page"),
        )
    }

    private fun parseFlat(arr: JsonArray, issues: MutableList<ImportIssue>): List<ParsedBook> {
        // Keep books and sections in order of first appearance. A section is a "chapter"
        // number, or a "section" title for texts without numbered chapters.
        data class Sec(val number: Int?, val label: String?, val verses: MutableList<ParsedVerse> = mutableListOf(), var unnumbered: Int = 0)
        val books = LinkedHashMap<String, LinkedHashMap<String, Sec>>()
        val bookNames = HashMap<String, String>()
        arr.forEachIndexed { i, el ->
            val where = "verses[$i]"
            val o = el as? JsonObject ?: run {
                issues += ImportIssue(Severity.ERROR, "Each verse must be an object.", where); return@forEachIndexed
            }
            val book = o.str("book") ?: run {
                issues += ImportIssue(Severity.ERROR, "Verse has no \"book\".", where); return@forEachIndexed
            }
            val chapter = o.int("chapter")
            val section = o.str("section")
            if (chapter == null && section == null) {
                issues += ImportIssue(Severity.ERROR, "Verse has no whole-number \"chapter\" (or \"section\" title).", where); return@forEachIndexed
            }
            val key = book.trim().lowercase()
            bookNames.putIfAbsent(key, book.trim())
            val sec = books.getOrPut(key) { LinkedHashMap() }.getOrPut(chapter?.toString() ?: "s:$section") { Sec(chapter, section) }
            val verse = parseVerse(o, where, issues) { ParsedVerse.unnumberedKey(++sec.unnumbered) } ?: return@forEachIndexed
            sec.verses.add(verse)
        }
        return books.map { (key, sections) ->
            var nextKey = (sections.values.mapNotNull { it.number }.maxOrNull() ?: 0) + 1
            ParsedBook(
                name = bookNames.getValue(key),
                chapters = sections.values.map { s ->
                    ParsedChapter(
                        number = s.number ?: nextKey++,
                        verses = s.verses,
                        label = s.label,
                        kind = if (s.number == null) com.canonlibrary.app.data.db.SectionKind.TITLED else null,
                        numbered = s.number != null,
                    )
                },
            )
        }
    }

    // ---- helpers ----------------------------------------------------------------
    private fun JsonObject.str(key: String): String? {
        val p = this[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || !p.isString) return null
        return p.content.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.int(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.intOrNull ?: p.content.trim().toIntOrNull()
    }

    /** A verse label may be written as a number (12) or a string ("12", "12a"). */
    private fun JsonObject.label(key: String): String? {
        val p = this[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || p.booleanOrNull != null) return null
        return p.content.trim().lowercase().takeIf { it.isNotEmpty() }
    }
}
