package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.parser.ProjectParser
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

open class MigrateCommand :
        CliktCommand(name = "migrate", help = "Migrate DBT macros to JDBT format") {
    val projectDir by
            option("--project-dir", help = "Path to the project directory")
                    .path(mustExist = true, canBeFile = false, canBeDir = true)
                    .default(Path.of("."))

    // Track macro signatures: name -> argCount
    private val migratedMacros = mutableMapOf<String, Int>()

    open fun log(message: String) {
        echo(message)
    }

    override fun run() {
        log("Migrating JDBT project in $projectDir")

        val projectParser = ProjectParser()
        val config = projectParser.parseProjectConfig(projectDir)

        // 1. Migrate Macros
        val macroDirs = config.macroPaths.map { projectDir.resolve(it) }
        var migratedMacrosCount = 0
        var totalMacroFiles = 0

        macroDirs.filter { it.exists() }.forEach { macroDir ->
            macroDir.listDirectoryEntries("*.sql").forEach { file ->
                if (!file.name.endsWith(".original")) {
                    totalMacroFiles++
                    if (migrateMacroFile(file)) {
                        migratedMacrosCount++
                    }
                }
            }
        }
        log(
                "Macro migration complete. Scanned $totalMacroFiles files, migrated $migratedMacrosCount files."
        )

        // 2. Migrate Models
        if (migratedMacros.isNotEmpty()) {
            log("Scanning models for updates to: ${migratedMacros.keys}")
            val modelDirs = config.modelPaths.map { projectDir.resolve(it) }
            var migratedModelsCount = 0
            var totalModelFiles = 0

            modelDirs.filter { it.exists() }.forEach { modelDir ->
                modelDir.toFile().walk().filter { it.isFile && it.extension == "sql" }.forEach {
                        file ->
                    if (!file.name.endsWith(".original")) {
                        totalModelFiles++
                        if (migrateModelFile(file.toPath())) {
                            migratedModelsCount++
                        }
                    }
                }
            }
            log(
                    "Model migration complete. Scanned $totalModelFiles files, updated $migratedModelsCount files."
            )
        }
    }

    // Returns true if file was modified
    fun migrateMacroFile(file: Path): Boolean {
        val content = file.readText()
        val macroRegex = Regex("""\{%\s*macro\s+(\w+)\s*\(([^)]*)\)\s*%\}""")

        var newContent = content
        var modified = false

        macroRegex.findAll(content).forEach { matchResult ->
            val fullMatch = matchResult.value
            val macroName = matchResult.groupValues[1]
            val argsString = matchResult.groupValues[2]

            if (argsString.contains("=")) {
                // Determine new arg count
                val (newSignature, setStatements, argCount) = transformMacro(argsString)

                // Track this macro for model migration
                migratedMacros[macroName] = argCount

                if (!modified) {
                    backupFile(file)
                }

                val newMacroDef = "{% macro $macroName($newSignature) %}\n$setStatements"
                newContent = newContent.replace(fullMatch, newMacroDef)
                modified = true
                log("Migrated macro definition: $macroName in ${file.name}")
            }
        }

        if (modified) {
            file.writeText(newContent)
            return true
        }
        return false
    }

    private fun backupFile(file: Path) {
        val backupFile = file.resolveSibling("${file.name}.original")
        if (!backupFile.exists()) {
            file.copyTo(backupFile)
            log("Created backup: ${backupFile.name}")
        }
    }

    private fun transformMacro(argsString: String): Triple<String, String, Int> {
        val args = argsString.split(",").map { it.trim() }
        val newArgs = mutableListOf<String>()
        val setStatements = StringBuilder()

        args.forEach { arg ->
            if (arg.contains("=")) {
                val parts = arg.split("=", limit = 2)
                val name = parts[0].trim()
                val defaultValue = parts[1].trim()

                newArgs.add(name)
                setStatements.append(
                        "    {%- set $name = $name if $name is not none else $defaultValue -%}\n"
                )
            } else {
                newArgs.add(arg)
            }
        }

        return Triple(newArgs.joinToString(", "), setStatements.toString().trimEnd(), newArgs.size)
    }

    // Returns true if file was modified
    fun migrateModelFile(file: Path): Boolean {
        var content = file.readText()
        var modified = false

        migratedMacros.forEach { (macroName, expectedArgCount) ->
            // Regex to find calls: macroName(args)
            val callRegex = Regex("""\b$macroName\s*\((.*?)\)""")

            // Better approach using replace
            content =
                    callRegex.replace(content) { matchResult ->
                        val argsContent = matchResult.groupValues[1]
                        val currentArgs =
                                if (argsContent.isBlank()) emptyList()
                                else argsContent.split(",").filter { it.isNotBlank() }

                        if (currentArgs.size < expectedArgCount) {
                            val missingCount = expectedArgCount - currentArgs.size
                            val appendString = (1..missingCount).joinToString(", ") { "none" }
                            val newArgsContent =
                                    if (argsContent.isBlank()) appendString
                                    else "$argsContent, $appendString"
                            modified = true
                            "$macroName($newArgsContent)"
                        } else {
                            matchResult.value // no change
                        }
                    }
        }

        if (modified) {
            backupFile(file)
            file.writeText(content)
            log("Updated macro calls in model: ${file.name}")
            return true
        }
        return false
    }
}
