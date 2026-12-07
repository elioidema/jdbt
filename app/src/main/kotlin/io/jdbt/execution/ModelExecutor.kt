package io.jdbt.execution

import io.jdbt.config.DbtProjectConfig
import io.jdbt.config.ProfileOutput
import io.jdbt.model.DbtModel
import io.jdbt.model.Macro
import io.jdbt.parser.MacroParser
import io.jdbt.parser.ModelParser
import io.jdbt.parser.ParsedSchemas
import io.jdbt.parser.ProfileParser
import io.jdbt.parser.ProjectParser
import io.jdbt.parser.SchemaParser
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path

/**
 * Loads a JDBT project from disk: `dbt_project.yml`, `profiles.yml`, user macros,
 * YAML schema/source files, and recursive SQL models, then applies model selection.
 */
class ModelExecutor(
    private val projectDir: Path,
    private val profilesDir: Path? = null
) {
    data class LoadedProject(
        val projectDir: Path,
        val projectConfig: DbtProjectConfig,
        val macros: List<Macro>,
        val schemas: ParsedSchemas,
        val allModels: List<DbtModel>,
        val selectedModels: List<DbtModel>,
        val targetName: String?,
        val profileOutput: ProfileOutput?
    ) {
        val projectName: String get() = projectConfig.name
        val projectVersion: String get() = projectConfig.version
        val defaultSchema: String? get() = profileOutput?.schema
    }

    fun loadProject(
        selectPatterns: List<String> = emptyList(),
        excludePatterns: List<String> = emptyList(),
        targetOverride: String? = null,
        requireProfile: Boolean = false,
        loadProfile: Boolean = true,
        echoCallback: ((String) -> Unit)? = null
    ): LoadedProject {
        val echo = echoCallback ?: {}

        val projectParser = ProjectParser()
        val projectConfig = projectParser.parseProjectConfig(projectDir)
        echo("Project: ${projectConfig.name} v${projectConfig.version} (profile: ${projectConfig.profile})")

        // Resolve profile using config.profile (not projectName!)
        val resolvedProfile: Pair<String, ProfileOutput>? = if (loadProfile) {
            val profileParser = ProfileParser()
            val profiles = profileParser.parseProfiles(projectDir, profilesDir)
            if (profiles.isNotEmpty() || requireProfile) {
                if (profiles.containsKey(projectConfig.profile) || requireProfile) {
                    profileParser.resolveTarget(profiles, projectConfig.profile, targetOverride)
                } else {
                    null
                }
            } else {
                null
            }
        } else {
            null
        }

        // Load user macros recursively (preserving default arguments)
        val macroDirs = projectConfig.macroPaths.map { projectDir.resolve(it) }
        val macros = MacroParser().loadMacros(macroDirs)
        if (macros.isNotEmpty()) {
            echo("Loaded ${macros.size} user macro(s)")
        }

        // Load schema & source definitions recursively from model-paths
        val modelDirs = projectConfig.modelPaths.map { projectDir.resolve(it) }
        val schemas = SchemaParser().loadSchemas(modelDirs)

        // Reuse one TemplateEngine across all models
        val templateEngine = TemplateEngine(
            macros = macros,
            sourceRegistry = schemas.sourceRegistry,
            defaultVars = projectConfig.vars
        )
        val modelParser = ModelParser(templateEngine, projectParser)
        val allModels = modelParser.loadModels(projectDir, projectConfig)
        echo("Discovered ${allModels.size} model(s)")

        val selector = ModelSelector(allModels, projectDir)
        val selectedModels = selector.select(selectPatterns, excludePatterns)
        if (selectPatterns.isNotEmpty() || excludePatterns.isNotEmpty()) {
            echo("Selected ${selectedModels.size} model(s) after filtering")
        }

        return LoadedProject(
            projectDir = projectDir,
            projectConfig = projectConfig,
            macros = macros,
            schemas = schemas,
            allModels = allModels,
            selectedModels = selectedModels,
            targetName = resolvedProfile?.first,
            profileOutput = resolvedProfile?.second
        )
    }
}
