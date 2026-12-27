package dev.gazon1.pkl

import kotlinx.serialization.Serializable
import org.gradle.api.Action
import org.gradle.api.Named
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import javax.inject.Inject

/** Public inputs and destinations for one Pkl generation. */
abstract class PklCodegenSpec
    @Inject
    constructor(
        private val name: String,
        objects: ObjectFactory,
    ) : Named {
        override fun getName(): String = name

        abstract val modules: DirectoryProperty
        abstract val rootModule: Property<String>
        abstract val rootClass: Property<String>
        abstract val outputDir: DirectoryProperty
        abstract val sourceSets: SetProperty<String>
        abstract val javaVersion: Property<Int>

        /** Approved Pkl environment names and the source of their public values. */
        abstract val environment: MapProperty<String, PklEnvironmentVariable>
        abstract val propertiesFile: RegularFileProperty

        private val policyFixtures = objects.newInstance(PklPolicyFixtures::class.java)
        internal var onFixturesDeclared: ((PklPolicyFixtures) -> Unit)? = null

        /** Registers a policy check and configures its consumer-owned fixture suite. */
        fun fixtures(configure: Action<PklPolicyFixtures>) {
            configure.execute(policyFixtures)
            onFixturesDeclared?.invoke(policyFixtures)
            onFixturesDeclared = null
        }
    }

abstract class PklPolicyFixtures {
    abstract val directory: DirectoryProperty
    abstract val manifest: Property<String>

    init {
        manifest.convention("scenarios.json")
    }
}

@Serializable
data class PklEnvironmentVariable(
    val classification: PklValueClassification,
    val propertyKey: String? = null,
) : java.io.Serializable

@Serializable
enum class PklValueClassification {
    PUBLIC_IDENTIFIER,
    PUBLISHABLE_CLIENT_CONFIG,
    SECRET,
}
