package io.jdbt.execution

interface DatabaseAdapter {
    fun execute(sql: String)
    fun executeQuery(sql: String): List<Map<String, Any>> // For tests or data preview
}
