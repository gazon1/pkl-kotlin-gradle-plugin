# Pkl Kotlin Multiplatform Gradle plugin

`dev.gazon1.pkl-kmp` generates Kotlin data classes with the official Pkl Kotlin
generator and generates a `<RootClass>Values` object from the evaluated Pkl
module. It registers both source directories with Kotlin Multiplatform. The Pkl
tools run at build time. Application compilation and runtime classpaths stay free
of Pkl dependencies.

## Get started

For a published version, add this mapping in `settings.gradle.kts`. Gradle
resolves the plugin implementation at its JitPack Maven coordinate.

```kotlin
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeModule("com.github.gazon1", "pkl-kotlin-gradle-plugin") }
        }
        gradlePluginPortal()
        mavenCentral()
    }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "dev.gazon1.pkl-kmp") {
            useModule("com.github.gazon1:pkl-kotlin-gradle-plugin:${requested.version}")
        }
    }
}
```

Apply both plugins in the Kotlin Multiplatform module. Pick an immutable
JitPack tag or a full commit SHA that includes the API described here.

```kotlin
plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.5.0"
    id("dev.gazon1.pkl-kmp") version "<tag-or-full-commit-sha>"
}

kotlin { jvm() }

pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config/app"))
        sourceSets.add("commonMain")
    }
}
```

Put the root module in `config/app/AppConfig.pkl`.

```pkl
module example.config.AppConfig

title: String = "My app"
```

Use the generated type and values in `src/commonMain/kotlin`.

```kotlin
import example.config.AppConfig
import example.config.AppConfigValues

fun title(config: AppConfig = AppConfigValues.config): String = config.title
```

Kotlin compilation generates the configurations used by its source sets.
Run `./gradlew generateAppConfig` to generate `AppConfig` on its own. Its
default output directory is `build/generated/pkl/appConfig`. Kotlin types
are under `types/kotlin`, Kotlin values are under `values`, and the evaluated
module is available as `AppConfig.json`.

When working from a local checkout, use `includeBuild("../pkl-kotlin-gradle-plugin/plugin-build")`
in `pluginManagement` in place of the JitPack mapping and apply `dev.gazon1.pkl-kmp`
without a version.

## Choose source sets and root names

Add a second registration alongside `AppConfig` to generate JVM-only sources.
In an Android + JVM project, both targets inherit the generated `commonMain`
sources and `DesktopConfig` is available to JVM sources. The
[external consumer](samples/jitpack-consumer/build.gradle.kts) configures both targets.

```kotlin
pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config/app"))
        sourceSets.add("commonMain")
    }
    register("DesktopConfig") {
        modules.set(layout.projectDirectory.dir("config/desktop"))
        sourceSets.add("jvmMain")
    }
}
```

The registration name supplies the default file and class names. For a module
declared as `module example.config.ApplicationSettings` in `config/app/application.pkl`,
set both defaults explicitly.

```kotlin
pklCodegens.named("AppConfig") {
    rootModule.set("application.pkl")
    rootClass.set("ApplicationSettings")
}
```

`generateAppConfig` then produces `application.json` and the Kotlin types
`ApplicationSettings` and `ApplicationSettingsValues`. Use
`ApplicationSettingsValues.config` to read the generated values. To customize
`outputDir`, choose a distinct directory under the project's build directory.
`javaVersion` selects the generation toolchain and defaults to 21.

## Allow public environment inputs

Declare only public build-time inputs. An approved environment variable can use
a property in a consumer-selected file when its environment value is empty or absent.

```kotlin
import dev.gazon1.pkl.PklEnvironmentVariable

pklCodegens.named("AppConfig") {
    environment.put("APP_ID", PklEnvironmentVariable(propertyKey = "app.id"))
    propertiesFile.set(rootProject.layout.projectDirectory.file("dev.properties"))
}
```

Read the value with `read("env:APP_ID")` in Pkl. An approved name resolves to
the nonempty environment value, then to the trimmed fallback property, then
to an empty string. Use `PklEnvironmentVariable()` for an approved name with
no fallback key. See the [evaluation policy](docs/evaluation-policy.md) for
safety checks and optional policy fixtures.

## Upgrade from v0.1.0

Replace `evaluate<Name>` and `generate<Name>Values` task invocations with
`generate<Name>`, which publishes all outputs. Remove `PklValueClassification`
imports and use `PklEnvironmentVariable(propertyKey = "...")` for each public
variable you intend to allow. Leave secret variables out of `environment`.

## Verification and compatibility

The standalone example and TestKit exercise generated Kotlin on JVM with
**Gradle 9.9.4, Kotlin Gradle Plugin 2.5.0, JDK 21, and Linux**. The external
JitPack consumer uses **Gradle 9.8.1, Android Gradle Plugin 9.4.1, and Android
SDK 36**. See the
[external verification instructions](docs/releases.md#verify-the-android-and-jvm-consumer)
and [output publication contract](docs/output-publication.md).

```sh
./gradlew preMerge
./gradlew -p plugin-build :plugin:check :plugin:validatePlugins
```

The plugin is licensed under the [Apache License 2.0](LICENSE). See the
[notice](NOTICE) for the upstream source and Gradle template.
