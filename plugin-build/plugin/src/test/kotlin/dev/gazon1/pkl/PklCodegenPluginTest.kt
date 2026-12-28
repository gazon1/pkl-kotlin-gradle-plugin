package dev.gazon1.pkl

import org.gradle.testkit.runner.TaskOutcome.FROM_CACHE
import org.gradle.testkit.runner.TaskOutcome.SUCCESS
import org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PklCodegenPluginTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `official generated Kotlin exposes the strict explicit API visibility limitation`() {
        TestProject.compilerReady
        val project = TestProject(dir, strictExplicitApi = true)
        project.write(
            "src/jvmMain/kotlin/ExplicitApiConsumer.kt",
            """
            package fixture

            import example.config.AppConfig
            import example.config.AppConfigValues
            import example.config.Details

            public fun consumeGeneratedApi(): AppConfig = AppConfigValues.config

            public fun consumeNestedGeneratedApi(): String =
                consumeGeneratedApi().details.label

            public fun constructGeneratedApi(): Details = Details(label = "explicit")
            """.trimIndent(),
        )

        val result = project.runner("compileKotlinJvm").buildAndFail()
        assertEquals(SUCCESS, result.task(":generateAppConfig")?.outcome)
        assertContains(result.output, "NO_EXPLICIT_VISIBILITY_IN_API_MODE")
        assertTrue(project.types.isFile)
        assertTrue(project.values.isFile)
        val generatedKotlin =
            project.output
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .toList()
        assertTrue(generatedKotlin.isNotEmpty(), "The official Pkl generator must produce Kotlin sources")
        assertTrue(generatedKotlin.any { it.name == "AppConfig.kt" })
        assertTrue(generatedKotlin.any { it.name == "Details.kt" })
        assertTrue(generatedKotlin.any { it.name == "AppConfigValues.kt" })
    }

    @Test
    fun `generate is the single entry point for publishing the complete bundle`() {
        val project = TestProject(dir)
        val result = project.build("generateAppConfig")
        assertEquals(SUCCESS, result.task(":generateAppConfig")?.outcome)
        assertEquals(SUCCESS, result.task(":buildAppConfigPklBundle")?.outcome)
        assertEquals(4, project.files().size)
        assertTrue(project.types.isFile)
        assertTrue(project.values.isFile)
        assertTrue(project.json.isFile)
        assertContains(project.values.readText(), "const val ID: String")
        assertContains(project.values.readText(), "DETAILS_LABEL")
        assertContains(project.values.readText(), "public val config: AppConfig")
        assertFalse(project.output.resolve("types/resources").exists())
        assertEquals(UP_TO_DATE, project.build("generateAppConfig").task(":generateAppConfig")?.outcome)
        val tasks = project.build("tasks", "--all").output
        assertContains(tasks, "generateAppConfig")
        assertFalse("evaluateAppConfig" in tasks)
        assertFalse("generateAppConfigValues" in tasks)
    }

    @Test
    fun `an empty container is valid with or without Kotlin and registers no Pkl tasks`() {
        for (kmp in listOf(false, true)) {
            val project = TestProject(dir.resolve(kmp.toString()), kmp = kmp, specs = false)
            val result = project.build("tasks", "--all")
            assertFalse("guardPklOutputs" in result.output)
            assertFalse("PklBundle" in result.output)
            assertFalse("generateAppConfig" in result.output)
        }
    }

    @Test
    fun `requesting a configured generation without KMP fails with the required plugin id`() {
        val project = TestProject(dir, kmp = false)
        val result = project.runner("generateAppConfig").buildAndFail()
        assertContains(result.output, "requires the org.jetbrains.kotlin.multiplatform plugin")
        assertContains(result.output, "Pkl generation for [AppConfig]")
        assertFalse(result.tasks.any { it.path == ":buildAppConfigPklBundle" })
        assertFalse(project.output.exists())
    }

    @Test
    fun `invalid source sets fail before generation and preserve the previous publication`() {
        val project = TestProject(dir)
        project.build("generateAppConfig")
        val published = project.files()

        for ((selection, diagnostic) in listOf("emptySet()" to "[]", """setOf("missingMain")""" to "[missingMain]")) {
            project.append("""pklCodegens.named("AppConfig") { sourceSets.set($selection) }""")
            val result = project.runner("generateAppConfig", "--configuration-cache").buildAndFail()
            assertContains(result.output, "Pkl configuration 'AppConfig'")
            assertContains(result.output, "Selected: $diagnostic")
            assertContains(result.output, "Available: [commonMain")
            assertFalse(result.tasks.any { it.path == ":buildAppConfigPklBundle" })
            assertEquals(published, project.files())
        }
    }

    @Test
    fun `the guard recognizes source sets added after it is realized`() {
        TestProject.compilerReady
        val project = TestProject(dir, kmpFirst = true, jvmTarget = false)
        project.append(
            """
            pklCodegens.named("AppConfig") { sourceSets.set(setOf("jvmMain")) }
            tasks.getByName("guardPklOutputs")
            kotlin { jvm() }
            """,
        )
        project.write("src/jvmMain/kotlin/Settings.kt", "fun settings() = example.config.AppConfigValues.config")

        val result = project.build("compileKotlinJvm", "--configuration-cache")
        assertEquals(SUCCESS, result.task(":generateAppConfig")?.outcome)
        assertEquals(SUCCESS, result.task(":compileKotlinJvm")?.outcome)

        val repeat = project.build("compileKotlinJvm", "--configuration-cache")
        assertContains(repeat.output, "Configuration cache entry reused.")
        assertEquals(UP_TO_DATE, repeat.task(":generateAppConfig")?.outcome)
    }

    @Test
    fun `a custom root module and class compile and run under a different configuration name`() {
        TestProject.compilerReady
        val project = TestProject(dir)
        project.append(
            """
            pklCodegens.named("AppConfig") {
                modules.set(layout.projectDirectory.dir("config/app"))
                rootModule.set("application.pkl")
                rootClass.set("ApplicationSettings")
            }
            """,
        )
        project.write(
            "config/app/application.pkl",
            """
            module example.config.ApplicationSettings
            label: String = "custom-root"
            """.trimIndent(),
        )
        project.write(
            "src/commonMain/kotlin/Settings.kt",
            """
            import example.config.ApplicationSettings
            import example.config.ApplicationSettingsValues

            fun settings(): ApplicationSettings = ApplicationSettingsValues.config
            """.trimIndent(),
        )
        project.runtimeProbe(
            """
            fun main() {
                check(settings().label == "custom-root")
                println("custom-root-ok")
            }
            """,
        )

        val result = project.build("runGenerated")
        assertEquals(SUCCESS, result.task(":generateAppConfig")?.outcome)
        assertContains(result.output, "custom-root-ok")
        assertEquals(
            setOf(
                "application.json",
                "types/kotlin/example/config/ApplicationSettings.kt",
                "values/example/config/ApplicationSettingsValues.kt",
            ),
            project.files().keys,
        )
        assertContains(project.output.resolve("application.json").readText(), "\"custom-root\"")
    }

    @Test
    fun `commonMain compiles for both plugin orders and cannot resolve Pkl at runtime`() {
        TestProject.compilerReady
        for (kmpFirst in listOf(false, true)) {
            val project = TestProject(dir.resolve(kmpFirst.toString()), kmpFirst = kmpFirst)
            project.runtimeProbe(
                """
                import example.config.AppConfigValues

                fun main() {
                    check(AppConfigValues.config.id == "test-identifier")
                    check(runCatching { Class.forName("org.pkl.cli.Main") }.isFailure)
                    println("runtime-ok")
                }
                """,
            )
            project.append(
                """
                val mainSources = kotlin.sourceSets.getByName("commonMain").kotlin
                tasks.register("probePklRoots") {
                    doLast {
                        val dirs = mainSources.srcDirs.map { it.invariantSeparatorsPath }
                        check(dirs.any { it.endsWith("/generated/pkl/appConfig/types/kotlin") })
                        check(dirs.any { it.endsWith("/generated/pkl/appConfig/values") })
                        val inputs = tasks.named("buildAppConfigPklBundle").get().inputs.properties
                        check("javaExecutable" !in inputs)
                        val identity = inputs.getValue("javaToolchain") as String
                        check(identity.matches(Regex("[^:/]+:21:[^/]+")))
                    }
                }
                """,
            )
            val result = project.build("runGenerated", "probePklRoots")
            assertContains(result.output, "runtime-ok")
            assertEquals(SUCCESS, result.task(":compileKotlinJvm")?.outcome)
            assertEquals(SUCCESS, result.task(":generateAppConfig")?.outcome)
        }
    }

    @Test
    fun `two specifications select only the compilations consuming their source sets`() {
        TestProject.compilerReady
        val project = TestProject(dir)
        project.append(
            """
            pklCodegens.register("BuildMetadata") {
                modules.set(layout.projectDirectory.dir("metadata"))
                sourceSets.add("jvmTest")
            }
            """,
        )
        project.write(
            "metadata/BuildMetadata.pkl",
            """
            module example.metadata.BuildMetadata
            label: String = "desktop"
            """.trimIndent(),
        )
        project.write(
            "src/commonMain/kotlin/Common.kt",
            "fun common() = example.config.AppConfigValues.ID",
        )
        project.write(
            "src/jvmTest/kotlin/TestMetadata.kt",
            "fun desktop() = common() + example.metadata.BuildMetadataValues.LABEL",
        )
        val jvm = project.build("compileKotlinJvm")
        assertEquals(SUCCESS, jvm.task(":generateAppConfig")?.outcome)
        assertFalse(jvm.tasks.any { "BuildMetadata" in it.path })
        val desktop = project.build("compileTestKotlinJvm")
        assertEquals(SUCCESS, desktop.task(":generateBuildMetadata")?.outcome)
        assertNotNull(desktop.task(":generateAppConfig"))
        assertTrue(dir.resolve("build/generated/pkl/buildMetadata/BuildMetadata.json").isFile)
    }

    @Test
    fun `overlapping generation roots fail before either generator runs`() {
        val project = TestProject(dir)
        project.append(
            """
            pklCodegens.register("Other") {
                modules.set(layout.projectDirectory.dir("config"))
                sourceSets.add("commonMain")
                outputDir.set(layout.buildDirectory.dir("generated/pkl/appConfig/other"))
            }
            """,
        )
        val result = project.runner("generateAppConfig").buildAndFail()
        assertContains(result.output, "Pkl output collision")
        assertFalse(project.output.exists())
        assertFalse(project.bundle.exists())
    }

    @Test
    fun `cache restore after relocation republishes identical output and removes stale files`() {
        val cache = dir.resolve("cache")
        val original = TestProject(dir.resolve("first"), cache)
        original.build("generateAppConfig", "--build-cache")
        val expected = original.files()
        val relocated = TestProject(dir.resolve("second"), cache)
        relocated.output
            .resolve("values/Obsolete.kt")
            .apply { parentFile.mkdirs() }
            .writeText("// stale")
        val result = relocated.build("generateAppConfig", "--build-cache")
        assertEquals(FROM_CACHE, result.task(":buildAppConfigPklBundle")?.outcome)
        assertEquals(expected, relocated.files())
        relocated.bundle.deleteRecursively()
        relocated.output.deleteRecursively()
        relocated.build("generateAppConfig", "--no-build-cache")
        assertEquals(expected, relocated.files())
    }

    @Test
    fun `configuration cache reuses configuration while tracking only effective environment values`() {
        val project = TestProject(dir)
        val tasks = arrayOf("generateAppConfig", "--configuration-cache")
        project.write("sandbox.properties", "fixture.id= first-value  \nunrelated=old\n")
        project.build(*tasks, env = mapOf("FIXTURE_ID" to ""))
        assertContains(project.json.readText(), "first-value")

        project.write("sandbox.properties", "fixture.id= first-value  \nunrelated=new\n")
        val unchanged = project.build(*tasks, env = mapOf("FIXTURE_ID" to "", "UNAPPROVED_TEST_VALUE" to "unused"))
        assertContains(unchanged.output, "Configuration cache entry reused")
        assertEquals(UP_TO_DATE, unchanged.task(":buildAppConfigPklBundle")?.outcome)

        project.write("sandbox.properties", "fixture.id= second-value\n")
        val fallbackChanged = project.build(*tasks, env = mapOf("FIXTURE_ID" to ""))
        assertEquals(SUCCESS, fallbackChanged.task(":buildAppConfigPklBundle")?.outcome)
        assertContains(project.json.readText(), "second-value")

        val hostWins = project.build(*tasks, env = mapOf("FIXTURE_ID" to "host-value"))
        assertContains(hostWins.output, "Configuration cache entry reused")
        assertEquals(SUCCESS, hostWins.task(":buildAppConfigPklBundle")?.outcome)
        assertContains(project.json.readText(), "host-value")

        project.write("sandbox.properties", "fixture.id= ignored-value\n")
        assertEquals(UP_TO_DATE, project.build(*tasks, env = mapOf("FIXTURE_ID" to "host-value")).task(":buildAppConfigPklBundle")?.outcome)
        dir.resolve("sandbox.properties").delete()
        project.build(*tasks, env = mapOf("FIXTURE_ID" to ""))
        assertContains(project.json.readText(), """"id": """"")
    }

    @Test
    fun `tool classpath and approved declarations change the bundle input`() {
        val project = TestProject(dir)
        project.build("generateAppConfig")
        project.write("tools/input.marker", "changed tool classpath")
        assertEquals(SUCCESS, project.build("generateAppConfig").task(":buildAppConfigPklBundle")?.outcome)
        project.append(
            """
            pklCodegens.named("AppConfig") {
                environment.put("ANOTHER_PUBLIC_ID", PklEnvironmentVariable())
            }
            """,
        )
        assertEquals(SUCCESS, project.build("generateAppConfig").task(":buildAppConfigPklBundle")?.outcome)
    }

    @Test
    fun `failed evaluation and value rendering preserve the last complete generation`() {
        val project = TestProject(dir)
        project.build("generateAppConfig")
        val before = project.files()
        val module = dir.resolve("config/AppConfig.pkl").readText()
        project.write("config/AppConfig.pkl", "$module\nthis is not pkl\n")
        assertContains(project.runner("generateAppConfig").buildAndFail().output, "AppConfig.pkl")
        assertEquals(before, project.files())
        project.write("config/AppConfig.pkl", module.replace("AppConfig", "Renamed"))
        project.runner("generateAppConfig").buildAndFail()
        assertEquals(before, project.files())
    }

    @Test
    fun `approved secrets and malformed values fail without showing input values`() {
        val project = TestProject(dir)
        val secret = "sk-0123456789abcdef01234567"
        val result = project.runner("generateAppConfig", env = mapOf("FIXTURE_ID" to secret)).buildAndFail()
        assertContains(result.output, "FIXTURE_ID")
        assertFalse(secret in result.output)
        assertFalse(project.output.exists())

        val other = TestProject(dir.resolve("malformed"))
        other.write(
            "config/AppConfig.pkl",
            """
            module example.config.AppConfig
            id: String(length > 30) = read("env:FIXTURE_ID")
            """.trimIndent(),
        )
        val rejected = other.runner("generateAppConfig", env = mapOf("FIXTURE_ID" to "private-diagnostic-marker")).buildAndFail()
        assertContains(rejected.output, "Pkl evaluation failed")
        assertFalse("private-diagnostic-marker" in rejected.output)
    }

    @Test
    fun `consumer owned fixture suite verifies resource restrictions with real tools`() {
        val project = TestProject(dir)
        assertFalse("checkAppConfigPolicy" in project.build("tasks", "--all").output)
        project.fixtures()
        val result = project.build("checkAppConfigPolicy", "--configuration-cache")
        assertEquals(SUCCESS, result.task(":checkAppConfigPolicy")?.outcome)
        assertFalse(project.output.exists())
        val generation = project.build("generateAppConfig", "--configuration-cache")
        assertEquals(SUCCESS, generation.task(":generateAppConfig")?.outcome)
        assertFalse(generation.tasks.any { it.path == ":checkAppConfigPolicy" })
    }

    @Test
    fun `generated strings execute with all control characters and Unicode edges intact`() {
        TestProject.compilerReady
        val project = TestProject(dir)
        val points =
            (0..31).toList() + (127..159).toList() +
                listOf(34, 36, 92, 0xE9, 0x301, 0x2028, 0x2029, 0xFEFF, 0xFFFE, 0xFFFF, 0x10000, 0x1F600, 0x10FFFF, 0xD800, 32, 0xDFFF)
        val pkl = points.joinToString("") { """\u{${it.toString(16)}}""" }
        val codeUnits = points.flatMap { Character.toChars(it).map(Char::code) }.joinToString()
        project.write(
            "config/AppConfig.pkl",
            """
            module example.config.AppConfig
            text: String = "$pkl"
            large: String = "\u{1F600}".repeat(22000)
            """.trimIndent(),
        )
        project.runtimeProbe(
            """
            import example.config.AppConfigValues

            fun main() {
                val expected = listOf($codeUnits)
                check(AppConfigValues.TEXT.map(Char::code) == expected)
                check(AppConfigValues.config.text.map(Char::code) == expected)
                check(AppConfigValues.LARGE == String(Character.toChars(0x1f600)).repeat(22000))
                println("round-trip-ok")
            }
            """,
        )
        assertContains(project.build("runGenerated", "--configuration-cache").output, "round-trip-ok")
    }
}
