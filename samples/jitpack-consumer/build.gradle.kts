plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.5.0"
    id("dev.gazon1.pkl-kmp")
}

kotlin {
    jvm()
}

pklCodegens {
    register("Greeting") {
        modules.set(layout.projectDirectory.dir("config"))
        sourceSets.add("commonMain")
    }
}
