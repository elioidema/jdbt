package io.jdbt.execution

import io.jdbt.model.DbtModel
import java.nio.file.Path

/**
 * Handles dbt-style model selection and exclusion syntax:
 * - Direct names & wildcards: `model_a`, `stg_*`, `*_daily`
 * - Graph operators: `+model_b` (upstream), `model_a+` (downstream), `+model_b+` (both), `@model_b`
 * - Selector methods: `tag:<tag>`, `path:<prefix>`, `config.<key>:<value>`, `source:<src>` or `source:<src>.<table>`
 * - Union (multiple `--select` flags) and intersection (comma-separated: `tag:nightly,path:models/marts`)
 */
class ModelSelector(private val models: List<DbtModel>, private val projectDir: Path) {

    private val modelMap = models.associateBy { it.name }

    fun select(selectors: List<String>, excludes: List<String> = emptyList()): List<DbtModel> {
        val selected = if (selectors.isEmpty()) {
            models.toSet()
        } else {
            selectors.flatMap { parseSelector(it) }.toSet()
        }
        val excluded = excludes.flatMap { parseSelector(it) }.toSet()
        return (selected - excluded).toList()
    }

    private fun parseSelector(selector: String): Set<DbtModel> {
        val trimmed = selector.trim()
        if (trimmed.contains(',')) {
            val parts = trimmed.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            return parts.fold(models.toSet()) { acc, part ->
                acc.intersect(parseSingleSelector(part))
            }
        }
        return parseSingleSelector(trimmed)
    }

    private fun parseSingleSelector(selector: String): Set<DbtModel> {
        val trimmed = selector.trim()
        if (trimmed.isEmpty()) return emptySet()

        // Graph operators may wrap selector methods too (e.g., +tag:core or source:raw+)
        return when {
            trimmed.startsWith("@") -> selectAtOperator(trimmed.substring(1))
            trimmed.startsWith("+") && trimmed.endsWith("+") && trimmed.length > 2 -> {
                val base = selectAtom(trimmed.substring(1, trimmed.length - 1))
                base.flatMap { getUpstream(it) + getDownstream(it) + setOf(it) }.toSet()
            }
            trimmed.startsWith("+") -> {
                val base = selectAtom(trimmed.substring(1))
                base.flatMap { getUpstream(it) + setOf(it) }.toSet()
            }
            trimmed.endsWith("+") -> {
                val base = selectAtom(trimmed.substring(0, trimmed.length - 1))
                base.flatMap { getDownstream(it) + setOf(it) }.toSet()
            }
            else -> selectAtom(trimmed)
        }
    }

    private fun selectAtom(atom: String): Set<DbtModel> = when {
        atom.startsWith("tag:") -> {
            val tagName = atom.substring(4)
            models.filter { tagName in it.tags }.toSet()
        }
        atom.startsWith("path:") -> selectByPath(atom.substring(5))
        atom.startsWith("config.") -> selectByConfig(atom)
        atom.startsWith("source:") -> selectBySource(atom.substring(7))
        else -> selectByPattern(atom)
    }

    private fun selectByPattern(pattern: String): Set<DbtModel> {
        if (!pattern.contains('*') && !pattern.contains('?') && !pattern.contains('[')) {
            return modelMap[pattern]?.let { setOf(it) } ?: emptySet()
        }
        val regex = globToRegex(pattern)
        return models.filter { regex.matches(it.name) }.toSet()
    }

    private fun selectByPath(pathPattern: String): Set<DbtModel> {
        val normalizedPattern = pathPattern.replace('\\', '/').trim('/')
        return models.filter { model ->
            val rel = try {
                projectDir.relativize(model.path).toString().replace('\\', '/')
            } catch (_: IllegalArgumentException) {
                model.relativePath.replace('\\', '/')
            }
            rel.contains(normalizedPattern, ignoreCase = true)
        }.toSet()
    }

    private fun selectByConfig(selector: String): Set<DbtModel> {
        val configPart = selector.substring(7)
        val parts = configPart.split(':', limit = 2)
        if (parts.size != 2) return emptySet()

        val key = parts[0]
        val value = parts[1]
        return models.filter { model ->
            val actual = when (key) {
                "materialized" -> model.materialized
                else -> model.config[key]?.toString()
            }
            actual == value
        }.toSet()
    }

    private fun selectBySource(sourcePattern: String): Set<DbtModel> {
        val parts = sourcePattern.split('.', limit = 2)
        return if (parts.size == 2) {
            models.filter { (parts[0] to parts[1]) in it.sources }.toSet()
        } else {
            models.filter { m -> m.sources.any { it.first == parts[0] } }.toSet()
        }
    }

    private fun selectAtOperator(atom: String): Set<DbtModel> {
        val baseModels = selectAtom(atom)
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

    private fun getUpstream(model: DbtModel): Set<DbtModel> {
        val result = mutableSetOf<DbtModel>()
        val visited = mutableSetOf<String>()
        fun visit(m: DbtModel) {
            if (!visited.add(m.name)) return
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

    private fun getDownstream(model: DbtModel): Set<DbtModel> {
        val result = mutableSetOf<DbtModel>()
        val visited = mutableSetOf<String>()
        fun visit(modelName: String) {
            if (!visited.add(modelName)) return
            models.filter { modelName in it.refs }.forEach { dependent ->
                result.add(dependent)
                visit(dependent.name)
            }
        }
        visit(model.name)
        return result
    }

    private fun globToRegex(pattern: String): Regex {
        val regex = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            when (val c = pattern[i]) {
                '*' -> regex.append(".*")
                '?' -> regex.append(".")
                '[' -> {
                    val end = pattern.indexOf(']', i)
                    if (end != -1) {
                        regex.append(pattern.substring(i, end + 1))
                        i = end
                    } else {
                        regex.append("\\[")
                    }
                }
                '.', '(', ')', '+', '|', '^', '$', '@', '%' -> regex.append("\\").append(c)
                else -> regex.append(c)
            }
            i++
        }
        regex.append("$")
        return Regex(regex.toString())
    }
}
