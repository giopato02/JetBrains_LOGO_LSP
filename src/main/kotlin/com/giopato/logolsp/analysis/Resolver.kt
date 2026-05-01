package com.giopato.logolsp.analysis

import com.giopato.logolsp.ast.Argument
import com.giopato.logolsp.ast.BinaryArg
import com.giopato.logolsp.ast.BlockArg
import com.giopato.logolsp.ast.CallArg
import com.giopato.logolsp.ast.CallStmt
import com.giopato.logolsp.ast.GroupArg
import com.giopato.logolsp.ast.NumberArg
import com.giopato.logolsp.ast.ProcDef
import com.giopato.logolsp.ast.Program
import com.giopato.logolsp.ast.Statement
import com.giopato.logolsp.ast.UnaryArg
import com.giopato.logolsp.ast.VarArg
import com.giopato.logolsp.ast.WordArg
import com.giopato.logolsp.lexer.Token

// Walks an already-parsed Program and produces a flat SymbolIndex.
//
// Why a separate phase from parsing?
// - The parser is purely structural — it doesn't care if a name is a typo.
// - Resolution requires the full procedure table, which only exists *after*
//   the entire program has been parsed (forward references are legal in LOGO).
// - Splitting it makes incremental re-resolution cheaper: a future change
//   that doesn't add/remove a TO definition can skip rebuilding the proc
//   table.
class Resolver(private val program: Program) {

    fun resolve(): SymbolIndex {
        val procs = program.procedures
            .associateBy { it.nameToken.text.uppercase() }

        val procRefs = mutableListOf<ProcRef>()
        val varRefs = mutableListOf<VarRef>()

        // Top-level statements have no enclosing parameter scope.
        program.topLevel.forEach { walkStatement(it, emptyMap(), procs, procRefs, varRefs) }

        // Each procedure body sees its own parameter scope. Param key is the
        // bare name (no leading ':'), uppercased — matches how we look up
        // VAR tokens, which carry the leading ':' in their text.
        program.procedures.forEach { proc ->
            val scope = proc.params.associateBy { it.text.removePrefix(":").uppercase() }
            proc.body.forEach { walkStatement(it, scope, procs, procRefs, varRefs) }
        }

        return SymbolIndex(procs, procRefs.toList(), varRefs.toList())
    }

    private fun walkStatement(
        s: Statement,
        scope: Map<String, Token>,
        procs: Map<String, ProcDef>,
        procRefs: MutableList<ProcRef>,
        varRefs: MutableList<VarRef>,
    ) {
        when (s) {
            is CallStmt -> {
                procRefs += ProcRef(s.nameToken, classifyProc(s.nameToken, procs))
                s.args.forEach { walkArgument(it, scope, procs, procRefs, varRefs) }
            }
        }
    }

    private fun walkArgument(
        a: Argument,
        scope: Map<String, Token>,
        procs: Map<String, ProcDef>,
        procRefs: MutableList<ProcRef>,
        varRefs: MutableList<VarRef>,
    ) {
        when (a) {
            is NumberArg, is WordArg -> {} // leaves
            is VarArg -> {
                val name = a.token.text.removePrefix(":").uppercase()
                val def = scope[name]
                varRefs += VarRef(
                    a.token,
                    if (def != null) VarResolution.Parameter(def) else VarResolution.Unknown,
                )
            }
            is CallArg -> {
                procRefs += ProcRef(a.nameToken, classifyProc(a.nameToken, procs))
                a.args.forEach { walkArgument(it, scope, procs, procRefs, varRefs) }
            }
            is BlockArg -> {
                a.statements.forEach { walkStatement(it, scope, procs, procRefs, varRefs) }
            }
            is GroupArg -> {
                a.expr?.let { walkArgument(it, scope, procs, procRefs, varRefs) }
            }
            is BinaryArg -> {
                walkArgument(a.left, scope, procs, procRefs, varRefs)
                walkArgument(a.right, scope, procs, procRefs, varRefs)
            }
            is UnaryArg -> walkArgument(a.operand, scope, procs, procRefs, varRefs)
        }
    }

    private fun classifyProc(name: Token, procs: Map<String, ProcDef>): ProcResolution {
        val key = name.text.uppercase()
        return when {
            procs.containsKey(key) -> ProcResolution.UserProc(procs[key]!!)
            // User-defined procedures take precedence over built-ins by lookup
            // order — but with no overlap in our table, the order doesn't
            // matter in practice. If a user defines `TO FORWARD` they probably
            // mean it, so user-first is the right policy.
            Builtins.isBuiltin(name.text) -> ProcResolution.Builtin
            else -> ProcResolution.Unknown
        }
    }
}
