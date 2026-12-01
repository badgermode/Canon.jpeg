package com.canonlibrary.app.importer

import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.CanonDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Writes an installed collection back out in the app's JSON import format, so a
 * text imported from PDF can be backed up, corrected by hand and re-imported.
 */
class CollectionExporter(private val db: CanonDatabase) {

    private val json = Json { prettyPrint = true; prettyPrintIndent = " " }

    suspend fun export(collectionId: Long): String {
        val dao = db.libraryDao()
        val c = dao.getCollection(collectionId) ?: error("Collection not found")
        val root = buildJsonObject {
            put("format", "canon-collection")
            put("formatVersion", 2)
            putJsonObject("collection") {
                put("id", c.uid)
                put("name", c.name)
                putIfNotNull("abbreviation", c.abbreviation)
                putIfNotNull("language", c.language)
                putIfNotNull("edition", c.edition)
                putIfNotNull("description", c.description)
                putIfNotNull("source", c.sourceName)
            }
            putJsonArray("books") {
                for (b in dao.getBooks(collectionId)) {
                    addJsonObject {
                        put("name", b.name)
                        putIfNotNull("abbreviation", b.abbreviation)
                        putIfNotNull("chapterLabel", b.chapterLabel)
                        putIfNotNull("author", b.author)
                        putIfNotNull("intro", b.intro)
                        putJsonArray("chapters") {
                            for (ch in dao.getChapters(b.id)) {
                                addJsonObject {
                                    put("number", ch.number)
                                    putIfNotNull("label", ch.label)
                                    putIfNotNull("kind", ch.kind)
                                    if (ch.level != 0) put("level", ch.level)
                                    if (!ch.numbered) put("numbered", false)
                                    ch.page?.let { put("page", it) }
                                    putIfNotNull("title", ch.title)
                                    putIfNotNull("intro", ch.intro)
                                    putIfNotNull("summary", ch.summary)
                                    putJsonArray("verses") {
                                        for (v in dao.getVerses(ch.id)) {
                                            addJsonObject {
                                                v.printedLabel?.let { put("number", it) }
                                                if (v.label != v.printedLabel) put("key", v.label)
                                                if (v.kind != BlockKind.VERSE) put("kind", v.kind)
                                                put("text", v.text)
                                                putIfNotNull("heading", v.heading)
                                                putIfNotNull("marker", v.marker)
                                                v.tags?.takeIf { it.isNotBlank() }?.let { tags ->
                                                    putJsonArray("tags") { tags.split('\n').forEach { add(it) } }
                                                }
                                                v.page?.let { put("page", it) }
                                            }
                                        }
                                    }
                                    val notes = dao.getCommentary(ch.id)
                                    if (notes.isNotEmpty()) {
                                        putJsonArray("commentary") {
                                            for (n in notes) addJsonObject {
                                                put("from", n.fromLabel)
                                                put("to", n.toLabel)
                                                put("text", n.text)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
    }

    private fun JsonObjectBuilder.putIfNotNull(key: String, value: String?) {
        if (!value.isNullOrBlank()) put(key, value)
    }
}
