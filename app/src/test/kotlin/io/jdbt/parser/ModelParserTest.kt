package io.jdbt.parser

import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ModelParserTest {

    @Test
    fun `should recursively load models and merge dbt_project and inline configs`(@TempDir tempDir: Path) {
        tempDir.resolve("dbt_project.yml").writeText(
            """
            name: 'demo'
            version: '1.0.0'
            profile: 'demo'
            model-paths: ['models']
            models:
              demo:
                +materialized: view
                +tags: ['project_tag']
                marts:
                  +materialized: table
            """.trimIndent()
        )

        val staging = tempDir.resolve("models/staging").createDirectories()
        staging.resolve("stg_users.sql").writeText(
            """
            SELECT * FROM {{ source('raw', 'users') }}
            """.trimIndent()
        )

        val marts = tempDir.resolve("models/marts").createDirectories()
        marts.resolve("dim_users.sql").writeText(
            """
            {{ config(alias='users_dim', tags=['core']) }}
            SELECT * FROM {{ ref('stg_users') }}
            """.trimIndent()
        )

        val projectParser = ProjectParser()
        val projectConfig = projectParser.parseProjectConfig(tempDir)
        val modelParser = ModelParser(TemplateEngine(), projectParser)
        val models = modelParser.loadModels(tempDir, projectConfig).associateBy { it.name }

        assertEquals(2, models.size)

        val stg = models["stg_users"]!!
        assertEquals("view", stg.materialized)
        assertEquals(setOf("raw" to "users"), stg.sources)
        assertEquals("models/staging/stg_users.sql", stg.relativePath)

        val dim = models["dim_users"]!!
        assertEquals("table", dim.materialized)
        assertEquals("users_dim", dim.alias)
        assertEquals(setOf("stg_users"), dim.refs)
        assertEquals(listOf("project_tag", "core"), dim.tags)
    }
}
