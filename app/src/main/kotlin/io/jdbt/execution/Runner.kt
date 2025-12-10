package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import java.time.LocalDate
import org.slf4j.LoggerFactory

class Runner(private val adapter: DatabaseAdapter, private val templateEngine: TemplateEngine) {
    private val logger = LoggerFactory.getLogger(Runner::class.java)

    fun run(models: List<DbtModel>) {
        val dagBuilder = DagBuilder()
        val sortedModels = dagBuilder.buildDag(models)

        // Build context for rendering (map model name to target table name)
        // For simplicity, assuming target table name is same as model name
        val context = models.associate { it.name to it.name }

        sortedModels.forEach { model ->
            logger.info("Running model: ${model.name}")
            val renderedSql = templateEngine.render(model.rawSql, context)

            // Handle materialization (simplified)
            // In real DBT, this is done via macros. Here we do hardcoded wrapping.
            val materialized = model.config["materialized"] as? String ?: "view"
            val finalSql =
                    when (materialized) {
                        "table" -> "CREATE TABLE IF NOT EXISTS ${model.name} AS $renderedSql"
                        "view" -> "CREATE OR REPLACE VIEW ${model.name} AS $renderedSql"
                        "ephemeral" ->
                                "" // Do nothing, just use CTE in other models (not implemented yet)
                        else -> "CREATE OR REPLACE VIEW ${model.name} AS $renderedSql"
                    }

            if (finalSql.isNotEmpty()) {
                adapter.execute(finalSql)

                // Add comment
                if (materialized == "table" || materialized == "view") {
                    val objectType = if (materialized == "table") "TABLE" else "VIEW"
                    val comment = "JDBT - Created on ${java.time.LocalDate.now()}"
                    try {
                        adapter.addComment(objectType, model.name, comment)
                    } catch (e: Exception) {
                        logger.warn(
                                "Failed to add comment to $objectType ${model.name}: ${e.message}"
                        )
                    }
                }
            }
        }
    }
}
