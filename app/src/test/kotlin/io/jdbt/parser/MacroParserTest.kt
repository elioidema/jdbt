package io.jdbt.parser

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MacroParserTest {

    @Test
    fun testParseSingleMacro() {
        val tempDir = Files.createTempDirectory("macro_test")
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro test_macro(arg1, arg2) %}
                SELECT {{ arg1 }}, {{ arg2 }}
            {% endmacro %}
        """.trimIndent()
        )

        val parser = MacroParser()
        val macros = parser.parseMacroFile(macroFile)

        assertEquals(1, macros.size)
        assertEquals("test_macro", macros[0].name)
        assertEquals(listOf("arg1", "arg2"), macros[0].arguments)
        assertTrue(macros[0].body.contains("SELECT"))

        // Cleanup
        Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
    }

    @Test
    fun testParseMultipleMacros() {
        val tempDir = Files.createTempDirectory("macro_test")
        val macroFile = tempDir.resolve("test_macros.sql")
        macroFile.writeText(
                """
            {% macro macro1(arg1) %}
                SELECT {{ arg1 }}
            {% endmacro %}
            
            {% macro macro2(arg1, arg2) %}
                SELECT {{ arg1 }}, {{ arg2 }}
            {% endmacro %}
        """.trimIndent()
        )

        val parser = MacroParser()
        val macros = parser.parseMacroFile(macroFile)

        assertEquals(2, macros.size)
        assertEquals("macro1", macros[0].name)
        assertEquals("macro2", macros[1].name)

        // Cleanup
        Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
    }

    @Test
    fun testParseMacroWithDefaultArguments() {
        val tempDir = Files.createTempDirectory("macro_test")
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro test_macro(arg1, arg2='default') %}
                SELECT {{ arg1 }}, {{ arg2 }}
            {% endmacro %}
        """.trimIndent()
        )

        val parser = MacroParser()
        val macros = parser.parseMacroFile(macroFile)

        assertEquals(1, macros.size)
        assertEquals("test_macro", macros[0].name)
        // Should extract argument names without default values
        assertEquals(listOf("arg1", "arg2"), macros[0].arguments)

        // Cleanup
        Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
    }

    @Test
    fun testLoadMacrosFromDirectory() {
        val tempDir = Files.createTempDirectory("macro_test")

        val macro1File = tempDir.resolve("macro1.sql")
        macro1File.writeText(
                """
            {% macro macro1(arg1) %}
                SELECT {{ arg1 }}
            {% endmacro %}
        """.trimIndent()
        )

        val macro2File = tempDir.resolve("macro2.sql")
        macro2File.writeText(
                """
            {% macro macro2(arg1, arg2) %}
                SELECT {{ arg1 }}, {{ arg2 }}
            {% endmacro %}
        """.trimIndent()
        )

        val parser = MacroParser()
        val macros = parser.loadMacros(listOf(tempDir))

        // Should contain 2 user macros + system macros
        assertTrue(macros.size >= 2)
        assertTrue(macros.any { it.name == "macro1" })
        assertTrue(macros.any { it.name == "macro2" })

        // Cleanup
        Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
    }

    @Test
    fun testLoadMacrosFromNonExistentDirectory() {
        val parser = MacroParser()
        val macros = parser.loadMacros(listOf(Path.of("/non/existent/path")))

        // Since system macros are always loaded, we expect them to be present
        assertTrue(macros.isNotEmpty(), "Should load system macros even if external dir is invalid")
        assertTrue(macros.any { it.name == "default__create_table_as" })
    }

    @Test
    fun testLoadSystemMacros() {
        val parser = MacroParser()
        val macros = parser.loadSystemMacros()

        assertTrue(macros.isNotEmpty())
        assertTrue(macros.any { it.name == "default__create_table_as" })
        assertTrue(macros.any { it.name == "default__create_view_as" })
        assertTrue(macros.any { it.name == "postgres__create_table_as" })
        assertTrue(macros.any { it.name == "default__create_schema" })
    }
}
