package io.jdbt.execution

import io.jdbt.dialect.DuckDbDialect
import io.jdbt.dialect.SqlDialect
import io.jdbt.model.DbtModel
import io.jdbt.templating.TemplateEngine
import org.slf4j.LoggerFactory

/**
 * Compiles SQL models into executable SQL without touching the database.
 */
class Compiler(
    private val templateEngine: TemplateEngine,
    private val defaultSchema: String? = null,
    private val dialect: SqlDialect = DuckDbDialect()
) {
    private val logger = LoggerFactory.getLogger(Compiler::class.java)

    fun compile(
        models: List<DbtModel>,
        modelsToCompile: List<DbtModel>? = null,
        variables: Map<String, Any?> = emptyMap(),
        targetInfo: Map<String, Any?> = emptyMap()
    ): Map<String, String> {
        val activeModels = models.filter { it.enabled }
        val targetModels = (modelsToCompile ?: activeModels).filter { it.enabled }

        val sortedModels = DagBuilder().buildDag(targetModels)
        val modelMap = activeModels.associateBy { it.name }
        val refMap = SqlAssembler.buildRefMap(activeModels, defaultSchema)

        val compiledSql = linkedMapOf<String, String>()

        for (model in sortedModels) {
            logger.info("Compiling model: {} ({})", model.name, model.materialized)
            val selectSql = SqlAssembler.assembleSelectSql(
                model = model,
                modelMap = modelMap,
                refMap = refMap,
                templateEngine = templateEngine,
                defaultSchema = defaultSchema,
                variables = variables,
                targetInfo = targetInfo,
                isIncremental = false
            )

            val relation = SqlAssembler.resolveRelation(model, defaultSchema)
            val finalSql = when (model.materialized) {
                "ephemeral" -> selectSql
                "table", "incremental" ->
                    dialect.materializeTableSql(relation, selectSql).joinToString(";\n") + ";"
                "view" ->
                    dialect.materializeViewSql(relation, selectSql).joinToString(";\n") + ";"
                else ->
                    dialect.materializeViewSql(relation, selectSql).joinToString(";\n") + ";"
            }

            compiledSql[model.name] = finalSql
        }

        return compiledSql
    }
}
