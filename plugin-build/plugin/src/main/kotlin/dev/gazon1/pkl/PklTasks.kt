package dev.gazon1.pkl

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.File
import javax.inject.Inject

@DisableCachingByDefault(because = "The abstract base has no outputs of its own")
internal abstract class PklToolTask : DefaultTask() {
    @get:Classpath
    abstract val pklTools: ConfigurableFileCollection

    @get:Input
    abstract val javaToolchain: Property<String>

    @get:Internal
    abstract val javaExecutable: Property<String>

    @get:Inject
    abstract val execOperations: ExecOperations

    protected fun cli(): PklCli = PklCli(execOperations, javaExecutable.get(), pklTools.asPath)
}

@CacheableTask
internal abstract class PklBundleTask : PklToolTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val pklModules: DirectoryProperty

    @get:Input
    abstract val rootModule: Property<String>

    @get:Input
    abstract val rootClass: Property<String>

    @get:Input
    abstract val approvedEnvironment: MapProperty<String, String>

    @get:OutputDirectory
    abstract val bundle: DirectoryProperty

    @TaskAction
    fun generate() {
        val target = bundle.get().asFile
        val staging = PklFiles.stagingOf(target)
        try {
            val evaluation = PklEvaluation(pklModules.get().asFile, rootModule.get(), approvedEnvironment.get())
            evaluation.check()
            val cli = cli()
            val types = staging.resolve("types")
            val json =
                staging.resolve(
                    evaluation.rootModuleFile
                        .relativeTo(evaluation.modulesDir)
                        .invariantSeparatorsPath
                        .removeSuffix(".pkl") + ".json",
                )
            json.parentFile.mkdirs()
            evaluateModule(cli, evaluation, json)
            generateTypes(cli, evaluation, types)
            val values = PklValues.render(types, json, rootClass.get())
            PklValues.write(values, staging.resolve("values"))
            PklFiles.publish(staging, target)
        } catch (error: PklPolicyException) {
            throw GradleException(error.message ?: "Pkl generation failed.")
        } finally {
            staging.deleteRecursively()
        }
    }
}

internal fun evaluateModule(
    cli: PklCli,
    evaluation: PklEvaluation,
    json: File,
) {
    val result = cli.evaluate(evaluation.rootModuleFile, evaluation.modulesDir, json, evaluation.values)
    requireSuccess(result, evaluation, "Pkl evaluation failed")
    val findings = PklPolicy.findSecretValuesInData(PklJson.parse(json))
    if (findings.isNotEmpty()) {
        throw PklPolicyException(findings.joinToString("\n"))
    }
}

internal fun generateTypes(
    cli: PklCli,
    evaluation: PklEvaluation,
    types: File,
) {
    val result = cli.codegen(evaluation.modules, evaluation.modulesDir, types, evaluation.values)
    requireSuccess(result, evaluation, "Pkl Kotlin generation failed")
    PklKotlinVisibility.makeApiVisibilityExplicit(types)
    // Generated Java mapper resources contain a timestamp.
    PklFiles.RealOperations.remove(types.resolve("resources"))
    PklPolicy.verifyGeneratedOutput(evaluation.modules, types)
}

private fun requireSuccess(
    result: PklOutcome,
    evaluation: PklEvaluation,
    summary: String,
) {
    if (result.exitCode != 0) {
        throw PklPolicyException("$summary:\n" + PklPolicy.redact(result.diagnostics, evaluation.values))
    }
}

@DisableCachingByDefault(because = "Publish a verified bundle atomically, including after a cache restore")
internal abstract class PklPublishTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val bundle: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun publish() {
        val target = outputDir.get().asFile
        val staging = PklFiles.stagingOf(target)
        try {
            bundle.get().asFile.copyRecursively(staging, overwrite = true)
            PklFiles.publish(staging, target)
        } finally {
            staging.deleteRecursively()
        }
    }
}

@DisableCachingByDefault(because = "Policy checks run against the tools on every requested execution")
internal abstract class PklPolicyCheckTask : PklToolTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fixtures: DirectoryProperty

    @get:Input
    abstract val fixtureManifest: Property<String>

    @TaskAction
    fun check() {
        val failures = PklPolicyCheck.run(fixtures.get().asFile, fixtureManifest.get(), cli(), temporaryDir)
        if (failures.isNotEmpty()) {
            throw GradleException(failures.joinToString("\n", "Pkl policy fixtures failed:\n"))
        }
    }
}
