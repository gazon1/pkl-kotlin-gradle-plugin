# Pkl Kotlin Gradle Plugin

A Gradle plugin for generating Kotlin Multiplatform source code from Pkl configuration modules, with first-class Kotlin source-set integration.

> **Status: extraction in progress.** The current implementation is being moved from [SingularityApp](https://github.com/gazon1/sing) into this standalone project. The plugin is not yet ready for external consumption or publication.

## Why

Pkl provides a typed, declarative configuration language. This project connects Pkl's build-time evaluator and official Kotlin code generator to Kotlin Multiplatform builds:

- evaluate Pkl modules during the Gradle build;
- generate Kotlin configuration types and values;
- register generated sources in declared KMP source sets;
- make compilation depend on generation;
- keep Pkl tools off application runtime classpaths.

The intended use is build-time code generation. This project does not provide a Pkl runtime for Kotlin/Native or for application runtime execution.

## Source implementation

The first implementation comes from [SingularityApp PR #3833](https://github.com/gazon1/sing/pull/3833). Its original source and architecture reference are:

- [Plugin source in SingularityApp](https://github.com/gazon1/sing/tree/dev/build-logic/pkl)
- [Architecture reference](https://github.com/gazon1/sing/blob/dev/docs/architecture/pkl-codegen-plugin.md)

The extraction is tracked in [issue #1](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/1).

## Planned consumer API

The public API is being designed around named, independently configured code-generation entries. The following is the target shape, not a released API:

```kotlin
plugins {
    kotlin("multiplatform")
    id("dev.gazon1.pkl-kmp")
}

pklCodegens {
    register("AppConfig") {
        modules.set(layout.projectDirectory.dir("config/app-config"))
        rootModule.set("AppConfig.pkl")
        rootClass.set("AppConfig")
        outputDir.set(layout.buildDirectory.dir("generated/pkl/appConfig"))
        sourceSets.add("commonMain")
    }
}
```

The final DSL will also expose the explicitly reviewed environment and evaluation-policy inputs. The plugin will not inherit arbitrary host environment or silently read consumer-specific files.

## Development

The project is based on [cortinico/kotlin-gradle-plugin-template](https://github.com/cortinico/kotlin-gradle-plugin-template) and retains its composite-build workflow.

The intended local verification entry point is:

```bash
./gradlew preMerge
```

It will run the plugin checks, validation and a real Kotlin Multiplatform example. The implementation and test suite are being imported before this command is considered a complete acceptance gate.

## Roadmap

- [ ] [#2 Import the existing implementation into the standalone plugin build](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/2)
- [ ] [#3 Define the reusable policy and environment boundary](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/3)
- [ ] [#4 Introduce lazy named code-generation configurations](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/4)
- [ ] [#5 Port TestKit coverage and add a KMP consumer example](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/5)
- [ ] [#6 Correctly encode all supported Pkl strings in generated Kotlin](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/6)
- [ ] [#7 Define coherent output publication under concurrent Gradle invocations](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/7)
- [ ] [#8 Prove portable JVM identity and hermetic Pkl process execution](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/8)
- [ ] [#9 Migrate SingularityApp to the standalone included plugin](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/9)
- [ ] [#10 Establish the tested compatibility matrix and publication workflow](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/10)

## License

See [LICENSE](LICENSE).
