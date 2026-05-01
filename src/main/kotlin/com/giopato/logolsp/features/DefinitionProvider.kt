package com.giopato.logolsp.features

import com.giopato.logolsp.analysis.ProcResolution
import com.giopato.logolsp.analysis.VarResolution
import com.giopato.logolsp.workspace.Document
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position

// Implements `textDocument/definition`.
//
// Two cases we handle: clicking a procedure call (IDENT) jumps to the TO
// header's name token; clicking a variable reference (`:VAR`) jumps to the
// matching parameter token in the enclosing TO header.
//
// Built-ins return no location — there's no source to point at. The LSP
// protocol's contract is that an empty list means "no definition known",
// which is exactly what we want here.
object DefinitionProvider {

    fun provide(document: Document, position: Position): List<Location> {
        document.symbols.procRefAt(position)?.let { ref ->
            return when (val r = ref.resolution) {
                is ProcResolution.UserProc -> listOf(Location(document.uri, r.def.nameToken.range))
                ProcResolution.Builtin -> emptyList()
                ProcResolution.Unknown -> emptyList()
            }
        }
        document.symbols.varRefAt(position)?.let { ref ->
            return when (val r = ref.resolution) {
                is VarResolution.Parameter -> listOf(Location(document.uri, r.def.range))
                VarResolution.Unknown -> emptyList()
            }
        }
        return emptyList()
    }
}
