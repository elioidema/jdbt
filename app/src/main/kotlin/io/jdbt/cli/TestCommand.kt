package io.jdbt.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.path
import io.jdbt.execution.DatabaseAdapter
import io.jdbt.execution.JdbcDatabaseAdapter
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ProfileParser
import io.jdbt.parser.ProjectParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

class TestCommand : CliktCommand(name = "test", help = "Run tests defined in the project") {
    val projectDir by
            option("--project-dir", help = "Path to the project directory")
                    .path(mustExist = true, canBeFile = false, canBeDir = true)
                    .default(Path.of("."))

    override fun run() {
        try {
            echo("Running tests in $projectDir")

            val projectParser = ProjectParser()
            val config = projectParser.parseProjectConfig(projectDir)

            // Parse tests
            val modelParser = ModelParser()
            val tests =
                    config.testPaths.flatMap { path ->
                        val testDir = projectDir.resolve(path)
                        if (testDir.toFile().exists()) {
                            testDir.listDirectoryEntries("*.sql").map { modelParser.parseModel(it) }
                        } else {
                            emptyList()
                        }
                    }

            echo("Found ${tests.size} tests")

            // Parse profiles
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir)
            val profileName = config.profile
            val profile = profiles[profileName]

            // Setup Adapter
            val adapter: DatabaseAdapter =
                    if (profile != null) {
                        val targetName = profile.target
                        val targetConfig = profile.outputs[targetName]
                        if (targetConfig != null) {
                            echo(
                                    "Using profile: $profileName, target: $targetName (${targetConfig.type})"
                            )
                            JdbcDatabaseAdapter(targetConfig, projectDir)
                        } else {
                            // Fallback mock
                            object : DatabaseAdapter {
                                override fun execute(sql: String): Int = 0
                                override fun executeQuery(sql: String): List<Map<String, Any>> {
                                    echo("Executing Test SQL: $sql")
                                    return emptyList()
                                }
                                override fun addComment(
                                        objectType: String,
                                        objectName: String,
                                        comment: String
                                ) {}
                                override fun createSchemaIfNotExists(schema: String) {}
                                override fun getDefaultSchema(): String? = null
                                override fun getAdapterName(): String = "mock"
                            }
                        }
                    } else {
                        // Fallback mock
                        object : DatabaseAdapter {
                            override fun execute(sql: String): Int = 0
                            override fun executeQuery(sql: String): List<Map<String, Any>> {
                                echo("Executing Test SQL: $sql")
                                return emptyList()
                            }
                            override fun addComment(
                                    objectType: String,
                                    objectName: String,
                                    comment: String
                            ) {}
                            override fun createSchemaIfNotExists(schema: String) {}
                            override fun getDefaultSchema(): String? = null
                            override fun getAdapterName(): String = "mock"
                        }
                    }

            val engine = TemplateEngine()

            // Build context (need to know about models to resolve refs in tests)
            // For now, we just scan models to build the context map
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
            val context = models.associate { it.name to it.name }

            var passed = 0
            var failed = 0

            tests.forEach { test ->
                echo("Running test: ${test.name}")
                val renderedSql = engine.render(test.rawSql, context)

                val results = adapter.executeQuery(renderedSql)
                if (results.isEmpty()) {
                    echo("PASS: ${test.name}")
                    passed++
                } else {
                    echo("FAIL: ${test.name} (returned ${results.size} rows)")
                    failed++
                }
            }

            echo("Done. PASS=$passed FAIL=$failed")
            if (failed > 0) {
                throw com.github.ajalt.clikt.core.PrintMessage("Tests failed", 1)
            }
        } catch (e: Exception) {
            if (e !is com.github.ajalt.clikt.core.PrintMessage) {
                echo("Error: ${e.message}")
                e.printStackTrace()
            }
            throw e
        }
    }
}
