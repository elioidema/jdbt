package io.jdbt.execution

import io.jdbt.model.DbtModel

class DagVisualizer {

    fun visualize(models: List<DbtModel>) {
        if (models.isEmpty()) {
            println("No models to visualize.")
            return
        }

        val modelMap = models.associateBy { it.name }
        
        // Dependency Map: Model -> Dependencies
        // model.refs contains the models that 'model' depends on.
        // We want to print:
        // Model
        //   Dependency 1
        //   Dependency 2
        
        val childrenMap = mutableMapOf<String, List<String>>()
        models.forEach { model ->
             // Only include dependencies that are in the model list (project models)
             val dependencies = model.refs.filter { modelMap.containsKey(it) }.sorted()
             if (dependencies.isNotEmpty()) {
                 childrenMap[model.name] = dependencies
             }
        }

        // Roots for visualization are "Sinks" in the graph context (models that NO ONE depends on).
        // Or rather, models that are not a dependency of any OTHER model in the list.
        // If A depends on B, B is a dependency. A is a "root" of this tree view.
        // So we need to find models that do not appear in any `model.refs`.
        
        val allDependencies = models.flatMap { it.refs }.toSet()
        val roots = models.filter { !allDependencies.contains(it.name) }.sortedBy { it.name }

        println("DAG Visualization (Model -> Dependencies):")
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
