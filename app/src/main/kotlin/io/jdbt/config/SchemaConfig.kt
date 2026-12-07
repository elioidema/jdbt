package io.jdbt.config

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Represents a dbt-style schema/source YAML file found under model paths
 * (e.g., models/sources.yml, models/staging/schema.yml).
 */
data class SchemaFile(
    val version: Int = 2,
    val sources: List<SourceDefinition> = emptyList(),
    val models: List<ModelSchemaDefinition> = emptyList()
)

data class SourceDefinition(
    val name: String,
    val description: String? = null,
    val database: String? = null,
    val schema: String? = null,
    val tables: List<SourceTableDefinition> = emptyList()
)

data class SourceTableDefinition(
    val name: String,
    val identifier: String? = null,
    val description: String? = null
) {
    fun effectiveIdentifier(): String = identifier ?: name
}

data class ModelSchemaDefinition(
    val name: String,
    val description: String? = null,
    val columns: List<ColumnSchemaDefinition> = emptyList()
)

data class ColumnSchemaDefinition(
    val name: String,
    val description: String? = null,
    val tests: List<Any> = emptyList(),
    @JsonProperty("data_tests") val dataTests: List<Any> = emptyList()
) {
    fun allTests(): List<Any> = tests + dataTests
}

/**
 * Parsed generic schema test extracted from a model's column definitions.
 */
sealed class GenericTestSpec {
    abstract val testName: String
    abstract val modelName: String
    abstract val columnName: String

    data class NotNull(
        override val modelName: String,
        override val columnName: String
    ) : GenericTestSpec() {
        override val testName: String = "not_null_${modelName}_${columnName}"
    }

    data class Unique(
        override val modelName: String,
        override val columnName: String
    ) : GenericTestSpec() {
        override val testName: String = "unique_${modelName}_${columnName}"
    }

    data class AcceptedValues(
        override val modelName: String,
        override val columnName: String,
        val values: List<Any?>,
        val quote: Boolean = true
    ) : GenericTestSpec() {
        override val testName: String = "accepted_values_${modelName}_${columnName}"
    }

    data class Relationships(
        override val modelName: String,
        override val columnName: String,
        val targetModel: String,
        val targetField: String
    ) : GenericTestSpec() {
        override val testName: String = "relationships_${modelName}_${columnName}__${targetField}__${targetModel}"
    }
}

/**
 * Lookup table for declared sources and generic tests.
 */
class SourceRegistry(sources: List<SourceDefinition> = emptyList()) {
    private val lookup: Map<Pair<String, String>, ResolvedSource> = buildMap {
        for (source in sources) {
            for (table in source.tables) {
                put(
                    source.name to table.name,
                    ResolvedSource(
                        sourceName = source.name,
                        tableName = table.name,
                        database = source.database,
                        schema = source.schema ?: source.name,
                        identifier = table.effectiveIdentifier()
                    )
                )
            }
        }
    }

    fun resolve(sourceName: String, tableName: String): ResolvedSource? = lookup[sourceName to tableName]

    fun hasSource(sourceName: String, tableName: String): Boolean = lookup.containsKey(sourceName to tableName)

    fun allSources(): Collection<ResolvedSource> = lookup.values
}

data class ResolvedSource(
    val sourceName: String,
    val tableName: String,
    val database: String?,
    val schema: String?,
    val identifier: String
) {
    fun render(): String = listOfNotNull(database, schema, identifier).joinToString(".")
}
