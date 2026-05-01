plugins {
    kotlin("jvm") version "2.3.10"
    application
    // Shadow builds a fat jar so LSP4IJ can launch the server with a single
    // `java -jar` command — no classpath wrangling on the client side.
    id("com.gradleup.shadow") version "9.2.2"
}

group = "com.giopato.logolsp"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    // LSP4J implements the LSP wire protocol over JSON-RPC. Picking it over
    // hand-rolling the protocol is what the JetBrains-recommended LSP4IJ docs
    // assume on the server side too, so the integration path is well-trodden.
    implementation("org.eclipse.lsp4j:org.eclipse.lsp4j:0.24.0")

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.giopato.logolsp.MainKt")
}

tasks.test {
    useJUnitPlatform()
}
