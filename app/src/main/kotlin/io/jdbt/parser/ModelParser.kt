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

        return DbtModel(
            name = file.nameWithoutExtension,
            path = file,
            rawSql = rawSql,
            refs = refs,
            sources = sources
        )
    }
}
