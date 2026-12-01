package com.canonlibrary.app.audit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.importer.DocumentImporter
import org.junit.Test
import org.junit.runner.RunWith

/** Development aid: prints what the 1.3 importer makes of a test document. */
@RunWith(AndroidJUnit4::class)
class OdesAuditTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun auditOdes() {
        val f = TestEnv.resource("pdf/Odes_of_Solomon.pdf")
        val r = DocumentImporter(context).readFile(f, "Odes_of_Solomon.pdf")
        val d = r.draft
        println("AUDIT name=${d.name} edition=${d.edition} format=${r.format} id=${r.id}")
        println("AUDIT confidence=${d.report.confidence} structure=${d.report.structure}")
        d.report.reasons.forEach { println("AUDIT reason: $it") }
        d.report.issues.forEach { println("AUDIT issue: $it") }
        for (w in d.works) {
            println("AUDIT work ${w.name} numbering=${w.numbering} verses=${w.versesDetected} sections=${w.sections.size} intro=${w.intro?.take(80)}")
            for (s in w.sections) println("AUDIT  [${s.label}] kind=${s.kind} n=${s.number} lvl=${s.level} p=${s.page} blocks=${s.blocks.size} :: " +
                s.blocks.take(3).joinToString(" | ") { "${it.key}/${it.printed}:${it.text.take(50)}" })
        }
        for (n in listOf("Ode 4.", "Ode 5.", "Ode 38.")) {
            val s = d.works[0].sections.first { it.label == n }
            println("AUDIT DETAIL $n")
            s.blocks.forEach { println("AUDIT    ${it.key}/${it.printed}: ${it.text}") }
        }
        val p = d.toParsed(r.id)
        println("AUDIT parsed books=${p.books.size} chapters=${p.chapterCount} blocks=${p.verseCount} numbered=${p.numberedCount} canImport=${p.canImport}")
        p.errors.forEach { println("AUDIT error: $it") }
    }
}
