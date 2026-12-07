package io.jdbt.cli

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.versionOption

class JdbtCommand : CliktCommand(name = "jdbt") {
    init {
        versionOption("2.0.0")
    }

    override fun help(context: Context): String =
        "JDBT - Lean, embeddable JVM SQL-DAG transformation runner (DuckDB, PostgreSQL, Oracle)"

    override fun run() = Unit
}

internal object CliVarParser {
    private val yamlMapper = ObjectMapper(YAMLFactory())

    fun parseVars(raw: String?): Map<String, Any?> {
        if (raw.isNullOrBlank()) return emptyMap()
        val typeRef = object : TypeReference<Map<String, Any?>>() {}
        return yamlMapper.readValue(raw, typeRef) ?: emptyMap()
    }
}
