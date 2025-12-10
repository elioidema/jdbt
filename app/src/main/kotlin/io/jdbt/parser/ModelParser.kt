package io.jdbt.parser

import io.jdbt.model.DbtModel
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

class ModelParser {
    // Basic regex for refs and sources. 
    // Note: This is a simplified parser and might not handle all Jinja2 syntax nuances (e.g. comments, strings with quotes).
    private val refRegex = Regex("""ref\s*\(\s*['"](\w+)['"]\s*\)""")
    private val sourceRegex = Regex("""source\s*\(\s*['"](\w+)['"]\s*,\s*['"](\w+)['"]\s*\)""")

    fun parseModel(file: Path): DbtModel {
        val rawSql = file.readText()
        val refs = refRegex.findAll(rawSql).map { it.groupValues[1] }.toSet()
        val sources = sourceRegex.findAll(rawSql).map { it.groupValues[1] to it.groupValues[2] }.toSet()
        val config = mutableMapOf<String, Any>()
        
        // Regex to parse config block: {{ config(...) }} or just config(...)
        val configRegex = Regex("""config\s*\((.*?)\)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE))
        val configMatch = configRegex.find(rawSql)
        
        if (configMatch != null) {
            val argsString = configMatch.groupValues[1]
            // Parse args like: materialized='table', alias='foo'
            // Simplified regex for named arguments
            val argRegex = Regex("""(\w+)\s*=\s*['"]([^'"]+)['"]""")
            argRegex.findAll(argsString).forEach { 
                config[it.groupValues[1]] = it.groupValues[2]
            }
        }

        return DbtModel(
            name = file.nameWithoutExtension,
            path = file,
            rawSql = rawSql,
            refs = refs,
            sources = sources,
            config = config
        )
    }
}
