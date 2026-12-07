package io.jdbt.execution

import io.jdbt.dialect.SqlDialect
import io.jdbt.model.Relation

/**
 * Abstraction over a JDBC (or mock/in-memory) database connection paired with a [SqlDialect].
 */
interface DatabaseAdapter : AutoCloseable {
    val dialect: SqlDialect

    fun execute(sql: String): Int

    fun executeQuery(sql: String): List<Map<String, Any?>>

    fun getRelationType(relation: Relation): String?

    fun relationExists(relation: Relation): Boolean = getRelationType(relation) != null

    fun getRelationColumns(relation: Relation): List<String>

    fun getDefaultSchema(): String?

    fun getDatabaseName(): String? = null

    fun beginTransaction()

    fun commit()

    fun rollback()

    fun isInTransaction(): Boolean

    override fun close() {}
}
