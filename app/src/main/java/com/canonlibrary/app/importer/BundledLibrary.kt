package com.canonlibrary.app.importer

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
 * back, but the Library screen offers to reinstall it.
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
                installed++
            }
            settings.markBundledOffered(id)
        }
        installed
    }

    suspend fun install(asset: String) = withContext(Dispatchers.IO) {
        val parsed = read(asset)
        writer.write(parsed, SourceType.BUNDLED, parsed.meta.source, preferredUid = parsed.meta.id)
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
        val RETIRED: Map<String, List<String>> = mapOf(
            "true-testament-v7.6-en" to listOf("true-testament-v7.6-evangelion", "true-testament-v7.6-letters"),
            "true-testament-v7.6-grc" to listOf("true-testament-v7.6-evangelion", "true-testament-v7.6-letters"),
        )
    }
}
