package io.jdbt.templating

import org.junit.jupiter.api.Test

class DebugTest {
    @Test
    fun `debug ref function`() {
        val engine = TemplateEngine()
        val template = "select * from {{ ref('model_a') }}"
        val context = mapOf("model_a" to "my_table")

        try {
            val rendered = engine.render(template, context)
            println("Rendered: $rendered")
        } catch (e: Exception) {
            println("Error: ${e.message}")
            e.printStackTrace()
            throw e
        }
    }
}
