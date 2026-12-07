package io.jdbt.cli

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.model.Macro
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ProjectParser
import java.nio.file.Path

class ListMacrosCommand : CliktCommand(name = "list-macros") {
    override fun help(context: Context): String = "List all user-defined SQL macros in the project"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val format by option("--format", "-f", help = "Output format")
        .choice("table", "json", "csv")
        .default("table")

    override fun run() {
        val config = ProjectParser().parseProjectConfig(projectDir)
        val macroDirs = config.macroPaths.map { projectDir.resolve(it) }
        val macros = MacroParser().loadMacros(macroDirs)

        when (format) {
            "table" -> printTable(macros)
            "json" -> printJson(macros)
            "csv" -> printCsv(macros)
        }
    }

    private fun printTable(macros: List<Macro>) {
        if (macros.isEmpty()) {
            echo("No user macros found.")
            return
        }

        val nameWidth = maxOf(12, macros.maxOf { it.name.length })
        val sigWidth = maxOf(12, macros.maxOf { it.rawSignature.length })
        val pathWidth = maxOf(12, macros.maxOf { relativePath(it.path).length })

        echo("%-${nameWidth}s  %-${sigWidth}s  %-${pathWidth}s".format("Name", "Signature", "Source"))
        echo("-".repeat(nameWidth + sigWidth + pathWidth + 4))
        macros.forEach { macro ->
            echo("%-${nameWidth}s  %-${sigWidth}s  %-${pathWidth}s".format(macro.name, macro.rawSignature, relativePath(macro.path)))
        }
        echo("\nTotal: ${macros.size} macro(s)")
    }

    private fun printJson(macros: List<Macro>) {
        val mapper = ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
        val payload = macros.map { macro ->
            mapOf(
                "name" to macro.name,
                "signature" to macro.rawSignature,
                "arguments" to macro.arguments,
                "source" to relativePath(macro.path)
            )
        }
        echo(mapper.writeValueAsString(payload))
    }

    private fun printCsv(macros: List<Macro>) {
        echo("Name,Signature,Source")
        macros.forEach { macro ->
            val escapedSig = macro.rawSignature.replace("\"", "\"\"")
            echo("${macro.name},\"$escapedSig\",\"${relativePath(macro.path)}\"")
        }
    }

    private fun relativePath(path: Path): String = try {
        projectDir.toAbsolutePath().relativize(path.toAbsolutePath()).toString().replace("\\", "/")
    } catch (_: IllegalArgumentException) {
        path.toString()
    }
}
