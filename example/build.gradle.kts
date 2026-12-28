import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.kotlin)
    id("dev.gazon1.pkl-kmp")
}

kotlin {
    jvm()
}

pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config"))
        sourceSets.add("commonMain")
    }
}

val checkPklToolsIsolation =
    tasks.register("checkPklToolsIsolation") {
        val modules =
            configurations.named("jvmRuntimeClasspath").get().incoming.artifacts.resolvedArtifacts.map { artifacts ->
                artifacts
                    .mapNotNull { (it.id.componentIdentifier as? ModuleComponentIdentifier)?.group }
                    .toSortedSet()
            }
        inputs.property("runtimeGroups", modules)
        doLast {
            check("org.pkl-lang" !in modules.get())
        }
    }

tasks.named("check") {
    dependsOn("compileKotlinJvm", checkPklToolsIsolation)
}
