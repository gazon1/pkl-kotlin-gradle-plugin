package dev.gazon1.pkl

import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.file.Directory
import org.gradle.api.flow.FlowProviders
import org.gradle.api.flow.FlowScope
import org.gradle.api.provider.Provider
import org.gradle.api.reflect.TypeOf
import org.gradle.api.tasks.Delete
import org.gradle.api.tasks.TaskProvider
import org.gradle.jvm.toolchain.JavaInstallationMetadata
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.jvm.toolchain.JavaToolchainService
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import javax.inject.Inject

class PklCodegenPlugin
    @Inject
    constructor(
        private val flowScope: FlowScope,
        private val flowProviders: FlowProviders,
    ) : Plugin<Project> {
        override fun apply(project: Project) {
            val tools = tools(project)
            val specs =
                project.objects.domainObjectContainer(PklCodegenSpec::class.java) { name ->
                    require(name.matches(Regex("[A-Z][A-Za-z0-9]*"))) {
                        "Pkl configuration '$name' must use an UpperCamelCase name, for example AppConfig."
                    }
                    project.objects.newInstance(PklCodegenSpec::class.java, name).apply {
                        outputDir.convention(
                            project.layout.buildDirectory.dir("generated/pkl/${name.replaceFirstChar(Char::lowercaseChar)}"),
                        )
                        javaVersion.convention(21)
                        rootModule.convention("$name.pkl")
                        rootClass.convention(name)
                    }
                }
            project.extensions.add(object : TypeOf<NamedDomainObjectContainer<PklCodegenSpec>>() {}, "pklCodegens", specs)
            val guard by lazy { registerGuard(project) }
            // The callback discovers names so Gradle can select tasks by name. Task
            // instances and spec property values remain deferred.
            specs.whenObjectAdded { spec ->
                registerGeneration(project, spec, tools, guard)
            }
        }

        private fun tools(project: Project): Configuration =
            project.configurations.create("pklTools") { configuration ->
                configuration.isCanBeConsumed = false
                configuration.isCanBeResolved = true
                configuration.description = "The official Pkl evaluator and Kotlin generator."
                configuration.defaultDependencies { dependencies ->
                    val coordinate =
                        PklCodegenPlugin::class.java
                            .getResource("pkl-tools.txt")!!
                            .readText()
                            .trim()
                    dependencies.add(project.dependencies.create(coordinate))
                }
            }

        private fun registerGuard(project: Project): TaskProvider<PklOutputGuard> {
            val lease = project.gradle.sharedServices.registerIfAbsent("pklOutputLease", PklOutputLease::class.java) {}
            PklOutputLease.retainUntilBuildFinishes(flowScope, flowProviders, lease)
            val guard =
                project.tasks.register("guardPklOutputs", PklOutputGuard::class.java) { task ->
                    task.lease.set(lease)
                    task.usesService(lease)
                    task.projectDir.set(project.layout.projectDirectory)
                    task.buildDir.set(project.layout.buildDirectory)
                }
            project.tasks.withType(Delete::class.java).configureEach { task ->
                if (task.name == "clean") task.dependsOn(guard)
            }
            return guard
        }

        private fun registerGeneration(
            project: Project,
            spec: PklCodegenSpec,
            tools: Configuration,
            guard: TaskProvider<PklOutputGuard>,
        ) {
            val name = spec.name
            val launcher = project.objects.property(JavaLauncher::class.java)
            project.pluginManager.withPlugin(KMP_ID) {
                val toolchains = project.extensions.getByType(JavaToolchainService::class.java)
                launcher.set(
                    toolchains.launcherFor { toolchain ->
                        toolchain.languageVersion.set(spec.javaVersion.map(JavaLanguageVersion::of))
                    },
                )
            }
            val environment =
                project.providers.of(PklEnvironment::class.java) { source ->
                    source.parameters.declarations.set(spec.environment)
                    source.parameters.propertiesFile.set(spec.propertiesFile)
                }
            guard.configure { task ->
                task.targets.put(name, spec.outputDir.map(Directory::getAsFile))
                task.selectedSourceSets.put(name, spec.sourceSets)
            }
            val bundle =
                project.tasks.register("build${name}PklBundle", PklBundleTask::class.java) { task ->
                    task.dependsOn(guard)
                    task.useTools(tools, launcher)
                    task.pklModules.set(spec.modules)
                    task.rootModule.set(spec.rootModule)
                    task.rootClass.set(spec.rootClass)
                    task.approvedEnvironment.set(environment)
                    task.bundle.set(project.layout.buildDirectory.dir("$PKL_BUNDLE_DIRECTORY/$name"))
                }
            val publish =
                project.tasks.register("generate$name", PklPublishTask::class.java) { task ->
                    task.group = "build"
                    task.description = "Generates and publishes the complete $name Pkl configuration."
                    task.bundle.set(bundle.flatMap(PklBundleTask::bundle))
                    task.outputDir.set(spec.outputDir)
                }
            project.tasks.register("evaluate$name") { task ->
                task.group = "build"
                task.description = "Produces the evaluated JSON of the $name Pkl configuration."
                task.dependsOn(publish)
            }
            project.tasks.register("generate${name}Values") { task ->
                task.group = "build"
                task.description = "Produces the Kotlin values of the $name Pkl configuration."
                task.dependsOn(publish)
            }
            spec.onFixturesDeclared = { fixtures ->
                project.tasks.register("check${name}Policy", PklPolicyCheckTask::class.java) { task ->
                    task.group = "verification"
                    task.description = "Runs policy fixtures for the $name Pkl configuration."
                    task.dependsOn(guard)
                    task.useTools(tools, launcher)
                    task.fixtures.set(fixtures.directory)
                    task.fixtureManifest.set(fixtures.manifest)
                }
            }
            project.pluginManager.withPlugin(KMP_ID) {
                val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
                guard.configure { it.availableSourceSets.set(kotlin.sourceSets.names) }
                registerSources(project, spec, publish)
            }
        }

        private fun registerSources(
            project: Project,
            spec: PklCodegenSpec,
            publish: TaskProvider<PklPublishTask>,
        ) {
            val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
            val directories =
                project.objects
                    .fileCollection()
                    .from(spec.outputDir.map { listOf(it.dir("types/kotlin"), it.dir("values")) })
                    .builtBy(publish)
            kotlin.sourceSets.configureEach { sourceSet ->
                val name = sourceSet.name
                sourceSet.kotlin.srcDir(spec.sourceSets.map { if (name in it) listOf(directories) else emptyList() })
            }
        }

        private fun PklToolTask.useTools(
            tools: Configuration,
            launcher: Provider<JavaLauncher>,
        ) {
            pklTools.from(tools)
            javaExecutable.set(launcher.map { it.executablePath.asFile.absolutePath })
            javaToolchain.set(launcher.map { portableJvmIdentity(it.metadata) })
        }

        private companion object {
            const val KMP_ID = "org.jetbrains.kotlin.multiplatform"
        }
    }

internal fun portableJvmIdentity(metadata: JavaInstallationMetadata): String =
    "${metadata.vendor}:${metadata.languageVersion.asInt()}:${metadata.javaRuntimeVersion}"
