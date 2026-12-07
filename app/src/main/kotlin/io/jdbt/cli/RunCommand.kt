package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.JdbtEngine
import io.jdbt.model.ModelStatus
import java.nio.file.Path

class RunCommand : CliktCommand(name = "run") {
    override fun help(context: Context): String = "Execute SQL models in DAG dependency order"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val profilesDir by option("--profiles-dir", help = "Directory containing profiles.yml")
        .path(mustExist = true, canBeFile = false, canBeDir = true)

    val target by option("--target", "-t", help = "Target name from profiles.yml")

    val select by option(
        "--select",
        "-s",
        help = "Select models (names, wildcards, +, @, tag:, path:, config., source:, comma intersection)"
    ).multiple()

    val exclude by option("--exclude", help = "Exclude models matching selector").multiple()

    val fullRefresh by option("--full-refresh", help = "Rebuild incremental models from scratch")
        .flag(default = false)

    val failFast by option("--fail-fast", help = "Stop immediately on the first failing model")
        .flag(default = false)

    val vars by option("--vars", help = "Variables as JSON or YAML mapping (e.g. '{\"env\": \"prod\"}')")

    val logSql by option("--log-sql", help = "Log executed SQL statements").flag(default = false)

    val visualizeDag by option("--visualize-dag", help = "Print the DAG before running")
        .flag(default = false)

    override fun run() {
        val parsedVars = CliVarParser.parseVars(vars)

        JdbtEngine.fromProject(projectDir, profilesDir, target).use { engine ->
            if (visualizeDag) {
                echo(engine.dag(select, exclude, format = "tree"))
                echo("")
            }

            val summary = engine.run(
                select = select,
                exclude = exclude,
                fullRefresh = fullRefresh,
                failFast = failFast,
                variables = parsedVars,
                logSql = logSql
            )

            echo(
                "Run finished for '${summary.projectName}' " +
                    "[target=${summary.targetName}, dialect=${summary.dialectName}] " +
                    "in ${summary.totalDurationMs} ms"
            )
            summary.results.forEach { res ->
                val rowsInfo = res.rowCount?.let { " ($it rows)" } ?: ""
                val msg = res.message?.let { " - $it" } ?: ""
                echo("  [${res.status}] ${res.modelName} -> ${res.relation} (${res.materialized})$rowsInfo [${res.durationMs} ms]$msg")
            }
            echo("Summary: PASS=${summary.succeeded} SKIP=${summary.skipped} ERROR=${summary.failed}")

            if (!summary.isSuccess) {
                throw PrintMessage("Run completed with ${summary.failed} failed model(s).", statusCode = 1, printError = true)
            }
        }
    }
}
