package com.canonlibrary.app.importer.doc

import com.canonlibrary.app.importer.ImportFailure
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Word 97–2003 documents (.doc), read from their binary structure (MS-CFB container,
 * MS-DOC file information block). The text comes from the piece table, so fast-saved
 * ("complex") files read correctly; paragraph marks, line breaks and page breaks are
 * honoured; field instructions, object anchors and optional hyphens are dropped;
 * footnotes are paired with their references; and paragraphs whose style is a built-in
 * heading (or has an outline level) become headings. Encrypted files are refused.
 */
object DocExtractor {

    fun extract(bytes: ByteArray, fileName: String, progress: Progress = Progress.NONE): SourceDocument {
        val cfb = try { Cfb(bytes) } catch (e: Exception) { throw ImportFailure("This file is not a readable Word 97–2003 document.", listOfNotNull(e.message)) }
        val word = cfb.stream("WordDocument") ?: throw ImportFailure(
            "This is an older Office file, but not a Word document.",
            listOf("Excel and PowerPoint files cannot be imported. Save the text as DOCX, ODT or PDF."),
        )
        val wb = ByteBuffer.wrap(word).order(ByteOrder.LITTLE_ENDIAN)
        if (word.size < 0x200 || (wb.getShort(0).toInt() and 0xFFFF) != 0xA5EC) throw ImportFailure("This Word document is in a format older than Word 97, which cannot be read.")
        val flags = wb.getShort(0x0A).toInt() and 0xFFFF
        if (flags and 0x0100 != 0) throw ImportFailure("This Word document is protected with a password, so its text cannot be read.")
        val table = cfb.stream(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: throw ImportFailure("This Word document is incomplete (its table stream is missing).")
        val tb = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        val csw = wb.getShort(0x20).toInt() and 0xFFFF
        val lwOffset = 0x22 + csw * 2 + 2
        val cslw = wb.getShort(0x22 + csw * 2).toInt() and 0xFFFF
        val ccpText = wb.getInt(lwOffset + 3 * 4)
        val ccpFtn = wb.getInt(lwOffset + 4 * 4)
        val fcLcb = lwOffset + cslw * 4 + 2
        fun pair(k: Int): Pair<Int, Int> = wb.getInt(fcLcb + k * 8) to wb.getInt(fcLcb + k * 8 + 4)

        // ---- piece table ----
        val (fcClx, lcbClx) = pair(33)
        val pieces = readPieces(tb, fcClx, lcbClx)
        val cp1252 = Charset.forName("windows-1252")
        // decode every piece once: text[cp] for the main document and the footnotes
        val total = (ccpText + maxOf(0, ccpFtn)).coerceAtMost(pieces.maxOfOrNull { it.cpEnd } ?: 0).coerceAtLeast(0)
        val text = CharArray(total)
        val known = BooleanArray(total)
        for (p in pieces) {
            val from = maxOf(0, p.cpStart)
            val to = minOf(total, p.cpEnd)
            if (from >= to) continue
            if (p.compressed) {
                val start = p.fc / 2 + (from - p.cpStart)
                val n = minOf(to - from, word.size - start)
                if (n <= 0) continue
                val decoded = String(word, start, n, cp1252)
                for (i in 0 until n) { text[from + i] = decoded[i]; known[from + i] = true }
            } else {
                for (cp in from until to) {
                    val pos = p.fc + (cp - p.cpStart) * 2
                    if (pos + 1 >= word.size) break
                    text[cp] = wb.getChar(pos); known[cp] = true
                }
            }
        }
        fun charAt(cp: Int): Char? = if (cp in 0 until total && known[cp]) text[cp] else null
        val sortedPieces = pieces.sortedBy { it.cpStart }
        fun fcOf(cp: Int): Int? {
            var lo = 0
            var hi = sortedPieces.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) / 2
                val p = sortedPieces[mid]
                when {
                    cp < p.cpStart -> hi = mid - 1
                    cp >= p.cpEnd -> lo = mid + 1
                    else -> return if (p.compressed) p.fc / 2 + (cp - p.cpStart) else p.fc + (cp - p.cpStart) * 2
                }
            }
            return null
        }

        // ---- styles: istd -> heading level ----
        val styleLevel = try { readStyles(tb, pair(1)) } catch (e: Exception) { emptyMap() }
        val fkp = try { readParagraphStyles(wb, tb, pair(13), word.size) } catch (e: Exception) { emptyList() }
        val fkpSorted = fkp.sortedBy { it.fcStart }
        fun paragraphLevel(endCp: Int): Int {
            val fc = fcOf(endCp) ?: return 0
            var lo = 0
            var hi = fkpSorted.size - 1
            var e: FkpEntry? = null
            while (lo <= hi) {
                val mid = (lo + hi) / 2
                val x = fkpSorted[mid]
                when { fc < x.fcStart -> hi = mid - 1; fc >= x.fcEnd -> lo = mid + 1; else -> { e = x; break } }
            }
            if (e == null) return 0
            if (e.outline in 0..8) return e.outline + 1
            return styleLevel[e.istd] ?: 0
        }

        // ---- footnotes ----
        val notes = LinkedHashMap<String, String>()
        val refCps = ArrayList<Int>()
        try {
            val (fcRef, lcbRef) = pair(2)
            val (fcTxt, lcbTxt) = pair(3)
            if (lcbRef > 0 && lcbTxt > 0 && ccpFtn > 0) {
                val n = (lcbRef - 4) / 6
                for (i in 0 until n) refCps += tb.getInt(fcRef + i * 4)
                val txtCps = (0 until (lcbTxt / 4)).map { tb.getInt(fcTxt + it * 4) }
                for (i in 0 until n) {
                    val a = txtCps.getOrNull(i) ?: break
                    val b = txtCps.getOrNull(i + 1) ?: break
                    val sb = StringBuilder()
                    for (cp in (ccpText + a) until (ccpText + b)) {
                        val c = charAt(cp) ?: break
                        when (c) {
                            '\u0002', '\u0001', '\u0008', '\u0013', '\u0014', '\u0015' -> Unit
                            '\r', '\u000B', '\u0007' -> sb.append(' ')
                            else -> sb.append(c)
                        }
                    }
                    sb.toString().trim().takeIf { it.isNotEmpty() }?.let { notes["doc:$i"] = it }
                }
            }
        } catch (e: Exception) {
            notes.clear()
        }

        // ---- main text ----
        val blocks = ArrayList<DocBlock>()
        val para = StringBuilder()
        val marks = ArrayList<InlineMark>()
        var fieldDepth = 0
        val fieldHasResult = ArrayList<Boolean>()
        var inInstruction = false
        fun endParagraph(endCp: Int) {
            val raw = para.toString()
            val t = raw.trim()
            if (t.isNotEmpty()) {
                val lead = raw.length - raw.trimStart().length
                val level = paragraphLevel(endCp)
                blocks += if (level > 0) DocHeading(t.replace('\n', ' '), level)
                else DocParagraph(t, lineBroken = '\n' in t, marks = marks.map { it.copy(start = (it.start - lead).coerceIn(0, t.length), end = (it.end - lead).coerceIn(0, t.length)) })
            }
            para.setLength(0)
            marks.clear()
        }
        var refIndex = 0
        for (cp in 0 until ccpText) {
            if (cp % 20000 == 0) progress.report(cp, ccpText)
            val c = charAt(cp) ?: continue
            when (c) {
                '\u0013' -> { fieldDepth++; fieldHasResult += false; inInstruction = true }
                '\u0014' -> { if (fieldHasResult.isNotEmpty()) fieldHasResult[fieldHasResult.size - 1] = true; inInstruction = false }
                '\u0015' -> { if (fieldDepth > 0) { fieldDepth--; fieldHasResult.removeAt(fieldHasResult.size - 1) }; inInstruction = fieldHasResult.lastOrNull() == false && fieldDepth > 0 }
                else -> {
                    if (inInstruction) continue
                    when (c) {
                        '\r', '\u0007' -> endParagraph(cp)
                        '\u000C' -> { endParagraph(cp); blocks += DocBreak() }
                        '\u000B' -> para.append('\n')
                        '\t' -> para.append(' ')
                        '\u0002' -> {
                            val idx = refCps.indexOf(cp).takeIf { it >= 0 } ?: refIndex
                            refIndex = idx + 1
                            if ("doc:$idx" in notes) marks += InlineMark(para.length, para.length, MarkKind.NOTE_REF, "doc:$idx")
                        }
                        '\u0001', '\u0008', '\u0005', '\u001F' -> Unit
                        '\u001E' -> para.append('-')
                        else -> if (c >= ' ' || c == ' ') para.append(c)
                    }
                }
            }
        }
        endParagraph(ccpText)
        progress.report(ccpText, ccpText)
        if (blocks.none { it is DocParagraph || it is DocHeading }) throw ImportFailure("No text was found in this Word document.")
        val warnings = if (fkp.isEmpty()) listOf("The paragraph styles of this Word document could not be read; headings are recognised from the text only.") else emptyList()
        return SourceDocument(DocFormat.DOC, fileName, blocks = blocks, notes = notes, warnings = warnings)
    }

    private class Piece(val cpStart: Int, val cpEnd: Int, val fc: Int, val compressed: Boolean)

    private fun readPieces(tb: ByteBuffer, fcClx: Int, lcbClx: Int): List<Piece> {
        var pos = fcClx
        val end = fcClx + lcbClx
        while (pos < end) {
            when (tb.get(pos).toInt()) {
                1 -> pos += 3 + (tb.getShort(pos + 1).toInt() and 0xFFFF)
                2 -> {
                    val lcb = tb.getInt(pos + 1)
                    val base = pos + 5
                    val n = (lcb - 4) / 12
                    val out = ArrayList<Piece>(n)
                    for (i in 0 until n) {
                        val cpA = tb.getInt(base + i * 4)
                        val cpB = tb.getInt(base + (i + 1) * 4)
                        val pcd = base + (n + 1) * 4 + i * 8
                        val raw = tb.getInt(pcd + 2)
                        val compressed = raw and 0x40000000 != 0
                        out += Piece(cpA, cpB, raw and 0x3FFFFFFF, compressed)
                    }
                    return out
                }
                else -> throw ImportFailure("This Word document's text table could not be read.")
            }
        }
        throw ImportFailure("This Word document's text table could not be found.")
    }

    /** istd → heading level, from built-in style identifiers (heading 1–9, Title) or style names. */
    private fun readStyles(tb: ByteBuffer, stshf: Pair<Int, Int>): Map<Int, Int> {
        val (fc, lcb) = stshf
        if (lcb <= 0) return emptyMap()
        val cbStshi = tb.getShort(fc).toInt() and 0xFFFF
        val stshi = fc + 2
        val cstd = tb.getShort(stshi).toInt() and 0xFFFF
        val cbBase = tb.getShort(stshi + 2).toInt() and 0xFFFF
        var pos = stshi + cbStshi
        val out = HashMap<Int, Int>()
        for (istd in 0 until cstd) {
            if (pos + 2 > fc + lcb) break
            val cbStd = tb.getShort(pos).toInt() and 0xFFFF
            val std = pos + 2
            if (cbStd > 0) {
                val sti = tb.getShort(std).toInt() and 0x0FFF
                val nameAt = std + cbBase
                val name = runCatching {
                    val cch = tb.getShort(nameAt).toInt() and 0xFFFF
                    String(CharArray(minOf(cch, 255)) { i -> tb.getChar(nameAt + 2 + i * 2) })
                }.getOrDefault("").lowercase()
                val level = when {
                    sti in 1..9 -> sti
                    sti == 62 -> 1
                    Regex("^heading\\s*(\\d)").find(name) != null -> Regex("^heading\\s*(\\d)").find(name)!!.groupValues[1].toInt()
                    name == "title" -> 1
                    else -> 0
                }
                if (level > 0) out[istd] = level
            }
            pos = std + cbStd
        }
        return out
    }

    private class FkpEntry(val fcStart: Int, val fcEnd: Int, val istd: Int, val outline: Int)

    private fun readParagraphStyles(wb: ByteBuffer, tb: ByteBuffer, plc: Pair<Int, Int>, wordSize: Int): List<FkpEntry> {
        val (fc, lcb) = plc
        if (lcb <= 0) return emptyList()
        val n = (lcb - 4) / 8
        val out = ArrayList<FkpEntry>()
        for (i in 0 until n) {
            val pn = tb.getInt(fc + (n + 1) * 4 + i * 4) and 0x3FFFFF
            val page = pn * 512
            if (page + 512 > wordSize) continue
            val cpara = wb.get(page + 511).toInt() and 0xFF
            for (k in 0 until cpara) {
                val a = wb.getInt(page + k * 4)
                val b = wb.getInt(page + (k + 1) * 4)
                val bxAt = page + (cpara + 1) * 4 + k * 13
                val bOffset = wb.get(bxAt).toInt() and 0xFF
                var istd = 0
                var outline = -1
                if (bOffset != 0) {
                    val papx = page + bOffset * 2
                    var cb = wb.get(papx).toInt() and 0xFF
                    var start = papx + 1
                    val size = if (cb == 0) { cb = wb.get(papx + 1).toInt() and 0xFF; start = papx + 2; cb * 2 } else cb * 2 - 1
                    if (size >= 2) {
                        istd = wb.getShort(start).toInt() and 0xFFFF
                        // look for sprmPOutLvl (0x2640) in the grpprl
                        var p = start + 2
                        val end = start + size
                        while (p + 2 <= end) {
                            val sprm = wb.getShort(p).toInt() and 0xFFFF
                            val spra = sprm shr 13
                            val opSize = when (spra) { 0, 1 -> 1; 2, 4, 5 -> 2; 3 -> 4; 7 -> 3; 6 -> (wb.get(p + 2).toInt() and 0xFF) + 1; else -> 1 }
                            if (sprm == 0x2640 && p + 2 < end) outline = wb.get(p + 2).toInt() and 0xFF
                            p += 2 + opSize
                        }
                    }
                }
                out += FkpEntry(a, b, istd, if (outline in 0..8) outline else -1)
            }
        }
        return out
    }

    /** A minimal reader of the Compound File Binary container (MS-CFB, versions 3 and 4). */
    private class Cfb(private val data: ByteArray) {
        private val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        private val sectorSize = 1 shl (bb.getShort(0x1E).toInt() and 0xFFFF)
        private val miniSectorSize = 1 shl (bb.getShort(0x20).toInt() and 0xFFFF)
        private val miniCutoff = bb.getInt(0x38)
        private val fat: IntArray
        private val miniFat: IntArray
        private val entries = ArrayList<Triple<String, Int, Long>>() // name, start, size
        private var miniStream = ByteArray(0)

        init {
            require(sectorSize == 512 || sectorSize == 4096) { "unexpected sector size" }
            val difat = ArrayList<Int>()
            for (i in 0 until 109) bb.getInt(0x4C + i * 4).let { if (it >= 0) difat += it }
            var difatSector = bb.getInt(0x44)
            var guard = 0
            while (difatSector >= 0 && guard++ < 10000) {
                val off = offsetOf(difatSector)
                val per = sectorSize / 4 - 1
                for (i in 0 until per) bb.getInt(off + i * 4).let { if (it >= 0) difat += it }
                difatSector = bb.getInt(off + per * 4)
            }
            val fatList = ArrayList<Int>()
            for (s in difat) {
                val off = offsetOf(s)
                if (off + sectorSize > data.size) continue
                for (i in 0 until sectorSize / 4) fatList += bb.getInt(off + i * 4)
            }
            fat = fatList.toIntArray()
            val dir = chain(bb.getInt(0x30))
            for (s in dir) {
                val off = offsetOf(s)
                for (e in 0 until sectorSize / 128) {
                    val p = off + e * 128
                    if (p + 128 > data.size) break
                    val nameLen = (bb.getShort(p + 64).toInt() and 0xFFFF).coerceAtMost(64)
                    val name = String(CharArray(maxOf(0, nameLen / 2 - 1)) { i -> bb.getChar(p + i * 2) })
                    val type = data[p + 66].toInt()
                    val start = bb.getInt(p + 116)
                    val size = bb.getInt(p + 120).toLong() and 0xFFFFFFFFL
                    if (type == 5) miniStream = readChain(start, size)
                    if (type == 2) entries += Triple(name, start, size)
                }
            }
            val mf = ArrayList<Int>()
            for (s in chain(bb.getInt(0x3C))) {
                val off = offsetOf(s)
                for (i in 0 until sectorSize / 4) mf += bb.getInt(off + i * 4)
            }
            miniFat = mf.toIntArray()
        }

        private fun offsetOf(sector: Int) = (sector + 1) * sectorSize

        private fun chain(start: Int): List<Int> {
            val out = ArrayList<Int>()
            var s = start
            while (s >= 0 && s < fat.size && out.size < 1_000_000) { out += s; s = fat[s] }
            return out
        }

        private fun readChain(start: Int, size: Long): ByteArray {
            val out = ByteArray(size.toInt())
            var pos = 0
            for (s in chain(start)) {
                val off = offsetOf(s)
                val n = minOf(sectorSize, out.size - pos)
                if (n <= 0 || off + n > data.size) break
                System.arraycopy(data, off, out, pos, n)
                pos += n
            }
            return out
        }

        fun stream(name: String): ByteArray? {
            val (_, start, size) = entries.firstOrNull { it.first.equals(name, ignoreCase = true) } ?: return null
            if (size >= miniCutoff) return readChain(start, size)
            val out = ByteArray(size.toInt())
            var pos = 0
            var s = start
            var guard = 0
            while (s >= 0 && pos < out.size && guard++ < 1_000_000) {
                val off = s * miniSectorSize
                val n = minOf(miniSectorSize, out.size - pos)
                if (off + n > miniStream.size) break
                System.arraycopy(miniStream, off, out, pos, n)
                pos += n
                s = if (s < miniFat.size) miniFat[s] else -1
            }
            return out
        }
    }
}
