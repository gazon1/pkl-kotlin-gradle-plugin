# Pkl evaluation policy

| Owner | Contract |
| --- | --- |
| Plugin | Launch the official evaluator and Kotlin generator with a selected Java toolchain and an explicit process environment. Disable Pkl projects, network and package imports, arbitrary JVM properties, and reads outside the module root. |
| Plugin | Reject recognized secret declarations and values in the inputs and evaluated JSON. Redact approved values and recognizable credentials from Pkl diagnostics. Treat code generation as a channel for public data. |
| Consumer | Declare environment names and their public classification in `PklCodegenSpec.environment`. Each declaration can name one fallback key in the optional Java properties file selected by `propertiesFile`. Use Gradle providers for declarations sourced from build configuration. |
| Consumer | Own the Pkl modules, application constraints, fallback file location and keys, and synthetic policy fixtures with their expectations. |

With an empty environment declaration, the child receives an empty environment. The plugin
resolves declared host variables at task input discovery. A nonempty environment value wins
over the matching property. Property values are trimmed. Absent or empty inputs resolve to an
empty string for an approved name, so the Pkl module can decide whether the value is required.
Undeclared names are absent. Names reserved by the JVM or platform launcher cannot be approved.

Only the effective approved values enter the generation fingerprint. A change to an unused
property or to an unapproved host variable leaves the output reusable. The plugin validates
effective values before exposing them as task inputs. Secret recognition is a guard against
accidental inclusion, so consumers must supply only public data. The inherited recognition of
client-side JWTs claiming the `anon` role classifies their shape for publication purposes. It
does not authenticate tokens.

The fixture runner takes a consumer-owned JSON manifest and Pkl files. Fixture values are
synthetic and independent of production environment and property providers. The manifest
can exercise positive and negative evaluation, generator resource restrictions, and removed
modules. Gradle reports fixture names and mismatch categories.
