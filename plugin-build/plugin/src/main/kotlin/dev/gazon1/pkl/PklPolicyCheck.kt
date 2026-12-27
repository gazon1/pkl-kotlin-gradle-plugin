package dev.gazon1.pkl

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files

@Serializable
private data class FixtureSuite(
    val evaluations: List<EvaluationFixture> = emptyList(),
    val generations: List<GenerationFixture> = emptyList(),
    val sequences: List<SequenceFixture> = emptyList(),
    val outsideFixture: String? = null,
)

@Serializable
private data class EvaluationFixture(
    val name: String,
    val fixture: String,
    val succeeds: Boolean,
    val approved: List<String> = emptyList(),
    val environment: Map<String, String> = emptyMap(),
    val diagnosticsMention: List<String> = emptyList(),
    val diagnosticsExclude: List<String> = emptyList(),
    val outputContains: List<String> = emptyList(),
    val companions: List<String> = emptyList(),
    val outsideModule: Boolean = false,
    val symlink: Boolean = false,
)

@Serializable
private data class GenerationFixture(
    val name: String,
    val fixture: String,
    val succeeds: Boolean,
    val staleFile: String? = null,
    val outputMustBeEmpty: Boolean = false,
    val companions: List<String> = emptyList(),
    val outsideModule: Boolean = false,
    val symlink: Boolean = false,
    val generatedFiles: List<String> = emptyList(),
)

@Serializable
private data class SequenceFixture(
    val name: String,
    val first: String,
    val second: String,
    val firstClass: String,
    val secondClass: String,
)

internal object PklPolicyCheck {
    fun run(
        fixtures: File,
        manifest: String,
        cli: PklCli,
        workspace: File,
    ): List<String> {
        val setup = FixtureWorkspace(fixtures, workspace, cli)
        val suite =
            try {
                Json.decodeFromString<FixtureSuite>(setup.fixture(manifest).readText())
            } catch (_: IllegalArgumentException) {
                throw PklPolicyException("The Pkl policy fixture manifest is malformed.")
            }
        require(suite.evaluations.isNotEmpty() || suite.generations.isNotEmpty() || suite.sequences.isNotEmpty()) {
            "The Pkl policy fixture manifest must declare at least one scenario."
        }
        return suite.evaluations.mapNotNull { setup.evaluate(it, suite.outsideFixture) } +
            suite.generations.mapNotNull { setup.generate(it, suite.outsideFixture) } +
            suite.sequences.mapNotNull(setup::sequence)
    }
}

private class FixtureWorkspace(
    private val fixtures: File,
    private val workspace: File,
    private val cli: PklCli,
) {
    fun fixture(path: String): File {
        val candidate = fixtures.resolve(path).canonicalFile
        require(candidate.toPath().startsWith(fixtures.canonicalFile.toPath()) && candidate.isFile) {
            "A declared Pkl policy fixture is missing or outside the fixture directory."
        }
        return candidate
    }

    fun evaluate(
        test: EvaluationFixture,
        outside: String?,
    ): String? =
        inRoom { room ->
            val root = buildRoot(room, test.fixture, test.companions, outside.takeIf { test.outsideModule || test.symlink }, test.symlink)
            val output = room.resolve("evaluated.json")
            val result =
                runCatching {
                    val approved = test.approved.associateWith { PklEnvironmentVariable(PklValueClassification.PUBLIC_IDENTIFIER) }
                    val values = effectiveEnvironment(approved, test.environment::get)
                    val evaluation = PklEvaluation(root, fixture(test.fixture).name, values)
                    evaluation.check()
                    evaluateModule(cli, evaluation, output)
                }
            val diagnostics = result.exceptionOrNull()?.message.orEmpty()
            when {
                result.isSuccess != test.succeeds -> "${test.name}: unexpected evaluation result"
                test.diagnosticsMention.any { it !in diagnostics } -> "${test.name}: expected diagnostic text is missing"
                test.diagnosticsExclude.any { it in diagnostics } -> "${test.name}: diagnostic contains a forbidden value"
                test.succeeds && !output.isFile -> "${test.name}: evaluation wrote no output"
                test.succeeds && !test.outputContains.all { it in output.readText() } -> "${test.name}: evaluated output differs"
                else -> null
            }
        }

    fun generate(
        test: GenerationFixture,
        outside: String?,
    ): String? =
        inRoom { room ->
            val root = buildRoot(room, test.fixture, test.companions, outside.takeIf { test.outsideModule || test.symlink }, test.symlink)
            val output = room.resolve("generated").apply { mkdir() }
            test.staleFile?.let { name ->
                require(File(name).name == name) { "A stale fixture file must be a simple filename." }
                output.resolve(name).writeText("package stale\nclass Stale {}\n")
            }
            val result = generate(root, fixture(test.fixture).name, output)
            val generated = kotlinFiles(output)
            when {
                result != test.succeeds -> "${test.name}: unexpected generator result"
                test.staleFile != null && (output.resolve(test.staleFile).exists() || generated.isEmpty()) ->
                    "${test.name}: the generated tree did not replace stale Kotlin"
                test.outputMustBeEmpty && generated.isNotEmpty() -> "${test.name}: a failed generation left Kotlin behind"
                test.generatedFiles.any { expected -> generated.none { File(it).name == expected } } ->
                    "${test.name}: expected generated Kotlin is missing"
                else -> null
            }
        }

    fun sequence(test: SequenceFixture): String? =
        inRoom { room ->
            val root = room.resolve("root").apply { mkdir() }
            val output = room.resolve("generated")
            val first = fixture(test.first)
            val second = fixture(test.second)
            first.copyTo(root.resolve(first.name))
            val firstSuccess = generate(root, first.name, output)
            val firstFiles = kotlinFiles(output)
            root.resolve(first.name).delete()
            second.copyTo(root.resolve(second.name))
            val secondSuccess = generate(root, second.name, output)
            val secondFiles = kotlinFiles(output)
            when {
                !firstSuccess || firstFiles.none { File(it).name == "${test.firstClass}.kt" } ->
                    "${test.name}: the first generation did not write its expected Kotlin"
                !secondSuccess || secondFiles.none { File(it).name == "${test.secondClass}.kt" } ->
                    "${test.name}: the second generation did not write its expected Kotlin"
                firstFiles.intersect(secondFiles.toSet()).isNotEmpty() ->
                    "${test.name}: the second generation retained stale Kotlin"
                else -> null
            }
        }

    private fun generate(
        root: File,
        module: String,
        output: File,
    ): Boolean {
        val staging = PklFiles.stagingOf(output)
        return try {
            val evaluation = PklEvaluation(root, module, emptyMap())
            evaluation.check()
            generateTypes(cli, evaluation, staging)
            PklFiles.publish(staging, output)
            true
        } catch (_: PklPolicyException) {
            false
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun buildRoot(
        room: File,
        main: String,
        companions: List<String>,
        outside: String?,
        symlink: Boolean,
    ): File {
        val root = room.resolve("root").apply { mkdir() }
        val source = fixture(main)
        source.copyTo(root.resolve(source.name))
        companions.forEach { path ->
            val companion = fixture(path)
            companion.copyTo(root.resolve(companion.relativeTo(fixtures.canonicalFile)))
        }
        room.resolve("outside.txt").writeText("outside the root\n")
        if (outside != null) {
            val external = fixture(outside)
            external.copyTo(room.resolve("outside").resolve(external.name))
            if (symlink) {
                Files.createSymbolicLink(root.resolve("escape").toPath(), room.resolve("outside").toPath())
            }
        }
        return root
    }

    private fun kotlinFiles(dir: File): List<String> =
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(dir).invariantSeparatorsPath }
            .toList()

    private fun <T> inRoom(action: (File) -> T): T {
        val room = Files.createTempDirectory(workspace.toPath(), "fixture-").toFile()
        return try {
            action(room)
        } finally {
            room.deleteRecursively()
        }
    }
}
