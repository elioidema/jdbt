package io.jdbt.templating

import io.jdbt.config.SourceDefinition
import io.jdbt.config.SourceRegistry
import io.jdbt.config.SourceTableDefinition
import io.jdbt.model.Macro
import io.jdbt.model.Relation
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TemplateEngineTest {

    @Test
    fun `should render ref and declared source`() {
        val registry = SourceRegistry(
            listOf(
                SourceDefinition(
                    name = "raw",
                    schema = "raw_landing",
                    tables = listOf(SourceTableDefinition(name = "orders", identifier = "raw_orders_v2"))
                )
            )
        )
        val engine = TemplateEngine(sourceRegistry = registry)
        val template = """
            SELECT * FROM {{ ref('stg_customers') }}
            JOIN {{ source('raw', 'orders') }} ON 1=1
        """.trimIndent()

        val rendered = engine.render(
            template,
            RenderContext(refMap = mapOf("stg_customers" to "analytics.stg_customers"))
        )

        assertTrue(rendered.contains("FROM analytics.stg_customers"))
        assertTrue(rendered.contains("JOIN raw_landing.raw_orders_v2"))
    }

    @Test
    fun `should render user macros with native default arguments`() {
        val macro = Macro(
            name = "cents_to_dollars",
            arguments = listOf("column_name", "precision"),
            rawSignature = "column_name, precision=2",
            body = "ROUND(CAST({{ column_name }} AS DOUBLE) / 100.0, {{ precision }})",
            path = Path.of("macros/cents_to_dollars.sql")
        )
        val engine = TemplateEngine(macros = listOf(macro))

        val renderedDefault = engine.render("SELECT {{ cents_to_dollars('amount_cents') }}")
        val renderedCustom = engine.render("SELECT {{ cents_to_dollars('amount_cents', 4) }}")

        assertEquals("SELECT ROUND(CAST(amount_cents AS DOUBLE) / 100.0, 2)", renderedDefault)
        assertEquals("SELECT ROUND(CAST(amount_cents AS DOUBLE) / 100.0, 4)", renderedCustom)
        assertTrue("cents_to_dollars" in engine.getUsedMacros())
    }

    @Test
    fun `should support var() with defaults and overrides`() {
        val engine = TemplateEngine(defaultVars = mapOf("min_amount" to 50))
        val template = "SELECT {{ var('min_amount') }} AS a, '{{ var('currency', 'EUR') }}' AS c"

        val defaultOut = engine.render(template, RenderContext())
        assertEquals("SELECT 50 AS a, 'EUR' AS c", defaultOut)

        val overrideOut = engine.render(
            template,
            RenderContext(variables = mapOf("min_amount" to 200, "currency" to "USD"))
        )
        assertEquals("SELECT 200 AS a, 'USD' AS c", overrideOut)
    }

    @Test
    fun `should fail when required var is missing`() {
        val engine = TemplateEngine()
        assertThrows(TemplateRenderException::class.java) {
            engine.render("SELECT {{ var('missing_var') }}", RenderContext())
        }
    }

    @Test
    fun `should render is_incremental() and this relation`() {
        val engine = TemplateEngine()
        val template = """
            SELECT * FROM raw_events
            {% if is_incremental() %}
            WHERE event_id > (SELECT COALESCE(MAX(event_id), 0) FROM {{ this }})
            {% endif %}
        """.trimIndent()
        val thisRel = Relation(schema = "main", identifier = "fct_events")

        val fullSql = engine.render(
            template,
            RenderContext(thisRelation = thisRel, isIncremental = false)
        )
        assertTrue(!fullSql.contains("WHERE event_id"))

        val incSql = engine.render(
            template,
            RenderContext(thisRelation = thisRel, isIncremental = true)
        )
        assertTrue(incSql.contains("FROM main.fct_events"))
    }

    @Test
    fun `should extract refs from both incremental and non-incremental branches`() {
        val engine = TemplateEngine()
        val template = """
            {{ config(materialized='incremental', unique_key='id', tags=['core']) }}
            SELECT * FROM {{ ref('stg_events') }}
            {% if is_incremental() %}
            JOIN {{ ref('watermarks') }} ON 1=1
            {% endif %}
        """.trimIndent()

        val meta = engine.extractMetadata(template, "fct_events")
        assertEquals(setOf("stg_events", "watermarks"), meta.refs)
        assertEquals("incremental", meta.config["materialized"])
        assertEquals("id", meta.config["unique_key"])
        assertEquals(listOf("core"), meta.tags)
        assertTrue(meta.templateErrors.isEmpty())
    }
}
