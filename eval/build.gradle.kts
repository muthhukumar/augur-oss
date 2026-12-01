import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Replay harness, FlagController and metrics: pure Kotlin, so the phone's weekly job and the JVM
// CLI run the same code. `./gradlew :eval:run --args="--db augur.db --holdout 7d"`.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

application { mainClass = "com.muthukumar.augur.eval.MainKt" }

// The SQLite JDBC driver is only for the CLI. It stays off the runtime classpath that :app consumes.
val cli: Configuration by configurations.creating

dependencies {
    api(project(":engine"))
    cli(libs.sqlite.jdbc)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.sqlite.jdbc)
}

tasks.named<JavaExec>("run") {
    classpath += cli
    workingDir = rootDir // so --db paths are relative to where ./gradlew runs
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); showStandardStreams = true }
}
