package io.jdbt.execution

import io.jdbt.config.ProfileOutput
import io.jdbt.dialect.SqlDialect
import io.jdbt.dialect.SqlDialectRegistry
import io.jdbt.model.Relation
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.util.Properties
import javax.sql.DataSource
import kotlin.io.path.createDirectories
import org.slf4j.LoggerFactory

/**
 * JDBC-backed [DatabaseAdapter] supporting DuckDB, PostgreSQL, and Oracle.
 *
 * Can be constructed from a [ProfileOutput], an existing [DataSource], or an externally managed
 * [Connection] (making JDBT easy to embed inside Spring/Ktor/batch JVM applications).
 */
class JdbcDatabaseAdapter private constructor(
    override val dialect: SqlDialect,
    private val defaultSchema: String?,
    private val databaseName: String?,
    private val connectionSupplier: () -> Connection,
    private val ownsConnection: Boolean
) : DatabaseAdapter {

    private val logger = LoggerFactory.getLogger(JdbcDatabaseAdapter::class.java)
    private var cachedConnection: Connection? = null
    private var inTransaction = false

    private val connection: Connection
        get() {
            val existing = cachedConnection
            if (existing != null && !existing.isClosed) return existing
            val created = connectionSupplier()
            cachedConnection = created
            return created
        }

    constructor(
        config: ProfileOutput,
        workingDirectory: Path? = null
    ) : this(
        dialect = SqlDialectRegistry.resolve(config.type),
        defaultSchema = config.schema,
        databaseName = config.effectiveDatabase(),
        connectionSupplier = { openFromProfile(config, workingDirectory) },
        ownsConnection = true
    )

    companion object {
        private val companionLogger = LoggerFactory.getLogger(JdbcDatabaseAdapter::class.java)

        fun fromDataSource(
            dataSource: DataSource,
            dialect: SqlDialect,
            defaultSchema: String? = null,
            databaseName: String? = null
        ): JdbcDatabaseAdapter = JdbcDatabaseAdapter(
            dialect = dialect,
            defaultSchema = defaultSchema,
            databaseName = databaseName,
            connectionSupplier = { dataSource.connection },
            ownsConnection = true
        )

        fun fromConnection(
            connection: Connection,
            dialect: SqlDialect,
            defaultSchema: String? = null,
            databaseName: String? = null,
            ownsConnection: Boolean = false
        ): JdbcDatabaseAdapter = JdbcDatabaseAdapter(
            dialect = dialect,
            defaultSchema = defaultSchema,
            databaseName = databaseName,
            connectionSupplier = { connection },
            ownsConnection = ownsConnection
        )

        private fun openFromProfile(config: ProfileOutput, workingDirectory: Path?): Connection {
            val url = buildJdbcUrl(config, workingDirectory)
            val props = Properties()
            config.user?.let { props.setProperty("user", it) }
            config.effectivePassword()?.let { props.setProperty("password", it) }

            val conn = DriverManager.getConnection(url, props)

            val type = config.type.lowercase().trim()
            if ((type == "duckdb" || type == "file") && workingDirectory != null) {
                try {
                    val normalized = workingDirectory.toAbsolutePath().toString().replace("\\", "/")
                    conn.createStatement().use { stmt ->
                        stmt.execute("SET file_search_path = '${normalized.replace("'", "''")}'")
                    }
                } catch (e: Exception) {
                    companionLogger.warn("Failed to set DuckDB file_search_path: {}", e.message)
                }
            }

            return conn
        }

        internal fun buildJdbcUrl(config: ProfileOutput, workingDirectory: Path?): String {
            if (!config.jdbcUrl.isNullOrBlank()) return config.jdbcUrl

            return when (config.type.lowercase().trim()) {
                "postgres", "postgresql" -> {
                    val host = config.host ?: "localhost"
                    val port = config.port ?: 5432
                    val db = config.effectiveDatabase()
                        ?: throw IllegalArgumentException("PostgreSQL profile requires 'dbname' or 'database'")
                    "jdbc:postgresql://$host:$port/$db"
                }
                "oracle" -> {
                    val host = config.host ?: "localhost"
                    val port = config.port ?: 1521
                    val service = config.serviceName ?: config.effectiveDatabase()
                        ?: throw IllegalArgumentException("Oracle profile requires 'service_name' or 'dbname'")
                    "jdbc:oracle:thin:@//$host:$port/$service"
                }
                "duckdb", "file" -> {
                    val rawPath = config.path
                        ?: config.effectiveDatabase()
                        ?: (config.unknownProperties["path"] as? String)
                        ?: ":memory:"
                    if (rawPath == ":memory:") {
                        "jdbc:duckdb:"
                    } else {
                        val resolved = if (workingDirectory != null && !Path.of(rawPath).isAbsolute) {
                            workingDirectory.resolve(rawPath).normalize()
                        } else {
                            Path.of(rawPath).normalize()
                        }
                        resolved.parent?.createDirectories()
                        "jdbc:duckdb:${resolved.toAbsolutePath()}"
                    }
                }
                else -> throw IllegalArgumentException("Unsupported database type: '${config.type}'")
            }
        }
    }

    override fun execute(sql: String): Int {
        try {
            connection.createStatement().use { stmt ->
                stmt.execute(sql)
                return stmt.updateCount
            }
        } catch (e: SQLException) {
            throw RuntimeException("Error executing SQL:\n$sql\nCause: ${e.message}", e)
        }
    }

    override fun executeQuery(sql: String): List<Map<String, Any?>> {
        try {
            connection.createStatement().use { stmt ->
                stmt.executeQuery(sql).use { rs ->
                    return resultSetToList(rs)
                }
            }
        } catch (e: SQLException) {
            throw RuntimeException("Error executing query:\n$sql\nCause: ${e.message}", e)
        }
    }

    override fun getRelationType(relation: Relation): String? {
        val schemaPattern = relation.schema?.let { dialect.normalizeMetadataIdentifier(it) }
        val tablePattern = dialect.normalizeMetadataIdentifier(relation.identifier)

        connection.metaData.getTables(
            null,
            schemaPattern,
            tablePattern,
            arrayOf("TABLE", "VIEW")
        ).use { rs ->
            if (rs.next()) return rs.getString("TABLE_TYPE")?.uppercase()
        }

        // Fallback: exact case check (handles quoted mixed-case identifiers)
        connection.metaData.getTables(
            null,
            relation.schema,
            relation.identifier,
            arrayOf("TABLE", "VIEW")
        ).use { rs ->
            if (rs.next()) return rs.getString("TABLE_TYPE")?.uppercase()
        }

        return null
    }

    override fun getRelationColumns(relation: Relation): List<String> {
        val columns = mutableListOf<String>()
        val schemaPattern = relation.schema?.let { dialect.normalizeMetadataIdentifier(it) }
        val tablePattern = dialect.normalizeMetadataIdentifier(relation.identifier)

        connection.metaData.getColumns(null, schemaPattern, tablePattern, null).use { rs ->
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME"))
            }
        }

        if (columns.isEmpty()) {
            connection.metaData.getColumns(null, relation.schema, relation.identifier, null).use { rs ->
                while (rs.next()) {
                    columns.add(rs.getString("COLUMN_NAME"))
                }
            }
        }

        return columns
    }

    override fun getDefaultSchema(): String? = defaultSchema

    override fun getDatabaseName(): String? = databaseName

    override fun beginTransaction() {
        if (!inTransaction) {
            connection.autoCommit = false
            inTransaction = true
        }
    }

    override fun commit() {
        if (inTransaction) {
            try {
                connection.commit()
            } finally {
                connection.autoCommit = true
                inTransaction = false
            }
        }
    }

    override fun rollback() {
        if (inTransaction) {
            try {
                connection.rollback()
            } catch (e: SQLException) {
                logger.warn("Rollback failed: {}", e.message)
            } finally {
                try {
                    connection.autoCommit = true
                } catch (_: SQLException) {
                }
                inTransaction = false
            }
        }
    }

    override fun isInTransaction(): Boolean = inTransaction

    override fun close() {
        if (ownsConnection) {
            val conn = cachedConnection
            cachedConnection = null
            if (conn != null && !conn.isClosed) {
                try {
                    if (inTransaction) {
                        conn.rollback()
                        inTransaction = false
                    }
                } catch (_: SQLException) {
                }
                try {
                    conn.close()
                } catch (e: SQLException) {
                    logger.warn("Failed to close JDBC connection: {}", e.message)
                }
            }
        }
    }

    private fun resultSetToList(rs: ResultSet): List<Map<String, Any?>> {
        val md = rs.metaData
        val columnCount = md.columnCount
        val rows = mutableListOf<Map<String, Any?>>()
        while (rs.next()) {
            val row = LinkedHashMap<String, Any?>(columnCount)
            for (i in 1..columnCount) {
                row[md.getColumnLabel(i)] = rs.getObject(i)
            }
            rows.add(row)
        }
        return rows
    }
}
