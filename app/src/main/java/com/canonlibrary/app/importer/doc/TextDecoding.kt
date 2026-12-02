package com.canonlibrary.app.importer.doc

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decodes text files whose encoding is not declared reliably: byte-order marks first
 * (UTF-8, UTF-16 LE/BE, UTF-32), then a declared encoding if any, then strict UTF-8,
 * then UTF-16 without a BOM (recognised by its zero bytes), and finally Windows-1252,
 * which can decode any byte and matches most older Western files. All line-break
 * conventions (CRLF, CR, LF, NEL, LS, PS) become "\n".
 */
object TextDecoding {

    data class Decoded(val text: String, val charset: String)

    fun decode(bytes: ByteArray, declared: String? = null): Decoded {
        bom(bytes)?.let { (cs, skip) -> return Decoded(normalizeLines(String(bytes, skip, bytes.size - skip, cs)), cs.name()) }
        declared?.let { name ->
            runCatching { Charset.forName(name.trim()) }.getOrNull()?.let { cs ->
                strict(bytes, cs)?.let { return Decoded(normalizeLines(it), cs.name()) }
            }
        }
        strict(bytes, Charsets.UTF_8)?.let { return Decoded(normalizeLines(it), "UTF-8") }
        utf16WithoutBom(bytes)?.let { cs -> return Decoded(normalizeLines(String(bytes, cs)), cs.name()) }
        val cp1252 = Charset.forName("windows-1252")
        return Decoded(normalizeLines(String(bytes, cp1252)), cp1252.name())
    }

    private fun bom(b: ByteArray): Pair<Charset, Int>? = when {
        b.size >= 4 && b[0] == 0.toByte() && b[1] == 0.toByte() && b[2] == 0xFE.toByte() && b[3] == 0xFF.toByte() -> Charset.forName("UTF-32BE") to 4
        b.size >= 4 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() && b[2] == 0.toByte() && b[3] == 0.toByte() -> Charset.forName("UTF-32LE") to 4
        b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
        else -> null
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? = try {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        null
    }

    /** Mostly-ASCII text in UTF-16 has a zero in every other byte. */
    private fun utf16WithoutBom(b: ByteArray): Charset? {
        if (b.size < 16) return null
        val n = minOf(b.size, 4096) and 0x7FFFFFFE
        var evenZero = 0
        var oddZero = 0
        for (i in 0 until n) if (b[i] == 0.toByte()) { if (i % 2 == 0) evenZero++ else oddZero++ }
        val half = n / 2
        return when {
            oddZero > half * 0.4 && evenZero < half * 0.05 -> Charsets.UTF_16LE
            evenZero > half * 0.4 && oddZero < half * 0.05 -> Charsets.UTF_16BE
            else -> null
        }
    }

    fun normalizeLines(s: String): String =
        s.replace("\r\n", "\n").replace('\r', '\n').replace('\u0085', '\n').replace('\u2028', '\n').replace('\u2029', '\n')
            .removePrefix("﻿")
}
