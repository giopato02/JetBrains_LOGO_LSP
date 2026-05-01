package com.giopato.logolsp.analysis

import com.giopato.logolsp.ast.ProcDef
import com.giopato.logolsp.lexer.Token
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

// Resolution outcomes for a procedure call. Distinguishing UserProc / Builtin
// / Unknown lets diagnostics flag only Unknown without false positives on
// built-ins, and lets go-to-definition jump only for UserProc cases.
sealed interface ProcResolution {
    data class UserProc(val def: ProcDef) : ProcResolution
    data object Builtin : ProcResolution
    data object Unknown : ProcResolution
}

// Variable references currently resolve only to procedure parameters.
// MAKE/LOCAL globals will land here when we model them; until then, anything
// not in the enclosing proc's param list is Unknown.
sealed interface VarResolution {
    data class Parameter(val def: Token) : VarResolution
    data object Unknown : VarResolution
}

data class ProcRef(val nameToken: Token, val resolution: ProcResolution)
data class VarRef(val token: Token, val resolution: VarResolution)

data class SymbolIndex(
    val procedures: Map<String, ProcDef>,    // uppercase name -> def
    val procRefs: List<ProcRef>,
    val varRefs: List<VarRef>,
) {
    // Linear scans are fine for the file sizes a LOGO source will plausibly
    // reach. If we ever care about huge files, replace with an interval tree.
    fun procRefAt(position: Position): ProcRef? =
        procRefs.firstOrNull { contains(it.nameToken.range, position) }

    fun varRefAt(position: Position): VarRef? =
        varRefs.firstOrNull { contains(it.token.range, position) }
}

internal fun contains(range: Range, p: Position): Boolean {
    val afterStart = p.line > range.start.line ||
        (p.line == range.start.line && p.character >= range.start.character)
    val beforeEnd = p.line < range.end.line ||
        (p.line == range.end.line && p.character < range.end.character)
    return afterStart && beforeEnd
}
