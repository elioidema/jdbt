package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.JdbtEngine
import java.nio.file.Path

class ValidateCommand : CliktCommand(name = "validate") {
    override fun help(context: Context): String = "Statically validate project configuration, DAG, refs, sources, and templates"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val profilesDir by option("--profiles-dir", help = "Directory containing profiles.yml")
        .path(mustExist = true, canBeFile = false, canBeDir = true)

    val target by option("--target", "-t", help = "Target name from profiles.yml")

    override fun run() {
        JdbtEngine.fromProject(projectDir, profilesDir, target).use { engine ->
            val result = engine.validate()
            if (result.issues.isEmpty()) {
                echo("Validation passed with 0 errors and 0 warnings.")
                return
            }

            result.issues.forEach { issue ->
                echo("  [${issue.severity}] ${issue.location}: ${issue.message}")
            }
            echo("Validation finished: ${result.errors.size} error(s), ${result.warnings.size} warning(s).")

            if (!result.isValid) {
                throw PrintMessage("Project validation failed.", statusCode = 1, printError = true)
            }
        }
    }
}
