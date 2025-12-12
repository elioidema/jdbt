package io.jdbt.model

/**
 * Represents a database relation (table/view) with database, schema, and identifier components.
 * This class provides DBT-compatible methods for rendering relation names with various options.
 */
data class Relation(
        val database: String? = null,
        val schema: String? = null,
        val identifier: String
) {
    /**
     * Renders the relation name with optional database and schema components.
     *
     * @param database Whether to include the database name (default: true if present)
     * @param schema Whether to include the schema name (default: true if present)
     * @return Fully qualified or partially qualified relation name
     */
    fun include(database: Boolean = true, schema: Boolean = true): String {
        val parts = mutableListOf<String>()

        if (database && this.database != null) {
            parts.add(this.database)
        }

        if (schema && this.schema != null) {
            parts.add(this.schema)
        }

        parts.add(identifier)

        return parts.joinToString(".")
    }

    /** Default string representation - fully qualified name. */
    override fun toString(): String {
        return include(database = true, schema = true)
    }

    /**
     * DBT-compatible render method - returns the fully qualified relation name. This is called by
     * DBT macros when outputting the relation.
     */
    fun render(): String {
        return toString()
    }

    companion object {
        /**
         * Create a Relation from a simple table name string. Parses database.schema.table format.
         */
        fun fromString(name: String): Relation {
            val parts = name.split(".")
            return when (parts.size) {
                1 -> Relation(identifier = parts[0])
                2 -> Relation(schema = parts[0], identifier = parts[1])
                3 -> Relation(database = parts[0], schema = parts[1], identifier = parts[2])
                else -> throw IllegalArgumentException("Invalid relation name: $name")
            }
        }
    }
}
