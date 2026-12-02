package com.canonlibrary.app.importer

import com.canonlibrary.app.data.GroupRepository
import android.content.Context
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The texts shipped inside the APK (the JSON files in app/src/main/assets/library), produced
 * from the supplied PDFs by tools/pdf-extraction. Each bundled text is installed
 * once, on first launch; if the user later removes one it is not silently put
 * back, but the Library screen offers to reinstall it. A file whose "revision" is
 * higher than the installed copy's replaces that copy's text in place.
 */
class BundledLibrary(
    private val context: Context,
    private val db: CanonDatabase,
    private val settings: SettingsRepository,
) {
    data class Bundled(val asset: String, val id: String, val name: String, val description: String?)

    private val writer = LibraryWriter(db)

    suspend fun available(): List<Bundled> = withContext(Dispatchers.IO) {
        assetNames().map { asset ->
            val meta = header(asset) ?: read(asset).meta
            Bundled(asset, meta.id ?: asset, meta.name, meta.description)
        }
    }

    /** Installs every bundled text that has never been offered before. Safe to call on every start. */
    suspend fun installNew(): Int = withContext(Dispatchers.IO) {
        val offered = settings.bundledOffered()
        val installedUids = db.libraryDao().getCollectionUids().toSet()
        var installed = 0
        for (asset in assetNames()) {
            // Only the file's header is read to see whether it is new, so later starts do
            // not parse every bundled text (the New Testament alone is 1.5 MB).
            val known = header(asset)?.id
            if (known != null && known in offered) continue
            val parsed = read(asset)
            val id = parsed.meta.id ?: asset
            if (id in offered) continue
            if (id !in installedUids) {
                writer.write(parsed, SourceType.BUNDLED, parsed.meta.source, preferredUid = id)
                settings.setBundledRevision(id, parsed.meta.revision ?: 1)
                installed++
            }
            settings.markBundledOffered(id)
        }
        installed
    }

    suspend fun install(asset: String) = withContext(Dispatchers.IO) {
        val parsed = read(asset)
        val saved = writer.write(parsed, SourceType.BUNDLED, parsed.meta.source, preferredUid = parsed.meta.id)
        if (saved.uid == parsed.meta.id) settings.setBundledRevision(saved.uid, parsed.meta.revision ?: 1)
        saved
    }

    /**
     * Brings installed built-in texts up to date when this version of the app ships a newer
     * revision of them (1.3.1, for example, leaves out the True Testament's "Doctrine:" lines,
     * which point into a part of the book the app does not include). The text is replaced in
     * place, so bookmarks, notes, highlights, the reading position, the name the user gave it and
     * its place in the library are all kept. Texts the user imported are never touched.
     * Returns the names of the texts that were updated.
     */
    suspend fun refreshChanged(): List<String> = withContext(Dispatchers.IO) {
        val installed = settings.bundledRevisions()
        val updated = ArrayList<String>()
        for (asset in assetNames()) {
            val meta = header(asset) ?: read(asset).meta
            val id = meta.id ?: continue
            val revision = meta.revision ?: 1
            if (revision <= (installed[id] ?: 1)) continue
            val existing = db.libraryDao().getCollectionByUid(id)
            if (existing != null && existing.sourceType == SourceType.BUNDLED) {
                writer.replaceContent(existing, read(asset))
                updated += existing.name
            }
            settings.setBundledRevision(id, revision)
        }
        updated
    }

    /**
     * Makes the app's default collections (1.3.2: "Marcionite texts", holding Evangelion and Letters),
     * each once, on the first start at which one of its texts is installed: on a new installation and
     * on the update from an earlier version alike. After that the collection is the user's: renamed,
     * changed or deleted, it is never made again. Returns how many were made.
     */
    suspend fun installDefaultGroups(groups: GroupRepository): Int = withContext(Dispatchers.IO) {
        val offered = settings.defaultGroupsOffered()
        val installed = db.libraryDao().getCollectionUids().toSet()
        var made = 0
        for (g in DEFAULT_GROUPS) {
            if (g.uid in offered || g.texts.none { it in installed }) continue
            if (!groups.exists(g.uid)) {
                groups.create(g.name, g.texts, uid = g.uid)
                made++
            }
            settings.markDefaultGroupOffered(g.uid)
        }
        made
    }

    private fun assetNames(): List<String> =
        (context.assets.list(DIR) ?: emptyArray()).filter { it.endsWith(".json") }.sorted()

    /**
     * The "collection" object at the start of a bundled file, read without parsing the
     * books. Null if the file is not laid out that way (the caller then parses it all).
     */
    internal fun header(asset: String): ParsedMeta? = try {
        val head = context.assets.open("$DIR/$asset").bufferedReader().use { r ->
            val buf = CharArray(HEADER_CHARS)
            var n = 0
            while (n < buf.size) {
                val k = r.read(buf, n, buf.size - n)
                if (k < 0) break
                n += k
            }
            String(buf, 0, n)
        }
        JsonImporter.collectionHeader(head)
    } catch (e: Exception) {
        null
    }

    private fun read(asset: String): ParsedCollection {
        val text = context.assets.open("$DIR/$asset").bufferedReader().use { it.readText() }
        val parsed = JsonImporter.parse(text)
        check(parsed.canImport) { "Bundled text $asset failed validation: ${parsed.errors}" }
        return parsed
    }

    companion object {
        const val DIR = "library"
        private const val HEADER_CHARS = 16 * 1024

        /**
         * Built-in texts shipped by earlier versions that later versions replaced, with
         * their replacements. Version 1.1 split the True Testament into "Evangelion" and
         * "Letters" and dropped the Greek.
         */
        /** A collection the app makes for the user (see [installDefaultGroups]). */
        data class DefaultGroup(val uid: String, val name: String, val texts: List<String>)

        val DEFAULT_GROUPS = listOf(
            DefaultGroup("g-marcionite-texts", "Marcionite texts", listOf("true-testament-v7.6-evangelion", "true-testament-v7.6-letters")),
        )

        val RETIRED: Map<String, List<String>> = mapOf(
            "true-testament-v7.6-en" to listOf("true-testament-v7.6-evangelion", "true-testament-v7.6-letters"),
            "true-testament-v7.6-grc" to listOf("true-testament-v7.6-evangelion", "true-testament-v7.6-letters"),
        )
    }
}
