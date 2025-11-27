package io.jdbt.execution

import io.jdbt.model.DbtModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.nio.file.Path

class DagBuilderTest {

    private fun createModel(name: String, refs: Set<String>): DbtModel {
        return DbtModel(name, Path.of(name), "", refs, emptySet())
    }

    @Test
    fun `should sort models topologically`() {
        val modelA = createModel("A", emptySet())
        val modelB = createModel("B", setOf("A"))
        val modelC = createModel("C", setOf("B"))
        val modelD = createModel("D", setOf("A"))

        val builder = DagBuilder()
        val sorted = builder.buildDag(listOf(modelC, modelB, modelA, modelD))

        // A must be before B and D. B must be before C.
        val names = sorted.map { it.name }
        assertEquals(4, names.size)
        assertEquals("A", names[0])
        // B and D order is not strictly defined relative to each other, but must be after A
        // C must be after B
    }

    @Test
    fun `should detect cycles`() {
        val modelA = createModel("A", setOf("B"))
        val modelB = createModel("B", setOf("A"))

        val builder = DagBuilder()
        assertThrows(IllegalStateException::class.java) {
            builder.buildDag(listOf(modelA, modelB))
        }
    }
}
