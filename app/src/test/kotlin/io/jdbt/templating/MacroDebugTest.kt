package io.jdbt.templating

import io.jdbt.model.Relation
import io.jdbt.parser.MacroParser
import org.junit.jupiter.api.Test

class MacroDebugTest {
    @Test
    fun `debug macros output`() {
        val macroParser = MacroParser()
        val macros = macroParser.loadMacros(emptyList())
        val engine = TemplateEngine(macros, "postgres")

        val relation = Relation.fromString("model_a")
        val sql = "select 1"

        val context = mapOf("is_temporary" to false, "relation" to relation, "sql" to sql)

        val output = engine.render("{{ create_table_as(is_temporary, relation, sql) }}", context)
        println("Generated SQL:")
        println(output)
        println("---")
    }
}
