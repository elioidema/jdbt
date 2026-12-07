package io.jdbt.parser

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.jdbt.config.GenericTestSpec
import io.jdbt.config.SchemaFile
import io.jdbt.config.SourceDefinition
import io.jdbt.config.SourceRegistry
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.slf4j.LoggerFactory

data class ParsedSchemas(
    val sourceRegistry: SourceRegistry,
    val sources: List<SourceDefinition>,
    val genericTests: List<GenericTestSpec>
)

/**
 * Recursively parses dbt-style YAML schema files (`models/**/*.yml` and `*.yaml`)
 * to load source definitions and generic column tests (`not_null`, `unique`,
 * `accepted_values`, `relationships`).
 */
class SchemaParser {
    private val logger = LoggerFactory.getLogger(SchemaParser::class.java)
    private val mapper = ObjectMapper(YAMLFactory())
        .registerKotlinModule()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    fun loadSchemas(modelDirs: List<Path>): ParsedSchemas {
        val sources = mutableListOf<SourceDefinition>()
        val genericTests = mutableListOf<GenericTestSpec>()

        for (dir in modelDirs) {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) continue

            Files.walk(dir).use { stream ->
                stream.asSequence()
                    .filter {
                        Files.isRegularFile(it) &&
                            (it.extension.equals("yml", ignoreCase = true) ||
                                it.extension.equals("yaml", ignoreCase = true))
                    }
                    .sorted()
                    .forEach { file ->
                        try {
                            val text = file.readText()
                            if (text.isBlank()) return@forEach
                            val schema = mapper.readValue(text, SchemaFile::class.java)
                            sources.addAll(schema.sources)
                            genericTests.addAll(extractGenericTests(schema))
                        } catch (e: Exception) {
                            logger.warn("Failed to parse schema file {}: {}", file, e.message)
                        }
                    }
            }
        }

        return ParsedSchemas(
            sourceRegistry = SourceRegistry(sources),
            sources = sources,
            genericTests = genericTests
        )
    }

    internal fun extractGenericTests(schema: SchemaFile): List<GenericTestSpec> {
        val specs = mutableListOf<GenericTestSpec>()
        for (model in schema.models) {
            for (column in model.columns) {
                for (rawTest in column.allTests()) {
                    when (rawTest) {
                        is String -> parseSimpleTest(rawTest, model.name, column.name)?.let(specs::add)
                        is Map<*, *> -> parseParameterizedTest(rawTest, model.name, column.name)?.let(specs::add)
                    }
                }
            }
        }
        return specs
    }

    private fun parseSimpleTest(testName: String, modelName: String, columnName: String): GenericTestSpec? =
        when (testName.lowercase().trim()) {
            "not_null" -> GenericTestSpec.NotNull(modelName, columnName)
            "unique" -> GenericTestSpec.Unique(modelName, columnName)
            else -> {
                logger.warn("Unsupported generic test '{}' on {}.{}", testName, modelName, columnName)
                null
            }
        }

    private fun parseParameterizedTest(
        testMap: Map<*, *>,
        modelName: String,
        columnName: String
    ): GenericTestSpec? {
        val entry = testMap.entries.firstOrNull() ?: return null
        val testName = entry.key?.toString()?.lowercase()?.trim() ?: return null
        val params = entry.value as? Map<*, *> ?: emptyMap<Any, Any>()

        return when (testName) {
            "not_null" -> GenericTestSpec.NotNull(modelName, columnName)
            "unique" -> GenericTestSpec.Unique(modelName, columnName)
            "accepted_values" -> {
                val values = (params["values"] as? List<*>) ?: emptyList<Any?>()
                val quote = params["quote"] as? Boolean ?: true
                GenericTestSpec.AcceptedValues(modelName, columnName, values, quote)
            }
            "relationships" -> {
                val rawTo = params["to"]?.toString() ?: return null
                val field = params["field"]?.toString() ?: return null
                val targetModel = extractRefName(rawTo)
                GenericTestSpec.Relationships(modelName, columnName, targetModel, field)
            }
            else -> {
                logger.warn("Unsupported generic test '{}' on {}.{}", testName, modelName, columnName)
                null
            }
        }
    }

    private fun extractRefName(rawTo: String): String {
        val refRegex = Regex("""ref\(\s*['"]([^'"]+)['"]\s*\)""")
        return refRegex.find(rawTo)?.groupValues?.get(1) ?: rawTo.trim()
    }
}
