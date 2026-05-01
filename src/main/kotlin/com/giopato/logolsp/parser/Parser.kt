package com.giopato.logolsp.parser

import com.giopato.logolsp.analysis.Builtins
import com.giopato.logolsp.ast.Argument
import com.giopato.logolsp.ast.BinaryArg
import com.giopato.logolsp.ast.BlockArg
import com.giopato.logolsp.ast.CallArg
import com.giopato.logolsp.ast.CallStmt
import com.giopato.logolsp.ast.GroupArg
import com.giopato.logolsp.ast.NumberArg
import com.giopato.logolsp.ast.ParseError
import com.giopato.logolsp.ast.ProcDef
import com.giopato.logolsp.ast.Program
import com.giopato.logolsp.ast.Statement
import com.giopato.logolsp.ast.UnaryArg
import com.giopato.logolsp.ast.VarArg
import com.giopato.logolsp.ast.WordArg
import com.giopato.logolsp.lexer.Token
import com.giopato.logolsp.lexer.TokenType
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

// Two-phase recursive-descent parser.
//
// Phase 1 walks the token stream cheaply, looking only for `TO IDENT VAR* ...`
// patterns to build a user-defined-procedure arity table. We need this before
// Phase 2 because LOGO calls have no parentheses or terminators — without
// knowing arity, the parser can't tell where one call's args stop and the
// next call starts.
//
// Phase 2 is the real parse, using Builtins + Phase-1 user arities. Errors
// don't throw: each one is appended to a list and the parser keeps going on
// the best-effort token. This matches what LSPs need (we want to keep
// producing useful structure even for partially-broken programs the user is
// in the middle of typing).
class Parser(private val tokens: List<Token>) {

    private var pos = 0
    private val errors = mutableListOf<ParseError>()
    private val userArity = mutableMapOf<String, Int>()

    fun parse(): Program {
        scanUserArities()

        val procs = mutableListOf<ProcDef>()
        val topLevel = mutableListOf<Statement>()

        pos = 0
        while (!isAtEnd()) {
            when (peek().type) {
                TokenType.TO -> procs += parseProc()
                TokenType.END -> {
                    err(peek(), "Unexpected 'END' outside procedure")
                    advance()
                }
                TokenType.ERROR -> {
                    val t = advance()
                    err(t, t.message ?: "Lexer error")
                }
                else -> {
                    val s = parseStatement()
                    if (s != null) topLevel += s
                }
            }
        }

        val start = tokens.firstOrNull()?.range?.start ?: Position(0, 0)
        val end = tokens.lastOrNull()?.range?.end ?: Position(0, 0)
        return Program(Range(start, end), procs, topLevel, errors.toList())
    }

    // Pre-scan: only TO/END structure matters. We deliberately don't validate
    // here (a missing END is reported in Phase 2) — phase 1's only job is to
    // populate the arity map so phase 2's call parser knows where to stop.
    private fun scanUserArities() {
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t.type == TokenType.TO &&
                i + 1 < tokens.size &&
                tokens[i + 1].type == TokenType.IDENT
            ) {
                val name = tokens[i + 1].text.uppercase()
                var n = 0
                var j = i + 2
                while (j < tokens.size && tokens[j].type == TokenType.VAR) {
                    n++
                    j++
                }
                userArity[name] = n
                i = j
            } else {
                i++
            }
        }
    }

    private fun parseProc(): ProcDef {
        val to = advance() // TO
        val name = if (peek().type == TokenType.IDENT) {
            advance()
        } else {
            err(peek(), "Expected procedure name after 'TO'")
            // Synthesize an empty proc spanning just the TO so callers still
            // get a node — lets later passes report "missing name" without a
            // crash and keeps the parser's invariant of always making progress.
            return ProcDef(to.range, to, emptyList(), emptyList())
        }

        val params = mutableListOf<Token>()
        while (peek().type == TokenType.VAR) params += advance()

        val body = mutableListOf<Statement>()
        while (!isAtEnd() && peek().type != TokenType.END && peek().type != TokenType.TO) {
            val s = parseStatement() ?: break
            body += s
        }

        val end: Token? = if (peek().type == TokenType.END) {
            advance()
        } else {
            err(peek(), "Expected 'END' to close procedure '${name.text}'")
            null
        }

        val rangeEnd = end?.range?.end
            ?: body.lastOrNull()?.range?.end
            ?: params.lastOrNull()?.range?.end
            ?: name.range.end
        return ProcDef(Range(to.range.start, rangeEnd), name, params, body)
    }

    private fun parseStatement(): Statement? {
        return when (peek().type) {
            TokenType.IDENT -> parseCallStmt()
            TokenType.ERROR -> {
                val t = advance()
                err(t, t.message ?: "Lexer error")
                null
            }
            else -> {
                val t = advance()
                err(t, "Expected a statement, got '${t.text}'")
                null
            }
        }
    }

    private fun parseCallStmt(): CallStmt {
        val name = advance() // IDENT
        val args = consumeArgsFor(name)
        val end = args.lastOrNull()?.range?.end ?: name.range.end
        return CallStmt(Range(name.range.start, end), name, args)
    }

    private fun consumeArgsFor(name: Token): List<Argument> {
        val arity = arityOf(name.text)
        val args = mutableListOf<Argument>()
        if (arity == null) {
            err(name, "Unknown procedure '${name.text}'")
            // Default to arity 0 — leaves the next token to start a fresh
            // statement instead of swallowing the rest of the file.
            return args
        }
        repeat(arity) {
            val a = parseArgument()
            if (a != null) args += a
        }
        return args
    }

    // Argument grammar (precedence climbs inward):
    //   comparison     -> additive ((= < > <= >= <>) additive)?
    //   additive       -> multiplicative ((+|-) multiplicative)*
    //   multiplicative -> unary ((* | /) unary)*
    //   unary          -> '-' unary | primary
    //   primary        -> NUMBER | VAR | WORD | block | group | callExpr
    private fun parseArgument(): Argument? = parseComparison()

    private fun parseComparison(): Argument? {
        var left = parseAdditive() ?: return null
        if (peek().type in COMPARISON_OPS) {
            val op = advance()
            val right = parseAdditive() ?: return left
            left = BinaryArg(Range(left.range.start, right.range.end), op, left, right)
        }
        return left
    }

    private fun parseAdditive(): Argument? {
        var left = parseMultiplicative() ?: return null
        while (peek().type == TokenType.PLUS || peek().type == TokenType.MINUS) {
            val op = advance()
            val right = parseMultiplicative() ?: return left
            left = BinaryArg(Range(left.range.start, right.range.end), op, left, right)
        }
        return left
    }

    private fun parseMultiplicative(): Argument? {
        var left = parseUnary() ?: return null
        while (peek().type == TokenType.STAR || peek().type == TokenType.SLASH) {
            val op = advance()
            val right = parseUnary() ?: return left
            left = BinaryArg(Range(left.range.start, right.range.end), op, left, right)
        }
        return left
    }

    private fun parseUnary(): Argument? {
        if (peek().type == TokenType.MINUS) {
            val op = advance()
            val operand = parseUnary() ?: return null
            return UnaryArg(Range(op.range.start, operand.range.end), op, operand)
        }
        return parsePrimary()
    }

    private fun parsePrimary(): Argument? {
        return when (peek().type) {
            TokenType.NUMBER -> advance().let { NumberArg(it.range, it) }
            TokenType.VAR -> advance().let { VarArg(it.range, it) }
            TokenType.WORD -> advance().let { WordArg(it.range, it) }
            TokenType.LBRACKET -> parseBlock()
            TokenType.LPAREN -> parseGroup()
            TokenType.IDENT -> parseCallExpr()
            TokenType.ERROR -> {
                val t = advance()
                err(t, t.message ?: "Lexer error")
                null
            }
            else -> {
                err(peek(), "Expected expression, got '${peek().text}'")
                null
            }
        }
    }

    private fun parseBlock(): BlockArg {
        val open = advance() // [
        val stmts = mutableListOf<Statement>()
        while (!isAtEnd() &&
            peek().type != TokenType.RBRACKET &&
            // Bail on TO/END too — those almost always mean the user forgot
            // a closing ']' and we'd otherwise consume the rest of the file.
            peek().type != TokenType.END &&
            peek().type != TokenType.TO
        ) {
            val s = parseStatement() ?: break
            stmts += s
        }
        val close = if (peek().type == TokenType.RBRACKET) {
            advance()
        } else {
            err(peek(), "Expected ']' to close block")
            null
        }
        val rangeEnd = close?.range?.end ?: stmts.lastOrNull()?.range?.end ?: open.range.end
        return BlockArg(Range(open.range.start, rangeEnd), stmts)
    }

    private fun parseGroup(): GroupArg {
        val open = advance() // (
        val inner = parseComparison()
        val close = if (peek().type == TokenType.RPAREN) {
            advance()
        } else {
            err(peek(), "Expected ')' to close group")
            null
        }
        val rangeEnd = close?.range?.end ?: inner?.range?.end ?: open.range.end
        return GroupArg(Range(open.range.start, rangeEnd), inner)
    }

    private fun parseCallExpr(): CallArg {
        val name = advance() // IDENT
        val args = consumeArgsFor(name)
        val end = args.lastOrNull()?.range?.end ?: name.range.end
        return CallArg(Range(name.range.start, end), name, args)
    }

    private fun arityOf(name: String): Int? {
        val key = name.uppercase()
        return Builtins.arityOf(key) ?: userArity[key]
    }

    private fun peek(): Token = tokens[pos]
    private fun advance(): Token = tokens[pos++]
    private fun isAtEnd(): Boolean = peek().type == TokenType.EOF

    private fun err(token: Token, msg: String) {
        errors += ParseError(token.range, msg)
    }

    companion object {
        private val COMPARISON_OPS = setOf(
            TokenType.EQ, TokenType.LT, TokenType.GT,
            TokenType.LE, TokenType.GE, TokenType.NE,
        )
    }
}
