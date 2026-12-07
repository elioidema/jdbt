package io.jdbt.dialect

import io.jdbt.model.Relation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SqlDialectTest {

    @Test
    fun `registry resolves all supported database types`() {
        assertTrue(SqlDialectRegistry.resolve("duckdb") is DuckDbDialect)
        assertTrue(SqlDialectRegistry.resolve("file") is DuckDbDialect)
        assertTrue(SqlDialectRegistry.resolve("postgres") is PostgresDialect)
        assertTrue(SqlDialectRegistry.resolve("postgresql") is PostgresDialect)
        assertTrue(SqlDialectRegistry.resolve("oracle") is OracleDialect)

        assertThrows(IllegalArgumentException::class.java) {
            SqlDialectRegistry.resolve("unknown_db")
        }
    }

    @Test
    fun `duckdb dialect generates table, view, schema, and incremental DDL`() {
        val dialect = DuckDbDialect()
        val rel = Relation(schema = "analytics", identifier = "orders")

        assertEquals("CREATE SCHEMA IF NOT EXISTS \"analytics\"", dialect.createSchemaSql("analytics"))

        val tableSql = dialect.materializeTableSql(rel, "SELECT 1 AS id")
        assertTrue(tableSql.any { it.contains("CREATE OR REPLACE TABLE \"analytics\".\"orders\" AS") })

        val viewSql = dialect.materializeViewSql(rel, "SELECT 1 AS id")
        assertTrue(viewSql.any { it.contains("CREATE OR REPLACE VIEW \"analytics\".\"orders\" AS") })

        val appendSql = dialect.materializeIncrementalSql(rel, "SELECT 2 AS id", "append", emptyList(), listOf("id"))
        assertEquals(1, appendSql.size)
        assertTrue(appendSql[0].startsWith("INSERT INTO \"analytics\".\"orders\""))

        val delInsertSql = dialect.materializeIncrementalSql(
            rel,
            "SELECT 2 AS id, 'x' AS val",
            "delete+insert",
            listOf("id"),
            listOf("id", "val")
        )
        assertEquals(4, delInsertSql.size)
        assertTrue(delInsertSql[1].contains("DELETE FROM \"analytics\".\"orders\""))

        val mergeSql = dialect.materializeIncrementalSql(
            rel,
            "SELECT 2 AS id, 'x' AS val",
            "merge",
            listOf("id"),
            listOf("id", "val")
        )
        assertTrue(mergeSql[1].contains("MERGE INTO \"analytics\".\"orders\""))
        assertTrue(mergeSql[1].contains("WHEN MATCHED THEN UPDATE SET \"val\" = jdbt_src.\"val\""))
    }

    @Test
    fun `postgres dialect uses atomic temp swap for tables and merge for incremental`() {
        val dialect = PostgresDialect()
        val rel = Relation(schema = "public", identifier = "customers")

        assertTrue(dialect.supportsTransactionalDdl)
        val tableSql = dialect.materializeTableSql(rel, "SELECT 1 AS id")
        assertTrue(tableSql.any { it.contains("CREATE TABLE \"public\".\"customers__jdbt_tmp\" AS") })
        assertTrue(tableSql.any { it.contains("ALTER TABLE \"public\".\"customers__jdbt_tmp\" RENAME TO \"customers\"") })

        val mergeSql = dialect.materializeIncrementalSql(
            rel,
            "SELECT 1 AS id, 'Ada' AS name",
            "merge",
            listOf("id"),
            listOf("id", "name")
        )
        assertTrue(mergeSql.any { it.contains("MERGE INTO \"public\".\"customers\"") })
    }

    @Test
    fun `oracle dialect normalizes uppercase metadata and skips schema creation`() {
        val dialect = OracleDialect()
        val rel = Relation(schema = "APP_SCHEMA", identifier = "FACT_SALES")

        assertFalse(dialect.supportsTransactionalDdl)
        assertEquals("FACT_SALES", dialect.normalizeMetadataIdentifier("fact_sales"))
        assertNull(dialect.createSchemaSql("APP_SCHEMA"))

        val commentSql = dialect.addCommentSql(rel, isView = true, comment = "O'Brien's view")
        assertEquals("COMMENT ON TABLE \"APP_SCHEMA\".\"FACT_SALES\" IS 'O''Brien''s view'", commentSql)

        val mergeSql = dialect.materializeIncrementalSql(
            rel,
            "SELECT 1 AS ID, 99 AS AMT FROM DUAL",
            "merge",
            listOf("ID"),
            listOf("ID", "AMT")
        )
        assertEquals(1, mergeSql.size)
        assertTrue(mergeSql[0].contains("MERGE INTO \"APP_SCHEMA\".\"FACT_SALES\" jdbt_dest"))
    }

    @Test
    fun `delete+insert requires unique_key`() {
        val dialect = DuckDbDialect()
        val rel = Relation(identifier = "events")
        assertThrows(IllegalArgumentException::class.java) {
            dialect.materializeIncrementalSql(rel, "SELECT 1", "delete+insert", emptyList(), listOf("id"))
        }
    }
}
