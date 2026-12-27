package dev.gazon1.pkl

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

internal abstract class PklEnvironment : ValueSource<Map<String, String>, PklEnvironment.Parameters> {
    interface Parameters : ValueSourceParameters {
        val declarations: MapProperty<String, PklEnvironmentVariable>
        val propertiesFile: RegularFileProperty
    }

    override fun obtain(): Map<String, String> {
        val properties =
            parameters.propertiesFile.orNull
                ?.asFile
                ?.let { file ->
                    if (file.exists()) PklPolicy.readProperties(file.readText()) else emptyMap()
                }.orEmpty()
        return effectiveEnvironment(parameters.declarations.get(), System::getenv, properties)
    }
}

private val environmentName = Regex("[A-Za-z_][A-Za-z0-9_]*")
private val reservedNames = setOf("_JAVA_OPTIONS", "CLASSPATH", "HOME", "PATH", "JAVA_HOME", "JDK_JAVA_OPTIONS")
private val reservedPrefixes = listOf("JAVA_", "JDK_", "LD_", "DYLD_", "LIBPATH", "SHLIB_PATH")

internal fun effectiveEnvironment(
    declarations: Map<String, PklEnvironmentVariable>,
    hostValue: (String) -> String?,
    properties: Map<String, String> = emptyMap(),
): Map<String, String> {
    val values =
        declarations.toSortedMap().mapValues { (name, variable) ->
            require(environmentName.matches(name)) { "An approved Pkl environment name is malformed." }
            val upperName = name.uppercase()
            require(upperName !in reservedNames && reservedPrefixes.none(upperName::startsWith)) {
                "The Pkl environment name '$name' is reserved by the runtime."
            }
            require(variable.classification != PklValueClassification.SECRET) {
                "The Pkl environment variable '$name' is classified as a secret."
            }
            require(variable.propertyKey?.isNotBlank() != false) {
                "The Pkl environment variable '$name' has a blank property key."
            }
            val value = hostValue(name)?.takeIf(String::isNotEmpty) ?: properties[variable.propertyKey].orEmpty()
            require('\u0000' !in value) { "The Pkl environment variable '$name' contains a NUL character." }
            value
        }
    val secrets = PklPolicy.findSecretValues(values)
    if (secrets.isNotEmpty()) {
        throw PklPolicyException(secrets.joinToString("\n"))
    }
    return values
}
