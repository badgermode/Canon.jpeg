package com.canonlibrary.app.audit

import com.canonlibrary.app.importer.analysis.VerseNumbering
import org.junit.Test

class NumberingProbeTest {
    @Test fun probe() {
        for (t in listOf(
            "8 For they have devised a counsel and it did not succeed: 9 For my hope is upon the Lord and I will not fear, and because the Lord is my salvation, I will not fear: and He is a garland on my head and I shall not be moved; even if everything should be shaken, I stand firm; 11 And if all things visible should perish, I shall not die; because the Lord is with me I and I am with Him. Hallelujah.",
            "4 And it went with me. 5 And I ran no risk, because I walked with Him; 5 And I did not make an error 4 anything because I obeyed the Truth. 7 For Error flees",
        )) {
            val c = VerseNumbering.candidates(t, setOf(0), emptyList())
            println("PROBE " + c.joinToString { "${it.printed}@${it.start} s=${it.strength}" })
            val f = VerseNumbering.fit(c, t.length)
            println("PROBE chosen " + f.chosen.joinToString { "${it.candidate.printed}->${it.slot}" })
        }
    }
}
