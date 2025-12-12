package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.time.LocalDate
import org.slf4j.LoggerFactory

class Runner(
        private val adapter: DatabaseAdapter,
        private val templateEngine: TemplateEngine,
        private val logSql: Boolean = false
) {
    private val logger = LoggerFactory.getLogger(Runner::class.java)

    fun run(models: List<DbtModel>, selectedModels: List<DbtModel>? = null) {
        // ... (rest of method, no change needed until logging)

        // Filter disabled models
        val activeModels = models.filter { it.config["enabled"] != false }

        // Determine which models to actually execute
        val modelsToRun =
                if (selectedModels != null) {
                    selectedModels.filter { it.config["enabled"] != false }
                } else {
                    activeModels
                }

        val dagBuilder = DagBuilder()
        val sortedModels = dagBuilder.buildDag(modelsToRun)

        // Build context for rendering (map model name to target table name)
        fun resolveTargetName(model: DbtModel): String {
            val alias = model.config["alias"] as? String ?: model.name
            val customSchema = model.config["schema"] as? String

            if (customSchema != null) {
                val defaultSchema = adapter.getDefaultSchema()
                val finalSchema =
                        if (defaultSchema != null) "${defaultSchema}_${customSchema}"
                        else customSchema
                return "$finalSchema.$alias"
            }
            return alias
        }

        val context = activeModels.associate { it.name to resolveTargetName(it) }.toMutableMap()
        val modelMap = activeModels.associateBy { it.name }
        val ephemeralSql = mutableMapOf<String, String>()

        fun getRecursiveEphemeralRefs(
                model: DbtModel,
                visited: MutableSet<String> = mutableSetOf()
        ): List<DbtModel> {
            val refs = mutableListOf<DbtModel>()
            model.refs.forEach { refName ->
                if (refName !in visited) {
                    visited.add(refName)
                    val refModel = modelMap[refName]
                    if (refModel != null && refModel.config["materialized"] == "ephemeral") {
                        refs.addAll(getRecursiveEphemeralRefs(refModel, visited))
                        refs.add(refModel)
                    }
                }
            }
            return refs
        }

        sortedModels.forEach { model ->
            logger.info("Running model: ${model.name}")
            val renderedSql = templateEngine.render(model.rawSql, context)
            val targetName = resolveTargetName(model)

            // Handle materialization (simplified)
            // In real DBT, this is done via macros. Here we do hardcoded wrapping.
            val materialized = model.config["materialized"] as? String ?: "view"

            if (materialized == "ephemeral") {
                // For ephemeral models, we don't execute anything.
                // We map the name to the target name so refs use the CTE name.
                context[model.name] = targetName
                // Store rendered SQL but don't execute
                ephemeralSql[model.name] = renderedSql
            } else {
                // Collect ephemeral dependencies
                val ephemeralDeps = getRecursiveEphemeralRefs(model)
                // Distinct and Sort by execution order (to respect dependencies between ephemerals)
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

                            // Simple check for existing WITH clause (case insensitive)
                            // This is a naive implementation; a proper SQL parser would be better.
                            if (renderedSql.trimStart().startsWith("WITH", ignoreCase = true)) {
                                "WITH $ctes,\n" + renderedSql.substringAfter("WITH").trimStart()
                            } else {
                                "WITH $ctes\n$renderedSql"
                            }
                        } else {
                            renderedSql
                        }

                if (finalSqlStatement.isNotEmpty()) {
                    // Ensure schema exists if specified
                    val customSchema = model.config["schema"] as? String
                    if (customSchema != null) {
                        val defaultSchema = adapter.getDefaultSchema()
                        val finalSchema =
                                if (defaultSchema != null) "${defaultSchema}_${customSchema}"
                                else customSchema
                        try {
                            // Use macro for schema creation
                            val schemaSql =
                                    templateEngine.render(
                                            "{{ create_schema(schema_name) }}",
                                            mapOf("schema_name" to finalSchema)
                                    )
                            adapter.execute(schemaSql)
                        } catch (e: Exception) {
                            logger.warn("Failed to create schema $finalSchema: ${e.message}")
                        }
                    }

                    val start = System.currentTimeMillis()
                    var rows = 0
                    try {
                        // Create Relation object for DBT macros
                        val relation = io.jdbt.model.Relation.fromString(targetName)

                        // DBT macros expect (temporary, relation, sql)
                        // System macros expect (target_relation, sql)
                        val contextVars =
                                mapOf(
                                        "temporary" to false,
                                        "relation" to relation,
                                        "target_relation" to targetName,
                                        "sql" to finalSqlStatement
                                )

                        val finalSql =
                                when (materialized) {
                                    "table" ->
                                            templateEngine.render(
                                                    "{{ postgres__create_table_as(temporary, relation, sql) }}",
                                                    contextVars
                                            )
                                    "view" ->
                                            templateEngine.render(
                                                    "{{ default__create_view_as(relation, sql) }}",
                                                    contextVars
                                            )
                                    else ->
                                            templateEngine.render(
                                                    "{{ default__create_view_as(relation, sql) }}",
                                                    contextVars
                                            )
                                }

                        if (logSql) {
                            logger.info("Executing DDL: $finalSql")
                        }
                        adapter.execute(finalSql)

                        // Explicitly count rows for tables
                        if (materialized == "table") {
                            val countResult =
                                    adapter.executeQuery("SELECT COUNT(*) FROM $targetName")
                            if (countResult.isNotEmpty()) {
                                // Extract first value from first row, regardless of column name
                                val countVal = countResult[0].values.firstOrNull()
                                rows =
                                        when (countVal) {
                                            is Number -> countVal.toInt()
                                            else -> 0
                                        }
                            }
                        }
                    } catch (e: Exception) {
                        logger.error("Error running model ${model.name}", e)
                        throw e
                    }
                    val end = System.currentTimeMillis()
                    val duration = (end - start) / 1000.0

                    val status = "OK"
                    val createdMsg = "created $materialized"

                    val rowsMsg = if (materialized == "table") " with $rows rows" else ""

                    logger.info("$status $createdMsg ${targetName}${rowsMsg} in ${duration}s")

                    // Add comment
                    if (materialized == "table" || materialized == "view") {
                        val objectType = if (materialized == "table") "TABLE" else "VIEW"
                        val comment = "JDBT - Created on ${java.time.LocalDate.now()}"
                        try {
                            adapter.addComment(objectType, targetName, comment)
                        } catch (e: Exception) {
                            logger.warn(
                                    "Failed to add comment to $objectType $targetName: ${e.message}"
                            )
                        }
                    }
                }
            }
        }
    }
}
