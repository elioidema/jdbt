package io.jdbt.parser

import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ProjectParserTest {

    @Test
    fun `should parse dbt_project yml and resolve hierarchical model configs`(@TempDir tempDir: Path) {
        tempDir.resolve("dbt_project.yml").writeText(
            """
            name: 'acme_analytics'
            version: '2.0.0'
            profile: 'acme'
            model-paths: ['models']
            vars:
              currency: 'EUR'
            models:
              acme_analytics:
                +materialized: view
                +tags: ['base']
                marts:
                  +materialized: table
                  +schema: marts
                  +tags: ['core']
                  fct_orders:
                    +alias: orders_fact
                    +tags: ['finance']
            """.trimIndent()
        )

        val parser = ProjectParser()
        val config = parser.parseProjectConfig(tempDir)

        assertEquals("acme_analytics", config.name)
        assertEquals("acme", config.profile)
        assertEquals("EUR", config.vars["currency"])

        val stagingCfg = parser.resolveModelProjectConfig(config, listOf("staging"), "stg_orders")
        assertEquals("view", stagingCfg["materialized"])
        assertEquals(listOf("base"), stagingCfg["tags"])

        val martCfg = parser.resolveModelProjectConfig(config, listOf("marts"), "fct_orders")
        assertEquals("table", martCfg["materialized"])
        assertEquals("marts", martCfg["schema"])
        assertEquals("orders_fact", martCfg["alias"])
        assertEquals(listOf("base", "core", "finance"), martCfg["tags"])
    }
}
