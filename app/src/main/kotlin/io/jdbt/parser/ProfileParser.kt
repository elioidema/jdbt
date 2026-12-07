package io.jdbt.parser

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.jdbt.config.ProfileConfig
import io.jdbt.config.ProfileOutput
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import org.slf4j.LoggerFactory

class ProfileParser {
    private val logger = LoggerFactory.getLogger(ProfileParser::class.java)
    private val mapper = ObjectMapper(YAMLFactory())
        .registerKotlinModule()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    /**
     * Resolves profiles.yml by searching in priority order:
     * 1. Explicit [profilesDir] if provided
     * 2. [projectDir]/profiles.yml
     * 3. ~/.dbt/profiles.yml
     */
    fun parseProfiles(projectDir: Path, profilesDir: Path? = null): Map<String, ProfileConfig> {
        val candidates = buildList {
            if (profilesDir != null) add(profilesDir.resolve("profiles.yml"))
            add(projectDir.resolve("profiles.yml"))
            System.getProperty("user.home")?.let { home ->
                add(Path.of(home, ".dbt", "profiles.yml"))
            }
        }

        val profilesFile = candidates.firstOrNull { it.exists() } ?: return emptyMap()
        return parseProfilesFile(profilesFile)
    }

    fun parseProfilesFile(profilesFile: Path): Map<String, ProfileConfig> {
        if (!profilesFile.exists()) return emptyMap()

        val rawYaml = expandEnvVars(profilesFile.readText())
        val typeRef = object : TypeReference<Map<String, ProfileConfig>>() {}
        val profiles = mapper.readValue(rawYaml, typeRef)

        profiles.forEach { (name, config) ->
            if (config.unknownProperties.isNotEmpty()) {
                logger.warn("Profile '{}' has unsupported keys: {}", name, config.unknownProperties.keys)
            }
            config.outputs.forEach { (target, output) ->
                if (output.unknownProperties.isNotEmpty()) {
                    logger.warn(
                        "Profile '{}' target '{}' has unsupported keys: {}",
                        name,
                        target,
                        output.unknownProperties.keys
                    )
                }
            }
        }

        return profiles
    }

    fun resolveTarget(
        profiles: Map<String, ProfileConfig>,
        profileName: String,
        targetOverride: String? = null
    ): Pair<String, ProfileOutput> {
        val profile = profiles[profileName]
            ?: throw IllegalArgumentException(
                "Profile '$profileName' not found. Available profiles: ${profiles.keys.ifEmpty { setOf("<none>") }}"
            )
        val targetName = targetOverride ?: profile.target
        val output = profile.outputs[targetName]
            ?: throw IllegalArgumentException(
                "Target '$targetName' not found in profile '$profileName'. Available targets: ${profile.outputs.keys}"
            )
        return targetName to output
    }

    /**
     * Supports both `${ENV_VAR}` / `${ENV_VAR:-default}` and dbt-style
     * `{{ env_var('ENV_VAR') }}` / `{{ env_var('ENV_VAR', 'default') }}` in profiles.yml.
     */
    internal fun expandEnvVars(
        content: String,
        envLookup: (String) -> String? = { System.getenv(it) }
    ): String {
        val dbtEnvRegex = Regex("""\{\{\s*env_var\(\s*['"]([^'"]+)['"]\s*(?:,\s*['"]([^'"]*)['"]\s*)?\)\s*\}\}""")
        val afterDbt = dbtEnvRegex.replace(content) { m ->
            val name = m.groupValues[1]
            val fallback = m.groupValues.getOrNull(2)?.takeIf { m.value.contains(",") }
            envLookup(name) ?: fallback
                ?: throw IllegalArgumentException("Environment variable '$name' referenced in profiles.yml is not set")
        }

        val shellEnvRegex = Regex("""\$\{([A-Za-z_][A-Za-z0-9_]*)(?::-([^}]*))?\}""")
        return shellEnvRegex.replace(afterDbt) { m ->
            val name = m.groupValues[1]
            val fallback = if (m.value.contains(":-")) m.groupValues[2] else null
            envLookup(name) ?: fallback
                ?: throw IllegalArgumentException("Environment variable '$name' referenced in profiles.yml is not set")
        }
    }
}
