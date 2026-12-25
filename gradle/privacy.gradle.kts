/**
 * Quid must never report to anyone, or be able to. These checks stop the build if a library appears that
 * isn't part of Android's or Kotlin's own open-source toolkits, or if the finished app asks Android for any
 * permission that isn't listed here. Without the internet permission, Android itself keeps the app offline.
 *
 * The speech library comes as a file, so it's checked in another way: its code mustn't use any of the system's
 * functions for opening a connection.
 */
val checkLibraries = tasks.register("checkLibraries") {
    val libraries = configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.artifacts.resolvedArtifacts }
        .map { all -> all.map { it.id.componentIdentifier.displayName }.toSortedSet().toList() }
    inputs.property("libraries", libraries)
    doLast {
        val allowed = listOf(
            "project :core", "androidx.", "org.jetbrains.", "org.jetbrains:annotations:", "org.jspecify:",
            "com.google.guava:listenablefuture:",
            // The speech library, which checkSpeech looks inside.
            "sherpa-onnx.aar",
        )
        val others = libraries.get().filter { lib -> allowed.none(lib::startsWith) }
        check(others.isEmpty()) { "Not allowed in Quid: $others" }
    }
}

val checkSpeech = tasks.register("checkSpeech") {
    val library = layout.projectDirectory.file("libs/sherpa-onnx.aar")
    inputs.file(library)
    doLast {
        val network = listOf("socket", "connect", "getaddrinfo", "gethostbyname", "sendto", "recvfrom", "curl_easy_init", "SSL_connect").map { "\u0000$it\u0000" }
        java.util.zip.ZipFile(library.asFile).use { zip ->
            val code = zip.entries().asSequence().filter { it.name.endsWith(".so") }.toList()
            check(code.isNotEmpty())
            for (entry in code) {
                val text = zip.getInputStream(entry).readBytes().toString(Charsets.ISO_8859_1)
                val found = network.filter { it in text }.map { it.trim('\u0000') }
                check(found.isEmpty()) { "${entry.name} could go online: it uses $found" }
            }
        }
    }
}

val checkPermissions = tasks.register("checkPermissions") {
    val manifest = layout.buildDirectory.file("intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")
    dependsOn("processReleaseMainManifest")
    inputs.file(manifest)
    doLast {
        val allowed = setOf(
            "android.permission.BLUETOOTH_ADVERTISE", "android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN",
            "android.permission.VIBRATE",
            // For answering out loud. What it hears is never kept, and there's nowhere for it to go.
            "android.permission.RECORD_AUDIO",
            // For updating itself from another player's phone. Android asks first, and only takes one signed with the same key.
            "android.permission.REQUEST_INSTALL_PACKAGES",
            // Android's own toolkit declares this one for the app's private use. It gives access to nothing.
            "app.quid.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        val asked = Regex("""<uses-permission[^>]*?android:name="([^"]+)"""").findAll(manifest.get().asFile.readText())
            .map { it.groupValues[1] }.toSet()
        check((asked - allowed).isEmpty()) { "Quid would ask for ${asked - allowed}" }
    }
}

tasks.named("preBuild") { dependsOn(checkLibraries, checkSpeech) }
tasks.configureEach { if (name == "assembleRelease" || name == "testDebugUnitTest") dependsOn(checkPermissions) }
