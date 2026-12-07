package io.jdbt.parser

import io.jdbt.model.Macro
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.slf4j.LoggerFactory

/**
 * Parses user-defined Jinja2 macros from configured macro directories.
 *
 * Preserves the full macro parameter signature (including default values such as `precision=2`),
 * allowing Jinjava to evaluate default arguments natively without any migration step.
 */
class MacroParser {
    private val logger = LoggerFactory.getLogger(MacroParser::class.java)

    fun loadMacros(macroDirs: List<Path>): List<Macro> {
        val macroMap = linkedMapOf<String, Macro>()

        for (dir in macroDirs) {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) continue

            Files.walk(dir).use { stream ->
                stream.asSequence()
                    .filter { Files.isRegularFile(it) && it.extension.equals("sql", ignoreCase = true) }
                    .sorted()
                    .forEach { file ->
                        try {
                            parseMacroFile(file).forEach { macro ->
                                macroMap[macro.name] = macro
                            }
                        } catch (e: Exception) {
                            logger.warn("Failed to parse macro file {}: {}", file, e.message)
                        }
                    }
            }
        }

        return macroMap.values.toList()
    }

    fun parseMacroFile(file: Path): List<Macro> = parseMacroContent(file.readText(), file)

    fun parseMacroContent(content: String, sourcePath: Path): List<Macro> {
        val macros = mutableListOf<Macro>()
        val startPattern = Regex("""(?s)\{%-?\s*macro\s+(\w+)\s*\((.*?)\)\s*-?%\}""")
        val endPattern = Regex("""\{%-?\s*endmacro\s*-?%\}""")

        var cursor = 0
        while (cursor < content.length) {
            val startMatch = startPattern.find(content, cursor) ?: break
            val name = startMatch.groupValues[1]
            val rawSignature = startMatch.groupValues[2].trim()
            val argNames = splitArguments(rawSignature)
                .map { it.substringBefore("=").trim() }
                .filter { it.isNotEmpty() }

            val bodyStart = startMatch.range.last + 1
            val endMatch = endPattern.find(content, bodyStart) ?: break
            val body = content.substring(bodyStart, endMatch.range.first).trim()

            macros.add(
                Macro(
                    name = name,
                    arguments = argNames,
                    body = body,
                    path = sourcePath,
                    rawSignature = rawSignature
                )
            )
            cursor = endMatch.range.last + 1
        }

        return macros
    }

    private fun splitArguments(rawSignature: String): List<String> {
        if (rawSignature.isBlank()) return emptyList()
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var parenDepth = 0

        for (i in rawSignature.indices) {
            val ch = rawSignature[i]
            val escaped = i > 0 && rawSignature[i - 1] == '\\'
            when {
                ch == '\'' && !inDouble && !escaped -> {
                    inSingle = !inSingle
                    current.append(ch)
                }
                ch == '"' && !inSingle && !escaped -> {
                    inDouble = !inDouble
                    current.append(ch)
                }
                ch == '(' && !inSingle && !inDouble -> {
                    parenDepth++
                    current.append(ch)
                }
                ch == ')' && !inSingle && !inDouble -> {
                    parenDepth = (parenDepth - 1).coerceAtLeast(0)
                    current.append(ch)
                }
                ch == ',' && !inSingle && !inDouble && parenDepth == 0 -> {
                    parts.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            parts.add(current.toString().trim())
        }
        return parts
    }
}
