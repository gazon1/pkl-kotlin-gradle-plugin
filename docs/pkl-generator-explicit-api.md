# Pkl Kotlin generator and strict explicit API

## Finding

This repository resolves `org.pkl-lang:pkl-tools:0.33.1` (`pkl` in
`plugin-build/gradle/libs.versions.toml`). The official Kotlin generator in
that artifact emits public model declarations without an explicit `public`
modifier. A consumer that compiles the generated source with Kotlin strict
`explicitApi()` fails with `NO_EXPLICIT_VISIBILITY_IN_API_MODE`.

This was checked both from the exact 0.33.1 sources artifact and by running
`org.pkl.codegen.kotlin.Main` from `pkl-tools-0.33.1.jar` on a module that
imports a second module. The CLI produced `AppConfig.kt` and `Details.kt`; both
model declarations were emitted as `data class` without `public`. The focused
TestKit test runs the same official generator through this plugin and asserts
the compiler diagnostic with strict `explicitApi()` still enabled.

## API audit for Pkl 0.33.1

The inspected `pkl-codegen-kotlin-0.33.1-sources.jar` contains these relevant
public APIs:

- `KotlinCodeGeneratorOptions` (`org/pkl/codegen/kotlin/KotlinCodeGenerator.kt`,
  lines 33–66) configures indentation, KDoc, Spring Boot, serialization,
  annotations, renames and Spring Boot properties. It has no visibility option.
- `KotlinCodeGenerator` (lines 79–85) is a final class with private schema and
  options fields. Its public `output` and `kotlinFile` members return rendered
  strings (lines 109–112 and 145 onward). It exposes no syntax tree or renderer
  hook.
- The implementation creates KotlinPoet declarations in private generator
  routines: `TypeSpec.objectBuilder` (line 238), `TypeSpec.classBuilder`
  (lines 499 and 545), enum builder (line 605) and `TypeAliasSpec.builder`
  (line 628). These builders add modifiers such as `data`, `open`, `abstract`
  and `override`, but no `KModifier.PUBLIC`.
- `CliKotlinCodeGeneratorOptions` (`org/pkl/codegen/kotlin/
  CliKotlinCodeGeneratorOptions.kt`) has no visibility field. The CLI command
  (`Main.kt`) exposes options for KDoc, Spring Boot, serialization, generated
  annotation and renames. `CliKotlinCodeGenerator` evaluates each module,
  constructs `KotlinCodeGenerator`, then writes its string output; it offers no
  template or post-render extension point.
- The Pkl Gradle plugin's `KotlinCodeGenSpec` (`org/pkl/gradle/spec/
  KotlinCodeGenSpec.java`) adds only `generateKdoc` to common code-generation
  settings. `KotlinCodeGenTask` constructs the same CLI options and generator.

Answers to the API questions:

1. **Explicit visibility through a public option:** no, not in 0.33.1. There is
   no such field in either generator options class or the Gradle spec.
2. **Supported renderer or template override:** no. The renderer is in a final
   class, the generation routines are private, and the CLI writes rendered
   strings. There is no template API or renderer callback.
3. **Another official mechanism preserving this plugin's contract:** no
   applicable one was found. The official Java generator would move model
   generation away from Kotlin source sets and would not match this plugin's
   current value renderer, which consumes the Kotlin generator's model source
   declarations. It would not preserve the same KMP `commonMain`/Android/JVM
   source contract.
4. **Use without a Pkl fork, copied templates or private API:** no. A custom
   `KotlinCodeGenerator` would need to reimplement or copy its private rendering
   routines. The public API returns text after rendering and cannot express the
   needed modifier change.

## Decision in this repository

The regex-based `PklKotlinVisibility` post-processing has been removed. No
replacement parser or source rewrite is used. The strict explicit API test is
kept as an expected-failure regression that proves the official generator's
current behavior, including imported model output. The external consumer also
keeps strict `explicitApi()` enabled, so it does not conceal the incompatibility.

`PklValues.kt` has a separate, pre-existing text reader for the generated
Kotlin declarations it uses to render typed values. That is not the visibility
post-processing removed here. It means the broader goal of eliminating all
regex-based reads of generated Kotlin is not satisfied by this change; this
report does not claim otherwise.

The minimum Pkl-side capability needed for the visibility requirement is a
public option on `KotlinCodeGeneratorOptions`, propagated through
`CliKotlinCodeGeneratorOptions` and a CLI flag, that makes the renderer attach
`KModifier.PUBLIC` to each generated public model type and type alias. A
matching property in `KotlinCodeGenSpec` would make the option available to
users of the official Pkl Gradle plugin. This repository does not copy the
generator templates or depend on private Pkl APIs to simulate that option.

Until the pinned generator exposes that supported capability, this plugin
cannot claim that its generated model sources compile under strict
`explicitApi()`.
