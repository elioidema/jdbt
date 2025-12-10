package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

class RunnerTest {

    @Test
    fun `should run models in order`() {
        val adapter = mock(DatabaseAdapter::class.java)
        val engine = TemplateEngine() // Use real engine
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
        val modelB =
                DbtModel(
                        "model_b",
                        Path.of("model_b"),
                        "select * from {{ ref('model_a') }}",
                        setOf("model_a"),
                        emptySet(),
                        mapOf("materialized" to "view")
                )

        runner.run(listOf(modelB, modelA))

        val today = java.time.LocalDate.now()
        val expectedComment = "JDBT - Created on $today"

        val inOrder = inOrder(adapter)
        inOrder.verify(adapter).execute("CREATE TABLE IF NOT EXISTS model_a AS select 1")
        inOrder.verify(adapter).addComment("TABLE", "model_a", expectedComment)

        inOrder.verify(adapter).execute("CREATE OR REPLACE VIEW model_b AS select * from model_a")
        inOrder.verify(adapter).addComment("VIEW", "model_b", expectedComment)
    }
}
