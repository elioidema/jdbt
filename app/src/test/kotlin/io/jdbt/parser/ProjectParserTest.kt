package io.jdbt.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class ProjectParserTest {

    @Test
    fun `should parse valid dbt_project yml`(@TempDir tempDir: Path) {
        val dbtProjectContent = """
            name: 'my_dbt_project'
            version: '1.0.0'
            profile: 'default'
            model-paths: ['models']
            seed-paths: ['seeds']
            test-paths: ['tests']
            analysis-paths: ['analyses']
            macro-paths: ['macros']
            snapshot-paths: ['snapshots']
            target-path: 'target'
            clean-targets: ['target', 'dbt_packages', 'logs']
            models:
              my_dbt_project:
                example:
                  +materialized: view
        """.trimIndent()

        val projectFile = tempDir.resolve("dbt_project.yml")
        projectFile.writeText(dbtProjectContent)

        val parser = ProjectParser()
        val config = parser.parseProjectConfig(tempDir)

        assertEquals("my_dbt_project", config.name)
        assertEquals("1.0.0", config.version)
        assertEquals("default", config.profile)
        assertEquals(listOf("models"), config.modelPaths)
        assertEquals(mapOf("my_dbt_project" to mapOf("example" to mapOf("+materialized" to "view"))), config.models)
    }
}
