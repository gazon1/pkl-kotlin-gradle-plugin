package dev.gazon1.pkl

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.flow.BuildWorkResult
import org.gradle.api.flow.FlowAction
import org.gradle.api.flow.FlowParameters
import org.gradle.api.flow.FlowProviders
import org.gradle.api.flow.FlowScope
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

internal abstract class PklOutputLease :
    BuildService<BuildServiceParameters.None>,
    AutoCloseable {
    private val lockedProjects = mutableMapOf<File, FileChannel>()

    @Synchronized
    fun acquire(projectDir: File) {
        val directory = projectDir.canonicalFile
        if (directory in lockedProjects) return
        val path = directory.resolve(".gradle/pkl-output.lock").toPath()
        Files.createDirectories(path.parent)
        val channel = FileChannel.open(path, CREATE, WRITE)
        try {
            if (channel.tryLock() == null) {
                throw busy(directory)
            }
            lockedProjects[directory] = channel
        } catch (error: Exception) {
            channel.close()
            if (error is OverlappingFileLockException) throw busy(directory)
            throw error
        }
    }

    @Synchronized
    override fun close() {
        lockedProjects.values.forEach(FileChannel::close)
        lockedProjects.clear()
    }

    private fun busy(projectDir: File): GradleException =
        GradleException("Another Gradle invocation is using Pkl outputs in $projectDir. Wait for it to finish and retry.")

    companion object {
        fun retainUntilBuildFinishes(
            flowScope: FlowScope,
            flowProviders: FlowProviders,
            lease: Provider<PklOutputLease>,
        ) {
            flowScope.always(ReleasePklOutputs::class.java) { action ->
                action.parameters.lease.set(lease)
                action.parameters.buildResult.set(flowProviders.buildWorkResult)
            }
        }
    }
}

internal abstract class ReleasePklOutputs : FlowAction<ReleasePklOutputs.Parameters> {
    interface Parameters : FlowParameters {
        @get:ServiceReference
        val lease: Property<PklOutputLease>

        @get:Input
        val buildResult: Property<BuildWorkResult>
    }

    override fun execute(parameters: Parameters) {
        parameters.lease.get().close()
    }
}

@DisableCachingByDefault(because = "The publication lease must be acquired before every task execution or cache restore")
internal abstract class PklOutputGuard : DefaultTask() {
    @get:Internal
    abstract val lease: Property<PklOutputLease>

    @get:Internal
    abstract val projectDir: DirectoryProperty

    @get:Internal
    abstract val buildDir: DirectoryProperty

    @get:Internal
    abstract val targets: MapProperty<String, File>

    @get:Internal
    abstract val selectedSourceSets: MapProperty<String, Set<String>>

    @get:Internal
    abstract val availableSourceSets: SetProperty<String>

    @TaskAction
    fun acquire() {
        val configurations = targets.get().keys
        if (configurations.isEmpty()) return
        val project = projectDir.get().asFile.canonicalFile
        lease.get().acquire(project)
        val available = availableSourceSets.get()
        check(available.isNotEmpty()) {
            "Pkl generation for ${configurations.sorted()} in ${project.name} requires the org.jetbrains.kotlin.multiplatform plugin."
        }
        selectedSourceSets.get().forEach { (name, sourceSets) ->
            require(sourceSets.isNotEmpty() && available.containsAll(sourceSets)) {
                "Pkl configuration '$name' must select at least one existing Kotlin source set. " +
                    "Selected: ${sourceSets.sorted()}. Available: ${available.sorted()}."
            }
        }
        validateTargets(project)
    }

    private fun validateTargets(project: File) {
        val build =
            buildDir
                .get()
                .asFile.canonicalFile
                .toPath()
        require(build != project.toPath() && build.startsWith(project.toPath())) {
            "The project build directory for Pkl outputs must be inside $project."
        }
        val work = build.resolve(PKL_BUNDLE_DIRECTORY)
        require(!Files.isSymbolicLink(work)) { "The Pkl task workspace $work must be a real directory." }
        val reserved = mutableMapOf("Pkl task workspace" to work)
        targets.get().toSortedMap().forEach { (name, directory) ->
            val target = directory.canonicalFile.toPath()
            require(target != build && target.startsWith(build) && !Files.isSymbolicLink(directory.toPath())) {
                "The outputDir of Pkl configuration '$name' must be a real directory inside $build."
            }
            val backup = PklFiles.backupOf(target.toFile()).toPath()
            listOf(target, backup).forEach { candidate ->
                val collision = reserved.entries.firstOrNull { (_, other) -> candidate.startsWith(other) || other.startsWith(candidate) }
                require(collision == null) {
                    "Pkl output collision for '$name' at $target with '${collision?.key}'. Set distinct outputDir values."
                }
            }
            reserved[name] = target
            reserved["backup for $name"] = backup
        }
        targets.get().values.forEach { dir ->
            val target = dir.canonicalFile
            PklFiles.recover(PklFiles.backupOf(target), target, PklFiles.RealOperations)
        }
    }
}

internal const val PKL_BUNDLE_DIRECTORY = "pkl-bundles"
