package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.execution.DagVisualizer
import io.jdbt.execution.DatabaseAdapter
import io.jdbt.execution.JdbcDatabaseAdapter
import io.jdbt.execution.ModelExecutor
import io.jdbt.execution.Runner
import io.jdbt.parser.ProfileParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path

class RunCommand : CliktCommand(name = "run", help = "Run the models") {
    val projectDir by
            option("--project-dir", help = "Path to the project directory")
                    .path(mustExist = true, canBeFile = false, canBeDir = true)
                    .default(Path.of("."))
    val visualizeDag by
            option("--visualize-dag", help = "Visualize the DAG in the CLI").flag(default = false)
    val select by
            option(
                            "--select",
                            "-s",
                            help =
                                    "Specify models to run. Supports wildcards, graph operators (+, @), and selector methods (tag:, path:, config.)"
                    )
                    .multiple()
    val exclude by option("--exclude", help = "Specify models to exclude from the run").multiple()
    val logSql by option("--log-sql", help = "Log executed SQL to console").flag(default = false)
    val listMacros by
            option("--list-macros", help = "List all macros used during execution")
                    .flag(default = false)

    override fun run() {
        try {
            echo("Program arguments: ${currentContext.originalArgv.joinToString(" ")}")
            echo("Running JDBT project in $projectDir")
            echo("Absolute path: ${projectDir.toAbsolutePath()}")

            // Use ModelExecutor for shared logic
            val executor = ModelExecutor(projectDir)
            val result = executor.processModels(select, exclude) { echo(it) }

            if (result.selectedModels.isEmpty()) {
                echo("No models selected. Exiting.")
                return
            }

            if (visualizeDag) {
                val visualizer = DagVisualizer()
                visualizer.visualize(result.selectedModels)
            }

            // Parse profiles for database connection
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir)
            val profileName = result.projectName // Use project name for profile lookup
            val profile = profiles[profileName]

            // Setup database adapter
            val adapter: DatabaseAdapter =
                    if (profile != null) {
                        val targetName = profile.target
                        val targetConfig = profile.outputs[targetName]
                        if (targetConfig != null) {
                            echo(
                                    "Using profile: $profileName, target: $targetName (${targetConfig.type})"
                            )
                            echo(
                                    "Connecting to ${targetConfig.host}:${targetConfig.port}/${targetConfig.dbname} as ${targetConfig.user}"
                            )
                            JdbcDatabaseAdapter(targetConfig, projectDir)
                        } else {
                            createMockAdapter()
                        }
                    } else {
                        createMockAdapter()
                    }

            val statementExecutor = io.jdbt.templating.StatementExecutor(adapter)
            val engine = TemplateEngine(result.macros, adapter.getAdapterName(), statementExecutor)
            val runner = Runner(adapter, engine, logSql)

            runner.run(result.allModels, result.selectedModels)

            echo("Run complete!")

            // List used macros if requested
            if (listMacros) {
                val usedMacros = engine.getUsedMacros().sorted()
                echo("\n=== Macros Used (${usedMacros.size}) ===")
                usedMacros.forEach { macroName ->
                    // Find the macro to get its source
                    val macro = result.macros.find { it.name == macroName }
                    if (macro != null) {
                        echo("  - $macroName (${macro.path})")
                    } else {
                        echo("  - $macroName")
                    }
                }
            }
        } catch (e: Exception) {
            echo("Error: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }

    private fun createMockAdapter(): DatabaseAdapter {
        return object : DatabaseAdapter {
            private var inTx = false

            override fun execute(sql: String): Int {
                echo("Executing SQL: $sql")
                return 0
            }
            override fun executeQuery(sql: String): List<Map<String, Any>> = emptyList()
            override fun addComment(objectType: String, objectName: String, comment: String) {
                echo("Adding comment to $objectName: $comment")
            }
            override fun createSchemaIfNotExists(schema: String) {
                echo("Creating schema if not exists: $schema")
            }
            override fun getDefaultSchema(): String? = null
            override fun getAdapterName(): String = "mock"

            override fun beginTransaction() {
                inTx = true
                echo("BEGIN TRANSACTION")
            }
            override fun commit() {
                inTx = false
                echo("COMMIT")
            }
            override fun rollback() {
                inTx = false
                echo("ROLLBACK")
            }
            override fun isInTransaction(): Boolean = inTx
        }
    }
}
