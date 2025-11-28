package io.jdbt.config

import com.fasterxml.jackson.annotation.JsonProperty

data class DbtProjectConfig(
    val name: String,
    val version: String,
    @JsonProperty("config-version") val configVersion: Int = 1,
    val profile: String,
    @JsonProperty("model-paths") val modelPaths: List<String> = listOf("models"),
    @JsonProperty("seed-paths") val seedPaths: List<String> = listOf("seeds"),
    @JsonProperty("test-paths") val testPaths: List<String> = listOf("tests"),
    @JsonProperty("analysis-paths") val analysisPaths: List<String> = listOf("analyses"),
    @JsonProperty("macro-paths") val macroPaths: List<String> = listOf("macros"),
    @JsonProperty("snapshot-paths") val snapshotPaths: List<String> = listOf("snapshots"),
    @JsonProperty("target-path") val targetPath: String = "target",
    @JsonProperty("clean-targets") val cleanTargets: List<String> = listOf("target", "dbt_packages", "logs"),
    val models: Map<String, Any> = emptyMap()
) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    val unknownProperties: MutableMap<String, Any> = mutableMapOf()
}
