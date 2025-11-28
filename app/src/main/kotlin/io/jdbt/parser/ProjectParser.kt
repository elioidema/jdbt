package io.jdbt.parser

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.jdbt.config.DbtProjectConfig
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

class ProjectParser {
    private val mapper = ObjectMapper(YAMLFactory())
        .registerKotlinModule()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    fun parseProjectConfig(projectDir: Path): DbtProjectConfig {
        val projectFile = projectDir.resolve("dbt_project.yml")
        if (!projectFile.exists()) {
            throw IllegalArgumentException("dbt_project.yml not found in $projectDir")
        }
        val config = mapper.readValue(projectFile.readText(), DbtProjectConfig::class.java)
        
        if (config.unknownProperties.isNotEmpty()) {
            println("Warning: The following keys in dbt_project.yml are not yet supported by JDBT: ${config.unknownProperties.keys}")
        }
        
        return config
    }
}
