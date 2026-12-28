package dev.gazon1.pkl

import org.gradle.testkit.runner.TaskOutcome.FROM_CACHE
import org.gradle.testkit.runner.TaskOutcome.SUCCESS
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PklConcurrencyTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `an overlapping Gradle invocation fails while the winning compilation consumes its bundle`() {
        TestProject.compilerReady
        val project = TestProject(dir.resolve("project"), dir.resolve("cache"))
        project.runtimeProbe(
            """
            import example.config.AppConfigValues

            fun main() = println("compiled=" + AppConfigValues.ID)
            """,
        )
        project.append(
            """
            val pause = providers.gradleProperty("pauseCompile").isPresent
            tasks.named("compileKotlinJvm") {
                val entered = layout.projectDirectory.file("entered").asFile
                val release = layout.projectDirectory.file("release").asFile
                outputs.upToDateWhen { false }
                outputs.cacheIf { false }
                doFirst {
                    if (pause) {
                        entered.writeText("compiler entered")
                        val deadline = System.nanoTime() + 120_000_000_000L
                        while (!release.isFile) {
                            check(System.nanoTime() < deadline) { "Timed out waiting at compilation barrier" }
                            Thread.sleep(25)
                        }
                    }
                }
            }
            """,
        )
        val entered = project.dir.resolve("entered")
        val release = project.dir.resolve("release")
        val pool = Executors.newSingleThreadExecutor()
        try {
            project.build("generateAppConfig", "--build-cache", env = mapOf("FIXTURE_ID" to "from-cache"))
            for ((marker, options, outcome) in listOf(
                Triple("fresh", "--build-cache", SUCCESS),
                Triple("from-cache", "--build-cache", FROM_CACHE),
                Triple("without-cache", "--no-build-cache", SUCCESS),
            )) {
                project.bundle.deleteRecursively()
                entered.delete()
                release.delete()
                val winner =
                    pool.submit<org.gradle.testkit.runner.BuildResult> {
                        project.build(
                            "runGenerated",
                            options,
                            "-PpauseCompile",
                            "--project-cache-dir",
                            project.dir.resolve("winner-cache").path,
                            env = mapOf("FIXTURE_ID" to marker),
                        )
                    }
                try {
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120)
                    while (!entered.isFile) {
                        if (winner.isDone) winner.get()
                        check(System.nanoTime() < deadline) { "Compilation did not reach the barrier" }
                        Thread.sleep(25)
                    }
                    val before = project.files()
                    for (contender in listOf(marker, "different-$marker")) {
                        val failure =
                            project
                                .runner(
                                    "runGenerated",
                                    options,
                                    "--project-cache-dir",
                                    project.dir.resolve("contender-cache").path,
                                    env = mapOf("FIXTURE_ID" to contender),
                                ).buildAndFail()
                        assertContains(failure.output, "Another Gradle invocation is using Pkl outputs")
                        assertFalse(failure.tasks.any { it.path == ":buildAppConfigPklBundle" })
                        assertEquals(before, project.files())
                    }
                } finally {
                    release.writeText("continue")
                }
                val result = winner.get(120, TimeUnit.SECONDS)
                assertEquals(outcome, result.task(":buildAppConfigPklBundle")?.outcome)
                assertContains(result.output, "compiled=$marker")
                assertContains(project.json.readText(), marker)
                assertContains(project.values.readText(), marker)
            }
            val retry = project.build("runGenerated", "--no-build-cache", env = mapOf("FIXTURE_ID" to "retry"))
            assertContains(retry.output, "compiled=retry")
        } finally {
            release.writeText("continue")
            pool.shutdownNow()
        }
    }

    @Test
    fun `interruption recovery preserves a whole bundle and ignores orphaned staging`() {
        val project = TestProject(dir)
        project.build("generateAppConfig")
        val original = project.files()
        val orphan = PklFiles.stagingOf(project.output)
        orphan.resolve("partial.kt").writeText("partial Kotlin")
        val backup = PklFiles.backupOf(project.output)
        Files.move(project.output.toPath(), backup.toPath(), ATOMIC_MOVE)
        // A failure after the old generation moved aside must still restore it before evaluation.
        project.write("config/AppConfig.pkl", "invalid pkl")
        project.runner("generateAppConfig").buildAndFail()
        assertEquals(original, project.files())
        assertFalse(backup.exists())
        assertTrue(orphan.resolve("partial.kt").isFile)

        // A crash after publication but before backup cleanup leaves the newer generation in place.
        project.output.copyRecursively(backup)
        backup.resolve("obsolete").writeText("old generation")
        project.runner("generateAppConfig").buildAndFail()
        assertEquals(original, project.files())
        assertFalse(backup.exists())
        assertTrue(orphan.resolve("partial.kt").isFile)
    }
}
