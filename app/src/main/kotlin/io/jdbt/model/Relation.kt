package io.jdbt.model

import com.hubspot.jinjava.el.ext.NamedParameter

/**
 * Represents a database relation (table or view) with optional database and schema qualifiers.
 */
data class Relation(
    val database: String? = null,
    val schema: String? = null,
    val identifier: String,
    val type: String? = null
) {
    fun include(database: Any = true, schema: Any = true): String {
        val includeDb = when (database) {
            is Boolean -> database
            is NamedParameter -> database.value as? Boolean ?: true
            else -> true
        }
        val includeSchema = when (schema) {
            is Boolean -> schema
            is NamedParameter -> schema.value as? Boolean ?: true
            else -> true
        }

        val parts = mutableListOf<String>()
        if (includeDb && !this.database.isNullOrBlank()) parts.add(this.database)
        if (includeSchema && !this.schema.isNullOrBlank()) parts.add(this.schema)
        parts.add(identifier)
        return parts.joinToString(".")
    }

    fun render(): String = include(database = true, schema = true)

    override fun toString(): String = render()

    fun withoutIdentifier(): Relation = copy(identifier = "")

    fun incorporate(
        database: String? = this.database,
        schema: String? = this.schema,
        identifier: String = this.identifier,
        type: String? = this.type
    ): Relation = Relation(database, schema, identifier, type)

    companion object {
        fun fromString(name: String, type: String? = null): Relation {
            val parts = name.split(".").map { it.trim() }.filter { it.isNotEmpty() }
            return when (parts.size) {
                1 -> Relation(identifier = parts[0], type = type)
                2 -> Relation(schema = parts[0], identifier = parts[1], type = type)
                3 -> Relation(database = parts[0], schema = parts[1], identifier = parts[2], type = type)
                else -> throw IllegalArgumentException("Invalid relation name: '$name'")
            }
        }
    }
}
