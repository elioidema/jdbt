package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.parser.MacroParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import org.junit.jupiter.api.Test

class SimpleRunnerTest {
    @Test
    fun `simple test to see SQL output`() {
        val adapter = org.mockito.Mockito.mock(DatabaseAdapter::class.java)
        val macroParser = MacroParser()
        val macros = macroParser.loadMacros(emptyList())
        val engine = TemplateEngine(macros, "postgres")
        val runner = Runner(adapter, engine)

        val modelA =
                DbtModel(
                        "model_a",
                        Path.of("model_a"),
                        "select 1",
                        emptySet(),
                        emptySet(),
                        mapOf("materialized" to "table")
                )

        runner.run(listOf(modelA))

        // Print all the calls
        val allInvocations = org.mockito.Mockito.mockingDetails(adapter).invocations
        println("=== All adapter method calls ===")
        allInvocations.forEach { invocation ->
            println("${invocation.method.name}(${invocation.arguments.joinToString(", ")})")
        }
    }
}
