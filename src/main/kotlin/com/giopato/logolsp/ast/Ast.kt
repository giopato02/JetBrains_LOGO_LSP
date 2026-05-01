package com.giopato.logolsp.ast

import com.giopato.logolsp.lexer.Token
import org.eclipse.lsp4j.Range

// AST design notes:
// - Every node carries an LSP4J Range so we can hand ranges directly to LSP
//   responses (semantic tokens, definition, diagnostics) without a translation
//   layer.
// - Statements and expression-position calls are *structurally* the same
//   ("name + args"), but we model them as distinct types (CallStmt, CallArg)
//   so the parser's recursion makes the position obvious in the AST. A future
//   refactor could collapse them; for now keeping them separate is clearer.
// - We deliberately model only what's needed for the LSP features we plan to
//   ship (definition, references, diagnostics, semantic tokens). No data lists,
//   no string escapes, no multi-character operators beyond comparison —
//   add when a feature requires it.

sealed interface Node {
    val range: Range
}

data class Program(
    override val range: Range,
    val procedures: List<ProcDef>,
    val topLevel: List<Statement>,
    val errors: List<ParseError>,
) : Node

data class ProcDef(
    override val range: Range,    // 'TO' through 'END' (or last seen token if END is missing)
    val nameToken: Token,
    val params: List<Token>,      // VAR tokens, in source order
    val body: List<Statement>,
) : Node

sealed interface Statement : Node

// CallStmt covers every statement form, including REPEAT / IF / IFELSE — those
// aren't grammatically special, they're just procedures with known arities and
// a body argument that happens to be a block. Treating them uniformly keeps
// the parser tiny and makes adding new built-ins a matter of arity entries
// rather than parser rules.
data class CallStmt(
    override val range: Range,
    val nameToken: Token,
    val args: List<Argument>,
) : Statement

sealed interface Argument : Node

data class NumberArg(override val range: Range, val token: Token) : Argument
data class VarArg(override val range: Range, val token: Token) : Argument
data class WordArg(override val range: Range, val token: Token) : Argument

// Bracketed `[ ... ]` block — its contents are statements (REPEAT body, IF
// branch). Pure data lists aren't modeled yet; if the user writes `[1 2 3]`
// in a value position, the parser will try to read each item as a statement
// and produce errors. That's acceptable until we ship a feature that needs
// data-list literals.
data class BlockArg(
    override val range: Range,
    val statements: List<Statement>,
) : Argument

// Nested call in expression position, e.g. `FORWARD SUM :A :B`. Same shape
// as CallStmt by design — see note on the file header.
data class CallArg(
    override val range: Range,
    val nameToken: Token,
    val args: List<Argument>,
) : Argument

data class GroupArg(
    override val range: Range,
    val expr: Argument?,    // null when the group is empty / malformed
) : Argument

data class BinaryArg(
    override val range: Range,
    val op: Token,
    val left: Argument,
    val right: Argument,
) : Argument

data class UnaryArg(
    override val range: Range,
    val op: Token,
    val operand: Argument,
) : Argument

data class ParseError(val range: Range, val message: String)
