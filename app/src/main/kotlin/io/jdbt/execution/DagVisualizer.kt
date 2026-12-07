package io.jdbt.execution

import io.jdbt.model.DbtModel

/**
 * Renders a project's model dependency graph as an ASCII tree, Mermaid diagram, or Graphviz DOT.
 */
class DagVisualizer {

    fun render(models: List<DbtModel>, format: String = "tree"): String = when (format.lowercase()) {
        "tree" -> renderTree(models)
        "mermaid" -> renderMermaid(models)
        "dot" -> renderDot(models)
        else -> throw IllegalArgumentException("Unsupported DAG format '$format'. Use: tree, mermaid, dot")
    }

    fun visualize(models: List<DbtModel>, format: String = "tree") {
        println(render(models, format))
    }

    fun renderTree(models: List<DbtModel>): String {
        if (models.isEmpty()) return "No models to visualize."

        val modelMap = models.associateBy { it.name }
        val childrenMap = models.associate { model ->
            model.name to model.refs.filter { it in modelMap }.sorted()
        }

        val allDependencies = models.flatMap { it.refs }.toSet()
        val roots = models.filter { it.name !in allDependencies }.sortedBy { it.name }
            .ifEmpty { models.sortedBy { it.name } }

        val sb = StringBuilder()
        sb.appendLine("DAG Visualization (Model -> Dependencies):")

        fun appendNode(node: String, prefix: String, isLast: Boolean, ancestors: Set<String>) {
            val marker = if (isLast) "`-- " else "|-- "
            val mat = modelMap[node]?.materialized ?: ""
            val suffix = if (mat.isNotEmpty()) " [$mat]" else ""
            sb.appendLine("$prefix$marker$node$suffix")

            if (node in ancestors) return
            val children = childrenMap[node].orEmpty()
            val nextPrefix = prefix + if (isLast) "    " else "|   "
            val nextAncestors = ancestors + node
            children.forEachIndexed { idx, child ->
                appendNode(child, nextPrefix, idx == children.lastIndex, nextAncestors)
            }
        }

        roots.forEachIndexed { idx, root ->
            appendNode(root.name, "", idx == roots.lastIndex, emptySet())
        }

        return sb.toString().trimEnd()
    }

    fun renderMermaid(models: List<DbtModel>): String {
        if (models.isEmpty()) return "flowchart LR"
        val modelMap = models.associateBy { it.name }
        val sb = StringBuilder()
        sb.appendLine("flowchart LR")

        val sources = models.flatMap { it.sources }.distinct().sortedBy { "${it.first}.${it.second}" }
        sources.forEach { (src, tbl) ->
            val id = sanitizeId("src_${src}_$tbl")
            sb.appendLine("    $id[(\"source: $src.$tbl\")]")
        }

        models.sortedBy { it.name }.forEach { model ->
            val id = sanitizeId(model.name)
            sb.appendLine("    $id[\"${model.name} (${model.materialized})\"]")
        }

        models.sortedBy { it.name }.forEach { model ->
            val targetId = sanitizeId(model.name)
            model.sources.sortedBy { "${it.first}.${it.second}" }.forEach { (src, tbl) ->
                sb.appendLine("    ${sanitizeId("src_${src}_$tbl")} --> $targetId")
            }
            model.refs.sorted().forEach { ref ->
                if (ref in modelMap) {
                    sb.appendLine("    ${sanitizeId(ref)} --> $targetId")
                }
            }
        }

        return sb.toString().trimEnd()
    }

    fun renderDot(models: List<DbtModel>): String {
        val modelMap = models.associateBy { it.name }
        val sb = StringBuilder()
        sb.appendLine("digraph jdbt {")
        sb.appendLine("    rankdir=LR;")

        models.sortedBy { it.name }.forEach { model ->
            sb.appendLine("    \"${model.name}\" [label=\"${model.name}\\n(${model.materialized})\"];")
        }

        models.sortedBy { it.name }.forEach { model ->
            model.sources.sortedBy { "${it.first}.${it.second}" }.forEach { (src, tbl) ->
                sb.appendLine("    \"source:$src.$tbl\" -> \"${model.name}\";")
            }
            model.refs.sorted().forEach { ref ->
                if (ref in modelMap) {
                    sb.appendLine("    \"$ref\" -> \"${model.name}\";")
                }
            }
        }

        sb.appendLine("}")
        return sb.toString().trimEnd()
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_]"), "_")
}
