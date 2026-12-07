package io.jdbt.config

import com.fasterxml.jackson.annotation.JsonAnySetter
import com.fasterxml.jackson.annotation.JsonProperty

data class ProfileConfig(
    val target: String,
    val outputs: Map<String, ProfileOutput>
) {
    @JsonAnySetter
    val unknownProperties: MutableMap<String, Any?> = mutableMapOf()
}

data class ProfileOutput(
    val type: String,
    val schema: String? = null,
    val threads: Int = 1,
    val host: String? = null,
    val port: Int? = null,
    val user: String? = null,
    val pass: String? = null,
    val password: String? = null,
    val dbname: String? = null,
    val database: String? = null,
    val path: String? = null,
    @JsonProperty("jdbc_url") val jdbcUrl: String? = null,
    @JsonProperty("service_name") val serviceName: String? = null
) {
    @JsonAnySetter
    val unknownProperties: MutableMap<String, Any?> = mutableMapOf()

    fun effectivePassword(): String? = pass ?: password
    fun effectiveDatabase(): String? = dbname ?: database
}
