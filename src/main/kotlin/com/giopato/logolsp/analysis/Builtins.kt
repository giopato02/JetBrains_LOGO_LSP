package com.giopato.logolsp.analysis

// LOGO calls have no parentheses and no statement terminators, so the parser
// can't tell where one call's arguments end and the next call begins without
// knowing the callee's arity. Berkeley/UCBLogo solves this with a fixed
// arity per built-in plus arity-from-definition for user procedures.
//
// We mirror that: this table is the parser's only source of truth for
// built-ins; user-defined procedures contribute their arity from the TO
// header during a pre-scan pass. Names are matched case-insensitively.
//
// The set is intentionally tight — only what's commonly seen in LOGO samples.
// Unknown calls become `Unknown procedure` parse errors with arity 0, so the
// parser doesn't over-consume the rest of the program when a typo appears.
object Builtins {

    private val arities: Map<String, Int> = mapOf(
        // Movement
        "FORWARD" to 1, "FD" to 1,
        "BACK" to 1, "BK" to 1,
        "LEFT" to 1, "LT" to 1,
        "RIGHT" to 1, "RT" to 1,
        "HOME" to 0,
        "SETPOS" to 1, "SETXY" to 2, "SETX" to 1, "SETY" to 1,
        "SETHEADING" to 1, "SETH" to 1,
        // Pen
        "PENUP" to 0, "PU" to 0,
        "PENDOWN" to 0, "PD" to 0,
        "PENERASE" to 0, "PE" to 0,
        "SETPENCOLOR" to 1, "SETPC" to 1,
        // Screen
        "CLEARSCREEN" to 0, "CS" to 0,
        "CLEAN" to 0,
        "HIDETURTLE" to 0, "HT" to 0,
        "SHOWTURTLE" to 0, "ST" to 0,
        // I/O
        "PRINT" to 1, "PR" to 1,
        "SHOW" to 1,
        "TYPE" to 1,
        // Variables
        "MAKE" to 2,
        "LOCAL" to 1,
        // Control flow
        "IF" to 2,
        "IFELSE" to 3,
        "REPEAT" to 2,
        "WHILE" to 2,
        "STOP" to 0,
        "OUTPUT" to 1, "OP" to 1,
        // Arithmetic (prefix-style — coexist with infix +-*/)
        "SUM" to 2, "DIFFERENCE" to 2, "PRODUCT" to 2, "QUOTIENT" to 2,
        "REMAINDER" to 2, "MODULO" to 2,
        "RANDOM" to 1, "SQRT" to 1, "ABS" to 1, "INT" to 1, "ROUND" to 1,
        "MINUS" to 1,
        // Predicates
        "EQUALP" to 2, "EQUAL?" to 2,
        "LESSP" to 2, "LESS?" to 2,
        "GREATERP" to 2, "GREATER?" to 2,
        "EMPTYP" to 1, "EMPTY?" to 1,
        // Boolean
        "AND" to 2, "OR" to 2, "NOT" to 1,
    )

    fun arityOf(name: String): Int? = arities[name.uppercase()]

    fun isBuiltin(name: String): Boolean = name.uppercase() in arities

    val names: Set<String> get() = arities.keys
}
