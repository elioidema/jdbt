package io.jdbt.execution

import io.jdbt.model.DbtModel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path

class DagVisualizerTest {
    private val standardOut = System.out
    private val outputStreamCaptor = ByteArrayOutputStream()

    @BeforeEach
    fun setUp() {
        System.setOut(PrintStream(outputStreamCaptor))
    }

    @AfterEach
    fun tearDown() {
        System.setOut(standardOut)
    }

    private fun createModel(name: String, refs: Set<String>): DbtModel {
        return DbtModel(name, Path.of(name), "", refs, emptySet())
    }

    @Test
    fun `should visualize inverted dag`() {
        val modelA = createModel("model_a", emptySet())
        val modelB = createModel("model_b", setOf("model_a"))
        val modelC = createModel("model_c", setOf("model_a"))
        val modelD = createModel("model_d", setOf("model_b", "model_c"))
        val example = createModel("example", emptySet())

        val visualizer = DagVisualizer()
        visualizer.visualize(listOf(modelA, modelB, modelC, modelD, example))

        val output = outputStreamCaptor.toString().trim()
        
        // Check output structure (order can vary if not sorted or maps are unordered, but code sorts by name)
        // Roots: example, model_d
        assertTrue(output.contains("`-- example"))
        assertTrue(output.contains("`-- model_d"))
        
        // Dependencies of D
        assertTrue(output.contains("|-- model_b"))
        assertTrue(output.contains("`-- model_c"))
        
        // Dependencies of B and C
        assertTrue(output.contains("`-- model_a"))
    }
}
