package io.jdbt.model

import java.nio.file.Path

data class Macro(
    val name: String,
    val arguments: List<String>,
    val body: String,
    val path: Path,
    val rawSignature: String = arguments.joinToString(", ")
)
