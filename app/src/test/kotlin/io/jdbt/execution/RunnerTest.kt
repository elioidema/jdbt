package io.jdbt.execution

import io.jdbt.dialect.PostgresDialect
import io.jdbt.model.DbtModel
import io.jdbt.model.ModelStatus
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class RunnerTest {

    private fun mockPostgresAdapter(): DatabaseAdapter {
        val adapter = mock(DatabaseAdapter::class.java)
        `when`(adapter.dialect).thenReturn(PostgresDialect())
        `when`(adapter.getDefaultSchema()).thenReturn("public")
        `when`(adapter.executeQuery(anyString())).thenReturn(listOf(mapOf("cnt" to 42L)))
        return adapter
    }

    @Test
    fun `should execute models in DAG order with transactions and hooks`() {
        val adapter = mockPostgresAdapter()
        val runner = Runner(adapter, TemplateEngine(), addComments = false)

        val modelA = DbtModel(
            name = "model_a",
            path = Path.of("model_a.sql"),
            rawSql = "SELECT 1 AS id",
            config = mapOf(
                "materialized" to "table",
                "pre_hook" to "SELECT 0",
                "post_hook" to "ANALYZE {{ this }}"
            )
        )
        val modelB = DbtModel(
            name = "model_b",
            path = Path.of("model_b.sql"),
            rawSql = "SELECT * FROM {{ ref('model_a') }}",
            refs = setOf("model_a"),
            config = mapOf("materialized" to "view")
        )

        val summary = runner.run(listOf(modelB, modelA))

        assertTrue(summary.isSuccess)
        assertEquals(2, summary.succeeded)
        assertEquals("model_a", summary.results[0].modelName)
        assertEquals(42L, summary.results[0].rowCount)
        assertTrue(summary.results[0].executedSql.any { it == "SELECT 0" })
        assertTrue(summary.results[0].executedSql.any { it == "ANALYZE public.model_a" })
        assertEquals("model_b", summary.results[1].modelName)

        verify(adapter, atLeastOnce()).beginTransaction()
        verify(adapter, atLeastOnce()).commit()
        verify(adapter, never()).rollback()
    }

    @Test
    fun `should rollback failed model and skip its downstream dependents`() {
        val adapter = mockPostgresAdapter()
        `when`(adapter.isInTransaction()).thenReturn(true)
        `when`(adapter.execute(anyString())).thenAnswer { invocation ->
            val sql = invocation.getArgument<String>(0)
            if (sql.contains("broken_sql")) throw RuntimeException("syntax error")
            0
        }

        val runner = Runner(adapter, TemplateEngine(), addComments = false)
        val broken = DbtModel("broken", Path.of("broken.sql"), "broken_sql", config = mapOf("materialized" to "table"))
        val downstream = DbtModel("downstream", Path.of("downstream.sql"), "SELECT * FROM {{ ref('broken') }}", refs = setOf("broken"))
        val independent = DbtModel("independent", Path.of("independent.sql"), "SELECT 1", config = mapOf("materialized" to "view"))

        val summary = runner.run(listOf(broken, downstream, independent), failFast = false)

        assertFalse(summary.isSuccess)
        val byName = summary.results.associateBy { it.modelName }
        assertEquals(ModelStatus.ERROR, byName["broken"]!!.status)
        assertEquals(ModelStatus.SKIPPED, byName["downstream"]!!.status)
        assertEquals(ModelStatus.SUCCESS, byName["independent"]!!.status)
        verify(adapter).rollback()
    }
}
