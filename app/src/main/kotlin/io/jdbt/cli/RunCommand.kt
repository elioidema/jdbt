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
import io.jdbt.execution.ModelSelector
import io.jdbt.execution.Runner
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ProfileParser
import io.jdbt.parser.ProjectParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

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

    override fun run() {
        try {
            echo("Program arguments: ${currentContext.originalArgv.joinToString(" ")}")
            echo("Running JDBT project in $projectDir")
            echo("Absolute path: ${projectDir.toAbsolutePath()}")

            val projectParser = ProjectParser()
            val config = projectParser.parseProjectConfig(projectDir)

            echo("Project: ${config.name} version ${config.version}")

            // Load macros
            val macroParser = MacroParser()
            val macroDirs = config.macroPaths.map { projectDir.resolve(it) }
            val macros = macroParser.loadMacros(macroDirs)
            echo("Loaded ${macros.size} macros")

            // Parse models
            val modelParser = ModelParser(macros)
            val models =
                    config.modelPaths.flatMap { path ->
                        val modelDir = projectDir.resolve(path)
                        if (modelDir.toFile().exists()) {
                            modelDir.listDirectoryEntries("*.sql").map {
                                modelParser.parseModel(it)
                            }
                        } else {
                            emptyList()
                        }
                    }

            echo("Found ${models.size} models")

            // Apply model selection
            val selector = ModelSelector(models, projectDir)
            val selectedModels = selector.select(select, exclude)

            if (select.isNotEmpty() || exclude.isNotEmpty()) {
                echo("Selected ${selectedModels.size} models after applying filters")
                if (selectedModels.isEmpty()) {
                    echo("No models selected. Exiting.")
                    return
                }
            }

            if (visualizeDag) {
                val visualizer = DagVisualizer()
                visualizer.visualize(selectedModels)
            }

            // Parse profiles
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir)
            val profileName = config.profile
            val profile = profiles[profileName]

            // Setup Runner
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
                            // Fallback mock
                            object : DatabaseAdapter {
                                override fun execute(sql: String): Int {
                                    echo("Executing SQL: $sql")
                                    return 0
                                }
                                override fun executeQuery(sql: String): List<Map<String, Any>> =
                                        emptyList()
                                override fun addComment(
                                        objectType: String,
                                        objectName: String,
                                        comment: String
                                ) {
                                    echo("Adding comment to $objectName: $comment")
                                }
                                override fun createSchemaIfNotExists(schema: String) {
                                    echo("Creating schema if not exists: $schema")
                                }
                                override fun getDefaultSchema(): String? = null
                                override fun getAdapterName(): String = "mock"
                            }
                        }
                    } else {
                        // Fallback mock
                        object : DatabaseAdapter {
                            override fun execute(sql: String): Int {
                                echo("Executing SQL: $sql")
                                return 0
                            }
                            override fun executeQuery(sql: String): List<Map<String, Any>> =
                                    emptyList()
                            override fun addComment(
                                    objectType: String,
                                    objectName: String,
                                    comment: String
                            ) {
                                echo("Adding comment to $objectName: $comment")
                            }
                            override fun createSchemaIfNotExists(schema: String) {
                                echo("Creating schema if not exists: $schema")
                            }
                            override fun getDefaultSchema(): String? = null
                            override fun getAdapterName(): String = "mock"
                        }
                    }

            val engine = TemplateEngine(macros, adapter.getAdapterName())
            val runner = Runner(adapter, engine, logSql)

            runner.run(models, selectedModels)

            echo("Run complete!")
        } catch (e: Exception) {
            echo("Error: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }
}
