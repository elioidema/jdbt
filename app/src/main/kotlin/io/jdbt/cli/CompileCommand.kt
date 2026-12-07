package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.JdbtEngine
import java.nio.file.Path

class CompileCommand : CliktCommand(name = "compile") {
    override fun help(context: Context): String = "Compile SQL models to target/compiled without executing them"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val profilesDir by option("--profiles-dir", help = "Directory containing profiles.yml")
        .path(mustExist = true, canBeFile = false, canBeDir = true)

    val target by option("--target", "-t", help = "Target name from profiles.yml")

    val select by option("--select", "-s", help = "Select models to compile").multiple()

    val exclude by option("--exclude", help = "Exclude models from compilation").multiple()

    val vars by option("--vars", help = "Variables as JSON or YAML mapping")

    override fun run() {
        val parsedVars = CliVarParser.parseVars(vars)

        JdbtEngine.fromProject(projectDir, profilesDir, target).use { engine ->
            val result = engine.compile(
                select = select,
                exclude = exclude,
                variables = parsedVars,
                writeToTarget = true
            )

            result.compiledSql.keys.forEach { modelName ->
                echo("Compiled $modelName -> target/compiled/${result.projectName}/models/$modelName.sql")
            }
            echo("Compilation complete: ${result.compiledSql.size} model(s) compiled.")
        }
    }
}
