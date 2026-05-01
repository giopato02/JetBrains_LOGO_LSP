package com.giopato.logolsp.features

import com.giopato.logolsp.workspace.DocumentManager
import org.eclipse.lsp4j.Position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DefinitionProviderTest {

    private val manager = DocumentManager()
    private val uri = "file:///fake.logo"

    private fun openWith(text: String) = manager.open(uri, text).run { manager.get(uri)!! }

    @Test
    fun `procedure call jumps to TO header name`() {
        // Layout (0-based positions):
        //  line 0: TO SQUARE :SIDE
        //  line 1:   FORWARD :SIDE
        //  line 2: END
        //  line 3: SQUARE 50
        val doc = openWith("TO SQUARE :SIDE\n  FORWARD :SIDE\nEND\nSQUARE 50\n")
        // Cursor inside the call site `SQUARE` on line 3 (chars 0..6).
        val locs = DefinitionProvider.provide(doc, Position(3, 2))
        assertEquals(1, locs.size)
        val loc = locs.single()
        assertEquals(uri, loc.uri)
        // The TO header's name `SQUARE` lives on line 0, columns 3..9.
        assertEquals(0, loc.range.start.line)
        assertEquals(3, loc.range.start.character)
        assertEquals(9, loc.range.end.character)
    }

    @Test
    fun `variable usage jumps to enclosing parameter`() {
        // line 0: TO SQUARE :SIDE
        // line 1:   FORWARD :SIDE
        // line 2: END
        val doc = openWith("TO SQUARE :SIDE\n  FORWARD :SIDE\nEND\n")
        // Cursor on the `:SIDE` usage on line 1, char 11 (somewhere inside).
        val locs = DefinitionProvider.provide(doc, Position(1, 12))
        assertEquals(1, locs.size)
        val loc = locs.single()
        assertEquals(0, loc.range.start.line)
        // `:SIDE` parameter token spans columns 10..15 of line 0.
        assertEquals(10, loc.range.start.character)
        assertEquals(15, loc.range.end.character)
    }

    @Test
    fun `clicking a builtin returns no location`() {
        val doc = openWith("FORWARD 100\n")
        val locs = DefinitionProvider.provide(doc, Position(0, 2))
        assertTrue(locs.isEmpty())
    }

    @Test
    fun `clicking whitespace returns no location`() {
        val doc = openWith("FORWARD 100\n")
        val locs = DefinitionProvider.provide(doc, Position(0, 7)) // the space between FORWARD and 100
        assertTrue(locs.isEmpty())
    }

    @Test
    fun `clicking a number literal returns no location`() {
        val doc = openWith("FORWARD 100\n")
        val locs = DefinitionProvider.provide(doc, Position(0, 9))
        assertTrue(locs.isEmpty())
    }

    @Test
    fun `unresolved variable returns no location`() {
        val doc = openWith("FORWARD :OOPS\n")
        val locs = DefinitionProvider.provide(doc, Position(0, 10))
        assertTrue(locs.isEmpty())
    }
}
