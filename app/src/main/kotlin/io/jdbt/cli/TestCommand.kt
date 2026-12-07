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
import io.jdbt.model.TestStatus
import java.nio.file.Path

class TestCommand : CliktCommand(name = "test") {
    override fun help(context: Context): String = "Run singular SQL tests and YAML schema tests (not_null, unique, accepted_values, relationships)"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val profilesDir by option("--profiles-dir", help = "Directory containing profiles.yml")
        .path(mustExist = true, canBeFile = false, canBeDir = true)

    val target by option("--target", "-t", help = "Target name from profiles.yml")

    val select by option("--select", "-s", help = "Filter tests by model selection").multiple()

    val exclude by option("--exclude", help = "Exclude models from testing").multiple()

    val vars by option("--vars", help = "Variables as JSON or YAML mapping")

    val logSql by option("--log-sql", help = "Log executed test SQL").flag(default = false)

    override fun run() {
        val parsedVars = CliVarParser.parseVars(vars)

        JdbtEngine.fromProject(projectDir, profilesDir, target).use { engine ->
            val summary = engine.test(
                select = select,
                exclude = exclude,
                variables = parsedVars,
                logSql = logSql
            )

            summary.results.forEach { res ->
                val detail = when (res.status) {
                    TestStatus.PASS -> ""
                    TestStatus.FAIL -> " (${res.failingRows} failing row(s))"
                    TestStatus.ERROR -> " (${res.error?.message ?: "error"})"
                }
                echo("  [${res.status}] [${res.kind}] ${res.name}$detail [${res.durationMs} ms]")
            }
            echo(
                "Done in ${summary.totalDurationMs} ms. " +
                    "PASS=${summary.passed} FAIL=${summary.failed} ERROR=${summary.errors}"
            )

            if (!summary.isSuccess) {
                throw PrintMessage("Tests failed.", statusCode = 1, printError = true)
            }
        }
    }
}
