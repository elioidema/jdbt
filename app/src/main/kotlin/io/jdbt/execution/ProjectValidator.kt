package io.jdbt.execution

import io.jdbt.model.ValidationIssue
import io.jdbt.model.ValidationResult
import io.jdbt.model.ValidationSeverity
import io.jdbt.templating.TemplateEngine

/**
 * Performs static validation of a loaded JDBT project without executing any database queries.
 *
 * Checks:
 * - Duplicate model names
 * - Missing `ref()` targets or references to disabled models
 * - Undeclared `source()` references (warning)
 * - Dependency cycles in the DAG
 * - Supported materialization types and incremental strategy requirements
 * - Jinja template syntax errors
 */
class ProjectValidator {

    private val supportedMaterializations = setOf("table", "view", "ephemeral", "incremental")

    fun validate(project: ModelExecutor.LoadedProject): ValidationResult {
        val issues = mutableListOf<ValidationIssue>()

        // 1. Duplicate model names
        project.allModels.groupBy { it.name }
            .filter { it.value.size > 1 }
            .forEach { (name, dupes) ->
                issues.add(
                    ValidationIssue(
                        ValidationSeverity.ERROR,
                        name,
                        "Duplicate model name '$name' found in: ${dupes.joinToString { it.relativePath }}"
                    )
                )
            }

        val activeModelNames = project.allModels.filter { it.enabled }.map { it.name }.toSet()
        val disabledModelNames = project.allModels.filter { !it.enabled }.map { it.name }.toSet()

        val engine = TemplateEngine(
            macros = project.macros,
            sourceRegistry = project.schemas.sourceRegistry,
            defaultVars = project.projectConfig.vars
        )

        // 2. Model-level checks
        for (model in project.allModels) {
            if (!model.enabled) continue

            if (model.materialized !in supportedMaterializations) {
                issues.add(
                    ValidationIssue(
                        ValidationSeverity.ERROR,
                        model.name,
                        "Unsupported materialization '${model.materialized}'. Supported: ${supportedMaterializations.joinToString()}"
                    )
                )
            }

            if (model.materialized == "incremental") {
                val strategy = model.incrementalStrategy
                if (strategy !in setOf("append", "delete+insert", "merge")) {
                    issues.add(
                        ValidationIssue(
                            ValidationSeverity.ERROR,
                            model.name,
                            "Unsupported incremental_strategy '$strategy'. Supported: append, delete+insert, merge"
                        )
                    )
                }
                if ((strategy == "delete+insert" || strategy == "merge") && model.uniqueKey.isEmpty()) {
                    issues.add(
                        ValidationIssue(
                            ValidationSeverity.ERROR,
                            model.name,
                            "Incremental strategy '$strategy' requires 'unique_key' to be configured"
                        )
                    )
                }
            }

            for (ref in model.refs) {
                when (ref) {
                    in disabledModelNames -> issues.add(
                        ValidationIssue(
                            ValidationSeverity.ERROR,
                            model.name,
                            "References disabled model '$ref'"
                        )
                    )
                    !in activeModelNames -> issues.add(
                        ValidationIssue(
                            ValidationSeverity.ERROR,
                            model.name,
                            "References unknown model '$ref'"
                        )
                    )
                }
            }

            for ((src, tbl) in model.sources) {
                if (!project.schemas.sourceRegistry.hasSource(src, tbl)) {
                    issues.add(
                        ValidationIssue(
                            ValidationSeverity.WARNING,
                            model.name,
                            "Source '$src.$tbl' is not declared in any schema YAML file (will fall back to '$src.$tbl')"
                        )
                    )
                }
            }

            val meta = engine.extractMetadata(model.rawSql, model.name)
            for (err in meta.templateErrors) {
                issues.add(
                    ValidationIssue(
                        ValidationSeverity.ERROR,
                        model.name,
                        "Template error: $err"
                    )
                )
            }
        }

        // 3. Cycle check
        try {
            DagBuilder().buildDag(project.allModels.filter { it.enabled })
        } catch (e: IllegalStateException) {
            issues.add(
                ValidationIssue(
                    ValidationSeverity.ERROR,
                    "DAG",
                    e.message ?: "Dependency cycle detected"
                )
            )
        }

        // 4. Generic tests referencing unknown models
        for (test in project.schemas.genericTests) {
            if (test.modelName !in activeModelNames) {
                issues.add(
                    ValidationIssue(
                        ValidationSeverity.WARNING,
                        test.testName,
                        "Schema test targets unknown or disabled model '${test.modelName}'"
                    )
                )
            }
        }

        return ValidationResult(issues)
    }
}
