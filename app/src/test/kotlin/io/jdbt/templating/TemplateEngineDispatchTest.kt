package io.jdbt.templating

import io.jdbt.model.Macro
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TemplateEngineDispatchTest {

    @Test
    fun `should dispatch to default macro when no adapter specified`() {
        val defaultMacro =
                Macro(
                        name = "default__my_macro",
                        arguments = listOf("arg"),
                        body = "DEFAULT: {{ arg }}",
                        path = Path.of("test.sql")
                )
        val postgresMacro =
                Macro(
                        name = "postgres__my_macro",
                        arguments = listOf("arg"),
                        body = "POSTGRES: {{ arg }}",
                        path = Path.of("test.sql")
                )

        // use adapterName = "default" implicitly
        val engine = TemplateEngine(listOf(defaultMacro, postgresMacro))

        val template = "{{ my_macro('hello') }}"
        val rendered = engine.render(template, emptyMap())

        assertTrue(
                rendered.contains("DEFAULT: hello"),
                "Should use default implementation. Got: $rendered"
        )
    }

    @Test
    fun `should dispatch to adapter macro when adapter specified`() {
        val defaultMacro =
                Macro(
                        name = "default__my_macro",
                        arguments = listOf("arg"),
                        body = "DEFAULT: {{ arg }}",
                        path = Path.of("test.sql")
                )
        val postgresMacro =
                Macro(
                        name = "postgres__my_macro",
                        arguments = listOf("arg"),
                        body = "POSTGRES: {{ arg }}",
                        path = Path.of("test.sql")
                )

        // Specify postgres adapter
        val engine = TemplateEngine(listOf(defaultMacro, postgresMacro), "postgres")

        val template = "{{ my_macro('hello') }}"
        val rendered = engine.render(template, emptyMap())

        assertTrue(
                rendered.contains("POSTGRES: hello"),
                "Should use postgres implementation. Got: $rendered"
        )
    }

    @Test
    fun `should fallback to default macro when adapter implementation missing`() {
        val defaultMacro =
                Macro(
                        name = "default__my_macro",
                        arguments = listOf("arg"),
                        body = "DEFAULT: {{ arg }}",
                        path = Path.of("test.sql")
                )
        // No redshift macro

        // Specify redshift adapter
        val engine = TemplateEngine(listOf(defaultMacro), "redshift")

        val template = "{{ my_macro('hello') }}"
        val rendered = engine.render(template, emptyMap())

        assertTrue(
                rendered.contains("DEFAULT: hello"),
                "Should fallback to default implementation. Got: $rendered"
        )
    }
}
