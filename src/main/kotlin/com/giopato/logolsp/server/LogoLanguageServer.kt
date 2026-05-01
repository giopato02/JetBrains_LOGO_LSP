package com.giopato.logolsp.server

import com.giopato.logolsp.features.SemanticTokensProvider
import com.giopato.logolsp.workspace.DocumentManager
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.SemanticTokensWithRegistrationOptions
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageClientAware
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import java.util.concurrent.CompletableFuture
import kotlin.system.exitProcess

// Top-level server. Capabilities are advertised here and grow as features
// land — keeping the wiring centralized makes it obvious what we currently
// support and what the client should expect.
class LogoLanguageServer : LanguageServer, LanguageClientAware {

    // LSP4J calls into the server from a thread pool, so any field a request
    // handler reads needs to be safely published. `client` is written once
    // from the launcher thread (via connect) and then read by didOpen /
    // didChange handlers which push diagnostics — @Volatile is sufficient.
    @Volatile private var client: LanguageClient? = null
    private val documents = DocumentManager()
    private val textDocumentService = LogoTextDocumentService(documents) { client }
    private val workspaceService = LogoWorkspaceService()

    @Volatile private var shutdownRequested = false

    override fun connect(client: LanguageClient) {
        this.client = client
    }

    override fun initialize(params: InitializeParams): CompletableFuture<InitializeResult> {
        val capabilities = ServerCapabilities().apply {
            // Full sync — every change ships the entire document text.
            // Cheaper and simpler than incremental, and our parser is fast
            // enough that re-parsing whole files is a non-issue. Switching
            // to Incremental is a localized change in the doc service if we
            // ever need it.
            setTextDocumentSync(TextDocumentSyncKind.Full)
            definitionProvider = Either.forLeft(true)
            semanticTokensProvider = SemanticTokensWithRegistrationOptions().apply {
                legend = SemanticTokensProvider.legend
                // Full-document only — incremental ("delta") would let us
                // ship only what changed between requests, but at the file
                // sizes LOGO sources hit, full responses are negligible.
                full = Either.forLeft(true)
                range = Either.forLeft(false)
            }
        }
        return CompletableFuture.completedFuture(InitializeResult(capabilities))
    }

    override fun shutdown(): CompletableFuture<Any> {
        shutdownRequested = true
        // The LSP spec says shutdown's result is `null`, but returning null
        // from a Kotlin override of `CompletableFuture<Any>` (non-nullable)
        // can hit a runtime null-check, causing the response to never reach
        // the client and LSP4IJ to time out. A non-null Object serializes as
        // `{}` over JSON-RPC and clients accept it for shutdown.
        return CompletableFuture.completedFuture(Any())
    }

    override fun exit() {
        exitProcess(if (shutdownRequested) 0 else 1)
    }

    override fun getTextDocumentService(): TextDocumentService = textDocumentService
    override fun getWorkspaceService(): WorkspaceService = workspaceService
}

private typealias Either<L, R> = org.eclipse.lsp4j.jsonrpc.messages.Either<L, R>
