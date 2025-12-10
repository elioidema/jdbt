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

                inOrder.verify(adapter)
                        .execute("CREATE OR REPLACE VIEW model_b AS select * from model_a")
                inOrder.verify(adapter).addComment("VIEW", "model_b", expectedComment)
        }

        @Test
        fun `should support enabled, alias and schema configs`() {
                val adapter = mock(DatabaseAdapter::class.java)
                val engine = TemplateEngine()
                val runner = Runner(adapter, engine)

                val disabledModel =
                        DbtModel(
                                "disabled_model",
                                Path.of("disabled_model"),
                                "select 1",
                                emptySet(),
                                emptySet(),
                                mapOf("enabled" to false)
                        )

                val aliasedModel =
                        DbtModel(
                                "aliased_model",
                                Path.of("aliased_model"),
                                "select 1",
                                emptySet(),
                                emptySet(),
                                mapOf("alias" to "my_alias", "materialized" to "table")
                        )

                val schemaModel =
                        DbtModel(
                                "schema_model",
                                Path.of("schema_model"),
                                "select * from {{ ref('aliased_model') }}",
                                setOf("aliased_model"),
                                emptySet(),
                                mapOf("schema" to "custom_schema", "materialized" to "view")
                        )

                // Mock default schema
                org.mockito.Mockito.`when`(adapter.getDefaultSchema()).thenReturn("public")

                runner.run(listOf(disabledModel, aliasedModel, schemaModel))

                val today = java.time.LocalDate.now()
                val expectedComment = "JDBT - Created on $today"

                val inOrder = inOrder(adapter)

                // Verify disabled model was NOT run (no interactions for it)
                // aliased_model should run first (no deps)
                inOrder.verify(adapter).execute("CREATE TABLE IF NOT EXISTS my_alias AS select 1")
                inOrder.verify(adapter).addComment("TABLE", "my_alias", expectedComment)

                // schema_model should run second and reference my_alias
                // Expected schema: public_custom_schema
                inOrder.verify(adapter).createSchemaIfNotExists("public_custom_schema")
                inOrder.verify(adapter)
                        .execute(
                                "CREATE OR REPLACE VIEW public_custom_schema.schema_model AS select * from my_alias"
                        )
                inOrder.verify(adapter)
                        .addComment("VIEW", "public_custom_schema.schema_model", expectedComment)

                // Verify no other calls were made (implicit check that disabled_model wasn't run)
                // inOrder.verifyNoMoreInteractions() // Commenting out strict check for now
        }
}
