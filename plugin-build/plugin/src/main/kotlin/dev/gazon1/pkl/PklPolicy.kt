package dev.gazon1.pkl

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.StringReader
import java.util.Base64
import java.util.Properties

/**
 * The configuration cannot be evaluated under the policy.
 *
 * The message names the variable or the file, because a build that stops
 * with "the policy failed" and no name sends the reader looking in the
 * wrong place.
 */
internal class PklPolicyException(
    message: String,
) : RuntimeException(message)

/**
 * The policy of the evaluation, as RULES.
 *
 * The policy says what the evaluation may read and what it must refuse, and
 * it was a Python script once. It is Kotlin now, and it is still ONE place:
 * every task that evaluates a configuration goes through these functions, and
 * the check task proves them against the fixtures.
 *
 * The rules, in full:
 *
 * - the process that evaluates the configuration starts with an environment
 *   that holds the APPROVED variables and nothing else;
 * - the approved names are DECLARED in the repository, and a name nobody
 *   reviewed is a name nobody read;
 * - a value whose classification is `secret` is refused;
 * - a declaration that is named like a secret, or that holds a value shaped
 *   like one, is refused BEFORE the evaluation runs;
 * - the evaluated configuration is checked the same way, recursively: a value
 *   that is COMPUTED is exactly the value the application ends up reading;
 * - the generated tree holds what the modules declare, and nothing else.
 */
internal object PklPolicy {
    /**
     * The names that are a secret by their own name.
     *
     * The words are matched as words and not as substrings of anything: a
     * property called `tokenBudget` is a budget, and a property called
     * `apiKey` is a secret whatever it holds.
     */
    private val SECRET_NAME_WORDS: List<String> =
        listOf(
            "secret",
            "password",
            "passwd",
            "privatekey",
            "apikey",
            "accesstoken",
            "refreshtoken",
            "servicerolekey",
            "credential",
            "signingkey",
        )

    /**
     * The shapes that are a secret by their own value.
     *
     * The shape is the evidence, not the name: a value that LOOKS like a key
     * is refused even when the property that holds it is named politely.
     */
    private val SECRET_VALUE_PATTERNS: List<Pair<String, Regex>> =
        listOf(
            "a private key" to Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
            "an OpenAI-style secret key" to Regex("""\bsk-[A-Za-z0-9]{16,}\b"""),
            "a GitHub token" to Regex("""\bgh[pousr]_[A-Za-z0-9]{20,}\b"""),
            "an AWS access key id" to Regex("""\bAKIA[0-9A-Z]{16}\b"""),
            "a Google API key" to Regex("""\bAIza[0-9A-Za-z_\-]{20,}"""),
            "a Google OAuth client secret" to Regex("""\bGOCSPX-[A-Za-z0-9_\-]{10,}\b"""),
            "a Supabase secret key" to Regex("""\bsb_secret_[A-Za-z0-9_\-]{16,}\b"""),
            "a JSON web token" to Regex("""\beyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}"""),
            "a Slack token" to Regex("""\bxox[baprs]-[A-Za-z0-9-]{10,}"""),
            "a long hexadecimal secret" to Regex("""\b[0-9a-fA-F]{40,}\b"""),
        )

    /**
     * The role a PUBLISHABLE Supabase key claims in its payload.
     *
     * The anon key and the service-role key are both JSON web tokens, so the
     * shape alone cannot tell them apart — and the shape is all the scan has
     * when it looks at a value. The payload says which one it is: the anon
     * key claims the `anon` role, and the service-role key claims
     * `service_role`.
     *
     * So a token is allowed exactly when it claims the publishable role, and
     * a token that claims any other role — or none — is refused. A key that
     * is publishable stays; a key that is not never reaches the output.
     */
    private const val PUBLISHABLE_JWT_ROLE = "anon"

    /**
     * The shape of a value that is a secret, or null when it is not one.
     *
     * The shape is the evidence, and the shape scan has ONE exception: a
     * JSON web token that claims the publishable role is the publishable key
     * of a Supabase project. It ships in every copy of the application and it
     * is meant to be read — and the payload says so, which is more than the
     * shape does.
     *
     * The NEW format of the Supabase keys says the same thing in the shape of
     * the key: `sb_publishable_...` ships and `sb_secret_...` never does.
     * The secret one is refused wherever the others are refused — the value
     * of an approved variable, a declaration of a module, and the evaluated
     * configuration alike.
     */
    fun secretShape(value: String): String? {
        if (isPublishableToken(value)) {
            return null
        }
        return SECRET_VALUE_PATTERNS.firstOrNull { (_, pattern) -> pattern.containsMatchIn(value) }?.first
    }

    /**
     * The role a JSON web token claims, or null when it claims none.
     *
     * The payload of a token is base64url without padding. A value that is
     * not a token, or a token whose payload cannot be read, claims no role:
     * the caller then treats it as a secret, which is the safe direction.
     */
    fun jwtRole(value: String): String? {
        val parts = value.split('.')
        if (parts.size != 3) {
            return null
        }
        val payload = parts[1]
        val decoded =
            try {
                Base64.getUrlDecoder().decode(padBase64(payload))
            } catch (error: IllegalArgumentException) {
                return null
            }
        val claims =
            try {
                PklJson.parseText(String(decoded, Charsets.UTF_8))
            } catch (error: Exception) {
                null
            } ?: return null
        if (claims !is JsonObject) {
            return null
        }
        val role = claims["role"]
        return (role as? JsonPrimitive)?.content
    }

    /**
     * Whether a JSON web token is a PUBLISHABLE key.
     *
     * A token that claims the `anon` role is the publishable key of a
     * Supabase project: it ships in every copy of the application and it is
     * meant to be read. A token that claims any other role — the service-role
     * key claims `service_role` — is a secret, and a token that claims no role
     * at all is treated as one too: a key nobody can classify is a key nobody
     * may ship.
     */
    fun isPublishableToken(value: String): Boolean = jwtRole(value) == PUBLISHABLE_JWT_ROLE

    /** The padding a base64url payload needs to be decoded. */
    private fun padBase64(payload: String): String = payload + "=".repeat((4 - payload.length % 4) % 4)

    /**
     * A declaration of a Pkl module: the name, the type, and the string value
     * when the declaration has one.
     *
     * The type may hold anything but `=` and a newline — a constraint such as
     * `String(length > 0)` is part of the declaration and not of the value.
     */
    private val DECLARATION: Regex =
        Regex(
            """^\s*(?<name>[A-Za-z_][A-Za-z0-9_]*)\s*:\s*[^=\n]+?(?:\s*=\s*"(?<value>(?:[^"\\]|\\.)*)")?\s*$""",
        )

    /** The declaration of a Pkl module: `module com.example.Name`. */
    private val MODULE: Regex = Regex("""^\s*module\s+([A-Za-z_][\w.]*)""", RegexOption.MULTILINE)

    fun readProperties(text: String): Map<String, String> {
        val properties =
            try {
                Properties().apply { load(StringReader(text)) }
            } catch (_: IllegalArgumentException) {
                throw PklPolicyException("The Pkl environment properties file contains an invalid escape.")
            }
        return properties.entries.associate { (key, value) -> key.toString() to value.toString().trim() }
    }

    /**
     * The diagnostics of a failed evaluation, without the values of the
     * approved variables.
     *
     * A diagnostic that quotes a value puts the value into a log, a build
     * scan and a test report. The values are replaced by a marker, and
     * everything else is left alone.
     */
    fun redact(
        text: String,
        values: Map<String, String>,
    ): String {
        var result = text
        values.values.filter(String::isNotEmpty).sortedByDescending(String::length).forEach { value ->
            val escaped = JsonPrimitive(value).toString().removeSurrounding("\"")
            result = result.replace(value, "<redacted>").replace(escaped, "<redacted>")
        }
        SECRET_VALUE_PATTERNS.forEach { (_, pattern) ->
            result = pattern.replace(result, "<redacted>")
        }
        return result
    }

    /**
     * The declarations of a module that look like a secret.
     *
     * Two shapes count: a NAME that says the value is a secret, and a VALUE
     * that has the shape of one. A public identifier — a client id, a project
     * id — is neither, and it stays.
     */
    fun findSecretDeclarations(file: File): List<String> {
        val findings = mutableListOf<String>()
        val text = file.readText()
        text.lines().forEachIndexed { index, line ->
            val number = index + 1
            val stripped = line.trim()
            if (stripped.isEmpty() || stripped.startsWith("//")) {
                return@forEachIndexed
            }
            val match = DECLARATION.find(line) ?: return@forEachIndexed
            val name = match.groups["name"]?.value ?: return@forEachIndexed
            val value = match.groups["value"]?.value

            val lowered = name.lowercase().replace("_", "")
            if (SECRET_NAME_WORDS.any { lowered.contains(it) }) {
                findings +=
                    "$file:$number: the property '$name' is named like a secret — a secret never " +
                    "reaches a generated source file, a build cache entry or a build scan"
            }

            if (value == null) {
                return@forEachIndexed
            }
            val shape = secretShape(value)
            if (shape != null) {
                findings += "$file:$number: the property '$name' holds $shape"
            }
        }
        return findings
    }

    /**
     * The approved variables whose VALUE looks like a secret.
     *
     * The classification says what a variable is FOR, and it does not make a
     * key-shaped value a public identifier. The finding names the variable
     * and the shape, and never the value: a diagnostic that quotes the value
     * would put the secret into a log, a build scan and a test report.
     */
    fun findSecretValues(values: Map<String, String>): List<String> =
        values.mapNotNull { (name, value) ->
            val shape = secretShape(value)
            shape?.let {
                "the environment variable '$name' holds $it — a secret never reaches a " +
                    "generated source file, a build cache entry or a build scan"
            }
        }

    /**
     * Every string value inside an evaluated configuration, checked for secrets.
     *
     * The source scan and the environment scan both look at text that was
     * written by hand. A value that is COMPUTED — concatenated, interpolated,
     * assembled from several approved variables, or produced by an imported
     * module — is neither, and it is exactly the value the application ends
     * up reading. The evaluated configuration is that value, so it is checked
     * here, recursively, across every object and every collection in it.
     */
    fun findSecretValuesInData(data: JsonElement): List<String> {
        val findings = mutableListOf<String>()

        fun walk(node: JsonElement) {
            when (node) {
                is JsonPrimitive -> {
                    if (!node.isString) {
                        return
                    }
                    val value = node.content
                    val shape = secretShape(value)
                    if (shape != null) {
                        findings +=
                            "a value in the evaluated configuration holds $shape — a secret " +
                            "never reaches a generated source file, a build cache entry or a build scan"
                    }
                }

                is JsonObject -> {
                    node.values.forEach { walk(it) }
                }

                is JsonArray -> {
                    node.forEach { walk(it) }
                }
            }
        }

        walk(data)
        return findings
    }

    /**
     * The class the generator writes for a module.
     *
     * The generator derives the class name from the module name: the last
     * segment of it. A module that declares no name has none to derive, and
     * the generator names it after its file — so the check skips it rather
     * than guessing.
     */
    fun moduleClassName(file: File): String? {
        val match = MODULE.find(file.readText()) ?: return null
        return match.groupValues[1].substringAfterLast('.')
    }

    /**
     * The generated tree holds what the modules declare.
     *
     * A generation that wrote SOME of the Kotlin is not a generation: the
     * missing class is a value the application can no longer read, and a
     * build that accepted it would compile a configuration that is not the
     * one the schema declares. The names are counted, not collected: two
     * modules may declare classes of the same name in different packages,
     * and one of them missing is still a missing class.
     */
    fun verifyGeneratedOutput(
        modules: List<File>,
        outputDir: File,
    ) {
        val expectedNames = modules.mapNotNull { moduleClassName(it) }
        val expected = expectedNames.groupingBy { it }.eachCount()

        val generatedFiles = outputDir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
        val generated = generatedFiles.groupingBy { it.name }.eachCount()

        val problems = mutableListOf<String>()
        expected.forEach { (className, count) ->
            if ((generated[className + ".kt"] ?: 0) < count) {
                problems +=
                    "the generation wrote no $className.kt — the generated tree does not hold the " +
                    "class a module declares"
            }
        }
        val expectedBasenames = expected.keys.map { it + ".kt" }.toSet()
        generated.keys.sorted().forEach { basename ->
            if (basename !in expectedBasenames) {
                problems +=
                    "$basename: an unexpected Kotlin file in the generated tree — a renamed or " +
                    "removed module left stale output behind"
            }
        }
        generated.forEach { (basename, count) ->
            val expectedCount = expected[basename.removeSuffix(".kt")] ?: 0
            if (count > expectedCount) {
                problems +=
                    "$basename: the generation wrote it $count times, expected $expectedCount — " +
                    "a duplicate class in the generated tree"
            }
        }
        if (problems.isNotEmpty()) {
            throw PklPolicyException(problems.joinToString("\n"))
        }
    }
}
