package io.jdbt.execution

import io.jdbt.config.ProfileOutput
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.util.Properties

class JdbcDatabaseAdapter(private val config: ProfileOutput) : DatabaseAdapter {

    private val connection: Connection by lazy {
        createConnection()
    }

    private fun createConnection(): Connection {
        val url = when (config.type) {
            "postgres" -> "jdbc:postgresql://${config.host}:${config.port}/${config.dbname}"
            "oracle" -> "jdbc:oracle:thin:@${config.host}:${config.port}/${config.dbname}" // Basic thin URL
            else -> throw IllegalArgumentException("Unsupported database type: ${config.type}")
        }

        val props = Properties()
        config.user?.let { props.setProperty("user", it) }
        config.pass?.let { props.setProperty("password", it) }

        return DriverManager.getConnection(url, props)
    }

    override fun execute(sql: String) {
        try {
            connection.createStatement().use { stmt ->
                stmt.execute(sql)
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
}
