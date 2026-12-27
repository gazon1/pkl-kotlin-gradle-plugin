package dev.gazon1.pkl

import org.gradle.api.file.Directory
import org.gradle.jvm.toolchain.JavaInstallationMetadata
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PklJvmIdentityTest {
    @Test
    fun `vendor language and full runtime build distinguish toolchains without installation paths`() {
        val original = identity("Example JVM", 21, "21.0.10+7")
        assertEquals("Example JVM:21:21.0.10+7", original)
        assertEquals(original, identity("Example JVM", 21, "21.0.10+7"))
        assertNotEquals(original, identity("Example JVM", 21, "21.0.10+8"))
        assertNotEquals(original, identity("Other JVM", 21, "21.0.10+7"))
        assertNotEquals(original, identity("Example JVM", 25, "21.0.10+7"))
    }

    private fun identity(
        vendor: String,
        language: Int,
        runtime: String,
    ): String =
        portableJvmIdentity(
            object : JavaInstallationMetadata {
                override fun getLanguageVersion(): JavaLanguageVersion = JavaLanguageVersion.of(language)

                override fun getJavaRuntimeVersion(): String = runtime

                override fun getJvmVersion(): String = "21"

                override fun getVendor(): String = vendor

                override fun getInstallationPath(): Directory = error("Installation paths must not participate in cache keys.")

                override fun isCurrentJvm(): Boolean = false
            },
        )
}
