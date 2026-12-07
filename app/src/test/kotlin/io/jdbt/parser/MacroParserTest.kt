package io.jdbt.parser

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class MacroParserTest {

    @Test
    fun `should parse single macro`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
            """
            {% macro test_macro(arg1, arg2) %}
                SELECT {{ arg1 }}, {{ arg2 }}
            {% endmacro %}
            """.trimIndent()
        )

        val macros = MacroParser().parseMacroFile(macroFile)
        assertEquals(1, macros.size)
        assertEquals("test_macro", macros[0].name)
        assertEquals(listOf("arg1", "arg2"), macros[0].arguments)
        assertEquals("arg1, arg2", macros[0].rawSignature)
    }

    @Test
    fun `should preserve rawSignature with default arguments including commas in quotes`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("defaults.sql")
        macroFile.writeText(
            """
            {% macro format_list(col, sep=', ', precision=2) %}
                {{ col }}
            {% endmacro %}
            """.trimIndent()
        )

        val macros = MacroParser().parseMacroFile(macroFile)
        assertEquals(1, macros.size)
        assertEquals(listOf("col", "sep", "precision"), macros[0].arguments)
        assertEquals("col, sep=', ', precision=2", macros[0].rawSignature)
    }

    @Test
    fun `should load macros recursively from subdirectories`(@TempDir tempDir: Path) {
        val nested = tempDir.resolve("math").createDirectories()
        tempDir.resolve("m1.sql").writeText("{% macro m1(x) %}{{ x }}{% endmacro %}")
        nested.resolve("m2.sql").writeText("{% macro m2(x, y=1) %}{{ x }} + {{ y }}{% endmacro %}")

        val macros = MacroParser().loadMacros(listOf(tempDir))
        assertEquals(2, macros.size)
        assertEquals(setOf("m1", "m2"), macros.map { it.name }.toSet())
    }

    @Test
    fun `should return empty list for non-existent directory`() {
        val macros = MacroParser().loadMacros(listOf(Path.of("/non/existent/jdbt/macros")))
        assertTrue(macros.isEmpty())
    }
}
