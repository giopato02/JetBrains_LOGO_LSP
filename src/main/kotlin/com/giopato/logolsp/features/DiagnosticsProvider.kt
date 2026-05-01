package com.giopato.logolsp.features

import com.giopato.logolsp.analysis.VarResolution
import com.giopato.logolsp.workspace.Document
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity

// Implements the data side of `textDocument/publishDiagnostics`. The actual
// notification is pushed by LogoTextDocumentService whenever a document is
// (re)parsed; this provider is a pure function of a Document so it stays
// trivial to test.
//
// Severity policy:
// - Parser errors are Error. Even when the parser recovers and produces a
//   tree, the underlying issue (missing END, unknown call, bad token) means
//   the program won't run as written.
// - Unresolved variables are Warning. LOGO globals via MAKE/LOCAL aren't
//   modeled yet, so a `:NAME` that isn't a parameter of the enclosing
//   procedure could still be a global the user defined elsewhere — flagging
//   it as Error would create false positives; Warning lets the user notice
//   without blocking.
//
// We deliberately do NOT emit a separate "unresolved procedure" diagnostic:
// the parser already reports those (it has to, to decide call arity), and
// duplicating the message would just clutter the editor's gutter.
object DiagnosticsProvider {

    private const val SOURCE = "logo"

    fun provide(document: Document): List<Diagnostic> {
        val out = ArrayList<Diagnostic>(document.program.errors.size)

        for (err in document.program.errors) {
            out += Diagnostic(err.range, err.message, DiagnosticSeverity.Error, SOURCE)
        }

        for (ref in document.symbols.varRefs) {
            if (ref.resolution is VarResolution.Unknown) {
                out += Diagnostic(
                    ref.token.range,
                    "Unresolved variable '${ref.token.text}' — not a parameter of the enclosing procedure",
                    DiagnosticSeverity.Warning,
                    SOURCE,
                )
            }
        }

        return out
    }
}
