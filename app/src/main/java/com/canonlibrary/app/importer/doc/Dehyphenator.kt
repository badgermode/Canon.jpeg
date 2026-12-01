package com.canonlibrary.app.importer.doc

/**
 * Decides whether a hyphen at the end of a line belongs to the word ("full-grown",
 * "mother-in-law") or was only added to break it ("an-gel"), from how the same word
 * is spelled elsewhere in the document where it is not broken. When the document
 * never spells it either way, a word broken into two words the document uses on
 * their own keeps its hyphen; anything else is joined.
 */
class Dehyphenator(lines: List<String>) {

    private val counts = HashMap<String, Int>()

    init {
        var skipNext = false
        for (line in lines) {
            val tokens = line.split(WS).filter { it.isNotEmpty() }
            tokens.forEachIndexed { i, t ->
                if (i == 0 && skipNext) return@forEachIndexed
                if (i == tokens.lastIndex && t.endsWith("-") && t.length > 1) return@forEachIndexed
                norm(t)?.let { counts.merge(it, 1, Int::plus) }
            }
            skipNext = tokens.lastOrNull()?.let { it.endsWith("-") && it.length > 1 } == true
        }
    }

    /** True if the hyphen ending [left] (a line) should be kept when joining it to [right]. */
    fun keepHyphen(left: String, right: String): Boolean {
        val a = norm(left.trimEnd().removeSuffix("-").split(WS).lastOrNull() ?: return true) ?: return true
        val firstRight = right.trimStart().split(WS).firstOrNull() ?: return true
        val b = norm(firstRight.split('—', '–').first()) ?: return true
        val cj = count(a + b)
        val ch = count("$a-$b")
        return when {
            cj > 0 && ch == 0 -> false
            ch > 0 && cj == 0 -> true
            cj > 0 && ch > 0 -> ch > cj
            firstRight.firstOrNull()?.isUpperCase() == true -> true
            a.length >= 3 && b.length >= 3 && count(a) > 0 && count(b) > 0 -> true
            else -> false
        }
    }

    /** Joins a line ending in a hyphen to the next line. */
    fun join(left: String, right: String): String {
        val l = left.trimEnd()
        val r = right.trimStart()
        return if (keepHyphen(l, r)) l + r else l.removeSuffix("-") + r
    }

    private fun count(w: String): Int {
        var c = counts[w] ?: 0
        if (w.endsWith("'s") || w.endsWith("’s")) c += counts[w.dropLast(2)] ?: 0
        return c
    }

    companion object {
        private val WS = Regex("\\s+")
        private const val STRIP = "“”‘’\"'()[]{},.;:!?…*_«»"

        fun norm(t: String): String? = t.trim(*STRIP.toCharArray()).lowercase().takeIf { s -> s.isNotEmpty() && s.any { it.isLetter() } }

        /** True if [line] ends with a hyphen that breaks a word across lines. */
        fun endsWithBreak(line: String): Boolean {
            val t = line.trimEnd()
            return t.length > 1 && t.last() == '-' && t[t.length - 2].isLetter()
        }
    }
}
