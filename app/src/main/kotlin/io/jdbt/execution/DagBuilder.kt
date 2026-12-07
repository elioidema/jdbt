package io.jdbt.execution

import io.jdbt.model.DbtModel

/**
 * Builds a deterministic topological execution order from model `ref()` dependencies
 * and fails fast with the full cycle path if a dependency cycle exists.
 */
class DagBuilder {

    fun buildDag(models: List<DbtModel>): List<DbtModel> {
        val orderedInput = models.sortedBy { it.name }
        val modelMap = orderedInput.associateBy { it.name }
        val visited = mutableSetOf<String>()
        val visitingPath = mutableListOf<String>()
        val sortedList = mutableListOf<DbtModel>()

        fun visit(modelName: String) {
            val cycleIndex = visitingPath.indexOf(modelName)
            if (cycleIndex >= 0) {
                val cycle = (visitingPath.subList(cycleIndex, visitingPath.size) + modelName)
                    .joinToString(" -> ")
                throw IllegalStateException("Cycle detected involving model: $cycle")
            }
            if (modelName in visited) return

            visitingPath.add(modelName)
            val model = modelMap[modelName] ?: error("Model '$modelName' not found")

            model.refs.sorted().forEach { refName ->
                if (refName in modelMap) {
                    visit(refName)
                }
            }

            visitingPath.removeAt(visitingPath.lastIndex)
            visited.add(modelName)
            sortedList.add(model)
        }

        orderedInput.forEach { model ->
            if (model.name !in visited) {
                visit(model.name)
            }
        }

        return sortedList
    }
}
