package io.jdbt.execution

import io.jdbt.model.DbtModel

class DagVisualizer {

    fun visualize(models: List<DbtModel>) {
        if (models.isEmpty()) {
            println("No models to visualize.")
            return
        }

        val modelMap = models.associateBy { it.name }
        // Build reverse dependency graph: parent -> list of children
        // model.refs contains the parents of the model.
        // We want to know who depends on what.
        // Actually, for a "nested output with indentation", usually we want to see the execution order?
        // Or the dependency tree?
        // If A depends on B, B must run before A.
        // Tree view:
        // B
        //   A
        // This shows B is a root (no deps) and A depends on it.
        
        // So we need to find models that have NO dependencies in the current set (Roots).
        // Then recursively print models that depend on them.
        
        // Map: Parent -> Children
        val childrenMap = mutableMapOf<String, MutableList<String>>()
        models.forEach { model ->
            model.refs.forEach { parent ->
                if (modelMap.containsKey(parent)) {
                    childrenMap.getOrPut(parent) { mutableListOf() }.add(model.name)
                }
            }
        }

        // Find roots: models that are not in anyone's children list? No, that's leaves.
        // Roots are models that don't depend on anyone (refs is empty or all refs are external/sources).
        // Wait, `refs` contains names of other models.
        // So a root is a model where none of its refs are in the `models` list.
        
        val roots = models.filter { model ->
            model.refs.none { ref -> modelMap.containsKey(ref) }
        }.sortedBy { it.name }

        println("DAG Visualization:")
        roots.forEach { root ->
            printTree(root.name, childrenMap, "", true)
        }
    }

    private fun printTree(node: String, childrenMap: Map<String, List<String>>, prefix: String, isLast: Boolean) {
        // Standard tree printing characters
        // ├── 
        // └── 
        // │
        
        // Simple indentation as requested "nested output with indentation"
        // Let's use a nice tree structure.
        
        val marker = if (isLast) "`-- " else "|-- "
        println("$prefix$marker$node")
        
        val children = childrenMap[node]?.sorted() ?: emptyList()
        val newPrefix = prefix + if (isLast) "    " else "|   "
        
        children.forEachIndexed { index, child ->
            printTree(child, childrenMap, newPrefix, index == children.lastIndex)
        }
    }
}
