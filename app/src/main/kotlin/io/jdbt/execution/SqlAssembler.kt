package io.jdbt.execution

import io.jdbt.model.DbtModel
import io.jdbt.model.Relation
import io.jdbt.templating.RenderContext
import io.jdbt.templating.TemplateEngine

/**
 * Shared SQL assembly utilities used by [Compiler], [Runner], and [TestRunner]
 * for resolving target [Relation]s and inlining ephemeral upstream models as CTEs.
 */
object SqlAssembler {

    fun resolveRelation(model: DbtModel, defaultSchema: String?): Relation {
        val customSchema = model.customSchema
        val finalSchema = when {
            !customSchema.isNullOrBlank() && !defaultSchema.isNullOrBlank() -> "${defaultSchema}_${customSchema}"
            !customSchema.isNullOrBlank() -> customSchema
            else -> defaultSchema?.takeIf { it.isNotBlank() }
        }
        return Relation(
            schema = finalSchema,
            identifier = model.alias,
            type = model.materialized
        )
    }

    fun buildRefMap(activeModels: List<DbtModel>, defaultSchema: String?): Map<String, String> =
        activeModels.associate { model ->
            val refTarget = if (model.materialized == "ephemeral") {
                model.alias
            } else {
                resolveRelation(model, defaultSchema).render()
            }
            model.name to refTarget
        }

    /**
     * Collects all upstream ephemeral models referenced by [model] in topological dependency order
     * (deepest upstream ephemeral first), even if those ephemeral models were not explicitly selected.
     */
    fun collectEphemeralDependencies(
        model: DbtModel,
        modelMap: Map<String, DbtModel>
    ): List<DbtModel> {
        val ordered = mutableListOf<DbtModel>()
        val visited = mutableSetOf<String>()

        fun visit(current: DbtModel) {
            for (refName in current.refs.sorted()) {
                val refModel = modelMap[refName] ?: continue
                if (refModel.materialized == "ephemeral" && visited.add(refModel.name)) {
                    visit(refModel)
                    ordered.add(refModel)
                }
            }
        }

        visit(model)
        return ordered
    }

    /**
     * Renders [model] SQL and injects any upstream ephemeral dependencies as leading CTEs.
     */
    fun assembleSelectSql(
        model: DbtModel,
        modelMap: Map<String, DbtModel>,
        refMap: Map<String, String>,
        templateEngine: TemplateEngine,
        defaultSchema: String?,
        variables: Map<String, Any?> = emptyMap(),
        targetInfo: Map<String, Any?> = emptyMap(),
        isIncremental: Boolean = false
    ): String {
        val thisRelation = resolveRelation(model, defaultSchema)
        val renderedSql = templateEngine.render(
            model.rawSql,
            RenderContext(
                refMap = refMap,
                variables = variables,
                thisRelation = thisRelation,
                isIncremental = isIncremental,
                target = targetInfo
            )
        ).trim().trimEnd(';')

        val ephemeralDeps = collectEphemeralDependencies(model, modelMap)
        if (ephemeralDeps.isEmpty()) return renderedSql

        val ctes = ephemeralDeps.joinToString(",\n") { dep ->
            val depSql = templateEngine.render(
                dep.rawSql,
                RenderContext(
                    refMap = refMap,
                    variables = variables,
                    thisRelation = resolveRelation(dep, defaultSchema),
                    isIncremental = false,
                    target = targetInfo
                )
            ).trim().trimEnd(';')
            "${dep.alias} AS (\n$depSql\n)"
        }

        return injectCtes(renderedSql, ctes)
    }

    internal fun injectCtes(renderedSql: String, ctes: String): String {
        val withRegex = Regex("""(?is)^\s*WITH\s+(RECURSIVE\s+)?(.*)$""")
        val match = withRegex.find(renderedSql)
        return if (match != null) {
            val recursive = match.groupValues[1]
            val rest = match.groupValues[2].trimStart()
            "WITH ${recursive}$ctes,\n$rest"
        } else {
            "WITH $ctes\n$renderedSql"
        }
    }
}
