package io.jdbt.parser

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.jdbt.config.DbtProjectConfig
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import org.slf4j.LoggerFactory

class ProjectParser {
    private val logger = LoggerFactory.getLogger(ProjectParser::class.java)
    private val mapper = ObjectMapper(YAMLFactory())
        .registerKotlinModule()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    fun parseProjectConfig(projectDir: Path): DbtProjectConfig {
        val projectFile = projectDir.resolve("dbt_project.yml")
        if (!projectFile.exists()) {
            throw IllegalArgumentException("dbt_project.yml not found in ${projectDir.toAbsolutePath()}")
        }
        val config = mapper.readValue(projectFile.readText(), DbtProjectConfig::class.java)

        if (config.unknownProperties.isNotEmpty()) {
            logger.warn(
                "The following keys in dbt_project.yml are not supported by JDBT: {}",
                config.unknownProperties.keys
            )
        }

        return config
    }

    /**
     * Resolves hierarchical model configuration from dbt_project.yml `models:` section.
     *
     * Example:
     * ```yaml
     * models:
     *   my_project:
     *     +materialized: view
     *     marts:
     *       +materialized: table
     *       +tags: ['core']
     *       orders:
     *         +alias: fct_orders
     * ```
     *
     * More specific paths override less specific ones; `+key` and plain `key` are both supported.
     */
    fun resolveModelProjectConfig(
        projectConfig: DbtProjectConfig,
        relativePathFromModelRoot: List<String>,
        modelName: String
    ): Map<String, Any> {
        val result = mutableMapOf<String, Any>()
        val rootNode = projectConfig.models[projectConfig.name] as? Map<*, *> ?: return result

        applyConfigEntries(rootNode, result)

        var current: Map<*, *>? = rootNode
        for (segment in relativePathFromModelRoot) {
            current = current?.get(segment) as? Map<*, *> ?: break
            applyConfigEntries(current, result)
        }

        val modelNode = current?.get(modelName) as? Map<*, *>
        if (modelNode != null) {
            applyConfigEntries(modelNode, result)
        }

        return result
    }

    private fun applyConfigEntries(node: Map<*, *>, target: MutableMap<String, Any>) {
        val knownConfigKeys = setOf(
            "materialized",
            "schema",
            "alias",
            "tags",
            "enabled",
            "unique_key",
            "incremental_strategy",
            "pre_hook",
            "pre-hook",
            "post_hook",
            "post-hook"
        )
        for ((rawKey, rawValue) in node) {
            val keyStr = rawKey?.toString() ?: continue
            if (rawValue == null) continue

            val normalizedKey = if (keyStr.startsWith("+")) keyStr.substring(1) else keyStr
            if (keyStr.startsWith("+") || (normalizedKey in knownConfigKeys && rawValue !is Map<*, *>)) {
                if (normalizedKey == "tags") {
                    val existing = when (val prev = target["tags"]) {
                        is List<*> -> prev.mapNotNull { it?.toString() }
                        is String -> listOf(prev)
                        else -> emptyList()
                    }
                    val incoming = when (rawValue) {
                        is List<*> -> rawValue.mapNotNull { it?.toString() }
                        is String -> listOf(rawValue)
                        else -> emptyList()
                    }
                    target["tags"] = (existing + incoming).distinct()
                } else {
                    target[normalizedKey] = rawValue
                }
            }
        }
    }
}
