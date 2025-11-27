package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.execution.DatabaseAdapter
import io.jdbt.execution.Runner
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ProfileParser
import io.jdbt.parser.ProjectParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

class RunCommand : CliktCommand(name = "run", help = "Run the models") {
    val projectDir by option("--project-dir", help = "Path to the project directory").path(mustExist = true, canBeFile = false, canBeDir = true).default(Path.of("."))

    override fun run() {
        try {
            echo("Running JDBT project in $projectDir")
            echo("Absolute path: ${projectDir.toAbsolutePath()}")

            val projectParser = ProjectParser()
            val config = projectParser.parseProjectConfig(projectDir)
            
            echo("Project: ${config.name} version ${config.version}")

            // Parse models
            val modelParser = ModelParser()
            val models = config.modelPaths.flatMap { path ->
                val modelDir = projectDir.resolve(path)
                if (modelDir.toFile().exists()) {
                    modelDir.listDirectoryEntries("*.sql").map { modelParser.parseModel(it) }
                } else {
                    emptyList()
                }
            }

            echo("Found ${models.size} models")

            // Parse profiles
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir)
            val profileName = config.profile
            val profile = profiles[profileName]
            
            if (profile == null) {
                echo("Warning: Profile '$profileName' not found in profiles.yml")
            } else {
                val targetName = profile.target
                val targetConfig = profile.outputs[targetName]
                if (targetConfig != null) {
                    echo("Using profile: $profileName, target: $targetName (${targetConfig.type})")
                    echo("Connecting to ${targetConfig.host}:${targetConfig.port}/${targetConfig.dbname} as ${targetConfig.user}")
                }
            }

            // Setup Runner
            // TODO: Implement real DatabaseAdapter based on profile
            val adapter = object : DatabaseAdapter {
                override fun execute(sql: String) {
                    echo("Executing SQL: $sql")
                }
                override fun executeQuery(sql: String): List<Map<String, Any>> {
                    return emptyList()
                }
            }
            
            val engine = TemplateEngine()
            val runner = Runner(adapter, engine)
            
            runner.run(models)
            
            echo("Run complete!")
        } catch (e: Exception) {
            echo("Error: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }
}
