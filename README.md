# Pkl Kotlin Multiplatform Gradle plugin

`dev.gazon1.pkl-kmp` generates Kotlin data classes with the official Pkl Kotlin
generator and generates a `<RootClass>Values` object from the evaluated Pkl
module. It registers both source directories with Kotlin Multiplatform. The Pkl
tools run at build time. Application compilation and runtime classpaths stay free
of Pkl dependencies.

## Use a composite build

Add the included build to the consumer's `settings.gradle.kts`.

```kotlin
pluginManagement {
    includeBuild("../pkl-kotlin-gradle-plugin/plugin-build")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
```

Apply both plugins in the Kotlin Multiplatform project.

```kotlin
plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.5.0"
    id("dev.gazon1.pkl-kmp")
}

kotlin { jvm() }

pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config/app-config"))
        sourceSets.add("commonMain")
    }
    register("BuildMetadata") {
        modules.set(layout.projectDirectory.dir("config/build-metadata"))
        sourceSets.add("jvmMain")
    }
}
```

The name sets the default `rootModule` (`AppConfig.pkl`) and `rootClass` (`AppConfig`).
`outputDir` defaults to `build/generated/pkl/appConfig` and can be set to a distinct
directory under the project's build directory. `javaVersion` defaults to 21.
Use `generateAppConfig`, `evaluateAppConfig`, or `generateAppConfigValues` to
publish that configuration's bundle. Compilation selects generation through
its Kotlin source sets. A project with an empty container has no Pkl tasks.

### Environment and fixtures

Declare only public build-time inputs. An approved environment variable can use
a property in a consumer-selected file when its environment value is empty or absent.

```kotlin
import dev.gazon1.pkl.PklEnvironmentVariable
import dev.gazon1.pkl.PklValueClassification.PUBLIC_IDENTIFIER

// Inside register("AppConfig")
environment.put("APP_ID", PklEnvironmentVariable(PUBLIC_IDENTIFIER, "app.id"))
propertiesFile.set(rootProject.layout.projectDirectory.file("dev.properties"))
```

Use `fixtures { directory.set(...) }` to register `checkAppConfigPolicy`.
`manifest` defaults to `scenarios.json` in that directory. See the
[policy contract](docs/evaluation-policy.md) and
[fixture manifest example](plugin-build/plugin/src/test/resources/fixtures/scenarios.json).

## Verification and compatibility

The initial verification matrix is **Gradle 9.9.4, Kotlin Gradle Plugin 2.5.0,
JDK 21, and Linux**. The standalone example and TestKit exercise Kotlin
Multiplatform with JVM targets and generated `commonMain` Kotlin. See the
[output publication contract](docs/output-publication.md) for filesystem scope.

```sh
./gradlew preMerge
./gradlew -p plugin-build :plugin:check :plugin:validatePlugins
```

## JitPack

See the [JitPack consumer and release procedure](docs/releases.md) for coordinates,
plugin resolution, version selection, and clean external verification.

The plugin is licensed under the [Apache License 2.0](LICENSE). See the
[notice](NOTICE) for the upstream source and Gradle template.
