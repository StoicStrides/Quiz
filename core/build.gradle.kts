// The rules and the questions. No Android in here, so it can be tested in seconds.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    inputs.dir("../app/src/main/assets")
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}

// Where the recordings for EchoTest are, if there are any.
tasks.test {
    for (name in listOf("quid.echo", "quid.apks")) providers.gradleProperty(name).orNull?.let { jvmArgs("-D$name=$it"); testLogging.showStandardStreams = true; outputs.upToDateWhen { false } }
}
