package io.jdbt.execution

import io.jdbt.model.DbtModel

class DagBuilder {

    fun buildDag(models: List<DbtModel>): List<DbtModel> {
        val modelMap = models.associateBy { it.name }
        val visited = mutableSetOf<String>()
        val recursionStack = mutableSetOf<String>()
        val sortedList = mutableListOf<DbtModel>()

        fun visit(modelName: String) {
            if (recursionStack.contains(modelName)) {
                throw IllegalStateException("Cycle detected involving model: $modelName")
            }
            if (visited.contains(modelName)) {
                return
            }

            recursionStack.add(modelName)
            val model = modelMap[modelName] ?: error("Model $modelName not found")

            // Visit dependencies
            model.refs.forEach { refName ->
                // Only visit if the ref is a model in the project
                if (modelMap.containsKey(refName)) {
                    visit(refName)
                }
            }

            recursionStack.remove(modelName)
            visited.add(modelName)
            sortedList.add(model)
        }

        models.forEach { model ->
            if (!visited.contains(model.name)) {
                visit(model.name)
            }
        }

        return sortedList
    }
}
