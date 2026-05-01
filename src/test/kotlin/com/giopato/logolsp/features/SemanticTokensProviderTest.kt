package com.giopato.logolsp.features

import com.giopato.logolsp.workspace.DocumentManager
import org.eclipse.lsp4j.SemanticTokenModifiers
import org.eclipse.lsp4j.SemanticTokenTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SemanticTokensProviderTest {

    private val manager = DocumentManager()
    private val uri = "file:///fake.logo"

    private fun open(text: String): com.giopato.logolsp.workspace.Document {
        manager.open(uri, text)
        return manager.get(uri)!!
    }

    private fun nameOfType(idx: Int) = SemanticTokensProvider.tokenTypes[idx]

    private fun hasMod(value: Int, name: String): Boolean {
        val bit = SemanticTokensProvider.tokenModifiers.indexOf(name).also {
            require(it >= 0) { "Unknown modifier '$name'" }
        }
        return (value shr bit) and 1 == 1
    }

    @Test
    fun `TO and END are keywords`() {
        val items = SemanticTokensProvider.collect(open("TO FOO\nEND"))
        val keyword = items.filter { nameOfType(it.type) == SemanticTokenTypes.Keyword }
        assertEquals(2, keyword.size)
    }

    @Test
    fun `procedure declaration carries function + declaration`() {
        val items = SemanticTokensProvider.collect(open("TO SQUARE :SIDE\nEND"))
        val fnDecls = items.filter {
            nameOfType(it.type) == SemanticTokenTypes.Function && hasMod(it.modifiers, SemanticTokenModifiers.Declaration)
        }
        assertEquals(1, fnDecls.size)
        assertEquals(0, fnDecls[0].range.start.line)
        assertEquals(3, fnDecls[0].range.start.character)
    }

    @Test
    fun `procedure parameter declaration carries parameter + declaration`() {
        val items = SemanticTokensProvider.collect(open("TO SQUARE :SIDE\nEND"))
        val params = items.filter {
            nameOfType(it.type) == SemanticTokenTypes.Parameter && hasMod(it.modifiers, SemanticTokenModifiers.Declaration)
        }
        assertEquals(1, params.size)
        assertEquals(":SIDE".length, params[0].length)
    }

    @Test
    fun `builtin call gets defaultLibrary modifier`() {
        val items = SemanticTokensProvider.collect(open("FORWARD 100"))
        val fnCalls = items.filter {
            nameOfType(it.type) == SemanticTokenTypes.Function && hasMod(it.modifiers, SemanticTokenModifiers.DefaultLibrary)
        }
        assertEquals(1, fnCalls.size)
    }

    @Test
    fun `user-defined call gets function without defaultLibrary`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
            SQUARE 50
        """.trimIndent()
        val items = SemanticTokensProvider.collect(open(src))
        val userCall = items.filter {
            nameOfType(it.type) == SemanticTokenTypes.Function &&
                !hasMod(it.modifiers, SemanticTokenModifiers.Declaration) &&
                !hasMod(it.modifiers, SemanticTokenModifiers.DefaultLibrary)
        }
        assertEquals(1, userCall.size)
        assertEquals("SQUARE".length, userCall[0].length)
    }

    @Test
    fun `parameter usage inside body classifies as parameter`() {
        val src = """
            TO SQUARE :SIDE
              FORWARD :SIDE
            END
        """.trimIndent()
        val items = SemanticTokensProvider.collect(open(src))
        val paramUses = items.filter {
            nameOfType(it.type) == SemanticTokenTypes.Parameter &&
                !hasMod(it.modifiers, SemanticTokenModifiers.Declaration)
        }
        assertEquals(1, paramUses.size)
        assertEquals(1, paramUses[0].range.start.line)
    }

    @Test
    fun `unresolved variable falls back to variable type`() {
        val items = SemanticTokensProvider.collect(open("FORWARD :OOPS"))
        val vars = items.filter { nameOfType(it.type) == SemanticTokenTypes.Variable }
        assertEquals(1, vars.size)
    }

    @Test
    fun `numbers and word literals are typed`() {
        val items = SemanticTokensProvider.collect(open("MAKE \"X 5"))
        assertEquals(1, items.count { nameOfType(it.type) == SemanticTokenTypes.String })
        assertEquals(1, items.count { nameOfType(it.type) == SemanticTokenTypes.Number })
    }

    @Test
    fun `comments span semicolon to end of line`() {
        val items = SemanticTokensProvider.collect(open("FORWARD 10 ; turn this many\n"))
        val comments = items.filter { nameOfType(it.type) == SemanticTokenTypes.Comment }
        assertEquals(1, comments.size)
        // Comment starts at the `;` and runs to (but not past) the newline.
        assertEquals(11, comments[0].range.start.character)
        assertTrue(comments[0].length >= "; turn this many".length - 1)
    }

    @Test
    fun `items are emitted in document order`() {
        val items = SemanticTokensProvider.collect(open("TO FOO\nEND\nFORWARD 10"))
        for (i in 1 until items.size) {
            val prev = items[i - 1].range.start
            val cur = items[i].range.start
            val ordered = cur.line > prev.line ||
                (cur.line == prev.line && cur.character >= prev.character)
            assertTrue(ordered, "items not in order at index $i: $prev -> $cur")
        }
    }

    @Test
    fun `delta encoding produces 5 ints per item`() {
        val items = SemanticTokensProvider.collect(open("FORWARD 10"))
        val data = SemanticTokensProvider.encode(items)
        assertEquals(items.size * 5, data.size)
    }

    @Test
    fun `first item uses absolute line and character`() {
        // First token is FORWARD on line 0 col 0. Encoding's first 5 ints
        // should be (0, 0, 7, FUNCTION, DEFAULT_LIBRARY).
        val items = SemanticTokensProvider.collect(open("FORWARD 10"))
        val data = SemanticTokensProvider.encode(items)
        assertEquals(0, data[0]) // deltaLine
        assertEquals(0, data[1]) // deltaChar (== absolute since deltaLine == 0)
        assertEquals("FORWARD".length, data[2])
    }
}
