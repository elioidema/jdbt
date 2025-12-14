package io.jdbt.parser

import io.jdbt.model.Macro
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.streams.asSequence

/**
 * Parser for DBT-style macros.
 *
 * Loads macro files from configured macro directories and extracts macro definitions using Jinja2
 * {% macro %} syntax.
 */
class MacroParser {

    /** Metadata about a loaded macro including its category and source. */
    data class MacroMetadata(
            val macro: Macro,
            val category: String, // "system", "default", "adapter", "user"
            val sourcePath: String
    )

    /**
     * Load all macros from the specified directories with priority-based override.
     *
     * Loading priority (later overrides earlier):
     * 1. System macros (macros/) - deprecated, lowest priority
     * 2. DBT default macros (default/)
     * 3. Adapter-specific macros (adapters/postgres/)
     * 4. User project macros (from macroDirs)
     *
     * @param macroDirs List of directories to search for macro files
     * @return Map of macro name to Macro object (later macros override earlier ones)
     */
    fun loadMacros(macroDirs: List<Path>, adapterName: String = "postgres"): List<Macro> {
        val macroMap = mutableMapOf<String, Macro>()

        // 1. Load DBT default macros
        loadResourceMacros("default").forEach { macroMap[it.name] = it }

        // 2. Load adapter-specific macros
        loadResourceMacros("adapters/$adapterName").forEach { macroMap[it.name] = it }

        // 3. Load user project macros (highest priority - can override everything)
        loadUserProjectMacros(macroDirs).forEach { macroMap[it.name] = it }

        return macroMap.values.toList()
    }

    /**
     * Load all macros with metadata about their category and source.
     *
     * @param macroDirs List of directories to search for macro files
     * @return List of MacroMetadata objects with category and source information
     */
    fun loadMacrosWithMetadata(
            macroDirs: List<Path>,
            adapterName: String = "postgres"
    ): List<MacroMetadata> {
        val metadata = mutableListOf<MacroMetadata>()

        // 1. Load DBT default macros
        loadResourceMacros("default").forEach {
            metadata.add(MacroMetadata(it, "default", it.path.toString()))
        }

        // 2. Load adapter-specific macros
        loadResourceMacros("adapters/$adapterName").forEach {
            metadata.add(MacroMetadata(it, "adapter", it.path.toString()))
        }

        // 3. Load user project macros
        loadUserProjectMacros(macroDirs).forEach {
            metadata.add(MacroMetadata(it, "user", it.path.toString()))
        }

        return metadata
    }

    /**
     * Load macros from a resource directory recursively.
     *
     * @param resourceSubdir Subdirectory under resources/ to load from (e.g., "default",
     * "adapters/postgres")
     * @return List of macros found in the resource directory
     */
    private fun loadResourceMacros(resourceSubdir: String): List<Macro> {
        val macros = mutableListOf<Macro>()

        try {
            // Get the resource URL for the directory
            val resourceUrl = javaClass.classLoader.getResource(resourceSubdir)

            if (resourceUrl != null) {
                // Handle both file system and JAR resources
                val uri = resourceUrl.toURI()

                if (uri.scheme == "jar") {
                    // Running from JAR - need to read from JAR file system
                    val fs =
                            try {
                                java.nio.file.FileSystems.newFileSystem(
                                        uri,
                                        emptyMap<String, Any>()
                                )
                            } catch (e: java.nio.file.FileSystemAlreadyExistsException) {
                                java.nio.file.FileSystems.getFileSystem(uri)
                            }

                    val resourcePath = fs.getPath("/$resourceSubdir")
                    if (Files.exists(resourcePath)) {
                        Files.walk(resourcePath)
                                .asSequence()
                                .filter {
                                    Files.isRegularFile(it) && it.toString().endsWith(".sql")
                                }
                                .forEach { file ->
                                    try {
                                        val content = Files.readString(file)
                                        macros.addAll(parseMacroContent(content, file))
                                    } catch (e: Exception) {
                                        println(
                                                "Warning: Failed to parse resource macro $file: ${e.message}"
                                        )
                                    }
                                }
                    }
                } else {
                    // Running from file system (development)
                    val resourcePath = Path.of(uri)
                    if (Files.exists(resourcePath)) {
                        Files.walk(resourcePath)
                                .asSequence()
                                .filter { Files.isRegularFile(it) && it.extension == "sql" }
                                .forEach { file ->
                                    try {
                                        macros.addAll(parseMacroFile(file))
                                    } catch (e: Exception) {
                                        println(
                                                "Warning: Failed to parse resource macro $file: ${e.message}"
                                        )
                                    }
                                }
                    }
                }
            }
        } catch (e: Exception) {
            println("Warning: Failed to load resource macros from $resourceSubdir: ${e.message}")
        }

        return macros
    }

    /**
     * Load macros from user project directories.
     *
     * @param macroDirs List of directories to search for macro files
     * @return List of macros found in user project directories
     */
    private fun loadUserProjectMacros(macroDirs: List<Path>): List<Macro> {
        val macros = mutableListOf<Macro>()

        for (dir in macroDirs) {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) {
                continue
            }

            Files.walk(dir)
                    .asSequence()
                    .filter { Files.isRegularFile(it) && it.extension == "sql" }
                    .forEach { file ->
                        try {
                            macros.addAll(parseMacroFile(file))
                        } catch (e: Exception) {
                            println("Warning: Failed to parse macro file $file: ${e.message}")
                        }
                    }
        }

        return macros
    }

    fun parseMacroFile(file: Path): List<Macro> {
        val content = file.readText()
        return parseMacroContent(content, file)
    }

    private fun parseMacroContent(content: String, sourcePath: Path): List<Macro> {
        val macros = mutableListOf<Macro>()

        val macroPattern =
                Regex(
                        """\{%-?\s*macro\s+(\w+)\s*\(([^)]*)\)\s*-?%\}(.*?)\{%-?\s*endmacro\s*-?%\}""",
                        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
                )

        macroPattern.findAll(content).forEach { match ->
            val name = match.groupValues[1]
            val argsString = match.groupValues[2].trim()
            val body = match.groupValues[3].trim()

            val arguments =
                    if (argsString.isNotEmpty()) {
                        argsString.split(",").map { it.trim().split("=")[0].trim() }.filter {
                            it.isNotEmpty()
                        }
                    } else {
                        emptyList()
                    }

            macros.add(Macro(name, arguments, body, sourcePath))
        }

        return macros
    }
}
