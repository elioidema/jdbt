package io.jdbt.dialect

import io.jdbt.model.Relation

/**
 * Encapsulates SQL dialect differences for DDL, materializations, quoting, and metadata lookup.
 *
 * Replaces fragile Jinja-based materialization macros with deterministic, testable Kotlin code.
 */
interface SqlDialect {
    val name: String
    val supportsTransactionalDdl: Boolean

    fun quoteIdentifier(identifier: String): String = "\"${identifier.replace("\"", "\"\"")}\""

    fun qualify(relation: Relation): String =
        listOfNotNull(
            relation.database?.takeIf { it.isNotBlank() },
            relation.schema?.takeIf { it.isNotBlank() },
            relation.identifier
        ).joinToString(".") { quoteIdentifier(it) }

    fun normalizeMetadataIdentifier(identifier: String): String = identifier.lowercase()

    fun createSchemaSql(schema: String): String?

    fun materializeTableSql(relation: Relation, selectSql: String): List<String>

    fun materializeViewSql(relation: Relation, selectSql: String): List<String>

    fun materializeIncrementalSql(
        relation: Relation,
        selectSql: String,
        strategy: String,
        uniqueKey: List<String>,
        columns: List<String>
    ): List<String>

    fun dropRelationSql(relation: Relation, isView: Boolean): String

    fun addCommentSql(relation: Relation, isView: Boolean, comment: String): String?

    fun escapeStringLiteral(value: String): String = value.replace("'", "''")
}

/**
 * DuckDB SQL dialect (supports in-memory and local file databases).
 */
class DuckDbDialect : SqlDialect {
    override val name: String = "duckdb"
    override val supportsTransactionalDdl: Boolean = true

    override fun createSchemaSql(schema: String): String =
        "CREATE SCHEMA IF NOT EXISTS ${quoteIdentifier(schema)}"

    override fun materializeTableSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        return listOf(
            "CREATE OR REPLACE TABLE $target AS\n$selectSql"
        )
    }

    override fun materializeViewSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        return listOf(
            "CREATE OR REPLACE VIEW $target AS\n$selectSql"
        )
    }

    override fun materializeIncrementalSql(
        relation: Relation,
        selectSql: String,
        strategy: String,
        uniqueKey: List<String>,
        columns: List<String>
    ): List<String> {
        val target = qualify(relation)
        val tmp = Relation(identifier = "${relation.identifier}__jdbt_tmp")
        val tmpQuoted = quoteIdentifier(tmp.identifier)

        return when (strategy.lowercase()) {
            "append" -> listOf(
                "INSERT INTO $target\n$selectSql"
            )
            "delete+insert" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'delete+insert' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "$target.$q = $tmpQuoted.$q"
                }
                listOf(
                    "CREATE OR REPLACE TEMP TABLE $tmpQuoted AS\n$selectSql",
                    "DELETE FROM $target WHERE EXISTS (SELECT 1 FROM $tmpQuoted WHERE $joinPred)",
                    "INSERT INTO $target SELECT * FROM $tmpQuoted",
                    "DROP TABLE IF EXISTS $tmpQuoted"
                )
            }
            "merge" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'merge' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "jdbt_dest.$q = jdbt_src.$q"
                }
                val keySet = uniqueKey.map { it.lowercase() }.toSet()
                val updateCols = columns.filter { it.lowercase() !in keySet }
                val updateClause = if (updateCols.isNotEmpty()) {
                    val sets = updateCols.joinToString(", ") { col ->
                        val q = quoteIdentifier(col)
                        "$q = jdbt_src.$q"
                    }
                    "WHEN MATCHED THEN UPDATE SET $sets"
                } else {
                    ""
                }
                val insertClause = if (columns.isNotEmpty()) {
                    val colList = columns.joinToString(", ") { quoteIdentifier(it) }
                    val valList = columns.joinToString(", ") { "jdbt_src.${quoteIdentifier(it)}" }
                    "WHEN NOT MATCHED THEN INSERT ($colList) VALUES ($valList)"
                } else {
                    "WHEN NOT MATCHED THEN INSERT BY NAME"
                }
                listOf(
                    "CREATE OR REPLACE TEMP TABLE $tmpQuoted AS\n$selectSql",
                    """
                    MERGE INTO $target AS jdbt_dest
                    USING $tmpQuoted AS jdbt_src
                    ON $joinPred
                    $updateClause
                    $insertClause
                    """.trimIndent(),
                    "DROP TABLE IF EXISTS $tmpQuoted"
                )
            }
            else -> throw IllegalArgumentException(
                "Unsupported incremental_strategy '$strategy' for DuckDB. Supported: append, delete+insert, merge"
            )
        }
    }

    override fun dropRelationSql(relation: Relation, isView: Boolean): String {
        val kind = if (isView) "VIEW" else "TABLE"
        return "DROP $kind IF EXISTS ${qualify(relation)}"
    }

    override fun addCommentSql(relation: Relation, isView: Boolean, comment: String): String {
        val kind = if (isView) "VIEW" else "TABLE"
        return "COMMENT ON $kind ${qualify(relation)} IS '${escapeStringLiteral(comment)}'"
    }
}

/**
 * PostgreSQL SQL dialect.
 */
class PostgresDialect : SqlDialect {
    override val name: String = "postgres"
    override val supportsTransactionalDdl: Boolean = true

    override fun createSchemaSql(schema: String): String =
        "CREATE SCHEMA IF NOT EXISTS ${quoteIdentifier(schema)}"

    override fun materializeTableSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        val tmpRel = relation.copy(identifier = "${relation.identifier}__jdbt_tmp")
        val tmp = qualify(tmpRel)
        val targetIdent = quoteIdentifier(relation.identifier)
        return listOf(
            "DROP TABLE IF EXISTS $tmp CASCADE",
            "CREATE TABLE $tmp AS\n$selectSql",
            "DROP TABLE IF EXISTS $target CASCADE",
            "ALTER TABLE $tmp RENAME TO $targetIdent"
        )
    }

    override fun materializeViewSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        return listOf(
            "DROP VIEW IF EXISTS $target CASCADE",
            "CREATE VIEW $target AS\n$selectSql"
        )
    }

    override fun materializeIncrementalSql(
        relation: Relation,
        selectSql: String,
        strategy: String,
        uniqueKey: List<String>,
        columns: List<String>
    ): List<String> {
        val target = qualify(relation)
        val tmpQuoted = quoteIdentifier("${relation.identifier}__jdbt_tmp")

        return when (strategy.lowercase()) {
            "append" -> listOf(
                "INSERT INTO $target\n$selectSql"
            )
            "delete+insert" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'delete+insert' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "$target.$q = $tmpQuoted.$q"
                }
                listOf(
                    "DROP TABLE IF EXISTS $tmpQuoted",
                    "CREATE TEMP TABLE $tmpQuoted AS\n$selectSql",
                    "DELETE FROM $target USING $tmpQuoted WHERE $joinPred",
                    "INSERT INTO $target SELECT * FROM $tmpQuoted",
                    "DROP TABLE IF EXISTS $tmpQuoted"
                )
            }
            "merge" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'merge' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                require(columns.isNotEmpty()) {
                    "Incremental strategy 'merge' requires target column metadata for ${relation.identifier}"
                }
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "jdbt_dest.$q = jdbt_src.$q"
                }
                val keySet = uniqueKey.map { it.lowercase() }.toSet()
                val updateCols = columns.filter { it.lowercase() !in keySet }
                val updateClause = if (updateCols.isNotEmpty()) {
                    val sets = updateCols.joinToString(", ") { col ->
                        val q = quoteIdentifier(col)
                        "$q = jdbt_src.$q"
                    }
                    "WHEN MATCHED THEN UPDATE SET $sets"
                } else {
                    "WHEN MATCHED THEN DO NOTHING"
                }
                val colList = columns.joinToString(", ") { quoteIdentifier(it) }
                val valList = columns.joinToString(", ") { "jdbt_src.${quoteIdentifier(it)}" }
                listOf(
                    "DROP TABLE IF EXISTS $tmpQuoted",
                    "CREATE TEMP TABLE $tmpQuoted AS\n$selectSql",
                    """
                    MERGE INTO $target AS jdbt_dest
                    USING $tmpQuoted AS jdbt_src
                    ON $joinPred
                    $updateClause
                    WHEN NOT MATCHED THEN INSERT ($colList) VALUES ($valList)
                    """.trimIndent(),
                    "DROP TABLE IF EXISTS $tmpQuoted"
                )
            }
            else -> throw IllegalArgumentException(
                "Unsupported incremental_strategy '$strategy' for PostgreSQL. Supported: append, delete+insert, merge"
            )
        }
    }

    override fun dropRelationSql(relation: Relation, isView: Boolean): String {
        val kind = if (isView) "VIEW" else "TABLE"
        return "DROP $kind IF EXISTS ${qualify(relation)} CASCADE"
    }

    override fun addCommentSql(relation: Relation, isView: Boolean, comment: String): String {
        val kind = if (isView) "VIEW" else "TABLE"
        return "COMMENT ON $kind ${qualify(relation)} IS '${escapeStringLiteral(comment)}'"
    }
}

/**
 * Oracle SQL dialect.
 *
 * Note: Oracle DDL causes implicit commits, so supportsTransactionalDdl is false.
 * Oracle also equates schemas with database users, so schema creation is intentionally skipped.
 */
class OracleDialect : SqlDialect {
    override val name: String = "oracle"
    override val supportsTransactionalDdl: Boolean = false

    override fun normalizeMetadataIdentifier(identifier: String): String = identifier.uppercase()

    override fun createSchemaSql(schema: String): String? = null

    override fun materializeTableSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        return listOf(
            "DROP TABLE IF EXISTS $target CASCADE CONSTRAINTS",
            "CREATE TABLE $target AS\n$selectSql"
        )
    }

    override fun materializeViewSql(relation: Relation, selectSql: String): List<String> {
        val target = qualify(relation)
        return listOf(
            "CREATE OR REPLACE VIEW $target AS\n$selectSql"
        )
    }

    override fun materializeIncrementalSql(
        relation: Relation,
        selectSql: String,
        strategy: String,
        uniqueKey: List<String>,
        columns: List<String>
    ): List<String> {
        val target = qualify(relation)
        return when (strategy.lowercase()) {
            "append" -> listOf(
                "INSERT INTO $target\n$selectSql"
            )
            "delete+insert" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'delete+insert' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                val tmpRel = relation.copy(identifier = "${relation.identifier}_JDBT_TMP".take(128))
                val tmp = qualify(tmpRel)
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "$target.$q = $tmp.$q"
                }
                listOf(
                    "DROP TABLE IF EXISTS $tmp CASCADE CONSTRAINTS",
                    "CREATE TABLE $tmp AS\n$selectSql",
                    "DELETE FROM $target WHERE EXISTS (SELECT 1 FROM $tmp WHERE $joinPred)",
                    "INSERT INTO $target SELECT * FROM $tmp",
                    "DROP TABLE IF EXISTS $tmp CASCADE CONSTRAINTS"
                )
            }
            "merge" -> {
                require(uniqueKey.isNotEmpty()) {
                    "Incremental strategy 'merge' requires 'unique_key' to be configured for ${relation.identifier}"
                }
                require(columns.isNotEmpty()) {
                    "Incremental strategy 'merge' requires target column metadata for ${relation.identifier}"
                }
                val joinPred = uniqueKey.joinToString(" AND ") { key ->
                    val q = quoteIdentifier(key)
                    "jdbt_dest.$q = jdbt_src.$q"
                }
                val keySet = uniqueKey.map { it.lowercase() }.toSet()
                val updateCols = columns.filter { it.lowercase() !in keySet }
                val updateClause = if (updateCols.isNotEmpty()) {
                    val sets = updateCols.joinToString(", ") { col ->
                        val q = quoteIdentifier(col)
                        "jdbt_dest.$q = jdbt_src.$q"
                    }
                    "WHEN MATCHED THEN UPDATE SET $sets"
                } else {
                    ""
                }
                val colList = columns.joinToString(", ") { quoteIdentifier(it) }
                val valList = columns.joinToString(", ") { "jdbt_src.${quoteIdentifier(it)}" }
                listOf(
                    """
                    MERGE INTO $target jdbt_dest
                    USING (
                    $selectSql
                    ) jdbt_src
                    ON ($joinPred)
                    $updateClause
                    WHEN NOT MATCHED THEN INSERT ($colList) VALUES ($valList)
                    """.trimIndent()
                )
            }
            else -> throw IllegalArgumentException(
                "Unsupported incremental_strategy '$strategy' for Oracle. Supported: append, delete+insert, merge"
            )
        }
    }

    override fun dropRelationSql(relation: Relation, isView: Boolean): String {
        return if (isView) {
            "DROP VIEW IF EXISTS ${qualify(relation)}"
        } else {
            "DROP TABLE IF EXISTS ${qualify(relation)} CASCADE CONSTRAINTS"
        }
    }

    override fun addCommentSql(relation: Relation, isView: Boolean, comment: String): String {
        // Oracle uses COMMENT ON TABLE for both tables and views
        return "COMMENT ON TABLE ${qualify(relation)} IS '${escapeStringLiteral(comment)}'"
    }
}

object SqlDialectRegistry {
    fun resolve(type: String): SqlDialect = when (type.lowercase().trim()) {
        "duckdb", "file" -> DuckDbDialect()
        "postgres", "postgresql" -> PostgresDialect()
        "oracle" -> OracleDialect()
        else -> throw IllegalArgumentException(
            "Unsupported database type '$type'. Supported types: duckdb, postgres, oracle"
        )
    }
}
