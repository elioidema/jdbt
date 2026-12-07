package io.jdbt.model

import java.nio.file.Path

data class DbtModel(
    val name: String,
    val path: Path,
    val rawSql: String,
    val refs: Set<String> = emptySet(),
    val sources: Set<Pair<String, String>> = emptySet(),
    val config: Map<String, Any> = emptyMap(),
    val tags: List<String> = emptyList(),
    val relativePath: String = path.fileName?.toString() ?: "$name.sql"
) {
    val materialized: String
        get() = (config["materialized"] as? String)?.lowercase() ?: "view"

    val enabled: Boolean
        get() = config["enabled"] != false

    val alias: String
        get() = config["alias"] as? String ?: name

    val customSchema: String?
        get() = config["schema"] as? String

    val uniqueKey: List<String>
        get() = when (val key = config["unique_key"]) {
            is String -> listOf(key)
            is List<*> -> key.mapNotNull { it?.toString() }
            else -> emptyList()
        }

    val incrementalStrategy: String
        get() = (config["incremental_strategy"] as? String)?.lowercase()
            ?: if (uniqueKey.isNotEmpty()) "delete+insert" else "append"

    val preHooks: List<String>
        get() = extractHooks("pre_hook") + extractHooks("pre-hook")

    val postHooks: List<String>
        get() = extractHooks("post_hook") + extractHooks("post-hook")

    private fun extractHooks(key: String): List<String> = when (val value = config[key]) {
        is String -> listOf(value)
        is List<*> -> value.mapNotNull { it?.toString() }
        else -> emptyList()
    }
}
