import dev.gazon1.pkl.PklEnvironmentVariable
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.4.1"
    id("dev.gazon1.pkl-kmp")
}

kotlin {
    explicitApi()
    jvm()
    android {
        namespace = "smoke.consumer"
        compileSdk = 36
        minSdk = 24
    }
}

pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config/app"))
        sourceSets.add("commonMain")
        environment.put("PKL_JITPACK_CONSUMER_ID", PklEnvironmentVariable(propertyKey = "app.id"))
        propertiesFile.set(layout.projectDirectory.file("config/dev.properties"))
    }
    register("DesktopConfig") {
        modules.set(layout.projectDirectory.dir("config/desktop"))
        sourceSets.add("jvmMain")
    }
}

val runGenerated = tasks.register<JavaExec>("runGenerated") {
    val compile = tasks.named<KotlinJvmCompile>("compileKotlinJvm")
    classpath(compile.flatMap { it.destinationDirectory }, configurations.named("jvmRuntimeClasspath"))
    mainClass.set("smoke.DesktopKt")
}

tasks.register("verifyConsumer") {
    dependsOn("compileAndroidMain", runGenerated)
    val expectedRoots = mapOf(
        "commonMain" to setOf("build/generated/pkl/appConfig/types/kotlin", "build/generated/pkl/appConfig/values"),
        "jvmMain" to setOf("build/generated/pkl/desktopConfig/types/kotlin", "build/generated/pkl/desktopConfig/values"),
        "androidMain" to emptySet(),
    )
    val generatedRoots = expectedRoots.keys.associateWith { name ->
        kotlin.sourceSets.getByName(name).kotlin.srcDirs.map { it.relativeTo(projectDir).invariantSeparatorsPath }
            .filter { it.startsWith("build/generated/pkl/") }
            .toSet()
    }
    val runtimeModules = listOf("androidRuntimeClasspath", "jvmRuntimeClasspath").associateWith { name ->
        configurations.named(name).get().incoming.artifacts.resolvedArtifacts.map { artifacts ->
            artifacts.mapNotNull { it.id.componentIdentifier as? ModuleComponentIdentifier }
                .map { "${it.group}:${it.module}" }
                .toSortedSet()
        }
    }
    inputs.property("generatedRoots", generatedRoots)
    runtimeModules.forEach { (name, modules) -> inputs.property(name, modules) }
    doLast {
        check(generatedRoots == expectedRoots) { "Unexpected generated Kotlin source roots: $generatedRoots" }
        runtimeModules.forEach { (name, modules) ->
            val pkl = modules.get().filter {
                it.startsWith("org.pkl-lang:") || it == "com.github.gazon1:pkl-kotlin-gradle-plugin"
            }
            check(pkl.isEmpty()) { "$name contains Pkl build tooling: $pkl" }
        }
    }
}
