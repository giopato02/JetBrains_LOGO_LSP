package com.giopato.logolsp.server

import com.giopato.logolsp.features.DefinitionProvider
import com.giopato.logolsp.features.DiagnosticsProvider
import com.giopato.logolsp.features.SemanticTokensProvider
import com.giopato.logolsp.workspace.DocumentManager
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.LocationLink
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.SemanticTokens
import org.eclipse.lsp4j.SemanticTokensParams
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import java.util.concurrent.CompletableFuture

// Routes incoming text-document requests to the right feature provider, and
// pushes diagnostics back to the client after every (re)parse.
//
// `clientSupplier` is a function rather than a direct LanguageClient because
// the client isn't available when this service is constructed — the LSP4J
// launcher only wires it up via LanguageClientAware.connect() after
// initialization. Reading via the supplier means we always get the current
// (volatile) client reference at notification time.
class LogoTextDocumentService(
    private val documents: DocumentManager,
    private val clientSupplier: () -> LanguageClient?,
) : TextDocumentService {

    override fun didOpen(params: DidOpenTextDocumentParams) {
        documents.open(params.textDocument.uri, params.textDocument.text)
        publishDiagnostics(params.textDocument.uri)
    }

    override fun didChange(params: DidChangeTextDocumentParams) {
        // Server advertises Full sync, so the client always sends the whole
        // text in one ContentChangeEvent.
        val text = params.contentChanges.lastOrNull()?.text ?: return
        documents.change(params.textDocument.uri, text)
        publishDiagnostics(params.textDocument.uri)
    }

    override fun didClose(params: DidCloseTextDocumentParams) {
        documents.close(params.textDocument.uri)
        // LSP convention: clear diagnostics on close by sending an empty list.
        // Otherwise the editor's Problems panel keeps showing entries for a
        // file the user has already moved on from.
        clientSupplier()?.publishDiagnostics(
            PublishDiagnosticsParams(params.textDocument.uri, emptyList()),
        )
    }

    override fun didSave(params: DidSaveTextDocumentParams) {
        // No-op: we already re-parse on every change. Keeping this empty
        // rather than declaring `save: false` so the client is free to send
        // saves without errors.
    }

    override fun definition(
        params: DefinitionParams,
    ): CompletableFuture<Either<MutableList<out Location>, MutableList<out LocationLink>>> {
        val doc = documents.get(params.textDocument.uri)
            ?: return CompletableFuture.completedFuture(Either.forLeft(mutableListOf()))
        val locations = DefinitionProvider.provide(doc, params.position).toMutableList()
        return CompletableFuture.completedFuture(Either.forLeft(locations))
    }

    override fun semanticTokensFull(
        params: SemanticTokensParams,
    ): CompletableFuture<SemanticTokens> {
        val doc = documents.get(params.textDocument.uri)
            ?: return CompletableFuture.completedFuture(SemanticTokens(mutableListOf()))
        return CompletableFuture.completedFuture(SemanticTokensProvider.provide(doc))
    }

    private fun publishDiagnostics(uri: String) {
        val client = clientSupplier() ?: return
        val doc = documents.get(uri) ?: return
        val diagnostics = DiagnosticsProvider.provide(doc)
        client.publishDiagnostics(PublishDiagnosticsParams(uri, diagnostics))
    }
}
