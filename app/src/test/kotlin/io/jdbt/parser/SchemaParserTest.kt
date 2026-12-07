package io.jdbt.parser

import io.jdbt.config.GenericTestSpec
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SchemaParserTest {

    @Test
    fun `should recursively parse sources and generic column tests`(@TempDir tempDir: Path) {
        val staging = tempDir.resolve("staging").createDirectories()
        staging.resolve("sources.yml").writeText(
            """
            version: 2
            sources:
              - name: raw
                schema: landing
                tables:
                  - name: customers
                  - name: orders
                    identifier: raw_orders_tbl
            models:
              - name: stg_orders
                columns:
                  - name: order_id
                    tests:
                      - not_null
                      - unique
                  - name: status
                    data_tests:
                      - accepted_values:
                          values: ['pending', 'paid', 'cancelled']
                  - name: customer_id
                    tests:
                      - relationships:
                          to: ref('stg_customers')
                          field: customer_id
            """.trimIndent()
        )

        val parsed = SchemaParser().loadSchemas(listOf(tempDir))

        val resolvedOrders = parsed.sourceRegistry.resolve("raw", "orders")
        assertNotNull(resolvedOrders)
        assertEquals("landing.raw_orders_tbl", resolvedOrders!!.render())

        val resolvedCustomers = parsed.sourceRegistry.resolve("raw", "customers")
        assertEquals("landing.customers", resolvedCustomers!!.render())

        assertEquals(4, parsed.genericTests.size)
        assertTrue(parsed.genericTests[0] is GenericTestSpec.NotNull)
        assertTrue(parsed.genericTests[1] is GenericTestSpec.Unique)

        val accepted = parsed.genericTests[2] as GenericTestSpec.AcceptedValues
        assertEquals(listOf("pending", "paid", "cancelled"), accepted.values)

        val rel = parsed.genericTests[3] as GenericTestSpec.Relationships
        assertEquals("stg_customers", rel.targetModel)
        assertEquals("customer_id", rel.targetField)
    }
}
