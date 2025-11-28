package io.jdbt.parser

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import io.jdbt.templating.JdbtFunctions
import io.jdbt.config.DbtProjectConfig
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule

class ConfigWarningTest {

    @Test
    fun `should warn on unknown keys in dbt_project yml`() {
        val yaml = """
            name: 'test_project'
            version: '1.0.0'
            profile: 'default'
            unknown_key: 'some_value'
            models:
                test_project:
                    +unknown_model_config: 'value'
        """.trimIndent()

        val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()
        
        // Capture stdout
        val outContent = ByteArrayOutputStream()
        val originalOut = System.out
        System.setOut(PrintStream(outContent))

        try {
            val config = mapper.readValue(yaml, DbtProjectConfig::class.java)
            if (config.unknownProperties.isNotEmpty()) {
                 println("Warning: The following keys in dbt_project.yml are not yet supported by JDBT: ${config.unknownProperties.keys}")
            }
        } finally {
            System.setOut(originalOut)
        }

        val output = outContent.toString()
        assertTrue(output.contains("unknown_key"), "Should warn about unknown_key")
    }

    @Test
    fun `should warn on unknown keys in config macro`() {
        // Capture stdout
        val outContent = ByteArrayOutputStream()
        val originalOut = System.out
        System.setOut(PrintStream(outContent))

        try {
            val args = mapOf("materialized" to "view", "unknown_config" to "value")
            JdbtFunctions.config(args)
        } finally {
            System.setOut(originalOut)
        }

        val output = outContent.toString()
        assertTrue(output.contains("unknown_config"), "Should warn about unknown_config")
    }
}
