package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CompilerTest {

    private fun createModel(
            name: String,
            rawSql: String = "select 1 as id",
            refs: Set<String> = emptySet(),
            config: Map<String, Any> = emptyMap()
    ): DbtModel {
        return DbtModel(
                name = name,
                path = Path.of("/project/models/$name.sql"),
                rawSql = rawSql,
                refs = refs,
                sources = emptySet(),
                config = config,
                tags = emptyList()
        )
    }

    @Test
    fun `should compile basic view model`() {
        val model =
                createModel("test_view", "select 1 as id", config = mapOf("materialized" to "view"))
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(model))

        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("test_view"))
        assertTrue(compiled["test_view"]!!.contains("CREATE OR REPLACE VIEW test_view AS"))
        assertTrue(compiled["test_view"]!!.contains("select 1 as id"))
    }

    @Test
    fun `should compile basic table model`() {
        val model =
                createModel(
                        "test_table",
                        "select 1 as id",
                        config = mapOf("materialized" to "table")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(model))

        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("test_table"))
        assertTrue(compiled["test_table"]!!.contains("CREATE TABLE test_table AS"))
        assertTrue(compiled["test_table"]!!.contains("select 1 as id"))
    }

    @Test
    fun `should compile ephemeral model`() {
        val model =
                createModel(
                        "test_ephemeral",
                        "select 1 as id",
                        config = mapOf("materialized" to "ephemeral")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(model))

        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("test_ephemeral"))
        // Ephemeral models should just have the raw SQL, no CREATE statement
        assertEquals("select 1 as id", compiled["test_ephemeral"])
    }

    @Test
    fun `should resolve ref() function`() {
        val modelA = createModel("model_a", "select 1 as id")
        val modelB =
                createModel(
                        "model_b",
                        "select * from {{ ref('model_a') }}",
                        refs = setOf("model_a")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(modelA, modelB))

        assertEquals(2, compiled.size)
        assertTrue(compiled["model_b"]!!.contains("select * from model_a"))
    }

    @Test
    fun `should handle ephemeral dependencies as CTEs`() {
        val ephemeral =
                createModel(
                        "ephemeral_model",
                        "select 1 as id",
                        config = mapOf("materialized" to "ephemeral")
                )
        val table =
                createModel(
                        "final_table",
                        "select * from {{ ref('ephemeral_model') }}",
                        refs = setOf("ephemeral_model"),
                        config = mapOf("materialized" to "table")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(ephemeral, table))

        assertEquals(2, compiled.size)
        val finalSql = compiled["final_table"]!!

        // Should contain WITH clause
        assertTrue(finalSql.contains("WITH"))
        // Should contain CTE definition
        assertTrue(finalSql.contains("ephemeral_model AS"))
        // Should contain the ephemeral SQL
        assertTrue(finalSql.contains("select 1 as id"))
        // Should contain the final query
        assertTrue(finalSql.contains("select * from ephemeral_model"))
        // Should have CREATE TABLE wrapper
        assertTrue(finalSql.contains("CREATE TABLE final_table AS"))
    }

    @Test
    fun `should handle multiple ephemeral dependencies`() {
        val eph1 =
                createModel("eph1", "select 1 as id", config = mapOf("materialized" to "ephemeral"))
        val eph2 =
                createModel("eph2", "select 2 as id", config = mapOf("materialized" to "ephemeral"))
        val table =
                createModel(
                        "final_table",
                        "select * from {{ ref('eph1') }} union all select * from {{ ref('eph2') }}",
                        refs = setOf("eph1", "eph2"),
                        config = mapOf("materialized" to "table")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(eph1, eph2, table))

        val finalSql = compiled["final_table"]!!

        // Should contain both CTEs
        assertTrue(finalSql.contains("eph1 AS"))
        assertTrue(finalSql.contains("eph2 AS"))
        assertTrue(finalSql.contains("select 1 as id"))
        assertTrue(finalSql.contains("select 2 as id"))
    }

    @Test
    fun `should handle nested ephemeral dependencies`() {
        val eph1 =
                createModel("eph1", "select 1 as id", config = mapOf("materialized" to "ephemeral"))
        val eph2 =
                createModel(
                        "eph2",
                        "select * from {{ ref('eph1') }}",
                        refs = setOf("eph1"),
                        config = mapOf("materialized" to "ephemeral")
                )
        val table =
                createModel(
                        "final_table",
                        "select * from {{ ref('eph2') }}",
                        refs = setOf("eph2"),
                        config = mapOf("materialized" to "view")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(eph1, eph2, table))

        val finalSql = compiled["final_table"]!!

        // Should contain both CTEs in correct order
        assertTrue(finalSql.contains("WITH"))
        assertTrue(finalSql.contains("eph1 AS"))
        assertTrue(finalSql.contains("eph2 AS"))
        // eph1 should come before eph2
        assertTrue(finalSql.indexOf("eph1 AS") < finalSql.indexOf("eph2 AS"))
    }

    @Test
    fun `should handle alias configuration`() {
        val model =
                createModel(
                        "model_name",
                        "select 1 as id",
                        config = mapOf("materialized" to "table", "alias" to "custom_table_name")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(model))

        assertTrue(compiled["model_name"]!!.contains("CREATE TABLE custom_table_name AS"))
    }

    @Test
    fun `should handle schema configuration`() {
        val model =
                createModel(
                        "model_name",
                        "select 1 as id",
                        config = mapOf("materialized" to "table", "schema" to "analytics")
                )
        val engine = TemplateEngine()
        val compiler = Compiler(engine, defaultSchema = "public")

        val compiled = compiler.compile(listOf(model))

        assertTrue(compiled["model_name"]!!.contains("CREATE TABLE public_analytics.model_name AS"))
    }

    @Test
    fun `should filter disabled models`() {
        val enabled = createModel("enabled_model", config = mapOf("enabled" to true))
        val disabled = createModel("disabled_model", config = mapOf("enabled" to false))
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(enabled, disabled))

        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("enabled_model"))
        assertFalse(compiled.containsKey("disabled_model"))
    }

    @Test
    fun `should compile only selected models`() {
        val modelA = createModel("model_a")
        val modelB = createModel("model_b")
        val modelC = createModel("model_c")
        val engine = TemplateEngine()
        val compiler = Compiler(engine)

        val compiled = compiler.compile(listOf(modelA, modelB, modelC), listOf(modelB))

        assertEquals(1, compiled.size)
        assertTrue(compiled.containsKey("model_b"))
    }
}
