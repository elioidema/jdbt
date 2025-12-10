package io.jdbt.parser

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.jdbt.config.ProfileConfig
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

class ProfileParser {
    private val mapper = ObjectMapper(YAMLFactory())
        .registerKotlinModule()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    fun parseProfiles(profilesDir: Path): Map<String, ProfileConfig> {
        val profilesFile = profilesDir.resolve("profiles.yml")
        if (!profilesFile.exists()) {
             // Fallback to ~/.dbt/profiles.yml if not in project dir (standard DBT behavior)
             // For now, just return empty or throw
             return emptyMap()
        }
        
        val typeRef = object : TypeReference<Map<String, ProfileConfig>>() {}
        val profiles = mapper.readValue(profilesFile.readText(), typeRef)

        profiles.forEach { (name, config) ->
            if (config.unknownProperties.isNotEmpty()) {
                println("Warning: Profile '$name' has unsupported keys: ${config.unknownProperties.keys}")
            }
            config.outputs.forEach { (target, output) ->
                if (output.unknownProperties.isNotEmpty()) {
                    println("Warning: Profile '$name' target '$target' has unsupported keys: ${output.unknownProperties.keys}")
                }
            }
        }

        return profiles
    }
}
