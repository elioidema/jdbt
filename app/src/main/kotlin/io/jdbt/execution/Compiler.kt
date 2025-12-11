package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import org.slf4j.LoggerFactory

/**
 * Compiles DBT models into executable SQL without executing them. This is similar to `dbt compile`
 * - it renders templates, resolves macros, and generates the final SQL that would be executed.
 */
class Compiler(
        private val templateEngine: TemplateEngine,
        private val defaultSchema: String? = null
) {
    private val logger = LoggerFactory.getLogger(Compiler::class.java)

    /**
     * Compiles all models and returns a map of model name to compiled SQL. Models are processed in
     * topological order to ensure dependencies are resolved.
     *
     * @param models All models in the project (needed for context)
     * @param modelsToCompile Specific models to compile (if null, compiles all)
     * @return Map of model name to compiled SQL
     */
    fun compile(
            models: List<DbtModel>,
            modelsToCompile: List<DbtModel>? = null
    ): Map<String, String> {
        // Filter disabled models
        val activeModels = models.filter { it.config["enabled"] != false }

        // Determine which models to compile
        val targetModels =
                if (modelsToCompile != null) {
                    modelsToCompile.filter { it.config["enabled"] != false }
                } else {
                    activeModels
                }

        val dagBuilder = DagBuilder()
        val sortedModels = dagBuilder.buildDag(targetModels)

        // Build context for rendering (map model name to target table name)
        val context = activeModels.associate { it.name to resolveTargetName(it) }.toMutableMap()
        val modelMap = activeModels.associateBy { it.name }
        val ephemeralSql = mutableMapOf<String, String>()
        val compiledSql = mutableMapOf<String, String>()

        sortedModels.forEach { model ->
            logger.info("Compiling model: ${model.name}")
            val renderedSql = templateEngine.render(model.rawSql, context)
            val targetName = resolveTargetName(model)

            val materialized = model.config["materialized"] as? String ?: "view"

            if (materialized == "ephemeral") {
                // For ephemeral models, store the rendered SQL
                context[model.name] = targetName
                ephemeralSql[model.name] = renderedSql
                // Also save it to compiled output for inspection
                compiledSql[model.name] = renderedSql
            } else {
                // Collect ephemeral dependencies
                val ephemeralDeps = getRecursiveEphemeralRefs(model, modelMap)
                val sortedEphemeralDeps =
                        ephemeralDeps.distinct().sortedBy { sortedModels.indexOf(it) }

                val finalSqlStatement =
                        if (sortedEphemeralDeps.isNotEmpty()) {
                            val ctes =
                                    sortedEphemeralDeps
                                            .map { dep ->
                                                val sql = ephemeralSql[dep.name] ?: ""
                                                val depTargetName = resolveTargetName(dep)
                                                "$depTargetName AS (\n$sql\n)"
                                            }
                                            .joinToString(",\n")

                            // Check for existing WITH clause
                            if (renderedSql.trimStart().startsWith("WITH", ignoreCase = true)) {
                                "WITH $ctes,\n" + renderedSql.substringAfter("WITH").trimStart()
                            } else {
                                "WITH $ctes\n$renderedSql"
                            }
                        } else {
                            renderedSql
                        }

                val finalSql =
                        when (materialized) {
                            "table" -> "CREATE TABLE $targetName AS $finalSqlStatement"
                            "view" -> "CREATE OR REPLACE VIEW $targetName AS $finalSqlStatement"
                            else -> "CREATE OR REPLACE VIEW $targetName AS $finalSqlStatement"
                        }

                compiledSql[model.name] = finalSql
            }
        }

        return compiledSql
    }

    /** Resolves the target name for a model, considering alias and schema configuration. */
    private fun resolveTargetName(model: DbtModel): String {
        val alias = model.config["alias"] as? String ?: model.name
        val customSchema = model.config["schema"] as? String

        if (customSchema != null) {
            val finalSchema =
                    if (defaultSchema != null) "${defaultSchema}_${customSchema}" else customSchema
            return "$finalSchema.$alias"
        }
        return alias
    }

    /** Recursively collects all ephemeral model dependencies. */
    private fun getRecursiveEphemeralRefs(
            model: DbtModel,
            modelMap: Map<String, DbtModel>,
            visited: MutableSet<String> = mutableSetOf()
    ): List<DbtModel> {
        val refs = mutableListOf<DbtModel>()
        model.refs.forEach { refName ->
            if (refName !in visited) {
                visited.add(refName)
                val refModel = modelMap[refName]
                if (refModel != null && refModel.config["materialized"] == "ephemeral") {
                    refs.addAll(getRecursiveEphemeralRefs(refModel, modelMap, visited))
                    refs.add(refModel)
                }
            }
        }
        return refs
    }
}
