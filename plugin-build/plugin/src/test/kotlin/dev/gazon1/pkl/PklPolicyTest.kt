package dev.gazon1.pkl

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The policy of the evaluation, proved.
 *
 * The policy is what keeps the touch of the outside world small: the
 * approved variables are the ones the repository declares, a value classified
 * as a secret is refused outright, a value that has the SHAPE of a secret is
 * refused whatever it is called, and a diagnostic never prints a value.
 */
class PklPolicyTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a value in a diagnostic is replaced`() {
        val redacted =
            PklPolicy.redact(
                "the value https://example.supabase.co is not acceptable",
                mapOf("PUBLIC_ENDPOINT" to "https://example.supabase.co"),
            )

        assertTrue(!redacted.contains("https://example.supabase.co"), redacted)
        assertTrue(redacted.contains("<redacted>"), redacted)
    }

    @Test
    fun `a diagnostic without a value is left alone`() {
        val text = "Refusing to read resource `prop:user.name`"

        assertEquals(text, PklPolicy.redact(text, mapOf("NAME" to "value")))
    }

    @Test
    fun `a property named like a secret is found`() {
        val findings = PklPolicy.findSecretDeclarations(module("""apiKey: String = "a-value-that-looks-public""""))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("apiKey"), findings[0])
    }

    @Test
    fun `a property holding a secret shape is found`() {
        val findings =
            PklPolicy.findSecretDeclarations(
                module("""defaultModelId: String = "sk-0123456789abcdef0123""""),
            )

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("defaultModelId"), findings[0])
    }

    @Test
    fun `a public identifier is not a secret`() {
        val findings =
            PklPolicy.findSecretDeclarations(
                module("""supabaseProjectId: String = "abcdefghijklmnopqrst""""),
            )

        assertEquals(emptyList<String>(), findings)
    }

    @Test
    fun `a commented declaration is not a declaration`() {
        val findings = PklPolicy.findSecretDeclarations(module("""// apiKey: String = "sk-0123456789abcdef0123""""))

        assertEquals(emptyList<String>(), findings)
    }

    @Test
    fun `a module without a value is scanned for its name`() {
        val findings = PklPolicy.findSecretDeclarations(module("password: String\n"))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("password"), findings[0])
    }

    @Test
    fun `a public identifier passes the value scan`() {
        assertEquals(
            emptyList<String>(),
            PklPolicy.findSecretValues(mapOf("PUBLIC_ENDPOINT" to "https://example.supabase.co")),
        )
    }

    @Test
    fun `an OpenAI-style secret is refused`() {
        val findings = PklPolicy.findSecretValues(mapOf("PUBLIC_TOKEN" to "sk-0123456789abcdef01234567"))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("PUBLIC_TOKEN"), findings[0])
        assertTrue(findings[0].contains("OpenAI-style"), findings[0])
    }

    @Test
    fun `a GitHub token is refused`() {
        val findings = PklPolicy.findSecretValues(mapOf("PUBLIC_TOKEN" to "ghp_0123456789abcdefghijklmnop"))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("GitHub"), findings[0])
    }

    @Test
    fun `the value is not in the diagnostic`() {
        val secret = "sk-0123456789abcdef01234567"

        val findings = PklPolicy.findSecretValues(mapOf("PUBLIC_TOKEN" to secret))

        assertTrue(!findings.joinToString().contains(secret), findings.joinToString())
    }

    @Test
    fun `a computed value is checked like a written one`() {
        val data = Json.parseToJsonElement("""{"llm": {"key": "sk-0123456789abcdef01234567"}}""")

        val findings = PklPolicy.findSecretValuesInData(data)

        assertEquals(1, findings.size, findings.toString())
        assertTrue(!findings[0].contains("sk-0123456789abcdef01234567"), findings[0])
    }

    @Test
    fun `a value of the checkout's own file is trimmed`() {
        assertEquals(
            mapOf("approved.key" to "from-the-file"),
            PklPolicy.readProperties("approved.key=  from-the-file  \u000A"),
        )
    }

    @Test
    fun `the checkout's own file is read as a properties file`() {
        val local =
            PklPolicy.readProperties(
                listOf(
                    "a.equals=one",
                    "b.colon: two",
                    "c.space three",
                    "d.escaped=first\u005C:second",
                    "e.continued=one \u005C",
                    "    two",
                    "# a comment the channel must ignore",
                    "f.value=",
                ).joinToString("\u000A") + "\u000A",
            )

        assertEquals(
            mapOf(
                "a.equals" to "one",
                "b.colon" to "two",
                "c.space" to "three",
                "d.escaped" to "first:second",
                "e.continued" to "one two",
                "f.value" to "",
            ),
            local,
        )
    }

    @Test
    fun `a checkout without the file is an empty set of values`() {
        assertEquals(emptyMap<String, String>(), PklPolicy.readProperties(""))
    }

    // ── the keys of Supabase ───────────────────────────────────────────────────
    //
    // The keys of the new format are not JSON web tokens, and the shape of
    // the key says which one it is: the publishable key ships, and the secret
    // key never does. The legacy format says the same thing in the payload:
    // the anon key claims the publishable role, and every other role is a
    // secret.

    @Test
    fun `the secret key of the new Supabase format is refused`() {
        val secret = "sb_secret_abcdefghijklmnopqrst_1a2B3c4D5e6F7g8H9i0J1k2L3m4N5o6P7q8R9s0"

        val findings = PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to secret))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings[0].contains("PUBLIC_CLIENT_ID"), findings[0])
        assertTrue(!findings[0].contains(secret), findings[0])
    }

    @Test
    fun `the publishable key of the new Supabase format ships`() {
        val publishable = "sb_publishable_abcdefghijklmnopqrst_1a2B3c4D5e6F7g8H9i0J1k2L3m4N5o6P7q8R9s0"

        assertEquals(
            emptyList<String>(),
            PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to publishable)),
        )
    }

    @Test
    fun `the anon key of the legacy format ships`() {
        val anon =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJyb2xlIjoiYW5vbiJ9.c2lnbmF0dXJlLXZhbHVlLXZhbHVl"

        assertEquals(emptyList<String>(), PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to anon)))
    }

    @Test
    fun `the service-role key of the legacy format is refused`() {
        val service =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJyb2xlIjoic2VydmljZV9yb2xlIn0.c2lnbmF0dXJlLXZhbHVlLXZhbHVl"

        val findings = PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to service))

        assertEquals(1, findings.size, findings.toString())
        assertTrue(!findings[0].contains(service), findings[0])
    }

    @Test
    fun `a key of an unknown role is refused`() {
        val unknown =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJyb2xlIjoiYXV0aGVudGljYXRlZCJ9.c2lnbmF0dXJlLXZhbHVlLXZhbHVl"

        assertEquals(1, PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to unknown)).size)
    }

    @Test
    fun `a key with a malformed payload is refused`() {
        val malformed = "eyJhbGciOiJIUzI1NiJ9.bm90IGpzb24.c2lnbmF0dXJlLXZhbHVlLXZhbHVl"

        assertEquals(1, PklPolicy.findSecretValues(mapOf("PUBLIC_CLIENT_ID" to malformed)).size)
    }

    /** A module of the test, as a file the scan reads. */
    private fun module(text: String): File {
        val file = File(dir, "Module.pkl")
        file.writeText(text)
        return file
    }
}
