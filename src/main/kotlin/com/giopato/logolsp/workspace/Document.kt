package com.giopato.logolsp.workspace

import com.giopato.logolsp.analysis.SymbolIndex
import com.giopato.logolsp.ast.Program
import com.giopato.logolsp.lexer.Token

// A parsed and analyzed snapshot of a single open file. Each LSP request
// reads this; nothing mutates a Document in place — the manager replaces it
// wholesale on every change so concurrent reads stay consistent without
// synchronization.
data class Document(
    val uri: String,
    val text: String,
    val tokens: List<Token>,
    val program: Program,
    val symbols: SymbolIndex,
)
