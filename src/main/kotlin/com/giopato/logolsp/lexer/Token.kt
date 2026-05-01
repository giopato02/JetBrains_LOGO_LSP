package com.giopato.logolsp.lexer

import org.eclipse.lsp4j.Range

// LOGO has almost no real keywords — most "control structures" (REPEAT, IF,
// IFELSE, MAKE, …) are just procedure calls. Only TO/END are syntactically
// special, since they delimit procedure definitions and the parser needs to
// recognize them up-front. Everything else lexes as IDENT and gets classified
// later (built-in vs. user-defined) by the resolver / semantic-tokens layer.
enum class TokenType {
    TO, END,
    IDENT,        // FORWARD, REPEAT, SQUARE, MAKE, …
    VAR,          // :NAME — variable dereference
    WORD,         // "NAME — quoted word literal
    NUMBER,
    PLUS, MINUS, STAR, SLASH,
    EQ, LT, GT, LE, GE, NE,
    LBRACKET, RBRACKET,   // list syntax
    LPAREN, RPAREN,
    EOF,
    // Lexer never throws — invalid input becomes an ERROR token carrying a
    // message. The diagnostics feature can republish these as squiggles
    // without the parser needing to deal with exceptions.
    ERROR,
}

data class Token(
    val type: TokenType,
    val text: String,
    val range: Range,
    val message: String? = null,
)
