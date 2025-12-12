package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.execution.Compiler
import io.jdbt.execution.ModelExecutor
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.createDirectories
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

            // Use ModelExecutor for shared logic
            val executor = ModelExecutor(projectDir)
            val result = executor.processModels(select, exclude) { echo(it) }

            if (result.selectedModels.isEmpty()) {
                echo("No models selected. Exiting.")
                return
            }

            // Compile models
            val engine = TemplateEngine(result.macros)
            val compiler = Compiler(engine, result.defaultSchema)
            val compiledSql = compiler.compile(result.allModels, result.selectedModels)

            // Write compiled SQL to target/compiled/<project_name>/models/
            val targetDir = projectDir.resolve("target/compiled/${result.projectName}/models")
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
