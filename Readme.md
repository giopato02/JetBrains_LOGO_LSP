# LOGO Language Server

An [LSP](https://microsoft.github.io/language-server-protocol/) server for the
[LOGO](https://en.wikipedia.org/wiki/Logo_(programming_language)) language.
Written in Kotlin against [LSP4J](https://github.com/eclipse-lsp4j/lsp4j),
launched over stdio, tested with
[LSP4IJ](https://github.com/redhat-developer/lsp4ij) in IntelliJ but compatible
with any generic LSP client.

## Features

| LSP method | What it does | Where in the code |
|---|---|---|
| `textDocument/semanticTokens/full` | Syntax highlighting — keywords, built-ins, user procedures, parameters, numbers, strings, comments, operators, all classified semantically (not by regex) | [`features/SemanticTokensProvider.kt`](src/main/kotlin/com/giopato/logolsp/features/SemanticTokensProvider.kt) |
| `textDocument/definition` | Cmd/Ctrl-click on a procedure call jumps to its `TO` header; click on a `:VAR` jumps to the parameter | [`features/DefinitionProvider.kt`](src/main/kotlin/com/giopato/logolsp/features/DefinitionProvider.kt) |
| `textDocument/publishDiagnostics` | Parse errors (missing `END`, unknown procedure, malformed tokens) as Errors; unresolved variables as Warnings | [`features/DiagnosticsProvider.kt`](src/main/kotlin/com/giopato/logolsp/features/DiagnosticsProvider.kt) |

The first two satisfy the assignment's required minimum. Diagnostics is the
chosen "one more feature" — it's the most broadly useful LSP capability that
falls naturally out of the parser + resolver we already have, and it gives
the user feedback the moment they make a mistake.

## Quick start

### Requirements

- JDK 17 or newer (the build targets toolchain 17).
- That's it — Gradle wrapper is bundled.

### Build

```bash
./gradlew shadowJar
```

Produces a self-contained fat jar at
`build/libs/JetBrains_LOGO_LSP-1.0-SNAPSHOT-all.jar` (~2.7 MB) containing the
server, LSP4J, and the Kotlin runtime. No classpath setup required on the
client side.

### Run

The server speaks JSON-RPC over stdio:

```bash
java -jar build/libs/JetBrains_LOGO_LSP-1.0-SNAPSHOT-all.jar
```

It blocks on stdin until the client closes the pipe or sends an `exit`
notification. There are no command-line flags — all behavior is driven by
LSP requests.

### Connect from LSP4IJ (IntelliJ)

1. Install the [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij)
   plugin from the JetBrains Marketplace.
2. Open **Settings → Languages & Frameworks → Language Servers** and click **+**.
3. Configure:
   - **Name**: `LOGO`
   - **Command**: `java -jar /absolute/path/to/JetBrains_LOGO_LSP-1.0-SNAPSHOT-all.jar`
   - **Mappings** tab → add file pattern `*.logo` and language id `logo`.
4. Apply. Open `samples/test.logo` to see the server in action — highlighting,
   Cmd/Ctrl-click, hover diagnostics. The **LSP Console** tool window shows
   the JSON-RPC traffic.

### Connect from other clients

Anything that speaks LSP over stdio works. E.g. for Neovim's built-in LSP client:

```lua
vim.lsp.start({
  name = 'logo',
  cmd = { 'java', '-jar', '/path/to/JetBrains_LOGO_LSP-1.0-SNAPSHOT-all.jar' },
  filetypes = { 'logo' },
})
```

## Architecture

The server is a straight pipeline: every text change runs through the same
five stages, producing fresh state each time.

```
LOGO source text
   │
   ▼
┌───────────────┐    list of words/symbols
│  Lexer        │──► Tokens (TO, IDENT, VAR, NUMBER, …)
└───────────────┘     with LSP4J Position/Range
   │
   ▼
┌───────────────┐    structural tree
│  Parser       │──► AST (procedures, statements, calls, args)
└───────────────┘    + ParseError list
   │
   ▼
┌───────────────┐    references linked to definitions
│  Resolver     │──► SymbolIndex
└───────────────┘
   │
   ▼
┌───────────────┐    Document = (text, tokens, AST, symbols)
│ DocumentMgr   │──► snapshots keyed by URI
└───────────────┘
   │
   ▼
┌───────────────────┐
│ Feature providers │──► answers to LSP requests
│ (definition,      │
│  semanticTokens,  │
│  diagnostics)     │
└───────────────────┘
   │
   ▼
LSP4J launcher  ◄──►  client (over stdio)
```

### Module layout

```
src/main/kotlin/com/giopato/logolsp/
├── Main.kt                            ← stdio → LSP4J launcher
├── ast/Ast.kt                         ← Program / ProcDef / Statement / Argument
├── lexer/
│   ├── Token.kt                       ← TokenType + Token data class
│   └── Lexer.kt                       ← hand-written scanner
├── parser/
│   └── Parser.kt                      ← two-phase recursive-descent parser
├── analysis/
│   ├── Builtins.kt                    ← arity table for LOGO built-ins
│   ├── SymbolIndex.kt                 ← lookup tables for refs/defs
│   └── Resolver.kt                    ← AST walker → SymbolIndex
├── workspace/
│   ├── Document.kt                    ← immutable snapshot
│   └── DocumentManager.kt             ← thread-safe URI → Document store
├── server/
│   ├── LogoLanguageServer.kt          ← capabilities + lifecycle (initialize/shutdown/exit)
│   ├── LogoTextDocumentService.kt     ← didOpen/didChange/definition/semanticTokens/etc.
│   └── LogoWorkspaceService.kt        ← workspace stub
└── features/
    ├── DefinitionProvider.kt
    ├── SemanticTokensProvider.kt
    └── DiagnosticsProvider.kt
```

### Design notes (interesting decisions)

**Hand-written lexer + parser, no ANTLR.** LOGO's grammar fits on a postcard.
Rolling our own keeps the AST honest about source positions (we use LSP4J's
`Position`/`Range` directly, no translation layer) and trims the dependency
list to just LSP4J + Kotlin stdlib.

**Arity-driven parsing.** LOGO calls have no parentheses or terminators —
`FORWARD 100 BACK 50` could in principle be `FORWARD(100, BACK, 50)` or
`FORWARD(100); BACK(50)`. Berkeley/UCBLogo resolves this with per-procedure
arities. We do the same: a built-in arity table
([`Builtins.kt`](src/main/kotlin/com/giopato/logolsp/analysis/Builtins.kt))
plus a **pre-scan pass** in [`Parser.kt`](src/main/kotlin/com/giopato/logolsp/parser/Parser.kt)
that collects user-defined arities from `TO` headers before the real parse
starts. Forward references work as a result.

**TO/END are the only real keywords.** Everything else (`REPEAT`, `IF`,
`MAKE`, `FORWARD`, …) is just a procedure call with a known arity. Treating
them uniformly keeps the parser tiny and makes adding new built-ins a matter
of arity entries, not parser rules.

**Errors don't throw.** The lexer emits an `ERROR` token for invalid
characters; the parser collects errors in a list and keeps going on the best
guess. This matches what LSPs need — clients want partial structure even for
half-typed programs. It also means the same `Document` snapshot can drive
both feature responses *and* diagnostics without re-parsing.

**Document snapshots are immutable.** `DocumentManager` swaps a whole
`Document` object on every change. Readers (definition, semanticTokens,
diagnostics) see a consistent (text, tokens, AST, symbols) tuple without any
per-document locking. `ConcurrentHashMap` provides the publish/subscribe
boundary.

**Resolution drives highlighting.** Built-in vs. user-defined vs. typo are
all `IDENT` tokens at the lexer level — they only differ semantically. By
classifying calls in the resolver and emitting different
`SemanticTokenTypes`/`SemanticTokenModifiers` per case, we get colour
distinctions a regex highlighter couldn't produce.

**Full text sync, not incremental.** The parser is fast enough that
re-parsing whole files on every keystroke is a non-issue. Switching to
incremental sync would be a localized change in
[`LogoTextDocumentService.kt`](src/main/kotlin/com/giopato/logolsp/server/LogoTextDocumentService.kt)
if it ever matters.

## Scope & known limitations

The assignment notes "LOGO lacks a strictly defined semantics, you are
encouraged to apply your own interpretation". Concrete decisions:

- **Subset:** procedure definition (`TO :p1 :p2 … END`), procedure calls,
  variables (`:NAME`), word literals (`"NAME`), numbers (integers + decimals),
  list-blocks `[ … ]` (statement bodies, not data lists), prefix calls,
  infix arithmetic + comparison.
- **Not modeled:** data lists in value position (`[1 2 3]` as a value),
  string escapes / multi-word strings, the `?` parameter shorthand, dotted
  pairs, file/workspace-level multi-file analysis.
- **Variables:** only procedure parameters are resolved. `MAKE "X 5` and
  `LOCAL :X` aren't yet hooked up to the symbol table — usages of such
  variables surface as Warnings until that's added. The parser does
  understand `MAKE` / `LOCAL` as 2-arg / 1-arg built-ins, so they parse
  cleanly; only resolution is missing.
- **No `textDocument/references`, `rename`, `hover`, `formatting`, or
  `completion`.** All would slot under [`features/`](src/main/kotlin/com/giopato/logolsp/features)
  using the existing index — out of scope for this round.

The "Change Signature" refactoring referenced in the broader internship
context is not implemented in this server. A custom LSP extension design for
that is the topic of Task #2 (the motivation letter), not this code
deliverable.

## Testing

```bash
./gradlew test
```

Unit tests cover every module:

| File | Tests |
|---|---|
| [`LexerTest.kt`](src/test/kotlin/com/giopato/logolsp/lexer/LexerTest.kt) | 15 |
| [`ParserTest.kt`](src/test/kotlin/com/giopato/logolsp/parser/ParserTest.kt) | 16 |
| [`ResolverTest.kt`](src/test/kotlin/com/giopato/logolsp/analysis/ResolverTest.kt) | 7 |
| [`DefinitionProviderTest.kt`](src/test/kotlin/com/giopato/logolsp/features/DefinitionProviderTest.kt) | 6 |
| [`SemanticTokensProviderTest.kt`](src/test/kotlin/com/giopato/logolsp/features/SemanticTokensProviderTest.kt) | 12 |
| [`DiagnosticsProviderTest.kt`](src/test/kotlin/com/giopato/logolsp/features/DiagnosticsProviderTest.kt) | 7 |

End-to-end LSP behavior is not covered by unit tests — that's verified
visually in the IDE using the bundled samples:

- [`samples/test.logo`](samples/test.logo) — clean program; exercises
  highlighting and Cmd-click navigation.
- [`samples/broken.logo`](samples/broken.logo) — intentionally broken;
  exercises diagnostics (red squiggles for Errors, yellow for Warnings).
