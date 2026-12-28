# JitPack releases

The plugin build and its real-tool TestKit suite use Gradle 9.9.4 and KGP 2.5.0
with JDK 21 on Linux. The clean external Android/JVM consumer is pinned to
Gradle 9.8.1, KGP 2.5.0, AGP 9.4.1, JDK 21 and Android SDK 36. It enables strict
`explicitApi()` and currently reproduces the Pkl 0.33.1 generated-visibility
failure documented in [the generator visibility report](pkl-generator-explicit-api.md).
The existing release workflow runs this consumer against a release coordinate;
no strict-explicit-API-compatible release has been verified.

## Resolve an immutable version

JitPack's install command enters `plugin-build` to build and install the
implementation publication. The requested tag or commit becomes the Maven
version. The root example is outside that publication. The implementation
coordinate is `com.github.gazon1:pkl-kotlin-gradle-plugin:<version>`. Use explicit
plugin ID mapping because it resolves the implementation directly at the JitPack
coordinate.

```kotlin
// settings.gradle.kts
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

```kotlin
// build.gradle.kts
plugins {
    id("org.jetbrains.kotlin.multiplatform") version "2.5.0"
    id("dev.gazon1.pkl-kmp") version "<immutable-tag>"
}
```

The build log is at
`https://jitpack.io/com/github/gazon1/pkl-kotlin-gradle-plugin/<version>/build.log`.

## Verify the Android and JVM consumer

Use JDK 21 and an Android SDK with `platforms;android-36` and `build-tools;36.0.0`
installed. The script creates a temporary Gradle 9.8.1 wrapper for the fixture,
which uses KGP 2.5.0 and Android Gradle Plugin 9.4.1. Set `JAVA_HOME` to the JDK
directory and `ANDROID_HOME` to the SDK directory.

```sh
./scripts/test-jitpack-consumer.sh <immutable-tag-or-full-commit-sha>
```

The script uses a fresh Gradle home and resolves the plugin exclusively from
JitPack. It compiles Android first and checks that only the common configuration
was generated. It then runs a JVM program that uses both configurations and
checks the `AppConfig` properties-file fallback. It checks
both runtime classpaths for Pkl dependencies, and verifies Configuration Cache
reuse and build-cache restore after `clean`. This external check requires the
Android SDK and network access. The regular CI checks exercise the JVM example
and TestKit.

## Automated release procedure

The release authority is `semantic-release`. It is the only component that calculates
versions, creates immutable `vMAJOR.MINOR.PATCH` tags, and publishes GitHub Releases.
There is no manual version bump or manual tag creation.

The release workflow runs only after a successful push to `main` and the existing
Gradle checks. It analyzes Conventional Commits since the existing `v0.1.0` tag and
does nothing when no releasable change exists.

### Version policy

Release versions follow Conventional Commits:

| Commit | Release | Version effect |
| --- | --- | --- |
| `feat: ...` | minor | `0.1.0` -> `0.2.0` |
| `fix: ...` | patch | `0.1.0` -> `0.1.1` |
| `perf: ...` | patch | `0.1.0` -> `0.1.1` |
| `feat!: ...` or a `BREAKING CHANGE:` footer | major | `0.2.0` -> `1.0.0` |
| `docs:`, `chore:`, `ci:`, `test:`, `refactor:` | none | no release |

Pull request titles are checked with commitlint because squash-merge commit messages
become the release analyzer's input. Use a Conventional Commit title such as
`feat: add typed configuration accessors` or `fix: preserve generated source ordering`.

### Release pipeline

```text
pull request
  |
  +-- existing Gradle checks
  +-- commitlint PR title
  |
merge / push to main
  |
  +-- existing Gradle checks
  |
  +-- semantic-release
        |
        +-- analyze commits since v0.1.0
        +-- calculate SemVer
        +-- create immutable vX.Y.Z tag
        +-- publish GitHub Release with generated notes
        |
        +-- clean external consumer resolves the tag from JitPack
              +-- Android compile and generated-source assertions
              +-- JVM compile and runtime assertions
              +-- Configuration Cache reuse
              +-- build-cache restore
```

The release job uses the repository-scoped `GITHUB_TOKEN` with `contents: write`.
It does not need a personal access token, deploy key, JitPack credential, or
Gradle Plugin Portal credentials. The repository's current `main` branch is not
protected by a required status check; if branch protection is introduced later,
revisit the release credential design before enabling it.

### Verify an existing release again

The `Verify a published JitPack release` workflow can be started manually with an
immutable stable tag:

```sh
gh workflow run verify-release.yaml \
  --repo gazon1/pkl-kotlin-gradle-plugin \
  -f tag=v0.1.1
```

It checks out the tag and runs the same clean external consumer test. It does not
create or modify releases.

### JitPack behavior

JitPack builds artifacts on demand from the GitHub tag; CI does not upload files
to a separate Maven repository. The release workflow's consumer test requests the
tag from JitPack and validates the actual Android/JVM consumer contract. The
public build log is available at:

```text
https://jitpack.io/com/github/gazon1/pkl-kotlin-gradle-plugin/<tag>/build.log
```

Tags are immutable. If a JitPack build fails, fix the source and publish a new
version; never move or recreate the failed tag.

The first automated run may publish a patch release for any `fix:` commit already
present after the existing `v0.1.0` baseline. This is intentional: semantic-release
accounts for all unreleased commits since the baseline, not only the commit that
adds the workflow.

Gradle Plugin Portal publication remains a separate future milestone.
