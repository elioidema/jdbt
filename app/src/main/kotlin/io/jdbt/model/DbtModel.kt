package io.jdbt.model

import java.nio.file.Path

data class DbtModel(
        val name: String,
        val path: Path,
        val rawSql: String,
        val refs: Set<String>,
        val sources: Set<Pair<String, String>>,
        val config: Map<String, Any> = emptyMap(),
        val tags: List<String> = emptyList()
)
