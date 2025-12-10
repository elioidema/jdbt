package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.time.LocalDate
import org.slf4j.LoggerFactory

class Runner(private val adapter: DatabaseAdapter, private val templateEngine: TemplateEngine) {
    private val logger = LoggerFactory.getLogger(Runner::class.java)

    fun run(models: List<DbtModel>) {
        // Filter disabled models
        val activeModels = models.filter { it.config["enabled"] != false }

        val dagBuilder = DagBuilder()
        val sortedModels = dagBuilder.buildDag(activeModels)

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

        val context = activeModels.associate { it.name to resolveTargetName(it) }

        sortedModels.forEach { model ->
            logger.info("Running model: ${model.name}")
            val renderedSql = templateEngine.render(model.rawSql, context)
            val targetName = resolveTargetName(model)

            // Handle materialization (simplified)
            // In real DBT, this is done via macros. Here we do hardcoded wrapping.
            val materialized = model.config["materialized"] as? String ?: "view"
            val finalSql =
                    when (materialized) {
                        "table" -> "CREATE TABLE IF NOT EXISTS $targetName AS $renderedSql"
                        "view" -> "CREATE OR REPLACE VIEW $targetName AS $renderedSql"
                        "ephemeral" ->
                                "" // Do nothing, just use CTE in other models (not implemented yet)
                        else -> "CREATE OR REPLACE VIEW $targetName AS $renderedSql"
                    }

            if (finalSql.isNotEmpty()) {
                // Ensure schema exists if specified
                val customSchema = model.config["schema"] as? String
                if (customSchema != null) {
                    val defaultSchema = adapter.getDefaultSchema()
                    val finalSchema =
                            if (defaultSchema != null) "${defaultSchema}_${customSchema}"
                            else customSchema
                    try {
                        adapter.createSchemaIfNotExists(finalSchema)
                    } catch (e: Exception) {
                        logger.warn("Failed to create schema $finalSchema: ${e.message}")
                    }
                }

                adapter.execute(finalSql)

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
