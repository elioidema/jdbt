package io.jdbt.config

import com.fasterxml.jackson.annotation.JsonProperty

data class ProfileConfig(
    val target: String,
    val outputs: Map<String, ProfileOutput>
) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    val unknownProperties: MutableMap<String, Any> = mutableMapOf()
}

data class ProfileOutput(
    val type: String,
    val schema: String? = null,
    val threads: Int = 1,
    // Add other common fields or use a Map for flexibility
    @JsonProperty("host") val host: String? = null,
    @JsonProperty("port") val port: Int? = null,
    @JsonProperty("user") val user: String? = null,
    @JsonProperty("pass") val pass: String? = null,
    @JsonProperty("dbname") val dbname: String? = null,
    @JsonProperty("database") val database: String? = null, // snowflake/bigquery
    @JsonProperty("warehouse") val warehouse: String? = null, // snowflake
    @JsonProperty("account") val account: String? = null, // snowflake
    @JsonProperty("role") val role: String? = null, // snowflake
    @JsonProperty("project") val project: String? = null, // bigquery
    @JsonProperty("dataset") val dataset: String? = null, // bigquery
    @JsonProperty("keyfile") val keyfile: String? = null // bigquery
) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    val unknownProperties: MutableMap<String, Any> = mutableMapOf()
}
