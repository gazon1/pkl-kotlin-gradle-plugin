package dev.gazon1.pkl

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlin.io.path.isRegularFile

internal class PklEvaluation(
    val modulesDir: File,
    rootModule: String,
    val values: Map<String, String>,
) {
    val modules: List<File> =
        Files.walk(modulesDir.toPath()).use { paths ->
            paths
                .peek { if (Files.isSymbolicLink(it)) throw PklPolicyException("Symbolic link in Pkl root directory: ${it.fileName}") }
                .filter { it.isRegularFile(NOFOLLOW_LINKS) && it.fileName.toString().endsWith(".pkl") }
                .sorted()
                .map { it.toFile() }
                .toList()
        }

    val rootModuleFile: File = modulesDir.resolve(rootModule).normalize()

    init {
        if (modules.isEmpty()) {
            throw PklPolicyException("$modulesDir: the configuration directory holds no Pkl module")
        }
        if (rootModuleFile !in modules || File(rootModule).isAbsolute) {
            throw PklPolicyException("Set rootModule to a Pkl file relative to the module directory.")
        }
    }

    fun check() {
        val findings = modules.flatMap(PklPolicy::findSecretDeclarations)
        if (findings.isNotEmpty()) {
            throw PklPolicyException(findings.joinToString("\n"))
        }
    }
}
