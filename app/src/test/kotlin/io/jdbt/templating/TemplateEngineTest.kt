package io.jdbt.templating

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TemplateEngineTest {

    @Test
    fun `should render template with ref and source`() {
        val engine = TemplateEngine()
        val template = """
            select * from {{ ref('my_model') }}
        """.trimIndent()

        val context = mapOf("my_model" to "target_schema.my_model_table")
        val rendered =
                try {
                    engine.render(template, context)
                } catch (e: com.hubspot.jinjava.interpret.FatalTemplateErrorsException) {
                    e.errors.forEach { println(it) }
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                    throw e
                }

        val expected =
                """
            select * from target_schema.my_model_table
        """.trimIndent()

        assertEquals(expected.trim(), rendered.trim())
    }

    @Test
    fun `should render template with macros`() {
        val macro =
                io.jdbt.model.Macro(
                        name = "test_macro",
                        arguments = listOf("arg1", "arg2"),
                        body = "SELECT {{ arg1 }}, {{ arg2 }}",
                        path = java.nio.file.Path.of("test.sql")
                )

        val engine = TemplateEngine(listOf(macro))
        val template = """
            {{ test_macro('value1', 'value2') }}
        """.trimIndent()

        val rendered = engine.render(template, emptyMap())

        // The macro should be expanded
        assert(rendered.contains("SELECT"))
        assert(rendered.contains("value1"))
        assert(rendered.contains("value2"))
    }

    @Test
    fun `should render template with macro using default arguments`() {
        val macro =
                io.jdbt.model.Macro(
                        name = "cents_to_dollars",
                        arguments = listOf("column_name", "precision"),
                        body = "({{ column_name }} / 100)::numeric(16, {{ precision }})",
                        path = java.nio.file.Path.of("test.sql")
                )

        val engine = TemplateEngine(listOf(macro))
        val template =
                """
            SELECT {{ cents_to_dollars('price', 2) }} as price_dollars
        """.trimIndent()

        val rendered = engine.render(template, emptyMap())

        assert(rendered.contains("price / 100"))
        assert(rendered.contains("numeric(16, 2)"))
    }
}
