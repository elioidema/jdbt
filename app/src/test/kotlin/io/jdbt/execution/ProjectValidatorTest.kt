package io.jdbt.execution

import io.jdbt.config.DbtProjectConfig
import io.jdbt.config.SourceRegistry
import io.jdbt.model.DbtModel
import io.jdbt.parser.ParsedSchemas
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProjectValidatorTest {

    private fun loaded(models: List<DbtModel>): ModelExecutor.LoadedProject =
        ModelExecutor.LoadedProject(
            projectDir = Path.of("."),
            projectConfig = DbtProjectConfig(name = "demo", profile = "demo"),
            macros = emptyList(),
            schemas = ParsedSchemas(SourceRegistry(), emptyList(), emptyList()),
            allModels = models,
            selectedModels = models,
            targetName = "dev",
            profileOutput = null
        )

    @Test
    fun `should pass for valid DAG`() {
        val m1 = DbtModel("a", Path.of("a.sql"), "SELECT 1", config = mapOf("materialized" to "table"))
        val m2 = DbtModel("b", Path.of("b.sql"), "SELECT * FROM {{ ref('a') }}", refs = setOf("a"))

        val result = ProjectValidator().validate(loaded(listOf(m1, m2)))
        assertTrue(result.isValid)
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun `should catch missing refs, invalid incremental strategy, cycles, and warn on undeclared sources`() {
        val m1 = DbtModel(
            name = "m1",
            path = Path.of("m1.sql"),
            rawSql = "SELECT * FROM {{ ref('missing_model') }} JOIN {{ source('raw', 'events') }} ON 1=1",
            refs = setOf("missing_model"),
            sources = setOf("raw" to "events"),
            config = mapOf("materialized" to "incremental", "incremental_strategy" to "merge")
        )
        val cycA = DbtModel("cyc_a", Path.of("cyc_a.sql"), "SELECT * FROM {{ ref('cyc_b') }}", refs = setOf("cyc_b"))
        val cycB = DbtModel("cyc_b", Path.of("cyc_b.sql"), "SELECT * FROM {{ ref('cyc_a') }}", refs = setOf("cyc_a"))

        val result = ProjectValidator().validate(loaded(listOf(m1, cycA, cycB)))

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.message.contains("unknown model 'missing_model'") })
        assertTrue(result.errors.any { it.message.contains("requires 'unique_key'") })
        assertTrue(result.errors.any { it.location == "DAG" && it.message.contains("Cycle detected") })
        assertTrue(result.warnings.any { it.message.contains("Source 'raw.events' is not declared") })
    }
}
