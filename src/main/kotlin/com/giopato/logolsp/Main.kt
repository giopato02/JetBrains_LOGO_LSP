package com.giopato.logolsp

import com.giopato.logolsp.server.LogoLanguageServer
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import java.util.logging.Level
import java.util.logging.Logger

// LSP servers communicate with the client over System.in / System.out by
// convention; LSP4IJ launches us as a child process and pipes JSON-RPC over
// those streams. Anything we ever print to stdout outside the LSP4J launcher
// would corrupt the protocol — so all logging must go to stderr.
fun main() {
    val log = Logger.getLogger("logolsp")
    log.info("LOGO LSP server starting")

    val server = LogoLanguageServer()
    val launcher = LSPLauncher.createServerLauncher(server, System.`in`, System.out)
    val client: LanguageClient = launcher.remoteProxy
    server.connect(client)

    try {
        // Blocks until the client closes the input stream (clean shutdown via
        // exit notification, or pipe break on crash). Either way, we exit when
        // this future completes.
        launcher.startListening().get()
    } catch (t: Throwable) {
        log.log(Level.SEVERE, "Server loop terminated abnormally", t)
    }
}
