package io.jdbt.execution

interface DatabaseAdapter {
    fun execute(sql: String): Int
    fun executeQuery(sql: String): List<Map<String, Any>> // For tests or data preview
    fun addComment(objectType: String, objectName: String, comment: String)
    fun createSchemaIfNotExists(schema: String)
    fun getDefaultSchema(): String?
    fun getAdapterName(): String

    // Transaction management
    fun beginTransaction()
    fun commit()
    fun rollback()
    fun isInTransaction(): Boolean
}
