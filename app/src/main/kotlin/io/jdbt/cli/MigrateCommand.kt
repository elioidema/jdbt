package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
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

    private val revert by
            option("--revert", help = "Revert all migrations by restoring .original files")
                    .flag(default = false)

    // Track macro signatures: name -> argCount
    private val migratedMacros = mutableMapOf<String, Int>()

    open fun log(message: String) {
        echo(message)
    }

    override fun run() {
        if (revert) {
            revertMigrations()
            return
        }

        log("Migrating JDBT project in $projectDir")

        val projectParser = ProjectParser()
        var migratedMacrosCount = 0
        var totalMacroFiles = 0

        // Try to load project config, but continue if it doesn't exist
        val config =
                try {
                    projectParser.parseProjectConfig(projectDir)
                } catch (e: IllegalArgumentException) {
                    log("No dbt_project.yml found, scanning resource directories only")
                    null
                }

        // 1. Migrate Macros from project directories (if config exists)
        if (config != null) {
            val macroDirs = config.macroPaths.map { projectDir.resolve(it) }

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
        }

        // 2. Also scan resource directories if they exist (for DBT macro integration)
        val resourceDirs =
                listOf(
                        projectDir.resolve("app/src/main/resources/default"),
                        projectDir.resolve("app/src/main/resources/adapters")
                )

        resourceDirs.filter { it.exists() }.forEach { resourceDir ->
            log("Scanning resource directory: $resourceDir")
            resourceDir
                    .toFile()
                    .walk()
                    .filter { it.isFile && it.extension == "sql" && !it.name.endsWith(".original") }
                    .forEach { file ->
                        totalMacroFiles++
                        if (migrateMacroFile(file.toPath())) {
                            migratedMacrosCount++
                        }
                    }
        }

        log(
                "Macro migration complete. Scanned $totalMacroFiles files, migrated $migratedMacrosCount files."
        )

        // 3. Migrate Models (only if we have a project config and migrated macros)
        if (config != null && migratedMacros.isNotEmpty()) {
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

    /** Revert all migrations by restoring .original files. */
    private fun revertMigrations() {
        log("Reverting migrations in $projectDir")
        var revertedCount = 0

        // Scan all directories for .original files
        val allDirs = mutableListOf<Path>()

        // Add project directories if they exist
        try {
            val projectParser = ProjectParser()
            val config = projectParser.parseProjectConfig(projectDir)
            allDirs.addAll(config.macroPaths.map { projectDir.resolve(it) })
            allDirs.addAll(config.modelPaths.map { projectDir.resolve(it) })
        } catch (e: IllegalArgumentException) {
            // No project config, that's okay
        }

        // Add resource directories
        allDirs.add(projectDir.resolve("app/src/main/resources/default"))
        allDirs.add(projectDir.resolve("app/src/main/resources/adapters"))

        allDirs.filter { it.exists() }.forEach { dir ->
            dir.toFile().walk().filter { it.isFile && it.name.endsWith(".original") }.forEach {
                    originalFile ->
                val targetFile =
                        originalFile
                                .toPath()
                                .resolveSibling(originalFile.name.removeSuffix(".original"))

                // Copy .original back to the main file
                originalFile.toPath().copyTo(targetFile, overwrite = true)
                log("Restored: ${targetFile.fileName}")

                // Delete the .original file
                originalFile.delete()
                revertedCount++
            }
        }

        log("Revert complete. Restored $revertedCount files.")
    }

    // Returns true if file was modified
    fun migrateMacroFile(file: Path): Boolean {
        // Check if file should be skipped
        if (shouldSkipFile(file)) {
            log("Skipping file (materialization/test): ${file.name}")
            return false
        }

        val content = file.readText()
        var newContent = content
        var modified = false

        // Step 1: Apply DBT preprocessing (adapter.dispatch, run_hooks, etc.)
        val preprocessed = preprocessDbtMacro(content, file)
        if (preprocessed != content) {
            newContent = preprocessed
            modified = true
            log("Applied DBT preprocessing to: ${file.name}")
        }

        // Step 2: Apply naming convention (default__ or postgres__ prefix)
        val withNaming = applyNamingConvention(newContent, file)
        if (withNaming != newContent) {
            newContent = withNaming
            modified = true
            log("Applied naming convention to: ${file.name}")
        }

        // Step 3: Handle default arguments (existing functionality)
        // Updated regex to handle whitespace control: {%- macro ... -%}
        val macroRegex = Regex("""\{%-?\s*macro\s+(\w+)\s*\(([^)]*)\)\s*-?%\}""")

        macroRegex.findAll(newContent).forEach { matchResult ->
            val fullMatch = matchResult.value
            val macroName = matchResult.groupValues[1]
            val argsString = matchResult.groupValues[2]

            if (argsString.contains("=")) {
                // Determine new arg count
                val (newSignature, setStatements, argCount) = transformMacro(argsString)

                // Track this macro for model migration
                migratedMacros[macroName] = argCount

                if (!modified) {
                    // Only backup once
                    modified = true
                }

                val newMacroDef = "{% macro $macroName($newSignature) %}\n$setStatements"
                newContent = newContent.replace(fullMatch, newMacroDef)
                log("Migrated default arguments: $macroName in ${file.name}")
            }
        }

        if (modified) {
            backupFile(file)
            file.writeText(newContent)
            return true
        }
        return false
    }

    /**
     * Preprocess DBT macro content to make it JDBT-compatible. This handles:
     * 1. adapter.dispatch() replacement
     * 2. run_hooks() removal
     * 3. config.get() simplification
     * 4. Additional DBT runtime function removal
     *
     * NOTE: statement() blocks are now fully supported and preserved.
     */
    private fun preprocessDbtMacro(content: String, filePath: Path): String {
        var result = content

        // 1. Replace adapter.dispatch() with direct calls
        result = replaceAdapterDispatch(result, filePath)

        // 2. Remove run_hooks() calls
        result = removeRunHooks(result)

        // 3. statement() blocks are now supported - no need to remove them

        // 4. Simplify config.get() calls
        result = simplifyConfigGet(result)

        // 5. Remove additional DBT runtime functions
        result = removeRuntimeFunctions(result)

        // 6. Remove loop control statements (break, continue) - not supported by Jinjava
        result = removeLoopControlStatements(result)

        return result
    }

    /**
     * Replace adapter.dispatch('macro_name', 'dbt') with direct macro calls. Uses file path to
     * determine if it should call default__ or postgres__ variant.
     */
    private fun replaceAdapterDispatch(content: String, filePath: Path): String {
        val isPostgres =
                filePath.toString().contains("adapters${Path.of("").fileSystem.separator}postgres")
        val prefix = if (isPostgres) "postgres__" else "default__"

        // Pattern: adapter.dispatch('macro_name', 'dbt')
        val dispatchPattern = """adapter\.dispatch\(['"](\w+)['"],\s*['"]dbt['"]\)""".toRegex()

        return dispatchPattern.replace(content) { match ->
            val macroName = match.groupValues[1]
            // If this is a dispatch wrapper macro, call the prefixed version
            // Otherwise, keep the base name (it will be prefixed later)
            prefix + macroName
        }
    }

    /** Remove run_hooks() calls entirely. */
    private fun removeRunHooks(content: String): String {
        // Pattern: {{ run_hooks(...) }}
        val hooksPattern = """\{\{\s*run_hooks\([^}]*\)\s*\}\}""".toRegex()
        return hooksPattern.replace(content, "")
    }

    /**
     * Remove {% call statement('name') %}...{% endcall %} blocks entirely. These are DBT runtime
     * features for executing SQL and capturing results.
     */
    private fun removeStatementBlocks(content: String): String {
        // Pattern: {% call statement(...) %}INNER{% endcall %}
        val statementPattern =
                """\{%\s*call\s+statement\([^)]*\)\s*-?%\}(.*?)\{%-?\s*endcall\s*-?%\}""".toRegex(
                        RegexOption.DOT_MATCHES_ALL
                )

        return statementPattern.replace(content, "")
    }

    /** Simplify config.get('key', default) to just config.get('key') or remove if not critical. */
    private fun simplifyConfigGet(content: String): String {
        // For now, just remove sql_header config calls as they're not supported
        var result = content

        // Pattern: {%- set sql_header = config.get('sql_header', none) -%}
        val sqlHeaderPattern =
                """\{%-?\s*set\s+sql_header\s*=\s*config\.get\(['"]sql_header['"],\s*none\)\s*-?%\}""".toRegex()
        result = sqlHeaderPattern.replace(result, "")

        // Pattern: {{ sql_header if sql_header is not none }}
        val sqlHeaderUsagePattern =
                """\{\{\s*sql_header\s+if\s+sql_header\s+is\s+not\s+none\s*\}\}""".toRegex()
        result = sqlHeaderUsagePattern.replace(result, "")

        return result
    }

    /**
     * Remove additional DBT runtime functions that aren't supported in JDBT. Note: exceptions.* and
     * log() are kept as they can be implemented as simple Jinja functions.
     */
    private fun removeRuntimeFunctions(content: String): String {
        var result = content

        // Remove entire lines with {{ return(load_result(...)) }}
        val loadResultReturnPattern =
                """\{\{\s*return\(load_result\([^)]*\)[^}]*\)\s*\}\}""".toRegex()
        result = loadResultReturnPattern.replace(result, "")

        // Remove standalone load_result() calls - returns empty list
        val loadResultPattern = """load_result\([^)]*\)""".toRegex()
        result = loadResultPattern.replace(result, "[]")

        // Remove adapter.verify_database() calls
        val verifyDatabasePattern = """adapter\.verify_database\([^)]*\)""".toRegex()
        result = verifyDatabasePattern.replace(result, "")

        // Remove adapter.quote_as_configured() - replace with simple quote()
        val quoteAsConfiguredPattern = """adapter\.quote_as_configured\(([^)]+)\)""".toRegex()
        result =
                quoteAsConfiguredPattern.replace(result) { match ->
                    "adapter.quote(${match.groupValues[1]})"
                }

        // Remove adapter.get_column_schema_from_query() calls - returns empty list
        val getColumnSchemaPattern = """adapter\.get_column_schema_from_query\([^)]*\)""".toRegex()
        result = getColumnSchemaPattern.replace(result, "[]")

        // Keep log() and exceptions.* - they can be implemented as simple Jinja functions
        // No removal needed

        // Remove run_query() calls
        val runQueryPattern = """\{%\s*do\s+run_query\([^)]*\)\s*%\}""".toRegex()
        result = runQueryPattern.replace(result, "")

        // Remove api.Column() calls - replace with simple dict
        val apiColumnPattern = """api\.Column\(\*([^)]+)\)""".toRegex()
        result = apiColumnPattern.replace(result) { match -> "dict(${match.groupValues[1]})" }

        return result
    }

    /** Remove loop control statements (break, continue) which are not supported by Jinjava. */
    private fun removeLoopControlStatements(content: String): String {
        var result = content

        // Remove {% break %} and {%- break -%}
        val breakPattern = """\{%-?\s*break\s*-?%\}""".toRegex()
        result = breakPattern.replace(result, "")

        // Remove {% continue %} and {%- continue -%}
        val continuePattern = """\{%-?\s*continue\s*-?%\}""".toRegex()
        result = continuePattern.replace(result, "")

        return result
    }

    /**
     * Check if a file should be skipped during migration. Skip files in materializations/ directory
     * or containing {% materialization %} blocks.
     */
    private fun shouldSkipFile(file: Path): Boolean {
        val pathStr = file.toString()

        // Skip materialization directories
        if (pathStr.contains("materializations${Path.of("").fileSystem.separator}")) {
            return true
        }

        // Skip test-related macros
        if (pathStr.contains("generic_test_sql") || pathStr.contains("unit_test_sql")) {
            return true
        }

        // Check file content for materialization blocks
        val content = file.readText()
        if (content.contains("{% materialization")) {
            return true
        }

        return false
    }

    /**
     * Apply naming convention based on file path. ONLY applies prefix to macros that already start
     * with default__ or postgres__ in the original file. This prevents prefixing wrapper macros
     * that call the implementation macros.
     */
    private fun applyNamingConvention(content: String, filePath: Path): String {
        val pathStr = filePath.toString()
        val prefix =
                when {
                    pathStr.contains("adapters${Path.of("").fileSystem.separator}postgres") ->
                            "postgres__"
                    pathStr.contains(
                            "${Path.of("").fileSystem.separator}default${Path.of("").fileSystem.separator}"
                    ) -> "default__"
                    else -> return content // No prefix for user macros
                }

        // Pattern: {% macro macro_name(args) %}
        val macroDefPattern = """(\{%\s*macro\s+)(\w+)(\s*\([^)]*\)\s*%\})""".toRegex()

        return macroDefPattern.replace(content) { match ->
            val macroName = match.groupValues[2]

            // ONLY prefix if the macro name already starts with default__ or postgres__
            // This means it's an implementation macro, not a wrapper
            if (macroName.startsWith("default__") || macroName.startsWith("postgres__")) {
                // Already has correct prefix, keep it
                match.value
            } else {
                // This is a wrapper macro (like "cast" that calls "default__cast")
                // Don't add prefix to wrapper macros
                match.value
            }
        }
    }

    private fun backupFile(file: Path) {
        val backupFile = file.resolveSibling("${file.name}.original")
        if (!backupFile.exists()) {
            file.copyTo(backupFile)
            log("Created backup: ${backupFile.name}")
        }
    }

    private fun transformMacro(argsString: String): Triple<String, String, Int> {
        val args = parseArguments(argsString)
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

    /**
     * Parse macro arguments, handling nested quotes properly. Example: delimiter_text="','" should
     * be parsed as one argument.
     */
    private fun parseArguments(argsString: String): List<String> {
        val args = mutableListOf<String>()
        var current = StringBuilder()
        var inQuotes = false
        var quoteChar = ' '
        var i = 0

        while (i < argsString.length) {
            val ch = argsString[i]

            when {
                // Handle quote characters
                (ch == '"' || ch == '\'') -> {
                    if (!inQuotes) {
                        inQuotes = true
                        quoteChar = ch
                        current.append(ch)
                    } else if (ch == quoteChar) {
                        // Check if it's escaped
                        if (i > 0 && argsString[i - 1] == '\\') {
                            current.append(ch)
                        } else {
                            inQuotes = false
                            current.append(ch)
                        }
                    } else {
                        // Different quote char while in quotes - just append
                        current.append(ch)
                    }
                }
                // Handle comma separator (only outside quotes)
                ch == ',' && !inQuotes -> {
                    if (current.isNotEmpty()) {
                        args.add(current.toString().trim())
                        current = StringBuilder()
                    }
                }
                // Regular character
                else -> {
                    current.append(ch)
                }
            }
            i++
        }

        // Add last argument
        if (current.isNotEmpty()) {
            args.add(current.toString().trim())
        }

        return args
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
