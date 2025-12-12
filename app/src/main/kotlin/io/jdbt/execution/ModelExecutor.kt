package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ProjectParser
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries

/**
 * Handles common model processing logic shared between compile and run commands.
 *
 * This class encapsulates:
 * - Project configuration parsing
 * - Macro loading
 * - Model parsing
 * - Model selection/filtering
 */
class ModelExecutor(private val projectDir: Path) {

    /** Result of model processing containing all necessary data. */
    data class ProcessingResult(
            val projectName: String,
            val projectVersion: String,
            val macros: List<io.jdbt.model.Macro>,
            val allModels: List<DbtModel>,
            val selectedModels: List<DbtModel>,
            val defaultSchema: String?
    )

    /**
     * Process models with optional selection filters.
     *
     * @param selectPatterns Model selection patterns (e.g., wildcards, graph operators)
     * @param excludePatterns Model exclusion patterns
     * @param echoCallback Optional callback for logging messages
     * @return ProcessingResult containing all processed data
     */
    fun processModels(
            selectPatterns: List<String> = emptyList(),
            excludePatterns: List<String> = emptyList(),
            echoCallback: ((String) -> Unit)? = null
    ): ProcessingResult {
        val echo = echoCallback ?: {}

        // 1. Parse project configuration
        val projectParser = ProjectParser()
        val config = projectParser.parseProjectConfig(projectDir)
        echo("Project: ${config.name} version ${config.version}")

        // 2. Load macros
        val macroParser = MacroParser()
        val macroDirs = config.macroPaths.map { projectDir.resolve(it) }
        val macros = macroParser.loadMacros(macroDirs)
        echo("Loaded ${macros.size} macros")

        // 3. Parse models
        val modelParser = ModelParser(macros)
        val models =
                config.modelPaths.flatMap { path ->
                    val modelDir = projectDir.resolve(path)
                    if (modelDir.toFile().exists()) {
                        modelDir.listDirectoryEntries("*.sql").map { modelParser.parseModel(it) }
                    } else {
                        emptyList()
                    }
                }
        echo("Found ${models.size} models")

        // 4. Apply model selection
        val selector = ModelSelector(models, projectDir)
        val selectedModels = selector.select(selectPatterns, excludePatterns)

        if (selectPatterns.isNotEmpty() || excludePatterns.isNotEmpty()) {
            echo("Selected ${selectedModels.size} models after applying filters")
        }

        // 5. Get default schema from profile (if available)
        val profileParser = io.jdbt.parser.ProfileParser()
        val profiles = profileParser.parseProfiles(projectDir)
        val profileName = config.profile
        val profile = profiles[profileName]
        val defaultSchema =
                profile?.let { p ->
                    val targetName = p.target
                    p.outputs[targetName]?.schema
                }

        return ProcessingResult(
                projectName = config.name,
                projectVersion = config.version,
                macros = macros,
                allModels = models,
                selectedModels = selectedModels,
                defaultSchema = defaultSchema
        )
    }
}
