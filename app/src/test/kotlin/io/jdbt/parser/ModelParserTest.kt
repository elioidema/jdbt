package io.jdbt.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class ModelParserTest {

    @Test
    fun `should parse model with refs and sources`(@TempDir tempDir: Path) {
        val sqlContent = """
            {{ config(materialized='table') }}
            
            select *
            from {{ ref('my_table') }}
            join {{ source('raw', 'users') }} on id = user_id
            where x = {{ ref('other_table') }}
        """.trimIndent()

        val modelFile = tempDir.resolve("my_model.sql")
        modelFile.writeText(sqlContent)

        val parser = ModelParser()
        val model = parser.parseModel(modelFile)

        assertEquals("my_model", model.name)
        assertEquals(modelFile, model.path)
        assertEquals(setOf("my_table", "other_table"), model.refs)
        assertEquals(setOf("raw" to "users"), model.sources)
    }
}
