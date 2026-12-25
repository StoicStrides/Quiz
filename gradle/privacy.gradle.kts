/**
 * Quid must never report to anyone, or be able to. These checks stop the build if a library appears that
 * isn't part of Android's or Kotlin's own open-source toolkits, or if the finished app asks Android for any
 * permission that isn't listed here. Without the internet permission, Android itself keeps the app offline.
 */
val checkLibraries = tasks.register("checkLibraries") {
    val libraries = configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.artifacts.resolvedArtifacts }
        .map { all -> all.map { it.id.componentIdentifier.displayName }.toSortedSet().toList() }
    inputs.property("libraries", libraries)
    doLast {
        val allowed = listOf(
            "project :core", "androidx.", "org.jetbrains.", "org.jetbrains:annotations:", "org.jspecify:",
            "com.google.guava:listenablefuture:",
        )
        val others = libraries.get().filter { lib -> allowed.none(lib::startsWith) }
        check(others.isEmpty()) { "Not allowed in Quid: $others" }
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
            // Android's own toolkit declares this one for the app's private use. It gives access to nothing.
            "app.quid.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        val asked = Regex("""<uses-permission[^>]*?android:name="([^"]+)"""").findAll(manifest.get().asFile.readText())
            .map { it.groupValues[1] }.toSet()
        check((asked - allowed).isEmpty()) { "Quid would ask for ${asked - allowed}" }
    }
}

tasks.named("preBuild") { dependsOn(checkLibraries) }
tasks.configureEach { if (name == "assembleRelease" || name == "testDebugUnitTest") dependsOn(checkPermissions) }
