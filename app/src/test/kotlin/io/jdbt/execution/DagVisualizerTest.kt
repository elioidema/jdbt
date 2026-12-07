package io.jdbt.execution

import io.jdbt.model.DbtModel
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DagVisualizerTest {

    private fun createModel(
        name: String,
        refs: Set<String> = emptySet(),
        sources: Set<Pair<String, String>> = emptySet(),
        materialized: String = "view"
    ): DbtModel = DbtModel(
        name = name,
        path = Path.of(name),
        rawSql = "",
        refs = refs,
        sources = sources,
        config = mapOf("materialized" to materialized)
    )

    @Test
    fun `should render tree, mermaid, and dot formats`() {
        val modelA = createModel("model_a", sources = setOf("raw" to "orders"), materialized = "table")
        val modelB = createModel("model_b", refs = setOf("model_a"))
        val modelC = createModel("model_c", refs = setOf("model_a"))
        val modelD = createModel("model_d", refs = setOf("model_b", "model_c"), materialized = "table")
        val models = listOf(modelA, modelB, modelC, modelD)

        val visualizer = DagVisualizer()

        val tree = visualizer.render(models, "tree")
        assertTrue(tree.contains("model_d [table]"))
        assertTrue(tree.contains("|-- model_b [view]"))
        assertTrue(tree.contains("`-- model_c [view]"))
        assertTrue(tree.contains("`-- model_a [table]"))

        val mermaid = visualizer.render(models, "mermaid")
        assertTrue(mermaid.startsWith("flowchart LR"))
        assertTrue(mermaid.contains("src_raw_orders --> model_a"))
        assertTrue(mermaid.contains("model_a --> model_b"))
        assertTrue(mermaid.contains("model_c --> model_d"))

        val dot = visualizer.render(models, "dot")
        assertTrue(dot.startsWith("digraph jdbt {"))
        assertTrue(dot.contains("\"model_a\" -> \"model_b\""))
    }
}
