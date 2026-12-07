package io.jdbt.parser

import io.jdbt.config.DbtProjectConfig
import io.jdbt.model.DbtModel
import io.jdbt.model.Macro
import io.jdbt.templating.TemplateEngine
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.streams.asSequence

class ModelParser(
    private val templateEngine: TemplateEngine,
    private val projectParser: ProjectParser = ProjectParser()
) {
    constructor(macros: List<Macro> = emptyList()) : this(TemplateEngine(macros))

    fun parseModel(
        file: Path,
        projectDir: Path? = null,
        projectConfig: DbtProjectConfig? = null,
        modelRootDir: Path? = null
    ): DbtModel {
        val rawSql = file.readText()
        val modelName = file.nameWithoutExtension
        val metadata = templateEngine.extractMetadata(rawSql, modelName)

        val folderSegments = if (modelRootDir != null) {
            val relParent = modelRootDir.relativize(file).parent
            relParent?.map { it.toString() } ?: emptyList()
        } else {
            emptyList()
        }

        val projectLevelConfig = if (projectConfig != null) {
            projectParser.resolveModelProjectConfig(projectConfig, folderSegments, modelName)
        } else {
            emptyMap()
        }

        // Merge: dbt_project.yml config first, inline {{ config(...) }} overrides it
        val mergedConfig = mutableMapOf<String, Any>()
        mergedConfig.putAll(projectLevelConfig)
        mergedConfig.putAll(metadata.config)

        // Merge tags from both sources rather than dropping project-level tags
        val projectTags = extractTags(projectLevelConfig["tags"])
        val inlineTags = metadata.tags
        val combinedTags = (projectTags + inlineTags).distinct()
        if (combinedTags.isNotEmpty()) {
            mergedConfig["tags"] = combinedTags
        }

        val relativePath = if (projectDir != null) {
            projectDir.relativize(file).toString().replace("\\", "/")
        } else {
            file.fileName.toString()
        }

        return DbtModel(
            name = modelName,
            path = file,
            rawSql = rawSql,
            refs = metadata.refs,
            sources = metadata.sources,
            config = mergedConfig,
            tags = combinedTags,
            relativePath = relativePath
        )
    }

    /**
     * Recursively discovers and parses all `.sql` files under the configured `model-paths`.
     */
    fun loadModels(projectDir: Path, projectConfig: DbtProjectConfig): List<DbtModel> {
        val models = mutableListOf<DbtModel>()

        for (relativeModelPath in projectConfig.modelPaths) {
            val modelDir = projectDir.resolve(relativeModelPath)
            if (!Files.exists(modelDir) || !Files.isDirectory(modelDir)) continue

            Files.walk(modelDir).use { stream ->
                stream.asSequence()
                    .filter { Files.isRegularFile(it) && it.extension.equals("sql", ignoreCase = true) }
                    .sorted()
                    .forEach { file ->
                        models.add(parseModel(file, projectDir, projectConfig, modelDir))
                    }
            }
        }

        return models
    }

    private fun extractTags(value: Any?): List<String> = when (value) {
        is List<*> -> value.mapNotNull { it?.toString() }
        is String -> listOf(value)
        else -> emptyList()
    }
}
