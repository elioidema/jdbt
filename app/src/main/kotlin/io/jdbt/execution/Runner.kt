package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.model.ModelRunResult
import io.jdbt.model.ModelStatus
import io.jdbt.model.RunSummary
import io.jdbt.templating.RenderContext
import io.jdbt.templating.TemplateEngine
import java.time.LocalDate
import org.slf4j.LoggerFactory

/**
 * Executes a DAG of SQL models against a [DatabaseAdapter] using native Kotlin [SqlDialect] DDL.
 *
 * Supports `table`, `view`, `ephemeral`, and `incremental` (`append`, `delete+insert`, `merge`)
 * materializations, pre/post hooks, schema creation, transactional execution, and downstream
 * skip-on-failure semantics.
 */
class Runner(
    private val adapter: DatabaseAdapter,
    private val templateEngine: TemplateEngine,
    private val defaultSchema: String? = adapter.getDefaultSchema(),
    private val logSql: Boolean = false,
    private val addComments: Boolean = true,
    private val projectName: String = "jdbt",
    private val targetName: String = "default"
) {
    private val logger = LoggerFactory.getLogger(Runner::class.java)

    fun run(
        models: List<DbtModel>,
        selectedModels: List<DbtModel>? = null,
        fullRefresh: Boolean = false,
        failFast: Boolean = false,
        variables: Map<String, Any?> = emptyMap(),
        targetInfo: Map<String, Any?> = defaultTargetInfo()
    ): RunSummary {
        val runStart = System.currentTimeMillis()
        val activeModels = models.filter { it.enabled }
        val modelsToRun = (selectedModels ?: activeModels).filter { it.enabled }

        val sortedModels = DagBuilder().buildDag(modelsToRun)
        val modelMap = activeModels.associateBy { it.name }
        val refMap = SqlAssembler.buildRefMap(activeModels, defaultSchema)

        val results = mutableListOf<ModelRunResult>()
        val failedModels = mutableSetOf<String>()
        val createdSchemas = mutableSetOf<String>()

        for (model in sortedModels) {
            val relation = SqlAssembler.resolveRelation(model, defaultSchema)
            val relationName = relation.render()

            // Skip ephemeral models (they are inlined as CTEs by downstream models)
            if (model.materialized == "ephemeral") {
                logger.info("Skipping direct execution of ephemeral model: {}", model.name)
                results.add(
                    ModelRunResult(
                        modelName = model.name,
                        relation = relationName,
                        materialized = "ephemeral",
                        status = ModelStatus.SKIPPED,
                        message = "Ephemeral model (inlined as CTE)"
                    )
                )
                continue
            }

            // Skip if any upstream dependency failed in this run
            val failedUpstream = findFailedUpstream(model, modelMap, failedModels)
            if (failedUpstream != null) {
                logger.warn(
                    "Skipping model '{}' because upstream model '{}' failed",
                    model.name,
                    failedUpstream
                )
                failedModels.add(model.name)
                results.add(
                    ModelRunResult(
                        modelName = model.name,
                        relation = relationName,
                        materialized = model.materialized,
                        status = ModelStatus.SKIPPED,
                        message = "Skipped due to failed upstream model '$failedUpstream'"
                    )
                )
                continue
            }

            val modelStart = System.currentTimeMillis()
            val executedStatements = mutableListOf<String>()

            try {
                // Ensure target schema exists once per schema
                val schema = relation.schema
                if (!schema.isNullOrBlank() && createdSchemas.add(schema)) {
                    adapter.dialect.createSchemaSql(schema)?.let { schemaSql ->
                        executeAndRecord(schemaSql, executedStatements)
                    }
                }

                val existingType = adapter.getRelationType(relation)
                val isIncrementalRun = model.materialized == "incremental" &&
                    !fullRefresh &&
                    existingType == "TABLE"

                val selectSql = SqlAssembler.assembleSelectSql(
                    model = model,
                    modelMap = modelMap,
                    refMap = refMap,
                    templateEngine = templateEngine,
                    defaultSchema = defaultSchema,
                    variables = variables,
                    targetInfo = targetInfo,
                    isIncremental = isIncrementalRun
                )

                val preDropStatements = mutableListOf<String>()
                if ((model.materialized == "table" || model.materialized == "incremental") && existingType == "VIEW") {
                    preDropStatements.add(adapter.dialect.dropRelationSql(relation, isView = true))
                } else if (model.materialized == "view" && existingType == "TABLE") {
                    preDropStatements.add(adapter.dialect.dropRelationSql(relation, isView = false))
                }

                val ddlStatements = preDropStatements + when (model.materialized) {
                    "table" -> adapter.dialect.materializeTableSql(relation, selectSql)
                    "view" -> adapter.dialect.materializeViewSql(relation, selectSql)
                    "incremental" -> {
                        if (isIncrementalRun) {
                            val columns = adapter.getRelationColumns(relation)
                            adapter.dialect.materializeIncrementalSql(
                                relation = relation,
                                selectSql = selectSql,
                                strategy = model.incrementalStrategy,
                                uniqueKey = model.uniqueKey,
                                columns = columns
                            )
                        } else {
                            adapter.dialect.materializeTableSql(relation, selectSql)
                        }
                    }
                    else -> throw IllegalArgumentException(
                        "Unsupported materialization '${model.materialized}' for model '${model.name}'. " +
                            "Supported: table, view, ephemeral, incremental"
                    )
                }

                val hookContext = RenderContext(
                    refMap = refMap,
                    variables = variables,
                    thisRelation = relation,
                    isIncremental = isIncrementalRun,
                    target = targetInfo
                )

                val useTx = adapter.dialect.supportsTransactionalDdl
                if (useTx) adapter.beginTransaction()
                try {
                    for (hook in model.preHooks) {
                        val renderedHook = templateEngine.render(hook, hookContext)
                        if (renderedHook.isNotBlank()) {
                            executeAndRecord(renderedHook, executedStatements)
                        }
                    }

                    for (stmt in ddlStatements) {
                        executeAndRecord(stmt, executedStatements)
                    }

                    for (hook in model.postHooks) {
                        val renderedHook = templateEngine.render(hook, hookContext)
                        if (renderedHook.isNotBlank()) {
                            executeAndRecord(renderedHook, executedStatements)
                        }
                    }

                    if (useTx) adapter.commit()
                } catch (e: Exception) {
                    if (useTx && adapter.isInTransaction()) {
                        adapter.rollback()
                    }
                    throw e
                }

                val rowCount = if (model.materialized == "table" || model.materialized == "incremental") {
                    countRows(relation)
                } else {
                    null
                }

                if (addComments && (model.materialized == "table" || model.materialized == "view" || model.materialized == "incremental")) {
                    val isView = model.materialized == "view"
                    val comment = "JDBT - Updated on ${LocalDate.now()}"
                    adapter.dialect.addCommentSql(relation, isView, comment)?.let { commentSql ->
                        try {
                            adapter.execute(commentSql)
                        } catch (e: Exception) {
                            logger.debug("Skipping comment on {}: {}", relationName, e.message)
                        }
                    }
                }

                val durationMs = System.currentTimeMillis() - modelStart
                val modeLabel = if (isIncrementalRun) "incremental (${model.incrementalStrategy})" else model.materialized
                val rowsSuffix = if (rowCount != null) " [$rowCount rows]" else ""
                logger.info(
                    "OK {} {} -> {}{} ({} ms)",
                    modeLabel,
                    model.name,
                    relationName,
                    rowsSuffix,
                    durationMs
                )

                results.add(
                    ModelRunResult(
                        modelName = model.name,
                        relation = relationName,
                        materialized = model.materialized,
                        status = ModelStatus.SUCCESS,
                        rowCount = rowCount,
                        durationMs = durationMs,
                        executedSql = executedStatements,
                        message = "Created $modeLabel"
                    )
                )
            } catch (e: Exception) {
                val durationMs = System.currentTimeMillis() - modelStart
                logger.error("ERROR running model '{}' ({} ms): {}", model.name, durationMs, e.message)
                failedModels.add(model.name)
                results.add(
                    ModelRunResult(
                        modelName = model.name,
                        relation = relationName,
                        materialized = model.materialized,
                        status = ModelStatus.ERROR,
                        durationMs = durationMs,
                        executedSql = executedStatements,
                        message = e.message,
                        error = e
                    )
                )
                if (failFast) break
            }
        }

        return RunSummary(
            projectName = projectName,
            targetName = targetName,
            dialectName = adapter.dialect.name,
            results = results,
            totalDurationMs = System.currentTimeMillis() - runStart
        )
    }

    private fun executeAndRecord(sql: String, recorded: MutableList<String>) {
        if (logSql) {
            logger.info("Executing SQL:\n{}", sql)
        }
        recorded.add(sql)
        adapter.execute(sql)
    }

    private fun countRows(relation: io.jdbt.model.Relation): Long? {
        return try {
            val qualified = adapter.dialect.qualify(relation)
            val rows = adapter.executeQuery("SELECT COUNT(*) AS cnt FROM $qualified")
            val firstVal = rows.firstOrNull()?.values?.firstOrNull()
            (firstVal as? Number)?.toLong()
        } catch (e: Exception) {
            logger.debug("Could not count rows for {}: {}", relation.render(), e.message)
            null
        }
    }

    private fun findFailedUpstream(
        model: DbtModel,
        modelMap: Map<String, DbtModel>,
        failedModels: Set<String>
    ): String? {
        val visited = mutableSetOf<String>()
        fun search(current: DbtModel): String? {
            for (ref in current.refs) {
                if (ref in failedModels) return ref
                if (visited.add(ref)) {
                    val parent = modelMap[ref]
                    if (parent != null) {
                        val found = search(parent)
                        if (found != null) return found
                    }
                }
            }
            return null
        }
        return search(model)
    }

    private fun defaultTargetInfo(): Map<String, Any?> = mapOf(
        "name" to targetName,
        "type" to adapter.dialect.name,
        "schema" to (defaultSchema ?: ""),
        "database" to (adapter.getDatabaseName() ?: "")
    )
}
