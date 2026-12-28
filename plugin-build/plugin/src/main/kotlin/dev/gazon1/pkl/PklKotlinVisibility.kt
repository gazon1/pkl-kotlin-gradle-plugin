package dev.gazon1.pkl

import java.io.File

/** Adds deliberate public visibility to declarations emitted by Pkl's Kotlin generator. */
internal object PklKotlinVisibility {
    private val typeDeclaration =
        Regex(
            """(?m)^(\h*)((?:(?:data|enum|sealed|abstract|open|annotation|value)\h+)*)(class|object|interface|typealias)\b""",
        )

    fun makeApiVisibilityExplicit(output: File) {
        output
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val source = file.readText()
                val updated =
                    typeDeclaration.replace(source) { match ->
                        val indentation = match.groupValues[1]
                        val modifiers = match.groupValues[2]
                        val declaration = match.groupValues[3]
                        "$indentation${modifiers}public $declaration"
                    }
                if (updated != source) file.writeText(updated)
            }
    }
}
