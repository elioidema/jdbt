package io.jdbt.config

import com.fasterxml.jackson.annotation.JsonAnySetter
import com.fasterxml.jackson.annotation.JsonProperty

data class DbtProjectConfig(
    val name: String,
    val version: String = "1.0.0",
    @JsonProperty("config-version") val configVersion: Int = 2,
    val profile: String = name,
    @JsonProperty("model-paths") val modelPaths: List<String> = listOf("models"),
    @JsonProperty("seed-paths") val seedPaths: List<String> = listOf("seeds"),
    @JsonProperty("test-paths") val testPaths: List<String> = listOf("tests"),
    @JsonProperty("analysis-paths") val analysisPaths: List<String> = listOf("analyses"),
    @JsonProperty("macro-paths") val macroPaths: List<String> = listOf("macros"),
    @JsonProperty("snapshot-paths") val snapshotPaths: List<String> = listOf("snapshots"),
    @JsonProperty("target-path") val targetPath: String = "target",
    @JsonProperty("clean-targets") val cleanTargets: List<String> = listOf("target", "logs"),
    val vars: Map<String, Any?> = emptyMap(),
    val models: Map<String, Any?> = emptyMap()
) {
    @JsonAnySetter
    val unknownProperties: MutableMap<String, Any?> = mutableMapOf()
}
