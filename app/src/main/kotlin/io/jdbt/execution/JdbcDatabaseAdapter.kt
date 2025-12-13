package io.jdbt.execution

import io.jdbt.config.ProfileOutput
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.util.Properties

class JdbcDatabaseAdapter(
        private val config: ProfileOutput,
        private val workingDirectory: Path? = null
) : DatabaseAdapter {

    private val connection: Connection by lazy { createConnection() }
    private var inTransaction = false

    private fun createConnection(): Connection {
        val url =
                when (config.type) {
                    "postgres" ->
                            "jdbc:postgresql://${config.host}:${config.port}/${config.dbname}?allowMultiQueries=true"
                    "oracle" -> "jdbc:oracle:thin:@${config.host}:${config.port}/${config.dbname}"
                    "duckdb", "file" -> {
                        // If path is provided, use it as database file. Otherwise in-memory.
                        val dbPath =
                                config.dbname
                                        ?: config.unknownProperties["path"] as? String ?: ":memory:"
                        "jdbc:duckdb:$dbPath"
                    }
                    else ->
                            throw IllegalArgumentException(
                                    "Unsupported database type: ${config.type}"
                            )
                }

        val props = Properties()
        config.user?.let { props.setProperty("user", it) }
        config.pass?.let { props.setProperty("password", it) }

        val conn = DriverManager.getConnection(url, props)

        // Set working directory for DuckDB if applicable
        if ((config.type == "duckdb" || config.type == "file") && workingDirectory != null) {
            try {
                // Normalize path to use forward slashes for SQL compatibility
                val path = workingDirectory.toAbsolutePath().toString().replace("\\", "/")
                conn.createStatement().use { stmt ->
                    stmt.execute("SET file_search_path = '$path'")
                }
            } catch (e: Exception) {
                println("Warning: Failed to set DuckDB file_search_path: ${e.message}")
            }
        }

        return conn
    }

    override fun execute(sql: String): Int {
        try {
            connection.createStatement().use { stmt ->
                stmt.execute(sql)
                return stmt.updateCount
            }
        } catch (e: SQLException) {
            throw RuntimeException("Error executing SQL: $sql", e)
        }
    }

    override fun executeQuery(sql: String): List<Map<String, Any>> {
        try {
            connection.createStatement().use { stmt ->
                stmt.executeQuery(sql).use { rs ->
                    return resultSetToList(rs)
                }
            }
        } catch (e: SQLException) {
            throw RuntimeException("Error executing query: $sql", e)
        }
    }

    private fun resultSetToList(rs: ResultSet): List<Map<String, Any>> {
        val md = rs.metaData
        val columns = md.columnCount
        val list = mutableListOf<Map<String, Any>>()

        while (rs.next()) {
            val row = mutableMapOf<String, Any>()
            for (i in 1..columns) {
                val value = rs.getObject(i)
                if (value != null) {
                    row[md.getColumnName(i)] = value
                }
            }
            list.add(row)
        }
        return list
    }

    override fun addComment(objectType: String, objectName: String, comment: String) {
        val sql = "COMMENT ON $objectType $objectName IS '$comment'"
        execute(sql)
    }

    override fun createSchemaIfNotExists(schema: String) {
        val sql = "CREATE SCHEMA IF NOT EXISTS $schema"
        execute(sql)
    }

    override fun getDefaultSchema(): String? {
        return config.schema
    }

    override fun getAdapterName(): String {
        return config.type
    }

    override fun beginTransaction() {
        if (!inTransaction) {
            connection.autoCommit = false
            inTransaction = true
        }
    }

    override fun commit() {
        if (inTransaction) {
            connection.commit()
            connection.autoCommit = true
            inTransaction = false
        }
    }

    override fun rollback() {
        if (inTransaction) {
            connection.rollback()
            connection.autoCommit = true
            inTransaction = false
        }
    }

    override fun isInTransaction(): Boolean = inTransaction
}
