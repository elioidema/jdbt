package io.jdbt.integration

import io.jdbt.JdbtEngine
import io.jdbt.dialect.DuckDbDialect
import io.jdbt.model.ModelStatus
import io.jdbt.model.TestStatus
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * Full end-to-end integration test executing real SQL DAGs against DuckDB 2.0.
 *
 * Verifies:
 * - Hierarchical dbt_project.yml config + inline overrides
 * - Recursive models/staging and models/marts discovery
 * - Source resolution from sources.yml
 * - User macros with native default arguments
 * - table, view, ephemeral (CTE), and incremental (delete+insert and merge) materializations
 * - --full-refresh behavior
 * - Singular SQL tests + YAML generic tests (not_null, unique, accepted_values, relationships)
 * - Embeddable JdbtEngine.withConnection(...) API
 */
class DuckDbEndToEndTest {

    private fun scaffoldProject(root: Path) {
        root.resolve("dbt_project.yml").writeText(
            """
            name: 'shop_analytics'
            version: '2.0.0'
            profile: 'shop'
            model-paths: ['models']
            macro-paths: ['macros']
            test-paths: ['tests']
            vars:
              tax_rate: 0.21
            models:
              shop_analytics:
                +materialized: view
                marts:
                  +materialized: table
                  +tags: ['mart']
            """.trimIndent()
        )

        root.resolve("profiles.yml").writeText(
            """
            shop:
              target: dev
              outputs:
                dev:
                  type: duckdb
                  path: "target/shop.duckdb"
                  schema: analytics
            """.trimIndent()
        )

        val macros = root.resolve("macros").createDirectories()
        macros.resolve("money.sql").writeText(
            """
            {% macro cents_to_dollars(col, precision=2) %}
                ROUND(CAST({{ col }} AS DOUBLE) / 100.0, {{ precision }})
            {% endmacro %}
            """.trimIndent()
        )

        val staging = root.resolve("models/staging").createDirectories()
        val marts = root.resolve("models/marts").createDirectories()
        val tests = root.resolve("tests").createDirectories()

        staging.resolve("sources.yml").writeText(
            """
            version: 2
            sources:
              - name: raw
                schema: raw_data
                tables:
                  - name: customers
                  - name: orders
            models:
              - name: dim_customers
                columns:
                  - name: customer_id
                    tests:
                      - not_null
                      - unique
              - name: fct_orders
                columns:
                  - name: order_id
                    tests:
                      - not_null
                      - unique
                  - name: status
                    tests:
                      - accepted_values:
                          values: ['paid', 'pending', 'cancelled']
                  - name: customer_id
                    tests:
                      - relationships:
                          to: ref('dim_customers')
                          field: customer_id
            """.trimIndent()
        )

        staging.resolve("eph_active_orders.sql").writeText(
            """
            {{ config(materialized='ephemeral') }}
            SELECT
                order_id,
                customer_id,
                amount_cents,
                status,
                updated_at
            FROM {{ source('raw', 'orders') }}
            WHERE status <> 'cancelled'
            """.trimIndent()
        )

        staging.resolve("stg_orders.sql").writeText(
            """
            SELECT
                order_id,
                customer_id,
                {{ cents_to_dollars('amount_cents') }} AS amount_eur,
                {{ cents_to_dollars('amount_cents', 4) }} AS amount_precise,
                ROUND({{ cents_to_dollars('amount_cents') }} * (1 + {{ var('tax_rate') }}), 2) AS gross_eur,
                status,
                updated_at
            FROM {{ ref('eph_active_orders') }}
            """.trimIndent()
        )

        marts.resolve("dim_customers.sql").writeText(
            """
            SELECT
                customer_id,
                customer_name
            FROM {{ source('raw', 'customers') }}
            """.trimIndent()
        )

        marts.resolve("fct_orders.sql").writeText(
            """
            {{ config(
                materialized='incremental',
                incremental_strategy='delete+insert',
                unique_key='order_id'
            ) }}
            SELECT
                o.order_id,
                o.customer_id,
                c.customer_name,
                o.amount_eur,
                o.gross_eur,
                o.status,
                o.updated_at
            FROM {{ ref('stg_orders') }} o
            JOIN {{ ref('dim_customers') }} c ON o.customer_id = c.customer_id
            {% if is_incremental() %}
            WHERE o.updated_at >= (SELECT MAX(updated_at) FROM {{ this }})
            {% endif %}
            """.trimIndent()
        )

        tests.resolve("assert_positive_amounts.sql").writeText(
            """
            SELECT order_id, amount_eur
            FROM {{ ref('fct_orders') }}
            WHERE amount_eur <= 0
            """.trimIndent()
        )
    }

    @Test
    fun `should execute full DAG, incremental upsert, full refresh, and all tests against DuckDB`(@TempDir tempDir: Path) {
        scaffoldProject(tempDir)

        DriverManager.getConnection("jdbc:duckdb:").use { conn ->
            // Seed raw source tables in the embedded DuckDB connection
            conn.createStatement().use { stmt ->
                stmt.execute("CREATE SCHEMA raw_data")
                stmt.execute("CREATE TABLE raw_data.customers (customer_id INT, customer_name VARCHAR)")
                stmt.execute("INSERT INTO raw_data.customers VALUES (1, 'Alice'), (2, 'Bob')")

                stmt.execute("CREATE TABLE raw_data.orders (order_id INT, customer_id INT, amount_cents INT, status VARCHAR, updated_at INT)")
                stmt.execute(
                    """
                    INSERT INTO raw_data.orders VALUES
                      (101, 1, 2500, 'paid', 1),
                      (102, 2, 1000, 'pending', 1),
                      (103, 2, 500, 'cancelled', 1)
                    """.trimIndent()
                )
            }

            JdbtEngine.withConnection(
                projectDir = tempDir,
                connection = conn,
                dialect = DuckDbDialect(),
                defaultSchema = "analytics"
            ).use { engine ->
                // 1. Static validation passes cleanly
                val validation = engine.validate()
                assertTrue(validation.isValid, "Validation errors: ${validation.errors}")
                assertTrue(validation.warnings.isEmpty(), "Validation warnings: ${validation.warnings}")

                // 2. Compile writes SQL artifacts
                val compiled = engine.compile(writeToTarget = true)
                assertEquals(4, compiled.compiledSql.size)
                assertTrue(tempDir.resolve("target/compiled/shop_analytics/models/fct_orders.sql").exists())

                // 3. First run (initial build: 2 active orders, cancelled order filtered by ephemeral CTE)
                val run1 = engine.run()
                assertTrue(run1.isSuccess, "Run 1 failed: ${run1.results}")
                val fct1 = run1.results.first { it.modelName == "fct_orders" }
                assertEquals(ModelStatus.SUCCESS, fct1.status)
                assertEquals(2L, fct1.rowCount)

                // 4. All generic + singular tests pass
                val tests1 = engine.test()
                assertTrue(tests1.isSuccess, "Tests failed: ${tests1.results}")
                assertEquals(7, tests1.passed) // 6 generic + 1 singular

                // 5. Mutate raw source: update order 102 and add order 104 (updated_at = 2)
                conn.createStatement().use { stmt ->
                    stmt.execute("UPDATE raw_data.orders SET amount_cents = 1500, status = 'paid', updated_at = 2 WHERE order_id = 102")
                    stmt.execute("INSERT INTO raw_data.orders VALUES (104, 1, 3000, 'paid', 2)")
                }

                // 6. Second run: incremental delete+insert updates order 102 and inserts order 104
                val run2 = engine.run(select = listOf("fct_orders"))
                assertTrue(run2.isSuccess)
                assertEquals(3L, run2.results.single().rowCount)
                assertTrue(run2.results.single().message!!.contains("incremental (delete+insert)"))

                // Verify updated value of order 102 in DuckDB
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT amount_eur, status FROM analytics.fct_orders WHERE order_id = 102").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(15.0, rs.getDouble("amount_eur"), 0.001)
                        assertEquals("paid", rs.getString("status"))
                    }
                }

                // 7. Full refresh rebuilds cleanly from scratch
                val run3 = engine.run(select = listOf("fct_orders"), fullRefresh = true)
                assertTrue(run3.isSuccess)
                assertEquals(3L, run3.results.single().rowCount)
                assertTrue(run3.results.single().message!!.contains("Created incremental"))

                // 8. Inject bad data (negative order amount + invalid status) and verify tests catch it!
                conn.createStatement().use { stmt ->
                    stmt.execute("INSERT INTO raw_data.orders VALUES (105, 1, -100, 'bogus_status', 3)")
                }
                engine.run(select = listOf("fct_orders"))
                val testsFail = engine.test()
                assertFalse(testsFail.isSuccess)
                val failedNames = testsFail.results.filter { it.status == TestStatus.FAIL }.map { it.name }.toSet()
                assertTrue("assert_positive_amounts" in failedNames)
                assertTrue("accepted_values_fct_orders_status" in failedNames)
            }
        }
    }

    @Test
    fun `should support DuckDB incremental merge strategy`(@TempDir tempDir: Path) {
        tempDir.resolve("dbt_project.yml").writeText(
            """
            name: 'merge_demo'
            version: '1.0.0'
            profile: 'merge_demo'
            model-paths: ['models']
            """.trimIndent()
        )
        val models = tempDir.resolve("models").createDirectories()
        models.resolve("metrics.sql").writeText(
            """
            {{ config(materialized='incremental', incremental_strategy='merge', unique_key='metric_id') }}
            SELECT metric_id, metric_value, version
            FROM raw_metrics
            {% if is_incremental() %}
            WHERE version > (SELECT MAX(version) FROM {{ this }})
            {% endif %}
            """.trimIndent()
        )

        DriverManager.getConnection("jdbc:duckdb:").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("CREATE TABLE raw_metrics (metric_id INT, metric_value INT, version INT)")
                stmt.execute("INSERT INTO raw_metrics VALUES (1, 10, 1), (2, 20, 1)")
            }

            JdbtEngine.withConnection(tempDir, conn, DuckDbDialect(), defaultSchema = "main").use { engine ->
                val r1 = engine.run()
                assertTrue(r1.isSuccess)
                assertEquals(2L, r1.results.single().rowCount)

                conn.createStatement().use { stmt ->
                    stmt.execute("UPDATE raw_metrics SET metric_value = 99, version = 2 WHERE metric_id = 2")
                    stmt.execute("INSERT INTO raw_metrics VALUES (3, 30, 2)")
                }

                val r2 = engine.run()
                assertTrue(r2.isSuccess, "Merge run failed: ${r2.results}")
                assertEquals(3L, r2.results.single().rowCount)

                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT metric_value FROM main.metrics WHERE metric_id = 2").use { rs ->
                        assertTrue(rs.next())
                        assertEquals(99, rs.getInt(1))
                    }
                }
            }
        }
    }
}
