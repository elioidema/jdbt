package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.JdbtEngine
import java.nio.file.Path

class DagCommand : CliktCommand(name = "dag") {
    override fun help(context: Context): String = "Render the model dependency graph (tree, mermaid, or dot)"

    val projectDir by option("--project-dir", help = "Path to the project directory")
        .path(mustExist = true, canBeFile = false, canBeDir = true)
        .default(Path.of("."))

    val select by option("--select", "-s", help = "Select models to include").multiple()

    val exclude by option("--exclude", help = "Exclude models from graph").multiple()

    val format by option("--format", "-f", help = "Output format")
        .choice("tree", "mermaid", "dot")
        .default("tree")

    override fun run() {
        JdbtEngine.fromProject(projectDir).use { engine ->
            echo(engine.dag(select, exclude, format))
        }
    }
}
