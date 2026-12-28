package dev.gazon1.pkl

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File

internal class TestProject(
    val dir: File,
    cache: File? = null,
    private val kmpFirst: Boolean = false,
    private val kmp: Boolean = true,
    private val specs: Boolean = true,
    jvmTarget: Boolean = true,
    strictExplicitApi: Boolean = false,
) {
    val output = dir.resolve("build/generated/pkl/appConfig")
    val bundle = dir.resolve("build/pkl-bundles/AppConfig")
    val json = output.resolve("AppConfig.json")
    val types = output.resolve("types/kotlin/example/config/AppConfig.kt")
    val values = output.resolve("values/example/config/AppConfigValues.kt")

    init {
        write("settings.gradle.kts", """rootProject.name = "pkl-test"""" + "\n")
        if (cache != null) {
            dir.resolve("settings.gradle.kts").appendText(
                """buildCache { local { directory = file("${cache.invariantSeparatorsPath}") } }""" + "\n",
            )
        }
        val ids = mutableListOf("dev.gazon1.pkl-kmp")
        if (kmp) ids.add(if (kmpFirst) 0 else 1, "org.jetbrains.kotlin.multiplatform")
        write(
            "build.gradle.kts",
            """
            import dev.gazon1.pkl.PklEnvironmentVariable

            plugins {
                ${ids.joinToString("\n    ") { "id(\"$it\")" }}
            }

            repositories { mavenCentral() }
            ${if (kmp && jvmTarget) "kotlin { jvm(); ${if (strictExplicitApi) "explicitApi()" else ""} }" else ""}
            """.trimIndent() + "\n",
        )
        if (specs) {
            append(
                """
                dependencies {
                    add("pklTools", files("${toolsJar().invariantSeparatorsPath}"))
                    add("pklTools", fileTree("tools"))
                }

                pklCodegens {
                    register("AppConfig") {
                        modules.set(layout.projectDirectory.dir("config"))
                        sourceSets.add("commonMain")
                        environment.put("FIXTURE_ID", PklEnvironmentVariable(propertyKey = "fixture.id"))
                        propertiesFile.set(layout.projectDirectory.file("sandbox.properties"))
                    }
                }
                """,
            )
            write(
                "config/AppConfig.pkl",
                """
                module example.config.AppConfig
                import "parts/Details.pkl"

                id: String = read("env:FIXTURE_ID")
                details: Details = new Details {}
                """.trimIndent(),
            )
            write(
                "config/parts/Details.pkl",
                """
                module example.config.Details

                label: String = "example-value"
                """.trimIndent(),
            )
        }
    }

    fun write(
        path: String,
        content: String,
    ) {
        dir.resolve(path).apply { parentFile.mkdirs() }.writeText(content)
    }

    fun append(script: String) {
        dir.resolve("build.gradle.kts").appendText("\n${script.trimIndent()}\n")
    }

    fun fixtures() {
        val source = File(requireNotNull(javaClass.getResource("/fixtures")).toURI())
        source.copyRecursively(dir.resolve("fixtures"), overwrite = true)
        append(
            """
            pklCodegens.named("AppConfig") {
                fixtures { directory.set(layout.projectDirectory.dir("fixtures")) }
            }
            """,
        )
    }

    fun runtimeProbe(main: String) {
        write("src/jvmMain/kotlin/Main.kt", main.trimIndent())
        append(
            """
            tasks.register<JavaExec>("runGenerated") {
                val compile = tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>("compileKotlinJvm")
                classpath(compile.flatMap { it.destinationDirectory }, configurations.named("jvmRuntimeClasspath"))
                mainClass.set("MainKt")
            }
            """,
        )
    }

    fun runner(
        vararg tasks: String,
        env: Map<String, String> = emptyMap(),
        offline: Boolean = true,
    ): GradleRunner {
        val arguments =
            tasks.toList() +
                listOf("--stacktrace", "--max-workers=2", "-Pkotlin.compiler.execution.strategy=in-process") +
                if (offline) listOf("--offline") else emptyList()
        return GradleRunner
            .create()
            .withProjectDir(dir)
            .withTestKitDir(testKitDirectory)
            .withPluginClasspath()
            .withEnvironment(System.getenv() + ("FIXTURE_ID" to "test-identifier") + env)
            .withArguments(arguments)
    }

    fun build(
        vararg tasks: String,
        env: Map<String, String> = emptyMap(),
    ): BuildResult = runner(*tasks, env = env).build()

    fun files(): Map<String, List<Byte>> =
        output.walkTopDown().filter(File::isFile).associate { it.relativeTo(output).invariantSeparatorsPath to it.readBytes().toList() }

    companion object {
        private val testKitDirectory = File(System.getProperty("pkl.testkit.dir")).apply { mkdirs() }

        private fun toolsJar(): File =
            System
                .getProperty("java.class.path")
                .split(File.pathSeparator)
                .map(::File)
                .first { it.isFile && it.name.startsWith("pkl-tools-") }

        val compilerReady: TestProject by lazy {
            TestProject(testKitDirectory.resolve("dependency-setup"), specs = false).apply {
                write("src/commonMain/kotlin/Fixture.kt", "fun fixture() = \"example\"")
                runner("compileKotlinJvm", offline = false).build()
            }
        }
    }
}
