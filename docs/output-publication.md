# Output publication

A Pkl configuration has one generation. The official evaluator creates the
JSON, the official Kotlin generator creates the types, and the value renderer
uses both outputs. Only a complete staged tree can replace the published tree.

The cacheable `build<Name>PklBundle` task writes a private bundle under
`build/pkl-bundles`. Gradle restores cache entries there. The incrementally
tracked `generate<Name>` task publishes the whole bundle under `outputDir`
with same-filesystem renames. The stable layout contains `types/kotlin`,
`values` and JSON using the root module's relative path and basename.
`generate<Name>` is the public entry point. Kotlin source roots carry the
publication task dependency.

The pinned Pkl Kotlin generator (0.33.1) emits model types with Kotlin's
default public visibility, but omits the explicit `public` modifier. Its public
configuration has no visibility option. A consumer with strict Kotlin
`explicitApi()` therefore fails while compiling generated model types. The
current plugin does not have a supported way to request explicit visibility;
the limitation and the inspected Pkl APIs are recorded in
[the generator visibility report](pkl-generator-explicit-api.md).

The guard acquires an exclusive OS file lock in the project directory before
bundle generation, cache restoration, or compilation consumes generated sources.
Gradle holds the lease through build completion, including work after the
publication task. A second Gradle invocation for that project fails at the guard
and can retry after the first invocation exits. A crash releases the OS lock.
Gradle's standard `clean` task in the project also acquires the lease. A lock
file can remain on disk after completion and should be left in place.

The guard rejects shared or nested output roots within a project. An output must
be a proper descendant of that project's build directory, itself physically
inside the project directory. Use separate build directories for separate
projects and checkouts. IDE indexing and other filesystem readers can observe
the short gap between moving the previous directory aside and installing the
new one. Keep external writers and cleanup tools away from output trees during
a build.

Staging directories are unique siblings. If a publisher exits before installing
a new tree, the next guarded invocation restores the backup. If both a result
and a backup exist, the result was installed and the backup can be removed.
Abandoned staging directories are ignored and can be removed when no Gradle
invocation is using the project. Atomic rename and exclusive OS locking are
required. The verification target is Linux with a local filesystem supporting
both operations.
