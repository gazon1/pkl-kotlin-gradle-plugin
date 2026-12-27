# Extraction architecture and migration plan

## Decision

Use this repository as the canonical home of the reusable Pkl Kotlin Gradle plugin. The first consumer is SingularityApp, but the plugin must be independently buildable and must not depend on that application's checkout, version catalog, package namespace, fixtures or configuration conventions.

The source baseline is the merged [SingularityApp PR #3833](https://github.com/gazon1/sing/pull/3833), not the historical PR branch. The current source tree is `sing/dev:build-logic/pkl`.

The repository itself is based on `cortinico/kotlin-gradle-plugin-template`. Keep its `plugin-build` composite build, root `preMerge` entry point, static analysis and CI foundation. The current `example` is still the template's Java placeholder and must become a real KMP consumer.

## What exists in the source implementation

The current included build contains the following implementation units:

| Unit | Responsibility |
|---|---|
| `PklCli` | Launches the official Pkl evaluator and Kotlin generator. |
| `PklCodegenExtension` | Declares one configuration's modules, root module/class, inputs, outputs and source sets. |
| `PklCodegenPlugin` | Creates the tools configuration, registers tasks and wires KMP sources/compilations. |
| `PklEvaluation` | Applies evaluation rules and invokes the evaluator. |
| `PklJson` | Reads/transforms evaluated JSON. |
| `PklTasks` | Cacheable generation/evaluation tasks and output publication. |
| `PklValues` | Generates the Kotlin values API from evaluated data. |
| `PklPolicy` | Enforces approved inputs and secret/resource restrictions. |
| `PklPolicyCheck` | Runs fixture-driven policy verification. |

The source tests include a real KMP TestKit project, real Pkl tools, task wiring, declared-input/cache behavior, configuration-cache reuse, relocation, generated Kotlin compilation, policy cases and publication failure cases.

The original implementation's build is not standalone yet: it imports the SingularityApp version catalog, uses its repository setup and has Singularity-specific package/group names. Its extension is singular and task wiring uses `afterEvaluate`.

## Target module boundary

Keep the first extraction small. Do not create a multi-module framework without a demonstrated consumer need.

- **Gradle plugin adapter:** Gradle task types, extension/spec/container, task registration, toolchain selection, dependency configurations and KMP source-set wiring.
- **Pkl execution:** invocation of the official evaluator and official Kotlin generator, with explicit task classpaths and isolated process environment.
- **Value generation:** the current JSON-to-Kotlin values channel, only to the extent it is a reusable contract. Preserve exact behavior until round-trip tests establish correctness.
- **Evaluation policy:** safe process defaults belong in the reusable plugin. Consumer-specific variable names, allowlist contents, local property-file paths, secret classification data and fixture content must be declared by the consumer through an explicit API or remain in the consumer repository.

The policy boundary is a design prerequisite, not permission to weaken security. No ambient environment, package/network access or undeclared file/property access should become available merely to simplify extraction.

## Public plugin and DSL

The provisional plugin ID is `dev.gazon1.pkl-kmp`. Confirm coordinates and ID as part of the standalone import.

The target DSL uses a named container so one Gradle project can own zero or more isolated Pkl configurations:

```kotlin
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

This is a target shape, not a released contract. Its final policy/environment fields depend on the explicit decision tracked in issue #3.

Use Gradle public APIs (`NamedDomainObjectContainer`, `Provider`, `TaskProvider`, `configureEach`, `pluginManager.withPlugin`) and public KMP source-set APIs. Do not use Java `SourceSet` or Kotlin Gradle Plugin internals. Remove global `afterEvaluate` wiring.

## Build and dependency boundaries

- The plugin build owns its version catalog and settings. No path may reach into `sing/gradle/libs.versions.toml`.
- The official Pkl evaluator and Kotlin generator are task-time tools only.
- Kotlin Gradle Plugin integration is compile-time-only where appropriate; do not ship a second KGP copy into consumers.
- No Pkl runtime dependency enters Android, JVM or other application runtime configurations.
- The plugin is developed and consumed through `includeBuild("plugin-build")`; no `publishToMavenLocal` workflow.
- Plugin Portal publication is a later milestone after the public API and compatibility matrix are proven.

## Required behavioral contract

Preserve and prove these properties throughout extraction:

1. All result-affecting inputs are declared: module tree, root module, tools, approved effective values, policy files and portable JVM identity.
2. Environment values are read lazily/provider-backed; ambient values are not forwarded to the child process.
3. Child Pkl processes use the selected Java toolchain and a hermetic environment.
4. Build Cache and Configuration Cache are correctness-neutral; cache hit, cache miss and cache-disabled execution produce equivalent artifacts.
5. Relocation and clean-checkout generation are supported.
6. Generated Kotlin is deterministic and compiles in the consumer's declared KMP source sets.
7. Every relevant compilation depends on the generation it consumes; unrelated compilations do not.
8. Output publication preserves last-known-good results on failure and cannot mix types, evaluated JSON and values from different input generations.
9. Every accepted Pkl string produces valid Kotlin and round-trips to the exact runtime string.
10. Diagnostics never expose approved secret values or raw ambient environment.

Do not claim atomic visibility to arbitrary external filesystem readers unless that contract is separately required and tested.

## Migration sequence

### Stage 1 — standalone import

Port the current source and tests into `plugin-build/plugin`, rename the package and plugin ID, define dependencies in this repository's catalog and remove all SingularityApp-specific build references. Keep behavior stable in this stage.

Tracked by [#2](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/2).

### Stage 2 — policy boundary

Classify the current allowlist, `local.properties` fallback, secret scanning, CLI flags and fixtures into safe defaults, reusable opt-in capabilities and consumer-owned data. Keep SingularityApp behavior unchanged when it migrates.

Tracked by [#3](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/3).

### Stage 3 — public lifecycle and DSL

Introduce lazy named configurations and remove `afterEvaluate`. Support either plugin application order and multiple isolated configurations in one KMP project.

Tracked by [#4](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/4).

### Stage 4 — executable consumer contract

Port the TestKit suite, use real pinned Pkl tools, and replace the template's Java example with a KMP project that compiles generated `commonMain` Kotlin.

Tracked by [#5](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/5).

### Stage 5 — correctness hardening

Resolve and prove string encoding, cross-process output consistency, cache restoration, JVM identity and hermetic process execution.

Tracked by [#6](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/6), [#7](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/7) and [#8](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/8). These findings originate in SingularityApp issues [#3876](https://github.com/gazon1/sing/issues/3876), [#3861](https://github.com/gazon1/sing/issues/3861) and [#3841](https://github.com/gazon1/sing/issues/3841).

### Stage 6 — first external consumer

Switch SingularityApp to this repository as an included build. Keep product Pkl modules, fixtures and configuration ownership in `sing`; remove its in-repository plugin copy only after the same application gates pass.

Tracked by [#9](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/9).

### Stage 7 — release

Select a tested Gradle/KGP compatibility matrix and publish only after a clean external KMP consumer succeeds.

Tracked by [#10](https://github.com/gazon1/pkl-kotlin-gradle-plugin/issues/10).

## Out of scope

- Reimplementing Pkl's official Kotlin generator.
- Running Pkl in the shipped application.
- Pkl runtime support for Kotlin/Native.
- Reworking SingularityApp's application configuration schema or policy.
- Adding generic build-logic modules or filesystem transaction dependencies without demonstrated need.
