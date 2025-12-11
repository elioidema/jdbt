package io.jdbt.execution

import io.jdbt.model.DbtModel
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ModelSelectorTest {

    private fun createModel(
            name: String,
            refs: Set<String> = emptySet(),
            tags: List<String> = emptyList(),
            config: Map<String, Any> = emptyMap(),
            pathSuffix: String = "models/$name.sql"
    ): DbtModel {
        return DbtModel(
                name = name,
                path = Path.of("/project/$pathSuffix"),
                rawSql = "select 1",
                refs = refs,
                sources = emptySet(),
                config = config,
                tags = tags
        )
    }

    @Test
    fun `should select all models when no selectors provided`() {
        val models = listOf(createModel("model_a"), createModel("model_b"), createModel("model_c"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(emptyList())

        assertEquals(3, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b", "model_c")))
    }

    @Test
    fun `should select model by exact name`() {
        val models = listOf(createModel("model_a"), createModel("model_b"), createModel("model_c"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_b"))

        assertEquals(1, selected.size)
        assertEquals("model_b", selected[0].name)
    }

    @Test
    fun `should select models by wildcard pattern`() {
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b"),
                        createModel("example_c"),
                        createModel("example_d")
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_*"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b")))
    }

    @Test
    fun `should select models by suffix wildcard`() {
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b"),
                        createModel("example_a"),
                        createModel("example_b")
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("*_a"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "example_a")))
    }

    @Test
    fun `should select upstream dependencies with plus operator`() {
        // model_a <- model_b <- model_c
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b", refs = setOf("model_a")),
                        createModel("model_c", refs = setOf("model_b"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("+model_c"))

        assertEquals(3, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b", "model_c")))
    }

    @Test
    fun `should select downstream dependencies with plus operator`() {
        // model_a <- model_b <- model_c
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b", refs = setOf("model_a")),
                        createModel("model_c", refs = setOf("model_b"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_a+"))

        assertEquals(3, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b", "model_c")))
    }

    @Test
    fun `should select bidirectional dependencies with plus operator`() {
        // model_a <- model_b <- model_c <- model_d
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b", refs = setOf("model_a")),
                        createModel("model_c", refs = setOf("model_b")),
                        createModel("model_d", refs = setOf("model_c"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("+model_b+"))

        assertEquals(4, selected.size)
        assertTrue(
                selected
                        .map { it.name }
                        .containsAll(listOf("model_a", "model_b", "model_c", "model_d"))
        )
    }

    @Test
    fun `should select with at operator`() {
        // model_a <- model_b <- model_c
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b", refs = setOf("model_a")),
                        createModel("model_c", refs = setOf("model_b"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("@model_b"))

        // @ operator: model_b + all descendants + all ancestors of those descendants
        // descendants of model_b: model_c
        // ancestors of model_c: model_a, model_b
        // result: model_a, model_b, model_c
        assertEquals(3, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b", "model_c")))
    }

    @Test
    fun `should select by tag`() {
        val models =
                listOf(
                        createModel("model_a", tags = listOf("nightly")),
                        createModel("model_b", tags = listOf("hourly")),
                        createModel("model_c", tags = listOf("nightly", "critical"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("tag:nightly"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_c")))
    }

    @Test
    fun `should select by path`() {
        val models =
                listOf(
                        createModel("model_a", pathSuffix = "models/staging/model_a.sql"),
                        createModel("model_b", pathSuffix = "models/marts/model_b.sql"),
                        createModel("model_c", pathSuffix = "models/staging/model_c.sql")
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("path:models/staging"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_c")))
    }

    @Test
    fun `should select by config value`() {
        val models =
                listOf(
                        createModel("model_a", config = mapOf("materialized" to "table")),
                        createModel("model_b", config = mapOf("materialized" to "view")),
                        createModel("model_c", config = mapOf("materialized" to "table"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("config.materialized:table"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_c")))
    }

    @Test
    fun `should exclude models`() {
        val models = listOf(createModel("model_a"), createModel("model_b"), createModel("model_c"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_*"), listOf("model_b"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_c")))
    }

    @Test
    fun `should support union with multiple selectors`() {
        val models =
                listOf(createModel("model_a"), createModel("model_b"), createModel("example_c"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_a", "example_c"))

        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "example_c")))
    }

    @Test
    fun `should support intersection with comma`() {
        val models =
                listOf(
                        createModel(
                                "model_a",
                                tags = listOf("nightly"),
                                pathSuffix = "models/staging/model_a.sql"
                        ),
                        createModel(
                                "model_b",
                                tags = listOf("nightly"),
                                pathSuffix = "models/marts/model_b.sql"
                        ),
                        createModel(
                                "model_c",
                                tags = listOf("hourly"),
                                pathSuffix = "models/staging/model_c.sql"
                        )
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("tag:nightly,path:models/staging"))

        // Only models that are both tagged 'nightly' AND in 'models/staging'
        assertEquals(1, selected.size)
        assertEquals("model_a", selected[0].name)
    }

    @Test
    fun `should combine select and exclude with graph operators`() {
        // model_a <- model_b <- model_c <- model_d
        val models =
                listOf(
                        createModel("model_a"),
                        createModel("model_b", refs = setOf("model_a")),
                        createModel("model_c", refs = setOf("model_b")),
                        createModel("model_d", refs = setOf("model_c"))
                )
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_a+"), listOf("model_c+"))

        // Select model_a and all downstream (a, b, c, d)
        // Exclude model_c and all downstream (c, d)
        // Result: a, b
        assertEquals(2, selected.size)
        assertTrue(selected.map { it.name }.containsAll(listOf("model_a", "model_b")))
    }

    @Test
    fun `should handle non-existent model gracefully`() {
        val models = listOf(createModel("model_a"), createModel("model_b"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("model_x"))

        assertEquals(0, selected.size)
    }

    @Test
    fun `should handle wildcard with no matches`() {
        val models = listOf(createModel("model_a"), createModel("model_b"))
        val selector = ModelSelector(models, Path.of("/project"))
        val selected = selector.select(listOf("example_*"))

        assertEquals(0, selected.size)
    }
}
