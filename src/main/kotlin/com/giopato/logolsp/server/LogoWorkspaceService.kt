package com.giopato.logolsp.server

import org.eclipse.lsp4j.DidChangeConfigurationParams
import org.eclipse.lsp4j.DidChangeWatchedFilesParams
import org.eclipse.lsp4j.services.WorkspaceService

// Workspace-level operations are not used in the walking skeleton. Kept as a
// thin stub so LSP4J wiring is complete and any future workspace/* support
// (rename across files, watched-file invalidation) has an obvious home.
class LogoWorkspaceService : WorkspaceService {
    override fun didChangeConfiguration(params: DidChangeConfigurationParams) {}
    override fun didChangeWatchedFiles(params: DidChangeWatchedFilesParams) {}
}
