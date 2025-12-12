package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ProjectParser
import java.nio.file.Paths

/** Command to list all loaded macros with their sources and categories. */
class ListMacrosCommand :
        CliktCommand(name = "list-macros", help = "List all loaded macros with their sources") {

    private val projectDir by
            option("--project-dir", help = "Path to the DBT project directory")
                    .path(mustExist = true, canBeFile = false)
                    .default(Paths.get("."))

    private val category by
            option("--category", "-c", help = "Filter by category")
                    .choice("system", "default", "adapter", "user", "all")
                    .default("all")

    private val format by
            option("--format", "-f", help = "Output format")
                    .choice("table", "json", "csv")
                    .default("table")

    override fun run() {
        val projectParser = ProjectParser()
        val config = projectParser.parseProjectConfig(projectDir)
        val macroDirs = config.macroPaths.map { projectDir.resolve(it) }
        val macroParser = MacroParser()
        val macros = macroParser.loadMacrosWithMetadata(macroDirs)

        val filtered =
                when (category) {
                    "all" -> macros
                    else -> macros.filter { it.category == category }
                }

        when (format) {
            "table" -> printTable(filtered)
            "json" -> printJson(filtered)
            "csv" -> printCsv(filtered)
        }
    }

    private fun printTable(macros: List<MacroParser.MacroMetadata>) {
        if (macros.isEmpty()) {
            println("No macros found.")
            return
        }

        // Calculate column widths
        val categoryWidth = maxOf(8, macros.maxOf { it.category.length })
        val nameWidth = maxOf(20, macros.maxOf { it.macro.name.length })
        val pathWidth = maxOf(30, macros.maxOf { it.sourcePath.length })
        val argsWidth = maxOf(10, macros.maxOf { it.macro.arguments.joinToString(", ").length })

        // Print header
        println(
                "%-${categoryWidth}s  %-${nameWidth}s  %-${pathWidth}s  %-${argsWidth}s".format(
                        "Category",
                        "Name",
                        "Source Path",
                        "Arguments"
                )
        )
        println("-".repeat(categoryWidth + nameWidth + pathWidth + argsWidth + 6))

        // Print rows
        macros.forEach { meta ->
            println(
                    "%-${categoryWidth}s  %-${nameWidth}s  %-${pathWidth}s  %-${argsWidth}s".format(
                            meta.category,
                            meta.macro.name,
                            meta.sourcePath,
                            meta.macro.arguments.joinToString(", ")
                    )
            )
        }

        println("\nTotal: ${macros.size} macros")
    }

    private fun printJson(macros: List<MacroParser.MacroMetadata>) {
        println("[")
        macros.forEachIndexed { index, meta ->
            println("  {")
            println("    \"name\": \"${meta.macro.name}\",")
            println("    \"category\": \"${meta.category}\",")
            println("    \"sourcePath\": \"${meta.sourcePath}\",")
            println("    \"arguments\": [${meta.macro.arguments.joinToString(", ") { "\"$it\"" }}]")
            print("  }")
            if (index < macros.size - 1) println(",") else println()
        }
        println("]")
    }

    private fun printCsv(macros: List<MacroParser.MacroMetadata>) {
        println("Category,Name,Source Path,Arguments")
        macros.forEach { meta ->
            println(
                    "${meta.category},${meta.macro.name},${meta.sourcePath},\"${meta.macro.arguments.joinToString(", ")}\""
            )
        }
    }
}
