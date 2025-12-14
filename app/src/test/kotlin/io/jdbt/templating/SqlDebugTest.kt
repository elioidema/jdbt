package io.jdbt.templating

import io.jdbt.model.Relation
import io.jdbt.parser.MacroParser
import org.junit.jupiter.api.Test

class SqlDebugTest {
    @Test
    fun `show exact SQL`() {
        val macroParser = MacroParser()
        val macros = macroParser.loadMacros(emptyList())
        val engine = TemplateEngine(macros, "postgres")

        val relation = Relation.fromString("model_a")
        val sql = "select 1"

        val context = mapOf("is_temporary" to false, "relation" to relation, "sql" to sql)

        val output = engine.render("{{ create_table_as(is_temporary, relation, sql) }}", context)
        println("======= Generated SQL =======")
        println("'$output'")
        println("Length: ${output.length}")
        println("First char code: ${output.firstOrNull()?.code}")
        println("Last char code: ${output.lastOrNull()?.code}")
        println("==============================")

        // Expected
        val expected1 = "DROP TABLE IF EXISTS model_a CASCADE"
        val expected2 = "CREATE TABLE model_a AS select 1"
        println("Expected line 1: '$expected1'")
        println("Expected line 2: '$expected2'")
    }
}
