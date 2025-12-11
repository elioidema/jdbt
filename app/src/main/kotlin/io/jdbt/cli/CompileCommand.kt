package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.execution.Compiler
import io.jdbt.execution.ModelSelector
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ProfileParser
import io.jdbt.parser.ProjectParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

class CompileCommand :
        CliktCommand(name = "compile", help = "Compile models without executing them") {
    val projectDir by
            option("--project-dir", help = "Path to the project directory")
                    .path(mustExist = true, canBeFile = false, canBeDir = true)
                    .default(Path.of("."))
    val select by
            option(
                            "--select",
                            "-s",
                            help =
                                    "Specify models to compile. Supports wildcards, graph operators (+, @), and selector methods (tag:, path:, config.)"
                    )
                    .multiple()
    val exclude by
            option("--exclude", help = "Specify models to exclude from compilation").multiple()

    override fun run() {
        try {
            echo("Compiling JDBT project in $projectDir")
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

            // Get default schema from profile (if available)
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir)
            val profileName = config.profile
            val profile = profiles[profileName]
            val defaultSchema =
                    profile?.let { p ->
                        val targetName = p.target
                        p.outputs[targetName]?.schema
                    }

            // Compile models
            val engine = TemplateEngine(macros)
            val compiler = Compiler(engine, defaultSchema)
            val compiledSql = compiler.compile(models, selectedModels)

            // Write compiled SQL to target/compiled/<project_name>/models/
            val targetDir = projectDir.resolve("target/compiled/${config.name}/models")
            targetDir.createDirectories()

            compiledSql.forEach { (modelName, sql) ->
                val outputFile = targetDir.resolve("$modelName.sql")
                outputFile.writeText(sql)
                echo("Compiled ${modelName} -> ${outputFile.toAbsolutePath()}")
            }

            echo("Compilation complete! Compiled ${compiledSql.size} models to $targetDir")
        } catch (e: Exception) {
            echo("Error: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }
}
