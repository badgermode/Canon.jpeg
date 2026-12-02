package com.canonlibrary.app.importer.doc

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Rich Text Format. A small, complete reader of the RTF syntax: groups, control words
 * and symbols, `\'hh` bytes in the document's code page, `\uN` Unicode with its
 * fallback characters skipped, and ignorable destinations (font and colour tables,
 * pictures, headers and footers, field instructions …). Paragraph styles named
 * "heading n" or "Title", and `\outlinelevel`, give headings; `\line` keeps line breaks;
 * superscript and bold numbers are marked; `{\footnote …}` becomes a footnote.
 */
object RtfExtractor {

    fun extract(bytes: ByteArray, fileName: String): SourceDocument {
        val p = Parser(String(bytes, Charsets.ISO_8859_1))
        p.run()
        return SourceDocument(DocFormat.RTF, fileName, metaTitle = p.title.toString().trim().takeIf { it.isNotEmpty() }, blocks = p.blocks, notes = p.notes)
    }

    private enum class Dest { TEXT, FOOTNOTE, STYLESHEET, TITLE, SKIP }

    private data class State(
        var bold: Boolean = false,
        var italic: Boolean = false,
        var sup: Boolean = false,
        var fs: Int = 24,
        var dest: Dest = Dest.TEXT,
        var uc: Int = 1,
    )

    private val SKIP_DESTS = setOf(
        "fonttbl", "colortbl", "pict", "object", "header", "headerl", "headerr", "headerf", "footer", "footerl", "footerr", "footerf",
        "xmlnstbl", "listtable", "listoverridetable", "revtbl", "rsidtbl", "generator", "themedata", "colorschememapping", "datastore",
        "latentstyles", "pgdsctbl", "fldinst", "bkmkstart", "bkmkend", "shp", "shpinst", "sp", "nonshppict", "mmathpr", "fchars",
        "lchars", "pnseclvl", "pntext", "pntxta", "pntxtb", "author", "operator", "keywords", "subject", "comment", "doccomm",
        "company", "category", "manager", "hlinkbase", "creatim", "revtim", "printim", "buptim", "userprops", "filetbl", "stylesheetx",
        "atnid", "atnauthor", "annotation", "atrfstart", "atrfend", "wgrffmtfilter", "mhtmltag", "htmltag", "factoidname", "xe", "tc",
        "ftnsep", "ftnsepc", "ftncn", "aftnsep", "aftnsepc", "aftncn", "blipuid", "panose", "falt", "fname",
    )

    private class Parser(val s: String) {
        var pos = 0
        val stack = ArrayDeque<State>().apply { addLast(State()) }
        val st get() = stack.last()
        val blocks = ArrayList<DocBlock>()
        val notes = LinkedHashMap<String, String>()
        val title = StringBuilder()
        private var para = ParaBuf()
        private var paraStyle = 0
        private var outline = -1
        private var center = false
        private var noteBuf: StringBuilder? = null
        private var noteDepth = -1
        private val styles = HashMap<Int, String>()
        private var styleBuf = StringBuilder()
        private var styleNo = 0
        private var charset: Charset = Charset.forName("windows-1252")
        private var skipFallback = 0
        private val pendingBytes = ByteArrayOutputStream()
        private var noteCount = 0
        private var ignorableNext = false

        fun run() {
            while (pos < s.length) {
                val c = s[pos]
                when (c) {
                    '{' -> { flushBytes(); stack.addLast(st.copy()); pos++ }
                    '}' -> { flushBytes(); closeGroup(); pos++ }
                    '\\' -> controlWord()
                    '\r', '\n' -> pos++
                    else -> { flushBytes(); emit(c.toString()); pos++ }
                }
            }
            flushBytes()
            endParagraph()
        }

        private fun closeGroup() {
            val closing = stack.removeLastOrNull() ?: return
            if (stack.isEmpty()) stack.addLast(State())
            if (closing.dest == Dest.FOOTNOTE && stack.last().dest != Dest.FOOTNOTE) {
                val t = noteBuf?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (t.isNotEmpty()) {
                    val id = "rtf:${++noteCount}"
                    notes[id] = t
                    para.marks += InlineMark(para.sb.length, para.sb.length, MarkKind.NOTE_REF, id)
                }
                noteBuf = null
            }
            if (closing.dest == Dest.STYLESHEET && stack.last().dest == Dest.STYLESHEET) {
                // end of one style definition: "\sN … name;"
                val name = styleBuf.toString().trim().removeSuffix(";").trim()
                if (name.isNotEmpty()) styles[styleNo] = name
                styleBuf = StringBuilder()
                styleNo = 0
            }
        }

        private fun controlWord() {
            pos++ // backslash
            if (pos >= s.length) return
            val c = s[pos]
            if (!c.isLetter()) {
                pos++
                when (c) {
                    '\'' -> {
                        val hex = s.substring(pos, minOf(pos + 2, s.length))
                        pos += hex.length
                        hex.toIntOrNull(16)?.let { b ->
                            if (skipFallback > 0) { skipFallback--; return }
                            pendingBytes.write(b)
                        }
                    }
                    '*' -> ignorableNext = true
                    '~' -> { flushBytes(); emit(" ") }
                    '_' -> { flushBytes(); emit("-") }
                    '-' -> Unit // optional hyphen
                    '\\', '{', '}' -> { flushBytes(); emit(c.toString()) }
                    '\n', '\r' -> { flushBytes(); endParagraph() }
                    else -> Unit
                }
                return
            }
            val start = pos
            while (pos < s.length && s[pos].isLetter()) pos++
            val word = s.substring(start, pos).lowercase()
            var param: Int? = null
            val numStart = pos
            if (pos < s.length && (s[pos] == '-' || s[pos].isDigit())) {
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
                param = s.substring(numStart, pos).toIntOrNull()
            }
            if (pos < s.length && s[pos] == ' ') pos++
            if (word != "u") flushBytes()
            handle(word, param)
        }

        private fun handle(w: String, p: Int?) {
            val state = st
            if (ignorableNext) {
                ignorableNext = false
                if (w != "footnote") { state.dest = Dest.SKIP; return }
            }
            when (w) {
                in SKIP_DESTS -> state.dest = Dest.SKIP
                "stylesheet" -> state.dest = Dest.STYLESHEET
                "title" -> if (state.dest != Dest.SKIP) state.dest = Dest.TITLE
                "info" -> Unit
                "footnote" -> { state.dest = Dest.FOOTNOTE; if (noteBuf == null) noteBuf = StringBuilder() }
                "ansicpg" -> p?.let { runCatching { charset = Charset.forName("windows-$it") } }
                "par" -> if (state.dest == Dest.FOOTNOTE) noteBuf?.append(' ') else if (state.dest == Dest.TEXT) endParagraph()
                "sect", "page" -> if (state.dest == Dest.TEXT) { endParagraph(); blocks += DocBreak() }
                "line" -> emit("\n")
                "tab" -> emit(" ")
                "emdash" -> emit("—")
                "endash" -> emit("–")
                "lquote" -> emit("‘")
                "rquote" -> emit("’")
                "ldblquote" -> emit("“")
                "rdblquote" -> emit("”")
                "bullet" -> emit("•")
                "u" -> p?.let { v ->
                    val cp = if (v < 0) v + 65536 else v
                    flushBytes()
                    emit(cp.toChar().toString())
                    skipFallback = state.uc
                }
                "uc" -> state.uc = p ?: 1
                "b" -> state.bold = p != 0
                "i" -> state.italic = p != 0
                "super" -> state.sup = true
                "sub", "nosupersub" -> state.sup = false
                "up" -> state.sup = (p ?: 6) > 0
                "fs" -> state.fs = p ?: 24
                "plain" -> { state.bold = false; state.italic = false; state.sup = false; state.fs = 24 }
                "pard" -> { if (state.dest == Dest.TEXT) { paraStyle = 0; outline = -1; center = false } }
                "s" -> if (state.dest == Dest.STYLESHEET) styleNo = p ?: 0 else if (state.dest == Dest.TEXT) paraStyle = p ?: 0
                "outlinelevel" -> if (state.dest == Dest.TEXT) outline = p ?: -1
                "qc" -> if (state.dest == Dest.TEXT) center = true
                "ql", "qr", "qj" -> if (state.dest == Dest.TEXT) center = false
                else -> Unit
            }
        }

        private fun flushBytes() {
            if (pendingBytes.size() == 0) return
            val text = String(pendingBytes.toByteArray(), charset)
            pendingBytes.reset()
            emit(text)
        }

        private fun emit(t: String) {
            if (t.isEmpty()) return
            if (skipFallback > 0) {
                val n = minOf(skipFallback, t.length)
                skipFallback -= n
                emit(t.substring(n))
                return
            }
            when (st.dest) {
                Dest.TEXT -> para.add(t, st)
                Dest.FOOTNOTE -> noteBuf?.append(t)
                Dest.STYLESHEET -> styleBuf.append(t)
                Dest.TITLE -> title.append(t)
                Dest.SKIP -> Unit
            }
        }

        private fun endParagraph() {
            val name = styles[paraStyle]?.lowercase() ?: ""
            val level = when {
                outline in 0..8 -> outline + 1
                Regex("^heading\\s*(\\d)").find(name) != null -> Regex("^heading\\s*(\\d)").find(name)!!.groupValues[1].toInt()
                name == "title" -> 1
                else -> 0
            }
            para.build(level, center)?.let { blocks += it }
            para = ParaBuf()
        }
    }

    private class ParaBuf {
        val sb = StringBuilder()
        val marks = ArrayList<InlineMark>()
        private var maxFs = 0
        private var bodyFs = 0
        private var bold = 0
        private var chars = 0
        private var runStart = -1
        private var runKind: MarkKind? = null

        fun add(t: String, st: State) {
            val kind = when { st.sup -> MarkKind.SUPERSCRIPT; st.bold -> MarkKind.STRONG_NUMBER; else -> null }
            if (kind != runKind) closeRun()
            if (kind != null && runStart < 0) { runStart = sb.length; runKind = kind }
            sb.append(t)
            val visible = t.count { !it.isWhitespace() }
            chars += visible
            if (st.bold) bold += visible
            if (visible > 0) { if (st.fs > maxFs) maxFs = st.fs; if (bodyFs == 0) bodyFs = st.fs }
        }

        private fun closeRun() {
            val k = runKind
            if (k != null && runStart >= 0) {
                val txt = sb.substring(runStart)
                if (Regex("^\\s*\\d{1,3}[a-z]?[.:]?\\s*$").matches(txt)) marks += InlineMark(runStart, sb.length, k)
            }
            runStart = -1; runKind = null
        }

        fun build(level: Int, centered: Boolean): DocBlock? {
            closeRun()
            val raw = sb.toString()
            val text = raw.trim()
            if (text.isEmpty()) return null
            val lead = raw.length - raw.trimStart().length
            val m = marks.map { it.copy(start = (it.start - lead).coerceIn(0, text.length), end = (it.end - lead).coerceIn(0, text.length)) }
            if (level > 0) return DocHeading(text.replace('\n', ' '), level, if (bodyFs > 0) maxFs / 24f else 1f)
            return DocParagraph(text, lineBroken = '\n' in text, marks = m, centered = centered,
                prominence = maxFs / 24f, bold = chars > 0 && bold >= chars * 0.9)
        }
    }
}
