package com.giopato.logolsp.features

import com.giopato.logolsp.workspace.DocumentManager
import org.eclipse.lsp4j.DiagnosticSeverity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiagnosticsProviderTest {

    private val manager = DocumentManager()
    private val uri = "file:///fake.logo"

    private fun open(text: String): com.giopato.logolsp.workspace.Document {
        manager.open(uri, text)
        return manager.get(uri)!!
    }

    @Test
    fun `clean program produces no diagnostics`() {
        val src = """
            TO SQUARE :SIDE
              REPEAT 4 [ FORWARD :SIDE RIGHT 90 ]
            END
            SQUARE 50
        """.trimIndent()
        assertEquals(emptyList(), DiagnosticsProvider.provide(open(src)))
    }

    @Test
    fun `missing END is reported as Error`() {
        val src = """
            TO FOO
              FORWARD 10
        """.trimIndent()
        val diags = DiagnosticsProvider.provide(open(src))
        assertEquals(1, diags.size)
        assertEquals(DiagnosticSeverity.Error, diags[0].severity)
        assertTrue("END" in diags[0].message)
        assertEquals("logo", diags[0].source)
    }

    @Test
    fun `unknown procedure is reported as Error`() {
        val diags = DiagnosticsProvider.provide(open("FROBNICATE"))
        val errors = diags.filter { it.severity == DiagnosticSeverity.Error }
        assertEquals(1, errors.size)
        assertTrue("FROBNICATE" in errors[0].message)
    }

    @Test
    fun `unresolved variable outside any procedure is Warning`() {
        val diags = DiagnosticsProvider.provide(open("FORWARD :OOPS"))
        val warnings = diags.filter { it.severity == DiagnosticSeverity.Warning }
        assertEquals(1, warnings.size)
        assertTrue(":OOPS" in warnings[0].message)
    }

    @Test
    fun `parameter usage in procedure produces no warning`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
        """.trimIndent()
        assertEquals(emptyList(), DiagnosticsProvider.provide(open(src)))
    }

    @Test
    fun `multiple errors are all reported`() {
        // Two issues: unknown procedure FROBNICATE + unresolved :OOPS.
        val diags = DiagnosticsProvider.provide(open("FROBNICATE\nFORWARD :OOPS"))
        assertTrue(diags.size >= 2)
        assertTrue(diags.any { "FROBNICATE" in it.message })
        assertTrue(diags.any { ":OOPS" in it.message })
    }

    @Test
    fun `unresolved variable carries the bare token range`() {
        val src = "FORWARD :OOPS"
        val diags = DiagnosticsProvider.provide(open(src))
        val warning = diags.single { it.severity == DiagnosticSeverity.Warning }
        // `:OOPS` starts at column 8 of line 0 (after `FORWARD `).
        assertEquals(0, warning.range.start.line)
        assertEquals(8, warning.range.start.character)
    }
}
