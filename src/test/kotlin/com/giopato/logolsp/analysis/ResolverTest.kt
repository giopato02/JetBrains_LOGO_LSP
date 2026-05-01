package com.giopato.logolsp.analysis

import com.giopato.logolsp.lexer.Lexer
import com.giopato.logolsp.parser.Parser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResolverTest {

    private fun resolve(src: String): SymbolIndex {
        val program = Parser(Lexer(src).tokenize()).parse()
        return Resolver(program).resolve()
    }

    @Test
    fun `procedure call resolves to user definition`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
            SQUARE 50
        """.trimIndent()
        val idx = resolve(src)
        // Only one ProcRef should resolve to a UserProc — the call to SQUARE.
        // FORWARD resolves to Builtin.
        val userRefs = idx.procRefs.filter { it.resolution is ProcResolution.UserProc }
        assertEquals(1, userRefs.size)
        assertEquals("SQUARE", userRefs.single().nameToken.text)
    }

    @Test
    fun `builtin calls are classified as Builtin`() {
        val idx = resolve("FORWARD 100")
        val ref = idx.procRefs.single()
        assertTrue(ref.resolution is ProcResolution.Builtin)
    }

    @Test
    fun `unknown procedure stays Unknown`() {
        val idx = resolve("FROBNICATE")
        assertTrue(idx.procRefs.single().resolution is ProcResolution.Unknown)
    }

    @Test
    fun `variable resolves to enclosing parameter`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
        """.trimIndent()
        val idx = resolve(src)
        val varRef = idx.varRefs.single()
        val res = varRef.resolution as VarResolution.Parameter
        assertEquals(":SIDE", res.def.text)
    }

    @Test
    fun `variable outside any procedure is Unknown`() {
        val idx = resolve("FORWARD :OOPS")
        assertTrue(idx.varRefs.single().resolution is VarResolution.Unknown)
    }

    @Test
    fun `variable references inside a REPEAT block see the enclosing param scope`() {
        val src = """
            TO SQUARE :SIDE
              REPEAT 4 [ FORWARD :SIDE RIGHT 90 ]
            END
        """.trimIndent()
        val idx = resolve(src)
        // Exactly one :SIDE in the source — should resolve to the parameter.
        assertEquals(1, idx.varRefs.size)
        assertTrue(idx.varRefs.single().resolution is VarResolution.Parameter)
    }

    @Test
    fun `procedures can be defined after their first call site`() {
        // The pre-scan in Parser plus the post-parse Resolver together ensure
        // forward references resolve cleanly.
        val src = """
            FOO 1
            TO FOO :X
              FORWARD :X
            END
        """.trimIndent()
        val idx = resolve(src)
        val callToFoo = idx.procRefs.first { it.nameToken.text == "FOO" }
        assertTrue(callToFoo.resolution is ProcResolution.UserProc)
    }
}
