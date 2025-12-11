package io.jdbt.execution

import io.jdbt.model.DbtModel
import java.nio.file.Path

/**
 * Handles model selection and exclusion based on DBT-style selection syntax. Supports:
 * - Direct model names: "model_a"
 * - Wildcards: "model_*", "*_example"
 * - Graph operators: "+model_b" (upstream), "model_a+" (downstream), "+model_b+" (both)
 * - At operator: "@model_b" (model + ancestors of descendants)
 * - Selector methods: "tag:tagname", "path:models/subdir", "config.key:value"
 * - Union (space-separated): "model_a model_b"
 * - Intersection (comma-separated): "tag:nightly,path:models/staging"
 */
class ModelSelector(private val models: List<DbtModel>, private val projectDir: Path) {

    private val modelMap = models.associateBy { it.name }

    /**
     * Selects models based on selection criteria and applies exclusions.
     * @param selectors List of selection patterns (union of all patterns)
     * @param excludes List of exclusion patterns
     * @return Filtered list of models
     */
    fun select(selectors: List<String>, excludes: List<String> = emptyList()): List<DbtModel> {
        if (selectors.isEmpty()) {
            // No selectors means select all models
            val selected = models.toSet()
            val excluded = excludes.flatMap { parseSelector(it) }.toSet()
            return (selected - excluded).toList()
        }

        // Union of all selectors
        val selected = selectors.flatMap { parseSelector(it) }.toSet()
        val excluded = excludes.flatMap { parseSelector(it) }.toSet()

        return (selected - excluded).toList()
    }

    /** Parses a single selector pattern which may contain comma-separated parts (intersection). */
    private fun parseSelector(selector: String): Set<DbtModel> {
        val trimmed = selector.trim()

        // Check for intersection (comma-separated)
        if (trimmed.contains(',')) {
            val parts = trimmed.split(',').map { it.trim() }
            // Start with all models and intersect with each part
            return parts.fold(models.toSet()) { acc, part ->
                acc.intersect(parseSingleSelector(part).toSet())
            }
        }

        return parseSingleSelector(trimmed)
    }

    /** Parses a single selector without comma (no intersection). */
    private fun parseSingleSelector(selector: String): Set<DbtModel> {
        val trimmed = selector.trim()

        // Check for selector methods
        when {
            trimmed.startsWith("tag:") -> {
                val tagName = trimmed.substring(4)
                return models.filter { tagName in it.tags }.toSet()
            }
            trimmed.startsWith("path:") -> {
                val pathPattern = trimmed.substring(5)
                return selectByPath(pathPattern)
            }
            trimmed.startsWith("config.") -> {
                return selectByConfig(trimmed)
            }
        }

        // Check for graph operators
        when {
            trimmed.startsWith("@") -> {
                val modelPattern = trimmed.substring(1)
                return selectAtOperator(modelPattern)
            }
            trimmed.startsWith("+") && trimmed.endsWith("+") -> {
                val modelPattern = trimmed.substring(1, trimmed.length - 1)
                val baseModels = selectByPattern(modelPattern)
                return baseModels
                        .flatMap { getUpstream(it) + getDownstream(it) + setOf(it) }
                        .toSet()
            }
            trimmed.startsWith("+") -> {
                val modelPattern = trimmed.substring(1)
                val baseModels = selectByPattern(modelPattern)
                return baseModels.flatMap { getUpstream(it) + setOf(it) }.toSet()
            }
            trimmed.endsWith("+") -> {
                val modelPattern = trimmed.substring(0, trimmed.length - 1)
                val baseModels = selectByPattern(modelPattern)
                return baseModels.flatMap { getDownstream(it) + setOf(it) }.toSet()
            }
        }

        // Default: pattern matching
        return selectByPattern(trimmed)
    }

    /** Selects models by name pattern (supports wildcards). */
    private fun selectByPattern(pattern: String): Set<DbtModel> {
        if (!pattern.contains('*') && !pattern.contains('?') && !pattern.contains('[')) {
            // Exact match
            return modelMap[pattern]?.let { setOf(it) } ?: emptySet()
        }

        // Convert glob pattern to regex
        val regex = globToRegex(pattern)
        return models.filter { regex.matches(it.name) }.toSet()
    }

    /** Selects models by path pattern. */
    private fun selectByPath(pathPattern: String): Set<DbtModel> {
        val normalizedPattern = pathPattern.replace('/', '\\')
        return models
                .filter { model ->
                    val relativePath = projectDir.relativize(model.path).toString()
                    relativePath.contains(normalizedPattern, ignoreCase = true)
                }
                .toSet()
    }

    /** Selects models by config value. Format: config.key:value */
    private fun selectByConfig(selector: String): Set<DbtModel> {
        val configPart = selector.substring(7) // Remove "config."
        val parts = configPart.split(':', limit = 2)
        if (parts.size != 2) return emptySet()

        val key = parts[0]
        val value = parts[1]

        return models
                .filter { model ->
                    val configValue = model.config[key]
                    configValue?.toString() == value
                }
                .toSet()
    }

    /** Implements the @ operator: model + all ancestors of its descendants. */
    private fun selectAtOperator(pattern: String): Set<DbtModel> {
        val baseModels = selectByPattern(pattern)
        val result = mutableSetOf<DbtModel>()

        baseModels.forEach { model ->
            result.add(model)
            val descendants = getDownstream(model)
            descendants.forEach { descendant ->
                result.addAll(getUpstream(descendant))
                result.add(descendant)
            }
        }

        return result
    }

    /** Gets all upstream dependencies (ancestors) of a model. */
    private fun getUpstream(model: DbtModel): Set<DbtModel> {
        val result = mutableSetOf<DbtModel>()
        val visited = mutableSetOf<String>()

        fun visit(m: DbtModel) {
            if (m.name in visited) return
            visited.add(m.name)

            m.refs.forEach { refName ->
                modelMap[refName]?.let { refModel ->
                    result.add(refModel)
                    visit(refModel)
                }
            }
        }

        visit(model)
        return result
    }

    /** Gets all downstream dependencies (descendants) of a model. */
    private fun getDownstream(model: DbtModel): Set<DbtModel> {
        val result = mutableSetOf<DbtModel>()
        val visited = mutableSetOf<String>()

        fun visit(modelName: String) {
            if (modelName in visited) return
            visited.add(modelName)

            models.filter { modelName in it.refs }.forEach { dependent ->
                result.add(dependent)
                visit(dependent.name)
            }
        }

        visit(model.name)
        return result
    }

    /** Converts a glob pattern to a regex. */
    private fun globToRegex(pattern: String): Regex {
        val regex = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            when (val c = pattern[i]) {
                '*' -> regex.append(".*")
                '?' -> regex.append(".")
                '[' -> {
                    // Find the closing bracket
                    val end = pattern.indexOf(']', i)
                    if (end != -1) {
                        regex.append(pattern.substring(i, end + 1))
                        i = end
                    } else {
                        regex.append("\\[")
                    }
                }
                '.', '(', ')', '+', '|', '^', '$', '@', '%' -> {
                    regex.append("\\").append(c)
                }
                else -> regex.append(c)
            }
            i++
        }
        regex.append("$")
        return Regex(regex.toString())
    }
}
