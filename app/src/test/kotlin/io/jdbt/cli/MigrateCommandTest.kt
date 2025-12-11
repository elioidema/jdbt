package io.jdbt.cli

import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class MigrateCommandTest {

    private fun createCommand(): MigrateCommand {
        return object : MigrateCommand() {
            override fun log(message: String) {
                println(message)
            }
        }
    }

    @Test
    fun `test migrate macro with default arguments`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro my_macro(a, b='default') %}
                SELECT {{a}}, {{b}}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        assertTrue((tempDir / "test_macro.sql.original").exists(), "Backup file should exist")

        val content = macroFile.readText()
        assertTrue(content.contains("{% macro my_macro(a, b) %}"), "Signature should be updated")
        assertTrue(
                content.contains("{%- set b = b if b is not none else 'default' -%}"),
                "Set statement should be injected"
        )
    }

    @Test
    fun `test migrate macro without default arguments`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("simple_macro.sql")
        macroFile.writeText(
                """
            {% macro simple(a, b) %}
                {{a}} + {{b}}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(!modified, "File should not be modified")
        assertTrue(
                !(tempDir / "simple_macro.sql.original").exists(),
                "Backup file should not exist"
        )
    }

    @Test
    fun `test migrate model call`(@TempDir tempDir: Path) {
        val command = createCommand()

        val macroFile = tempDir.resolve("my_macro.sql")
        macroFile.writeText(
                """
            {% macro my_macro(a, b='default') %}...{% endmacro %}
        """.trimIndent()
        )

        command.migrateMacroFile(macroFile)

        val modelFile = tempDir.resolve("my_model.sql")
        modelFile.writeText(
                """
            SELECT {{ my_macro(1) }} as col1
        """.trimIndent()
        )

        val modified = command.migrateModelFile(modelFile)

        assertTrue(modified, "Model file should be modified")
        assertTrue((tempDir / "my_model.sql.original").exists(), "Model backup file should exist")

        val content = modelFile.readText()
        // We look for my_macro(1, none)
        assertTrue(
                content.contains("my_macro(1, none)"),
                "Macro call should be updated with none. Content was: $content"
        )
    }

    @Test
    fun `test migrate model call with correct args`(@TempDir tempDir: Path) {
        val command = createCommand()

        val macroFile = tempDir.resolve("my_macro.sql")
        macroFile.writeText(
                """
             {% macro my_macro(a, b='default') %}...{% endmacro %}
         """.trimIndent()
        )
        command.migrateMacroFile(macroFile)

        val modelFile = tempDir.resolve("my_model.sql")
        modelFile.writeText(
                """
             SELECT {{ my_macro(1, 2) }} as col1
         """.trimIndent()
        )

        val modified = command.migrateModelFile(modelFile)

        assertTrue(!modified, "Model file should not be modified if args match")
    }
}
