package io.jdbt.execution

import io.jdbt.model.DbtModel
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DagBuilderTest {

    private fun createModel(name: String, refs: Set<String>): DbtModel =
        DbtModel(name, Path.of(name), "", refs)

    @Test
    fun `should sort models topologically and deterministically`() {
        val modelA = createModel("A", emptySet())
        val modelB = createModel("B", setOf("A"))
        val modelC = createModel("C", setOf("B"))
        val modelD = createModel("D", setOf("A"))

        val names = DagBuilder().buildDag(listOf(modelC, modelB, modelA, modelD)).map { it.name }
        assertEquals(4, names.size)
        assertEquals("A", names[0])
        assertTrue(names.indexOf("A") < names.indexOf("B"))
        assertTrue(names.indexOf("A") < names.indexOf("D"))
        assertTrue(names.indexOf("B") < names.indexOf("C"))
    }

    @Test
    fun `should detect cycles and report full cycle path`() {
        val modelA = createModel("A", setOf("B"))
        val modelB = createModel("B", setOf("C"))
        val modelC = createModel("C", setOf("A"))

        val ex = assertThrows(IllegalStateException::class.java) {
            DagBuilder().buildDag(listOf(modelA, modelB, modelC))
        }
        assertTrue(ex.message!!.contains("->"))
    }
}
