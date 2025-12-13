package io.jdbt.templating

import io.jdbt.execution.DatabaseAdapter
import org.slf4j.LoggerFactory

/**
 * Result of a statement execution.
 *
 * @property rowCount Number of rows affected by the statement
 * @property status Execution status (e.g., "OK", "ERROR")
 * @property data Query result data (for fetch_result=true statements)
 */
data class StatementResult(
        val rowCount: Int = 0,
        val status: String = "OK",
        val data: List<Map<String, Any>> = emptyList()
)

/**
 * Handles SQL statement execution during template rendering.
 *
 * This class bridges Jinjava templates and JDBC execution, allowing macros to execute SQL
 * statements (like CREATE TABLE, DROP TABLE) as side effects during template rendering.
 *
 * In DBT, the statement() macro wraps SQL execution. This class provides equivalent functionality
 * for JDBT.
 *
 * @property adapter Database adapter for executing SQL (null during compilation)
 */
class StatementExecutor(private val adapter: DatabaseAdapter?) {
    private val logger = LoggerFactory.getLogger(StatementExecutor::class.java)
    private val results = mutableMapOf<String, StatementResult>()

    /**
     * Execute a SQL statement and optionally store results.
     *
     * @param name Optional name to store results under (for load_result() calls)
     * @param sql The SQL statement to execute
     * @param fetchResult Whether to fetch and store query results
     * @param autoBegin Whether to auto-begin a transaction if not already in one
     * @return Empty string (statements are side-effects, produce no output)
     */
    fun execute(
            name: String?,
            sql: String,
            fetchResult: Boolean = false,
            autoBegin: Boolean = true
    ): String {
        if (adapter == null) {
            // During compilation phase, don't execute
            logger.debug("Skipping statement execution (no adapter): $name")
            return ""
        }

        logger.debug("Executing statement '$name': ${sql.take(100)}...")

        // Handle auto_begin: start transaction if not already in one
        if (autoBegin && !adapter.isInTransaction()) {
            adapter.beginTransaction()
        }

        try {
            if (fetchResult) {
                // Execute query and fetch results
                val data = adapter.executeQuery(sql)
                val result = StatementResult(rowCount = data.size, status = "OK", data = data)
                if (name != null) {
                    results[name] = result
                }
                logger.debug("Statement '$name' executed successfully (${data.size} rows fetched)")
            } else {
                // Execute statement without fetching results
                adapter.execute(sql)
                if (name != null) {
                    results[name] = StatementResult(status = "OK")
                }
                logger.debug("Statement '$name' executed successfully")
            }
        } catch (e: Exception) {
            logger.error("Failed to execute statement '$name': ${e.message}", e)
            val result = StatementResult(status = "ERROR")
            if (name != null) {
                results[name] = result
            }
            throw e
        }

        return ""
    }

    /**
     * Retrieve the result of a previously executed statement.
     *
     * @param name The name of the statement to retrieve
     * @return The statement result, or null if not found
     */
    fun getResult(name: String): StatementResult? {
        return results[name]
    }

    /** Clear all stored statement results. */
    fun clearResults() {
        results.clear()
    }
}
