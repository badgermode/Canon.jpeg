package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.ImportFailure
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream

/**
 * EPUB 2 and 3. The reading order is the package's spine (META-INF/container.xml →
 * OPF); each content document is read by [HtmlExtractor]. The table of contents (EPUB 3
 * nav or EPUB 2 NCX) supplies the title and depth of documents that print no heading
 * of their own, so the book's hierarchy is kept. Footnotes are resolved across
 * documents (endnote files) and taken out of the reading flow. Title, author
 * (dc:creator) and language come from the package metadata.
 */
object EpubExtractor {

    fun extract(bytes: ByteArray, fileName: String, progress: Progress = Progress.NONE): SourceDocument {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) files[e.name] = zip.readBytes()
            }
        }
        if (files.keys.any { it.equals("META-INF/encryption.xml", ignoreCase = true) } &&
            files["META-INF/encryption.xml"]?.toString(Charsets.UTF_8)?.contains("EncryptedData") == true &&
            !files["META-INF/encryption.xml"]!!.toString(Charsets.UTF_8).contains("http://www.idpf.org/2008/embedding")
        ) {
            throw ImportFailure("This EPUB is protected by DRM, so its text cannot be read.", listOf("Only EPUB files without copy protection can be imported."))
        }
        val container = files["META-INF/container.xml"] ?: throw ImportFailure("This EPUB has no META-INF/container.xml, so its contents cannot be found.")
        val opfPath = Jsoup.parse(container.toString(Charsets.UTF_8), "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path")
            ?: throw ImportFailure("This EPUB does not say where its package file is.")
        val opfBytes = files[opfPath] ?: throw ImportFailure("This EPUB's package file ($opfPath) is missing.")
        val opf = Jsoup.parse(TextDecoding.decode(opfBytes).text, "", Parser.xmlParser())
        val base = opfPath.substringBeforeLast('/', "")
        fun resolve(href: String, from: String = base): String {
            val clean = URLDecoder.decode(href.substringBefore('#'), "UTF-8")
            val parts = (if (from.isEmpty()) clean else "$from/$clean").split('/')
            val stack = ArrayList<String>()
            for (p in parts) when (p) { "", "." -> Unit; ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1); else -> stack += p }
            return stack.joinToString("/")
        }

        val title = opf.selectFirst("metadata > dc|title, metadata > title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val creator = opf.select("metadata > dc|creator, metadata > creator").map { it.text().trim() }.filter { it.isNotEmpty() }
        val language = opf.selectFirst("metadata > dc|language, metadata > language")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val manifest = opf.select("manifest > item").associate { it.attr("id") to (resolve(it.attr("href")) to it) }
        val spine = opf.select("spine > itemref").mapNotNull { ref ->
            val (path, item) = manifest[ref.attr("idref")] ?: return@mapNotNull null
            val type = item.attr("media-type")
            if (type.isNotEmpty() && !type.contains("html") && !type.contains("xml")) return@mapNotNull null
            if (item.attr("properties").split(' ').contains("nav")) return@mapNotNull null
            Triple(path, ref.attr("linear") != "no", item)
        }
        if (spine.isEmpty()) throw ImportFailure("This EPUB lists no readable content documents.")

        // ---- table of contents: document → (title, depth) -----------------------------------
        val toc = HashMap<String, Pair<String, Int>>()
        val navItem = opf.select("manifest > item").firstOrNull { it.attr("properties").split(' ').contains("nav") }
        if (navItem != null) {
            val navPath = resolve(navItem.attr("href"))
            files[navPath]?.let { nb ->
                val nav = Jsoup.parse(TextDecoding.decode(nb).text)
                val tocNav = nav.select("nav").firstOrNull { it.attr("epub:type").contains("toc") } ?: nav.selectFirst("nav")
                tocNav?.select("a[href]")?.forEach { a ->
                    val depth = a.parents().count { it.normalName() == "ol" || it.normalName() == "ul" }.coerceAtLeast(1)
                    val target = resolve(a.attr("href"), navPath.substringBeforeLast('/', ""))
                    if (!a.attr("href").contains('#') || target !in toc) toc.putIfAbsent(target, a.text().trim() to depth)
                }
            }
        }
        if (toc.isEmpty()) {
            val ncxPath = opf.selectFirst("spine")?.attr("toc")?.let { manifest[it]?.first }
                ?: manifest.values.firstOrNull { it.second.attr("media-type") == "application/x-dtbncx+xml" }?.first
            ncxPath?.let { files[it] }?.let { nb ->
                val ncx = Jsoup.parse(TextDecoding.decode(nb).text, "", Parser.xmlParser())
                ncx.select("navPoint").forEach { np ->
                    val label = np.selectFirst("navLabel text")?.text()?.trim() ?: return@forEach
                    val src = np.selectFirst("content")?.attr("src") ?: return@forEach
                    val depth = np.parents().count { it.normalName().equals("navPoint", true) } + 1
                    toc.putIfAbsent(resolve(src, ncxPath.substringBeforeLast('/', "")), label to depth)
                }
            }
        }

        // ---- content documents ---------------------------------------------------------------------
        val docs = LinkedHashMap<String, Document>()
        for ((path, _, _) in spine) {
            val b = files[path] ?: continue
            docs[path] = Jsoup.parse(TextDecoding.decode(b).text, "", Parser.htmlParser())
        }
        val resolver = HtmlExtractor.NoteResolver { href ->
            val (file, id) = if (href.startsWith("#")) null to href.drop(1) else href.substringBefore('#') to href.substringAfter('#', "")
            if (id.isEmpty()) return@NoteResolver null
            if (file == null) docs.values.firstNotNullOfOrNull { it.getElementById(id) }
            else docs.entries.firstOrNull { it.key.endsWith(URLDecoder.decode(file, "UTF-8").substringAfterLast('/')) }?.value?.getElementById(id)
        }
        val notes = LinkedHashMap<String, String>()
        val blocks = ArrayList<DocBlock>()
        val linear = spine.filter { it.second }
        linear.forEachIndexed { i, (path, _, _) ->
            progress.report(i, linear.size)
            val doc = docs[path] ?: return@forEachIndexed
            val body = doc.body() ?: return@forEachIndexed
            val docBlocks = HtmlExtractor.Walker(resolver, notes).blocks(body)
            val tocEntry = toc[path]
            val hasHeading = docBlocks.take(3).any { it is DocHeading }
            if (tocEntry != null && !hasHeading && docBlocks.isNotEmpty()) {
                blocks += DocHeading(tocEntry.first, tocEntry.second)
            } else if (tocEntry != null && hasHeading) {
                // the TOC depth tells how this document's first heading ranks in the whole book
                val idx = docBlocks.indexOfFirst { it is DocHeading }
                val h = docBlocks[idx] as DocHeading
                if (h.text.trim().equals(tocEntry.first.trim(), ignoreCase = true) || h.text.trim().startsWith(tocEntry.first.trim(), true)) {
                    val adjusted = docBlocks.toMutableList()
                    adjusted[idx] = h.copy(level = tocEntry.second)
                    blocks += adjusted
                    if (docBlocks.isNotEmpty()) blocks += DocBreak()
                    return@forEachIndexed
                }
            }
            blocks += docBlocks
            if (docBlocks.isNotEmpty()) blocks += DocBreak()
        }
        progress.report(linear.size, linear.size)
        return SourceDocument(
            DocFormat.EPUB, fileName,
            metaTitle = title,
            metaAuthor = creator.firstOrNull(),
            language = language,
            blocks = blocks,
            notes = notes,
        )
    }
}
