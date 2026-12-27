package dev.gazon1.pkl

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertFalse

class PklProcessTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `host Java launcher options and unapproved variables are invisible to the child`() {
        val project = TestProject(dir)
        project.write(
            "config/AppConfig.pkl",
            """
            module example.config.AppConfig

            id: String = read("env:FIXTURE_ID")
            isolated: Boolean = List(
              "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "PATH", "HOME", "UNAPPROVED_TEST_VALUE"
            ).every((name) -> read?("env:" + name) == null)
            """.trimIndent(),
        )
        val result =
            project.build(
                "generateAppConfig",
                env =
                    mapOf(
                        "JAVA_TOOL_OPTIONS" to "-DlauncherProbe=java-tool-options",
                        "JDK_JAVA_OPTIONS" to "-DlauncherProbe=jdk-java-options",
                        "_JAVA_OPTIONS" to "-DlauncherProbe=underscore-java-options",
                        "PATH" to "",
                        "HOME" to dir.resolve("fake-home").path,
                        "UNAPPROVED_TEST_VALUE" to "unapproved-marker",
                    ),
            )
        assertContains(project.json.readText(), """"isolated": true""")
        assertContains(project.json.readText(), "test-identifier")
        assertFalse("unapproved-marker" in result.output)
    }

    @Test
    fun `reserved launcher values cannot be approved by mistake`() {
        val project = TestProject(dir)
        project.append(
            """
            pklCodegens.named("AppConfig") {
                environment.put("JAVA_TOOL_OPTIONS", PklEnvironmentVariable(PUBLIC_IDENTIFIER))
            }
            """,
        )
        val failure = project.runner("generateAppConfig").buildAndFail().output
        assertContains(failure, "environment name 'JAVA_TOOL_OPTIONS' is reserved")
    }
}
