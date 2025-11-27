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
        val rendered = try {
            engine.render(template, context)
        } catch (e: com.hubspot.jinjava.interpret.FatalTemplateErrorsException) {
            e.errors.forEach { println(it) }
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            throw e
        }

        val expected = """
            select * from target_schema.my_model_table
        """.trimIndent()

        assertEquals(expected.trim(), rendered.trim())
    }
}
