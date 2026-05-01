package com.giopato.logolsp.workspace

import com.giopato.logolsp.analysis.Resolver
import com.giopato.logolsp.lexer.Lexer
import com.giopato.logolsp.parser.Parser
import java.util.concurrent.ConcurrentHashMap

// Owns the parsed state of every open document. LSP4J dispatches requests
// from a thread pool, so this needs to be safe under concurrent access.
// ConcurrentHashMap + immutable Document snapshots gets us there without
// per-document locking — readers always see a consistent (text, tokens, AST,
// symbols) tuple, and writers atomically swap the whole snapshot.
class DocumentManager {

    private val docs = ConcurrentHashMap<String, Document>()

    fun open(uri: String, text: String) {
        docs[uri] = build(uri, text)
    }

    fun change(uri: String, text: String) {
        docs[uri] = build(uri, text)
    }

    fun close(uri: String) {
        docs.remove(uri)
    }

    fun get(uri: String): Document? = docs[uri]

    // Re-parsing the whole file on every change is fine for LOGO source
    // sizes — the parser is hand-rolled and trivially fast. Incremental
    // updates would only matter on much larger inputs and can be added
    // without changing this interface.
    private fun build(uri: String, text: String): Document {
        val tokens = Lexer(text).tokenize()
        val program = Parser(tokens).parse()
        val symbols = Resolver(program).resolve()
        return Document(uri, text, tokens, program, symbols)
    }
}
