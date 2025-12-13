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

    @Test
    fun `test adapter dispatch replacement in default directory`(@TempDir tempDir: Path) {
        val defaultDir = tempDir.resolve("default/utils")
        defaultDir.toFile().mkdirs()

        val macroFile = defaultDir.resolve("cast.sql")
        macroFile.writeText(
                """
            {% macro cast(field, type) %}
              {{ return(adapter.dispatch('cast', 'dbt')(field, type)) }}
            {% endmacro %}
            
            {% macro default__cast(field, type) %}
                cast({{field}} as {{type}})
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        val content = macroFile.readText()
        assertTrue(
                content.contains("default__cast(field, type)"),
                "Should replace adapter.dispatch with default__cast"
        )
        assertTrue(!content.contains("adapter.dispatch"), "Should not contain adapter.dispatch")
    }

    @Test
    fun `test adapter dispatch replacement in postgres directory`(@TempDir tempDir: Path) {
        val postgresDir = tempDir.resolve("adapters/postgres/utils")
        postgresDir.toFile().mkdirs()

        val macroFile = postgresDir.resolve("dateadd.sql")
        macroFile.writeText(
                """
            {% macro dateadd(datepart, interval, from_date) %}
              {{ return(adapter.dispatch('dateadd', 'dbt')(datepart, interval, from_date)) }}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        val content = macroFile.readText()
        assertTrue(content.contains("postgres__dateadd"), "Should replace with postgres__ prefix")
    }

    @Test
    fun `test run_hooks removal`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro my_macro() %}
                {{ run_hooks(pre_hooks, inside_transaction=False) }}
                SELECT 1
                {{ run_hooks(post_hooks, inside_transaction=True) }}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        val content = macroFile.readText()
        assertTrue(!content.contains("run_hooks"), "Should not contain run_hooks")
        assertTrue(content.contains("SELECT 1"), "Should keep SQL content")
    }

    @Test
    fun `test statement block removal`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro my_macro() %}
                {% call statement('main') -%}
                    CREATE TABLE test AS SELECT 1
                {%- endcall %}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        // statement() blocks are now supported and should be preserved
        assertTrue(!modified, "File should not be modified (statement blocks preserved)")
        val content = macroFile.readText()
        assertTrue(content.contains("statement"), "Should preserve statement blocks")
        assertTrue(content.contains("CREATE TABLE"), "Should preserve inner content too")
    }

    @Test
    fun `test config get removal`(@TempDir tempDir: Path) {
        val macroFile = tempDir.resolve("test_macro.sql")
        macroFile.writeText(
                """
            {% macro my_macro() %}
                {%- set sql_header = config.get('sql_header', none) -%}
                {{ sql_header if sql_header is not none }}
                CREATE TABLE test
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        val content = macroFile.readText()
        assertTrue(!content.contains("sql_header"), "Should not contain sql_header references")
        assertTrue(content.contains("CREATE TABLE"), "Should keep main SQL")
    }

    @Test
    fun `test skip materialization files`(@TempDir tempDir: Path) {
        val materializationDir = tempDir.resolve("materializations/models")
        materializationDir.toFile().mkdirs()

        val macroFile = materializationDir.resolve("table.sql")
        macroFile.writeText(
                """
            {% materialization table, default %}
                CREATE TABLE test
            {% endmaterialization %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(!modified, "Materialization file should be skipped")
        assertTrue(
                !macroFile.resolveSibling("table.sql.original").exists(),
                "Should not create backup"
        )
    }

    @Test
    fun `test skip test files`(@TempDir tempDir: Path) {
        val testDir = tempDir.resolve("generic_test_sql")
        testDir.toFile().mkdirs()

        val macroFile = testDir.resolve("unique.sql")
        macroFile.writeText("{% macro test_unique() %}...{% endmacro %}")

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(!modified, "Test file should be skipped")
    }

    @Test
    fun `test naming convention preserves wrapper macros`(@TempDir tempDir: Path) {
        val defaultDir = tempDir.resolve("default/utils")
        defaultDir.toFile().mkdirs()

        val macroFile = defaultDir.resolve("cast.sql")
        macroFile.writeText(
                """
            {% macro cast(field, type) %}
              {{ return(default__cast(field, type)) }}
            {% endmacro %}
            
            {% macro default__cast(field, type) %}
                cast({{field}} as {{type}})
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        command.migrateMacroFile(macroFile)

        val content = macroFile.readText()
        // Wrapper should NOT get prefix
        assertTrue(
                content.contains("{% macro cast(field, type) %}"),
                "Wrapper macro should not have prefix"
        )
        // Implementation should KEEP its prefix
        assertTrue(
                content.contains("{% macro default__cast(field, type) %}"),
                "Implementation should keep prefix"
        )
    }

    @Test
    fun `test combined preprocessing`(@TempDir tempDir: Path) {
        val defaultDir = tempDir.resolve("default/relations/table")
        defaultDir.toFile().mkdirs()

        val macroFile = defaultDir.resolve("create.sql")
        macroFile.writeText(
                """
            {% macro get_create_table_as_sql(temporary, relation, sql) -%}
              {{ adapter.dispatch('get_create_table_as_sql', 'dbt')(temporary, relation, sql) }}
            {%- endmacro %}
            
            {% macro default__get_create_table_as_sql(temporary, relation, sql) -%}
              {%- set sql_header = config.get('sql_header', none) -%}
              {{ sql_header if sql_header is not none }}
              {{ run_hooks(pre_hooks) }}
              {% call statement('main') -%}
                CREATE TABLE {{ relation }} AS {{ sql }}
              {%- endcall %}
            {% endmacro %}
        """.trimIndent()
        )

        val command = createCommand()
        val modified = command.migrateMacroFile(macroFile)

        assertTrue(modified, "File should be modified")
        val content = macroFile.readText()

        // Check all transformations applied
        assertTrue(
                content.contains("default__get_create_table_as_sql(temporary, relation, sql)"),
                "Should replace adapter.dispatch"
        )
        assertTrue(!content.contains("adapter.dispatch"), "Should not contain adapter.dispatch")
        assertTrue(!content.contains("sql_header"), "Should remove sql_header")
        assertTrue(!content.contains("run_hooks"), "Should remove run_hooks")
        // statement() blocks are now supported and should be preserved
        assertTrue(content.contains("statement"), "Should preserve statement blocks")
        assertTrue(content.contains("CREATE TABLE"), "Should preserve SQL inside statement block")
    }
}
