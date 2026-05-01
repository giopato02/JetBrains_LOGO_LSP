package com.giopato.logolsp.features

import com.giopato.logolsp.analysis.ProcResolution
import com.giopato.logolsp.analysis.VarResolution
import com.giopato.logolsp.lexer.TokenType
import com.giopato.logolsp.workspace.Document
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.SemanticTokenModifiers
import org.eclipse.lsp4j.SemanticTokenTypes
import org.eclipse.lsp4j.SemanticTokens
import org.eclipse.lsp4j.SemanticTokensLegend

// Implements `textDocument/semanticTokens/full`.
//
// Why semantic (not pure regex/lexical) highlighting:
// - LOGO has no dedicated keyword set beyond TO/END — REPEAT, IF, FORWARD,
//   etc. are *just procedure calls*. Without semantic context the editor
//   can't tell a built-in from a user-defined call from a typo.
// - Variables vs. parameters are visually identical (`:NAME`) but mean
//   different things; resolving against the parameter scope lets us color
//   declarations and references differently.
//
// We collect typed ranges from three sources — the lexer's tokens (keywords,
// numbers, words, operators), the AST (procedure declarations + their
// parameters), and the resolved symbol index (call sites + variable refs) —
// then sort and emit them in LSP's delta-encoded int array format.
object SemanticTokensProvider {

    // Indices into `tokenTypes`. These stay in sync with the list below;
    // hard-coded so call sites stay readable, with the list serving as the
    // source of truth at registration time.
    private object Type {
        const val KEYWORD = 0
        const val FUNCTION = 1
        const val PARAMETER = 2
        const val VARIABLE = 3
        const val NUMBER = 4
        const val STRING = 5
        const val OPERATOR = 6
        const val COMMENT = 7
    }

    private object Mod {
        const val NONE = 0
        const val DECLARATION = 1 shl 0
        const val DEFAULT_LIBRARY = 1 shl 1
    }

    val tokenTypes: List<String> = listOf(
        SemanticTokenTypes.Keyword,        // 0
        SemanticTokenTypes.Function,       // 1
        SemanticTokenTypes.Parameter,      // 2
        SemanticTokenTypes.Variable,       // 3
        SemanticTokenTypes.Number,         // 4
        SemanticTokenTypes.String,         // 5
        SemanticTokenTypes.Operator,       // 6
        SemanticTokenTypes.Comment,        // 7
    )

    val tokenModifiers: List<String> = listOf(
        SemanticTokenModifiers.Declaration,      // bit 0
        SemanticTokenModifiers.DefaultLibrary,   // bit 1
    )

    val legend: SemanticTokensLegend = SemanticTokensLegend(tokenTypes, tokenModifiers)

    // Public for tests — exposing the pre-encoded list lets us assert against
    // structured ranges instead of decoding the LSP integer protocol by hand.
    data class Item(val range: Range, val length: Int, val type: Int, val modifiers: Int)

    fun collect(document: Document): List<Item> {
        val items = mutableListOf<Item>()

        // 1. Comments. The lexer drops them as trivia, so we re-scan the raw
        //    source. This is the only LOGO highlight that doesn't fall out
        //    of the existing tokens/AST/symbols pipeline.
        addComments(document.text, items)

        // 2. Lexer tokens that don't depend on resolution: TO/END, numbers,
        //    word literals, operators.
        for (tok in document.tokens) {
            when (tok.type) {
                TokenType.TO, TokenType.END ->
                    items += Item(tok.range, lengthOf(tok.range), Type.KEYWORD, Mod.NONE)
                TokenType.NUMBER ->
                    items += Item(tok.range, lengthOf(tok.range), Type.NUMBER, Mod.NONE)
                TokenType.WORD ->
                    items += Item(tok.range, lengthOf(tok.range), Type.STRING, Mod.NONE)
                TokenType.PLUS, TokenType.MINUS, TokenType.STAR, TokenType.SLASH,
                TokenType.EQ, TokenType.LT, TokenType.GT,
                TokenType.LE, TokenType.GE, TokenType.NE ->
                    items += Item(tok.range, lengthOf(tok.range), Type.OPERATOR, Mod.NONE)
                else -> {}
            }
        }

        // 3. Procedure declarations from the AST. Names + their parameters
        //    get the `declaration` modifier so editors can style them
        //    distinctly from references.
        for (proc in document.program.procedures) {
            items += Item(
                proc.nameToken.range,
                lengthOf(proc.nameToken.range),
                Type.FUNCTION,
                Mod.DECLARATION,
            )
            for (param in proc.params) {
                items += Item(
                    param.range,
                    lengthOf(param.range),
                    Type.PARAMETER,
                    Mod.DECLARATION,
                )
            }
        }

        // 4. Procedure references. Built-ins get the `defaultLibrary`
        //    modifier — this is the LSP-blessed way to mark "comes from the
        //    standard library" so themes can color them differently.
        for (ref in document.symbols.procRefs) {
            val mod = when (ref.resolution) {
                ProcResolution.Builtin -> Mod.DEFAULT_LIBRARY
                else -> Mod.NONE
            }
            items += Item(ref.nameToken.range, lengthOf(ref.nameToken.range), Type.FUNCTION, mod)
        }

        // 5. Variable references. Resolved-to-parameter renders as
        //    `parameter` (so editors can match the declaration's color);
        //    unresolved falls back to plain `variable`.
        for (ref in document.symbols.varRefs) {
            val type = if (ref.resolution is VarResolution.Parameter) Type.PARAMETER else Type.VARIABLE
            items += Item(ref.token.range, lengthOf(ref.token.range), type, Mod.NONE)
        }

        items.sortWith(
            compareBy({ it.range.start.line }, { it.range.start.character }),
        )
        return items
    }

    fun provide(document: Document): SemanticTokens =
        SemanticTokens(encode(collect(document)))

    // LSP semantic-tokens encoding: every 5 ints describe one token, where
    // (line, character) are deltas from the previous token's start, length is
    // absolute, and (type, modifiers) index into the legend declared during
    // initialization. The encoding is order-sensitive — items must already
    // be sorted by start position.
    internal fun encode(items: List<Item>): MutableList<Int> {
        val data = ArrayList<Int>(items.size * 5)
        var prevLine = 0
        var prevChar = 0
        for (item in items) {
            val line = item.range.start.line
            val char = item.range.start.character
            val deltaLine = line - prevLine
            val deltaChar = if (deltaLine == 0) char - prevChar else char
            data.add(deltaLine)
            data.add(deltaChar)
            data.add(item.length)
            data.add(item.type)
            data.add(item.modifiers)
            prevLine = line
            prevChar = char
        }
        return data
    }

    private fun lengthOf(range: Range): Int {
        // All highlights we emit are single-line, so length is just the
        // character delta. If we ever add multi-line tokens, this needs to
        // either compute via the source text or split them per line.
        return range.end.character - range.start.character
    }

    private fun addComments(text: String, out: MutableList<Item>) {
        // Berkeley/UCBLogo: `;` starts a line comment that runs to '\n'.
        // The lexer treats this as trivia and never produces a token, so
        // semantic-token coloring needs its own pass over the source. We
        // strip a trailing '\r' so CRLF input doesn't include it in the
        // highlighted range.
        var line = 0
        var col = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == ';') {
                val startCol = col
                var len = 0
                while (i < text.length && text[i] != '\n') {
                    i++
                    col++
                    len++
                }
                if (len > 0 && text.getOrNull(i - 1) == '\r') len--
                out += Item(
                    Range(Position(line, startCol), Position(line, startCol + len)),
                    len,
                    Type.COMMENT,
                    Mod.NONE,
                )
            } else if (c == '\n') {
                line++
                col = 0
                i++
            } else {
                col++
                i++
            }
        }
    }
}
