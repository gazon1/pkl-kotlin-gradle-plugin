# JitPack releases

The initial verification matrix is Gradle 9.9.4 and KGP 2.5.0 with JDK 21 on
Linux. CI runs the real KMP TestKit suite and the standalone JVM example.
Compatibility claims cover the combinations exercised by CI.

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
Verify with `scripts/test-jitpack-consumer.sh <immutable-tag-or-full-commit-sha>`.
The script uses a fresh Gradle home and compiles a standalone KMP consumer with
the JitPack repository as the exclusive source for the plugin implementation.

## First release procedure

1. Run `./gradlew preMerge` and
   `./gradlew -p plugin-build :plugin:check :plugin:validatePlugins` at the chosen
   revision. Verify JitPack with that immutable commit before tagging.
2. A maintainer explicitly chooses the first SemVer version and pushes an
   annotated `vMAJOR.MINOR.PATCH` tag for the validated commit. Keep that tag
   immutable. Use SemVer for later versions.
3. Run `scripts/test-jitpack-consumer.sh <tag>` to request the tag build and verify
   external resolution. Record the source SHA, tag, build log, and consumer result
   in the GitHub release.

Ordinary PR checks validate the code. The release procedure starts with an
explicit tag from a maintainer. Gradle Plugin Portal publication is a separate
optional milestone.
