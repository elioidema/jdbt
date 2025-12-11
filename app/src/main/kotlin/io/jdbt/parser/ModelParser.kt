package io.jdbt.parser

import io.jdbt.model.DbtModel
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

class ModelParser {

    fun parseModel(file: Path): DbtModel {
        val rawSql = file.readText()
        val engine = io.jdbt.templating.TemplateEngine()
        val metadata = engine.extractMetadata(rawSql)

        return DbtModel(
                name = file.nameWithoutExtension,
                path = file,
                rawSql = rawSql,
                refs = metadata.refs,
                sources = metadata.sources,
                config = metadata.config,
                tags = metadata.tags
        )
    }
}
