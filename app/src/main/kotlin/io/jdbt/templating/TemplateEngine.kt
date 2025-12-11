package io.jdbt.templating

import com.hubspot.jinjava.Jinjava
import com.hubspot.jinjava.el.ext.NamedParameter
import com.hubspot.jinjava.lib.fn.ELFunctionDefinition

data class ParsedMetadata(
        val refs: Set<String>,
        val sources: Set<Pair<String, String>>,
        val config: Map<String, Any>,
        val tags: List<String> = emptyList()
)

class TemplateEngine(private val macros: List<io.jdbt.model.Macro> = emptyList()) {
    private val jinjava = Jinjava()
    private val macroDefinitions: String

    init {
        // Build macro definitions string that will be prepended to templates
        // Jinjava natively supports {% macro %} syntax
        macroDefinitions =
                if (macros.isNotEmpty()) {
                    macros.joinToString("\n\n") { macro ->
                        "{% macro ${macro.name}(${macro.arguments.joinToString(", ")}) %}\n${macro.body}\n{% endmacro %}"
                    }
                } else {
                    ""
                }

        jinjava.globalContext.registerFunction(
                ELFunctionDefinition(
                        "",
                        "ref",
                        JdbtFunctions::class.java,
                        "ref",
                        String::class.java
                )
        )
        jinjava.globalContext.registerFunction(
                ELFunctionDefinition(
                        "",
                        "source",
                        JdbtFunctions::class.java,
                        "source",
                        String::class.java,
                        String::class.java
                )
        )
        jinjava.globalContext.registerFunction(
                ELFunctionDefinition(
                        "",
                        "config",
                        JdbtFunctions::class.java,
                        "config",
                        Array<Any>::class.java
                )
        )
    }

    fun render(template: String, context: Map<String, String>): String {
        JdbtFunctions.currentContext.set(context)
        try {
            // Prepend macro definitions to the template
            val fullTemplate =
                    if (macroDefinitions.isNotEmpty()) {
                        "$macroDefinitions\n\n$template"
                    } else {
                        template
                    }
            return jinjava.render(fullTemplate, emptyMap<String, Any>())
        } finally {
            JdbtFunctions.currentContext.remove()
        }
    }

    fun extractMetadata(template: String): ParsedMetadata {
        val refs = mutableSetOf<String>()
        val sources = mutableSetOf<Pair<String, String>>()
        val config = mutableMapOf<String, Any>()

        JdbtFunctions.capturedRefs.set(refs)
        JdbtFunctions.capturedSources.set(sources)
        JdbtFunctions.capturedConfig.set(config)
        JdbtFunctions.isCapturing.set(true)

        try {
            // Prepend macro definitions to the template
            val fullTemplate =
                    if (macroDefinitions.isNotEmpty()) {
                        "$macroDefinitions\n\n$template"
                    } else {
                        template
                    }
            // Render with empty context. We only care about side effects (capturing).
            jinjava.render(fullTemplate, emptyMap<String, Any>())
        } catch (e: Exception) {
            println("Metadata extraction failed: ${e.message}")
            e.printStackTrace()
            // Ignore render errors during extraction (e.g. missing variables)
        } finally {
            JdbtFunctions.capturedRefs.remove()
            JdbtFunctions.capturedSources.remove()
            JdbtFunctions.capturedConfig.remove()
            JdbtFunctions.isCapturing.remove()
        }

        // Extract tags from config
        val tags =
                when (val tagsValue = config["tags"]) {
                    is List<*> -> tagsValue.filterIsInstance<String>()
                    else -> emptyList()
                }

        return ParsedMetadata(refs, sources, config, tags)
    }
}

object JdbtFunctions {
    val currentContext = ThreadLocal<Map<String, String>>()
    val capturedRefs = ThreadLocal<MutableSet<String>>()
    val capturedSources = ThreadLocal<MutableSet<Pair<String, String>>>()
    val capturedConfig = ThreadLocal<MutableMap<String, Any>>()
    val isCapturing = ThreadLocal.withInitial { false }

    @JvmStatic
    fun ref(modelName: String): String {
        if (isCapturing.get()) {
            capturedRefs.get()?.add(modelName)
            return modelName // Return extraction placeholder
        }
        val context = currentContext.get()
        if (context == null) {
            return modelName // Return dummy/identity for extraction phase (fallback)
        }
        return context[modelName] ?: error("Model '$modelName' not found in context")
    }

    @JvmStatic
    fun source(sourceName: String, tableName: String): String {
        if (isCapturing.get()) {
            capturedSources.get()?.add(sourceName to tableName)
            return "$sourceName.$tableName"
        }
        // Simple implementation: just return source.table
        // In a real implementation, this would look up the source configuration
        return "$sourceName.$tableName"
    }

    @JvmStatic
    fun config(vararg args: Any): String {
        if (isCapturing.get()) {
            val configMap = capturedConfig.get()
            args.forEach { arg ->
                when (arg) {
                    is Map<*, *> -> {
                        @Suppress("UNCHECKED_CAST") configMap?.putAll(arg as Map<String, Any>)
                    }
                    is NamedParameter -> {
                        configMap?.put(arg.name, arg.value)
                    }
                }
            }
            return ""
        }

        // Supported config keys
        val supportedKeys = setOf("materialized", "schema", "alias", "tags", "enabled")

        args.forEach { arg ->
            if (arg is Map<*, *>) {
                val unknownKeys = arg.keys.filter { it.toString() !in supportedKeys }
                if (unknownKeys.isNotEmpty()) {
                    println(
                            "Warning: The following config keys in model are not yet supported by JDBT: $unknownKeys"
                    )
                }
            } else if (arg is NamedParameter) {
                if (arg.name !in supportedKeys) {
                    println("Warning: Config key '${arg.name}' is not yet supported by JDBT")
                }
            }
        }

        return ""
    }
}
