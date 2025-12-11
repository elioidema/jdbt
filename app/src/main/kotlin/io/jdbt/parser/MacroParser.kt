package io.jdbt.parser

import io.jdbt.model.Macro
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.streams.asSequence

/**
 * Parser for DBT-style macros.
 *
 * Loads macro files from configured macro directories and extracts macro definitions using Jinja2
 * {% macro %} syntax.
 */
class MacroParser {

    /**
     * Load all macros from the specified directories.
     *
     * @param macroDirs List of directories to search for macro files
     * @return List of parsed Macro objects
     */
    fun loadMacros(macroDirs: List<Path>): List<Macro> {
        val macros = mutableListOf<Macro>()

        for (dir in macroDirs) {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) {
                continue
            }

            Files.walk(dir)
                    .asSequence()
                    .filter { Files.isRegularFile(it) && it.extension == "sql" }
                    .forEach { file ->
                        try {
                            macros.addAll(parseMacroFile(file))
                        } catch (e: Exception) {
                            println("Warning: Failed to parse macro file $file: ${e.message}")
                        }
                    }
        }

        return macros
    }

    /**
     * Parse a single macro file and extract all macro definitions.
     *
     * A file can contain multiple macros. Each macro is defined as: {% macro name(arg1,
     * arg2='default') %} body {% endmacro %}
     *
     * @param file Path to the macro file
     * @return List of Macro objects found in the file
     */
    fun parseMacroFile(file: Path): List<Macro> {
        val content = file.readText()
        val macros = mutableListOf<Macro>()

        // Regex to match macro definitions
        // Captures: macro name, arguments (optional), and body
        val macroPattern =
                Regex(
                        """\{%\s*macro\s+(\w+)\s*\(([^)]*)\)\s*%\}(.*?)\{%\s*endmacro\s*%\}""",
                        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
                )

        macroPattern.findAll(content).forEach { match ->
            val name = match.groupValues[1]
            val argsString = match.groupValues[2].trim()
            val body = match.groupValues[3].trim()

            // Parse arguments (handle both positional and default values)
            val arguments =
                    if (argsString.isNotEmpty()) {
                        argsString.split(",").map { it.trim().split("=")[0].trim() }.filter {
                            it.isNotEmpty()
                        }
                    } else {
                        emptyList()
                    }

            macros.add(Macro(name, arguments, body, file))
        }

        return macros
    }
}
