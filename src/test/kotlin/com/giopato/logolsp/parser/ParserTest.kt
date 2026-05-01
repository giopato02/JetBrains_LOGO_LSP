package com.giopato.logolsp.parser

import com.giopato.logolsp.ast.BinaryArg
import com.giopato.logolsp.ast.BlockArg
import com.giopato.logolsp.ast.CallArg
import com.giopato.logolsp.ast.CallStmt
import com.giopato.logolsp.ast.GroupArg
import com.giopato.logolsp.ast.NumberArg
import com.giopato.logolsp.ast.Program
import com.giopato.logolsp.ast.UnaryArg
import com.giopato.logolsp.ast.VarArg
import com.giopato.logolsp.ast.WordArg
import com.giopato.logolsp.lexer.Lexer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ParserTest {

    private fun parse(src: String): Program = Parser(Lexer(src).tokenize()).parse()

    @Test
    fun `empty source produces empty program with no errors`() {
        val p = parse("")
        assertEquals(emptyList(), p.procedures)
        assertEquals(emptyList(), p.topLevel)
        assertEquals(emptyList(), p.errors)
    }

    @Test
    fun `procedure with single param parses cleanly`() {
        val p = parse("TO SQUARE :SIDE\nEND")
        assertEquals(1, p.procedures.size)
        val proc = p.procedures[0]
        assertEquals("SQUARE", proc.nameToken.text)
        assertEquals(listOf(":SIDE"), proc.params.map { it.text })
        assertTrue(proc.body.isEmpty())
        assertEquals(emptyList(), p.errors)
    }

    @Test
    fun `procedure body with REPEAT and FORWARD parses cleanly`() {
        val src = """
            TO SQUARE :SIDE
              REPEAT 4 [ FORWARD :SIDE RIGHT 90 ]
            END
        """.trimIndent()
        val p = parse(src)
        assertEquals(emptyList(), p.errors)
        val proc = p.procedures.single()
        val repeat = proc.body.single() as CallStmt
        assertEquals("REPEAT", repeat.nameToken.text)
        assertEquals(2, repeat.args.size)
        // arg 0 is the count (4)
        assertTrue(repeat.args[0] is NumberArg)
        // arg 1 is the body block — and inside it: FORWARD :SIDE, RIGHT 90
        val block = repeat.args[1] as BlockArg
        assertEquals(2, block.statements.size)
        assertEquals("FORWARD", (block.statements[0] as CallStmt).nameToken.text)
        assertEquals("RIGHT", (block.statements[1] as CallStmt).nameToken.text)
    }

    @Test
    fun `top-level call after END parses as topLevel statement`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
            FORWARD 100
        """.trimIndent()
        val p = parse(src)
        assertEquals(emptyList(), p.errors)
        assertEquals(1, p.procedures.size)
        assertEquals(1, p.topLevel.size)
        val call = p.topLevel.single() as CallStmt
        assertEquals("FORWARD", call.nameToken.text)
        assertTrue(call.args[0] is NumberArg)
    }

    @Test
    fun `user-defined arity is collected before use`() {
        // The call to SQUARE happens BEFORE its definition is fully read in
        // a single-pass parser. The pre-scan pass means arity is known.
        val src = """
            SQUARE 50
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
        """.trimIndent()
        val p = parse(src)
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        assertEquals(1, call.args.size)
        assertTrue(call.args[0] is NumberArg)
    }

    @Test
    fun `unknown procedure produces error and does not over-consume`() {
        // FROBNICATE has no built-in entry; the parser should flag it and
        // default to arity 0, leaving FORWARD 100 to parse cleanly after.
        val p = parse("FROBNICATE\nFORWARD 100")
        assertEquals(2, p.topLevel.size)
        assertEquals("FROBNICATE", (p.topLevel[0] as CallStmt).nameToken.text)
        assertEquals("FORWARD", (p.topLevel[1] as CallStmt).nameToken.text)
        assertTrue(p.errors.any { "FROBNICATE" in it.message })
    }

    @Test
    fun `missing END is reported but parser still produces ProcDef`() {
        val src = """
            TO FOO
              FORWARD 10
        """.trimIndent()
        val p = parse(src)
        assertEquals(1, p.procedures.size)
        assertTrue(p.errors.any { "END" in it.message })
    }

    @Test
    fun `unexpected END at top level is reported but recovery continues`() {
        val p = parse("END\nFORWARD 10")
        assertTrue(p.errors.any { "END" in it.message })
        assertEquals(1, p.topLevel.size)
        assertEquals("FORWARD", (p.topLevel[0] as CallStmt).nameToken.text)
    }

    @Test
    fun `infix arithmetic associates left and respects precedence`() {
        // FORWARD 1 + 2 * 3  → FORWARD (1 + (2 * 3))
        val p = parse("FORWARD 1 + 2 * 3")
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        val plus = call.args.single() as BinaryArg
        assertEquals("+", plus.op.text)
        assertTrue(plus.left is NumberArg)
        val times = plus.right as BinaryArg
        assertEquals("*", times.op.text)
    }

    @Test
    fun `comparison parses inside IF`() {
        val src = "IF :X = 1 [ FORWARD 10 ]"
        val p = parse(src)
        assertEquals(emptyList(), p.errors)
        val ifCall = p.topLevel.single() as CallStmt
        assertEquals("IF", ifCall.nameToken.text)
        val cmp = ifCall.args[0] as BinaryArg
        assertEquals("=", cmp.op.text)
        assertTrue(cmp.left is VarArg)
        assertTrue(cmp.right is NumberArg)
        assertTrue(ifCall.args[1] is BlockArg)
    }

    @Test
    fun `nested call in expression position uses arity`() {
        // FORWARD takes 1 arg; SUM takes 2. Without arity-driven parsing
        // the parser couldn't tell where SUM's args stop.
        val p = parse("FORWARD SUM :A :B")
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        val sum = call.args.single() as CallArg
        assertEquals("SUM", sum.nameToken.text)
        assertEquals(2, sum.args.size)
        assertTrue(sum.args[0] is VarArg)
        assertTrue(sum.args[1] is VarArg)
    }

    @Test
    fun `MAKE consumes word and value`() {
        val p = parse("""MAKE "X 5""")
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        assertEquals(2, call.args.size)
        assertTrue(call.args[0] is WordArg)
        assertTrue(call.args[1] is NumberArg)
    }

    @Test
    fun `unary minus parses on negative argument`() {
        val p = parse("FORWARD -5")
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        val u = call.args.single() as UnaryArg
        assertEquals("-", u.op.text)
        assertTrue(u.operand is NumberArg)
    }

    @Test
    fun `parenthesized group around expression`() {
        val p = parse("FORWARD (1 + 2)")
        assertEquals(emptyList(), p.errors)
        val call = p.topLevel.single() as CallStmt
        val g = call.args.single() as GroupArg
        assertNotNull(g.expr)
        assertTrue(g.expr is BinaryArg)
    }

    @Test
    fun `arity-zero builtin consumes no args`() {
        val p = parse("PENUP\nFORWARD 10")
        assertEquals(emptyList(), p.errors)
        assertEquals(2, p.topLevel.size)
        assertTrue((p.topLevel[0] as CallStmt).args.isEmpty())
    }

    @Test
    fun `sample logo program parses without errors`() {
        // Mirrors samples/test.logo to keep the integration honest.
        val src = """
            TO SQUARE :SIDE
              REPEAT 4 [
                FORWARD :SIDE
                RIGHT 90
              ]
            END

            TO FLOWER :SIZE :PETALS
              REPEAT :PETALS [
                SQUARE :SIZE
                RIGHT 360 / :PETALS
              ]
            END

            CLEARSCREEN
            FLOWER 50 12
        """.trimIndent()
        val p = parse(src)
        assertEquals(emptyList(), p.errors)
        assertEquals(2, p.procedures.size)
        assertEquals(listOf("SQUARE", "FLOWER"), p.procedures.map { it.nameToken.text })
        assertEquals(2, p.topLevel.size)
    }
}
