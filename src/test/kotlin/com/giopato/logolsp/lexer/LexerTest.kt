package com.giopato.logolsp.lexer

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LexerTest {

    private fun tokens(src: String) = Lexer(src).tokenize()
    private fun types(src: String) = tokens(src).map { it.type }

    @Test
    fun `empty input yields only EOF`() {
        assertEquals(listOf(TokenType.EOF), types(""))
    }

    @Test
    fun `whitespace and comments are skipped`() {
        // Comment must not bleed into the next line's token.
        assertEquals(listOf(TokenType.NUMBER, TokenType.EOF), types("  ; ignored\n  42 "))
    }

    @Test
    fun `procedure definition tokenizes correctly`() {
        val toks = tokens("TO SQUARE :SIDE\nEND")
        assertEquals(
            listOf(TokenType.TO, TokenType.IDENT, TokenType.VAR, TokenType.END, TokenType.EOF),
            toks.map { it.type },
        )
        assertEquals("SQUARE", toks[1].text)
        assertEquals(":SIDE", toks[2].text)
    }

    @Test
    fun `keywords are case insensitive but text is preserved`() {
        val toks = tokens("to foo end")
        assertEquals(TokenType.TO, toks[0].type)
        assertEquals("to", toks[0].text)
        assertEquals(TokenType.END, toks[2].type)
        assertEquals("end", toks[2].text)
    }

    @Test
    fun `numbers handle integers and decimals`() {
        val toks = tokens("42 3.14 0.5")
        assertEquals(listOf(TokenType.NUMBER, TokenType.NUMBER, TokenType.NUMBER, TokenType.EOF), toks.map { it.type })
        assertEquals("42", toks[0].text)
        assertEquals("3.14", toks[1].text)
    }

    @Test
    fun `trailing dot does not become decimal`() {
        // `1.` is NUMBER(1) then ERROR(.) — `.` outside a number isn't valid LOGO.
        val toks = tokens("1.")
        assertEquals(TokenType.NUMBER, toks[0].type)
        assertEquals("1", toks[0].text)
        assertEquals(TokenType.ERROR, toks[1].type)
    }

    @Test
    fun `comparison and arithmetic operators`() {
        assertEquals(
            listOf(
                TokenType.PLUS, TokenType.MINUS, TokenType.STAR, TokenType.SLASH,
                TokenType.EQ, TokenType.LT, TokenType.GT, TokenType.LE, TokenType.GE, TokenType.NE,
                TokenType.EOF,
            ),
            types("+ - * / = < > <= >= <>"),
        )
    }

    @Test
    fun `lists and parens`() {
        assertEquals(
            listOf(TokenType.LBRACKET, TokenType.IDENT, TokenType.RBRACKET, TokenType.LPAREN, TokenType.RPAREN, TokenType.EOF),
            types("[FORWARD] ( )"),
        )
    }

    @Test
    fun `word literal runs to whitespace`() {
        val toks = tokens("\"HELLO 1")
        assertEquals(TokenType.WORD, toks[0].type)
        assertEquals("\"HELLO", toks[0].text)
        assertEquals(TokenType.NUMBER, toks[1].type)
    }

    @Test
    fun `bare colon is an error token`() {
        val toks = tokens(": foo")
        assertEquals(TokenType.ERROR, toks[0].type)
        assertNotNull(toks[0].message)
    }

    @Test
    fun `unknown character yields error token without aborting`() {
        val toks = tokens("@ 42")
        assertEquals(TokenType.ERROR, toks[0].type)
        assertEquals(TokenType.NUMBER, toks[1].type)
        assertEquals(TokenType.EOF, toks[2].type)
    }

    @Test
    fun `non-error tokens have null message`() {
        assertNull(tokens("42")[0].message)
    }

    @Test
    fun `positions track lines and columns zero-based`() {
        // Source layout:
        //   line 0: "TO FOO"
        //   line 1: "  END"
        val toks = tokens("TO FOO\n  END")
        // TO at (0,0)..(0,2)
        assertEquals(Range(Position(0, 0), Position(0, 2)), toks[0].range)
        // FOO at (0,3)..(0,6)
        assertEquals(Range(Position(0, 3), Position(0, 6)), toks[1].range)
        // END at (1,2)..(1,5) — leading 2-space indent shifts the column.
        assertEquals(Range(Position(1, 2), Position(1, 5)), toks[2].range)
    }

    @Test
    fun `repeat list with variable parses cleanly`() {
        val toks = tokens("REPEAT 4 [ FORWARD :SIDE ]")
        val expected = listOf(
            TokenType.IDENT,    // REPEAT
            TokenType.NUMBER,   // 4
            TokenType.LBRACKET,
            TokenType.IDENT,    // FORWARD
            TokenType.VAR,      // :SIDE
            TokenType.RBRACKET,
            TokenType.EOF,
        )
        assertEquals(expected, toks.map { it.type })
    }

    @Test
    fun `identifiers may contain question mark`() {
        // Some Logo dialects use `?` for implicit parameters; allow it as an
        // ident-part character so we don't choke on common samples.
        val toks = tokens("EMPTY?")
        assertEquals(TokenType.IDENT, toks[0].type)
        assertEquals("EMPTY?", toks[0].text)
    }
}
