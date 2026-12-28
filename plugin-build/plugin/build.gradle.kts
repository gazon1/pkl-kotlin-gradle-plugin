import org.gradle.api.tasks.bundling.AbstractArchiveTask

plugins {
    alias(libs.plugins.kotlin)
    alias(libs.plugins.serialization)
    `java-gradle-plugin`
    `maven-publish`
}

group = "com.github.gazon1"
version = providers.gradleProperty("releaseVersion").getOrElse("0.0.0-SNAPSHOT")

kotlin {
    jvmToolchain(21)
}

dependencies {
    compileOnly(libs.kotlin.gradle.plugin)
    implementation(libs.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.pkl.tools)
    testRuntimeOnly(libs.junit.launcher)
}

val testKotlinPlugin =
    configurations.create("testKotlinPlugin") {
        isCanBeConsumed = false
    }

dependencies {
    add(testKotlinPlugin.name, libs.kotlin.gradle.plugin)
}

val repositoryUrl = "https://github.com/gazon1/pkl-kotlin-gradle-plugin"

gradlePlugin {
    plugins {
        create("pklCodegen") {
            id = "dev.gazon1.pkl-kmp"
            implementationClass = "dev.gazon1.pkl.PklCodegenPlugin"
            displayName = "Pkl Kotlin Multiplatform"
            description = "Generates Kotlin from Pkl modules for Kotlin Multiplatform source sets."
        }
    }
}

publishing.publications.withType<MavenPublication>().configureEach {
    if (name == "pluginMaven") artifactId = "pkl-kotlin-gradle-plugin"
    pom {
        name.set("Pkl Kotlin Multiplatform Gradle plugin")
        description.set("Generates Kotlin from Pkl modules for Kotlin Multiplatform source sets.")
        url.set(repositoryUrl)
        licenses {
            license {
                name.set("Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
            }
        }
        scm {
            url.set(repositoryUrl)
            connection.set("scm:git:$repositoryUrl.git")
        }
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.pluginUnderTestMetadata {
    pluginClasspath.from(testKotlinPlugin)
}

tasks.test {
    useJUnitPlatform()
    systemProperty(
        "pkl.testkit.dir",
        layout.buildDirectory
            .dir("testkit")
            .get()
            .asFile.absolutePath,
    )
}

tasks.processResources {
    val pklVersion = libs.versions.pkl.get()
    inputs.property("pklVersion", pklVersion)
    filesMatching("dev/gazon1/pkl/pkl-tools.txt") {
        expand("pklVersion" to pklVersion)
    }
}

tasks.jar {
    from(rootProject.layout.projectDirectory.files("../LICENSE", "../NOTICE")) {
        into("META-INF")
    }
    from(rootProject.layout.projectDirectory.dir("licenses")) {
        into("META-INF")
    }
}
