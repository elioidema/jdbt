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

class TemplateEngine(
        private val macros: List<io.jdbt.model.Macro> = emptyList(),
        private val adapterName: String = "default",
        private val statementExecutor: StatementExecutor? = null
) {
    private val jinjava = Jinjava()
    private val macroDefinitions: String
    private val usedMacros = mutableSetOf<String>()

    /** Get the set of macro names that were used during rendering. */
    fun getUsedMacros(): Set<String> = usedMacros.toSet()

    /** Clear the used macros tracking. */
    fun clearUsedMacros() = usedMacros.clear()

    init {
        // Build macro definitions string
        val definitions = StringBuilder()

        // Prepend statement() macro definition for DBT compatibility
        // This macro wraps SQL execution using execute_statement() function
        definitions.append(
                """
            {%- macro statement(name, fetch_result, auto_begin, language) -%}
                {%- set name = name if name is not none else None -%}
                {%- set fetch_result = fetch_result if fetch_result is not none else False -%}
                {%- set auto_begin = auto_begin if auto_begin is not none else True -%}
                {%- set language = language if language is not none else 'sql' -%}
                {%- set compiled_code = caller() -%}
                {{- execute_statement(name, compiled_code, fetch_result, auto_begin) -}}
            {%- endmacro -%}
            {%- macro load_result(name) -%}
                {{- get_statement_result(name) -}}
            {%- endmacro -%}
        """.trimIndent()
        )

        // Group macros that might need dispatch
        // Map: baseName -> list of (fullname, adapter)
        // e.g. "create_table_as" -> [("default__create_table_as", "default"),
        // ("postgres__create_table_as", "postgres")]
        val dispatchMap =
                mutableMapOf<
                        String,
                        MutableList<Pair<String, String>>>() // base -> [(funcName, adapter)]

        // 1. Register all concrete macros and identify potential dispatch targets
        macros.forEach { macro ->
            val name = macro.name
            // Basic heuristic: contains "__" implies adapter specific
            // e.g. default__foo, postgres__foo
            if (name.contains("__")) {
                val parts = name.split("__", limit = 2)
                val adapter = parts[0]
                val base = parts[1]
                dispatchMap.computeIfAbsent(base) { mutableListOf() }.add(name to adapter)
            }
            // Add concrete definition
            definitions.append(
                    "{% macro ${macro.name}(${macro.arguments.joinToString(", ")}) %}${macro.body.trim()}{% endmacro %}"
            )
        }

        // 2. Generate dispatch macros for base names
        dispatchMap.forEach { (baseName, implementations) ->
            // Use the arguments from the first implementation (assuming usage consistency)
            val defaultImpl = implementations.find { it.second == "default" }

            if (defaultImpl != null) {
                // Find the macro object to get arguments
                val macroObj = macros.find { it.name == defaultImpl.first }!!
                val args = macroObj.arguments.joinToString(", ")
                val argsCall =
                        macroObj.arguments.joinToString(", ") { arg -> arg.split("=")[0].trim() }

                definitions.append("{% macro $baseName($args) %}")

                // Logic:
                // {% if adapter_name == 'postgres' %}{{ postgres__base(...) }}{% else %}{{
                // default__base(...) }}{% endif %}
                val specificImpl = implementations.find { it.second == adapterName }
                val targetMacro = specificImpl?.first ?: defaultImpl.first

                // Call implementation macro using proper Jinja syntax
                // The implementation outputs SQL directly, so we just call it
                definitions.append("{{ $targetMacro($argsCall) }}")
                definitions.append("{% endmacro %}")
            }
        }

        macroDefinitions = definitions.toString()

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

        // Register statement execution function
        jinjava.globalContext.registerFunction(
                ELFunctionDefinition(
                        "",
                        "execute_statement",
                        JdbtFunctions::class.java,
                        "executeStatement",
                        String::class.java, // name
                        String::class.java, // sql
                        Boolean::class.javaObjectType, // fetchResult
                        Boolean::class.javaObjectType // autoBegin
                )
        )

        // Register load_result function
        jinjava.globalContext.registerFunction(
                ELFunctionDefinition(
                        "",
                        "get_statement_result",
                        JdbtFunctions::class.java,
                        "getStatementResult",
                        String::class.java // name
                )
        )
    }

    fun render(template: String, context: Map<String, Any> = emptyMap()): String {
        // Track macros used in this template
        trackMacrosInTemplate(template)

        // Set up the context for ref() and other functions
        val stringContext = context.mapValues { it.value.toString() }
        JdbtFunctions.currentContext.set(stringContext)
        JdbtFunctions.statementExecutor.set(statementExecutor)

        try {
            // Prepend macro definitions to the template
            val fullTemplate =
                    if (macroDefinitions.isNotEmpty()) {
                        "$macroDefinitions\n\n$template"
                    } else {
                        template
                    }
            return jinjava.render(fullTemplate, context)
        } finally {
            JdbtFunctions.currentContext.remove()
            JdbtFunctions.statementExecutor.remove()
        }
    }

    /** Track which macros are referenced in a template. */
    private fun trackMacrosInTemplate(template: String) {
        // Find all macro calls in the template: {{ macro_name(...) }}
        val macroCallPattern = Regex("""\{\{[^}]*?(\w+)\s*\([^}]*?\)""")
        macroCallPattern.findAll(template).forEach { match ->
            val macroName = match.groupValues[1]
            // Check if this is a known macro
            if (macros.any { it.name == macroName }) {
                usedMacros.add(macroName)
            }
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
            // Ignore render errors during extraction (e.g. missing variables)
            // This is expected when templates reference variables we don't provide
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
    val statementExecutor = ThreadLocal<StatementExecutor?>()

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

    /** Execute a SQL statement during template rendering. Called by the statement() macro. */
    @JvmStatic
    fun executeStatement(
            name: String?,
            sql: String,
            fetchResult: Boolean?,
            autoBegin: Boolean?
    ): String {
        val executor = statementExecutor.get()
        if (executor != null) {
            executor.execute(
                    name = name,
                    sql = sql.trim(),
                    fetchResult = fetchResult ?: false,
                    autoBegin = autoBegin ?: true
            )
        }
        return ""
    }

    /** Retrieve result of a previously executed statement. Called by the load_result() macro. */
    @JvmStatic
    fun getStatementResult(name: String?): Any {
        if (name == null) return emptyList<Any>()

        val executor = statementExecutor.get()
        val result = executor?.getResult(name) ?: return emptyList<Any>()

        // Return list of rows (each row is a Map)
        // DBT macros typically iterate: {% for row in load_result('name') %}
        // This matches DBT's agate table behavior in templates
        return result.data
    }
}
