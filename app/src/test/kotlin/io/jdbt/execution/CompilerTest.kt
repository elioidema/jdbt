package io.jdbt.execution

import io.jdbt.dialect.DuckDbDialect
import io.jdbt.dialect.PostgresDialect
import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompilerTest {

    private fun createModel(
        name: String,
        rawSql: String = "select 1 as id",
        refs: Set<String> = emptySet(),
        config: Map<String, Any> = emptyMap()
    ): DbtModel = DbtModel(
        name = name,
        path = Path.of("/project/models/$name.sql"),
        rawSql = rawSql,
        refs = refs,
        config = config
    )

    @Test
    fun `should compile view, table, and ephemeral models using dialect`() {
        val view = createModel("test_view", "select 1 as id", config = mapOf("materialized" to "view"))
        val table = createModel("test_table", "select 1 as id", config = mapOf("materialized" to "table"))
        val eph = createModel("test_eph", "select 1 as id", config = mapOf("materialized" to "ephemeral"))

        val compiled = Compiler(TemplateEngine(), dialect = DuckDbDialect()).compile(listOf(view, table, eph))

        assertTrue(compiled["test_view"]!!.contains("CREATE OR REPLACE VIEW \"test_view\" AS"))
        assertTrue(compiled["test_table"]!!.contains("CREATE OR REPLACE TABLE \"test_table\" AS"))
        assertEquals("select 1 as id", compiled["test_eph"])
    }

    @Test
    fun `should compile with Postgres dialect`() {
        val table = createModel(
            "orders",
            "select 1 as id",
            config = mapOf("materialized" to "table", "schema" to "analytics", "alias" to "fct_orders")
        )

        val compiled = Compiler(TemplateEngine(), defaultSchema = "public", dialect = PostgresDialect())
            .compile(listOf(table))

        val sql = compiled["orders"]!!
        assertTrue(sql.contains("CREATE TABLE \"public_analytics\".\"fct_orders__jdbt_tmp\" AS"))
        assertTrue(sql.contains("ALTER TABLE \"public_analytics\".\"fct_orders__jdbt_tmp\" RENAME TO \"fct_orders\""))
    }

    @Test
    fun `should inline nested ephemeral models as CTEs even when only downstream is selected`() {
        val eph1 = createModel("eph1", "select 1 as id", config = mapOf("materialized" to "ephemeral"))
        val eph2 = createModel(
            "eph2",
            "select * from {{ ref('eph1') }}",
            refs = setOf("eph1"),
            config = mapOf("materialized" to "ephemeral")
        )
        val finalModel = createModel(
            "final_view",
            "WITH extra AS (SELECT 2 AS id) SELECT * FROM {{ ref('eph2') }} UNION ALL SELECT * FROM extra",
            refs = setOf("eph2"),
            config = mapOf("materialized" to "view")
        )

        val compiled = Compiler(TemplateEngine()).compile(listOf(eph1, eph2, finalModel), listOf(finalModel))

        assertEquals(1, compiled.size)
        val sql = compiled["final_view"]!!
        assertTrue(sql.contains("WITH eph1 AS"))
        assertTrue(sql.contains("eph2 AS"))
        assertTrue(sql.contains("extra AS"))
        assertTrue(sql.indexOf("eph1 AS") < sql.indexOf("eph2 AS"))
        assertTrue(sql.indexOf("eph2 AS") < sql.indexOf("extra AS"))
    }

    @Test
    fun `should skip disabled models`() {
        val enabled = createModel("enabled_model", config = mapOf("enabled" to true))
        val disabled = createModel("disabled_model", config = mapOf("enabled" to false))

        val compiled = Compiler(TemplateEngine()).compile(listOf(enabled, disabled))
        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("enabled_model"))
        assertFalse(compiled.containsKey("disabled_model"))
    }
}
