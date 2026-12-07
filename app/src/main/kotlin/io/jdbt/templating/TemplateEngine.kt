package io.jdbt.templating

import com.hubspot.jinjava.Jinjava
import com.hubspot.jinjava.el.ext.NamedParameter
import com.hubspot.jinjava.interpret.TemplateError
import com.hubspot.jinjava.lib.fn.ELFunctionDefinition
import io.jdbt.config.SourceRegistry
import io.jdbt.model.Macro
import io.jdbt.model.Relation
import org.slf4j.LoggerFactory

data class ParsedMetadata(
    val refs: Set<String>,
    val sources: Set<Pair<String, String>>,
    val config: Map<String, Any>,
    val tags: List<String> = emptyList(),
    val templateErrors: List<String> = emptyList()
)

data class RenderContext(
    val refMap: Map<String, String> = emptyMap(),
    val variables: Map<String, Any?> = emptyMap(),
    val extraContext: Map<String, Any?> = emptyMap(),
    val thisRelation: Relation? = null,
    val isIncremental: Boolean = false,
    val target: Map<String, Any?> = emptyMap()
)

/**
 * Lightweight, reusable Jinja2 template engine backed by Jinjava.
 *
 * Scoped intentionally to SQL templating: ref(), source(), config(), var(), env_var(),
 * is_incremental(), {{ this }}, {{ target }}, and user-defined SQL macros (with full
 * native support for default arguments).
 */
class TemplateEngine(
    private val macros: List<Macro> = emptyList(),
    private val sourceRegistry: SourceRegistry = SourceRegistry(),
    private val defaultVars: Map<String, Any?> = emptyMap()
) {
    private val logger = LoggerFactory.getLogger(TemplateEngine::class.java)
    private val jinjava = Jinjava()
    private val macroDefinitions: String
    private val knownMacroNames: Set<String> = macros.map { it.name }.toSet()
    private val usedMacros = mutableSetOf<String>()

    init {
        macroDefinitions = macros.joinToString("\n") { macro ->
            "{%- macro ${macro.name}(${macro.rawSignature}) -%}${macro.body}{%- endmacro -%}"
        }

        jinjava.globalContext.registerFunction(
            ELFunctionDefinition("", "ref", JdbtFunctions::class.java, "ref", String::class.java)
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
            ELFunctionDefinition("", "config", JdbtFunctions::class.java, "config", Array<Any>::class.java)
        )
        jinjava.globalContext.registerFunction(
            ELFunctionDefinition("", "var", JdbtFunctions::class.java, "varFn", Array<Any>::class.java)
        )
        jinjava.globalContext.registerFunction(
            ELFunctionDefinition("", "env_var", JdbtFunctions::class.java, "envVar", Array<Any>::class.java)
        )
        jinjava.globalContext.registerFunction(
            ELFunctionDefinition("", "is_incremental", JdbtFunctions::class.java, "isIncremental")
        )
    }

    fun getUsedMacros(): Set<String> = usedMacros.toSet()

    fun clearUsedMacros() = usedMacros.clear()

    fun render(template: String, context: Map<String, Any> = emptyMap()): String {
        val refMap = context.mapValues { it.value.toString() }
        return render(template, RenderContext(refMap = refMap, extraContext = context))
    }

    fun render(template: String, renderContext: RenderContext): String {
        trackMacrosInTemplate(template)

        val mergedVars = defaultVars + renderContext.variables
        val state = ExecutionState(
            refMap = renderContext.refMap,
            sourceRegistry = sourceRegistry,
            variables = mergedVars,
            isIncremental = renderContext.isIncremental,
            isCapturing = false
        )

        val binding = mutableMapOf<String, Any?>()
        binding.putAll(renderContext.extraContext)
        renderContext.thisRelation?.let { binding["this"] = it }
        if (renderContext.target.isNotEmpty()) {
            binding["target"] = renderContext.target
        }

        val fullTemplate = prependMacros(template)

        JdbtFunctions.state.set(state)
        try {
            val result = jinjava.renderForResult(fullTemplate, binding)
            val fatalErrors = result.errors.filter { it.severity == TemplateError.ErrorType.FATAL }
            if (fatalErrors.isNotEmpty()) {
                val msg = fatalErrors.joinToString("; ") { "line ${it.lineno}: ${it.message}" }
                throw TemplateRenderException("Template rendering failed: $msg")
            }
            result.errors.forEach { err ->
                logger.warn("Template warning (line {}): {}", err.lineno, err.message)
            }
            return result.output.trim()
        } finally {
            JdbtFunctions.state.remove()
        }
    }

    fun extractMetadata(template: String, modelName: String = "model"): ParsedMetadata {
        val refs = mutableSetOf<String>()
        val sources = mutableSetOf<Pair<String, String>>()
        val config = mutableMapOf<String, Any>()
        val errors = mutableListOf<String>()

        val fullTemplate = prependMacros(template)
        val placeholderRelation = Relation(identifier = modelName)

        fun runPass(incremental: Boolean) {
            val state = ExecutionState(
                refMap = emptyMap(),
                sourceRegistry = sourceRegistry,
                variables = defaultVars,
                isIncremental = incremental,
                isCapturing = true,
                capturedRefs = refs,
                capturedSources = sources,
                capturedConfig = config
            )
            JdbtFunctions.state.set(state)
            try {
                val result = jinjava.renderForResult(
                    fullTemplate,
                    mapOf(
                        "this" to placeholderRelation,
                        "target" to mapOf("name" to "default", "type" to "default", "schema" to "")
                    )
                )
                result.errors
                    .filter { it.severity == TemplateError.ErrorType.FATAL }
                    .forEach { err ->
                        errors.add("line ${err.lineno}: ${err.message}")
                    }
            } catch (e: Exception) {
                errors.add(e.message ?: e::class.simpleName ?: "Unknown template error")
            } finally {
                JdbtFunctions.state.remove()
            }
        }

        runPass(incremental = false)
        if (template.contains("is_incremental")) {
            runPass(incremental = true)
        }

        val tags = when (val tagsValue = config["tags"]) {
            is List<*> -> tagsValue.mapNotNull { it?.toString() }
            is String -> listOf(tagsValue)
            else -> emptyList()
        }

        return ParsedMetadata(
            refs = refs,
            sources = sources,
            config = config,
            tags = tags,
            templateErrors = errors.distinct()
        )
    }

    private fun prependMacros(template: String): String =
        if (macroDefinitions.isNotEmpty()) "$macroDefinitions\n$template" else template

    private fun trackMacrosInTemplate(template: String) {
        if (knownMacroNames.isEmpty()) return
        val macroCallPattern = Regex("""\b(\w+)\s*\(""")
        macroCallPattern.findAll(template).forEach { match ->
            val name = match.groupValues[1]
            if (name in knownMacroNames) {
                usedMacros.add(name)
            }
        }
    }
}

class TemplateRenderException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

internal class ExecutionState(
    val refMap: Map<String, String>,
    val sourceRegistry: SourceRegistry,
    val variables: Map<String, Any?>,
    val isIncremental: Boolean,
    val isCapturing: Boolean,
    val capturedRefs: MutableSet<String> = mutableSetOf(),
    val capturedSources: MutableSet<Pair<String, String>> = mutableSetOf(),
    val capturedConfig: MutableMap<String, Any> = mutableMapOf()
)

object JdbtFunctions {
    internal val state = ThreadLocal<ExecutionState?>()

    private val supportedConfigKeys = setOf(
        "materialized",
        "schema",
        "alias",
        "tags",
        "enabled",
        "unique_key",
        "incremental_strategy",
        "pre_hook",
        "pre-hook",
        "post_hook",
        "post-hook"
    )

    @JvmStatic
    fun ref(modelName: String): String {
        val st = state.get() ?: return modelName
        if (st.isCapturing) {
            st.capturedRefs.add(modelName)
            return modelName
        }
        return st.refMap[modelName]
            ?: throw IllegalArgumentException("Referenced model '$modelName' was not found in the project")
    }

    @JvmStatic
    fun source(sourceName: String, tableName: String): String {
        val st = state.get() ?: return "$sourceName.$tableName"
        if (st.isCapturing) {
            st.capturedSources.add(sourceName to tableName)
            return st.sourceRegistry.resolve(sourceName, tableName)?.render() ?: "$sourceName.$tableName"
        }
        return st.sourceRegistry.resolve(sourceName, tableName)?.render() ?: "$sourceName.$tableName"
    }

    @JvmStatic
    fun config(vararg args: Any): String {
        val st = state.get() ?: return ""
        val extracted = mutableMapOf<String, Any>()
        args.forEach { arg ->
            when (arg) {
                is Map<*, *> -> {
                    arg.forEach { (k, v) ->
                        if (k != null && v != null) extracted[k.toString()] = v
                    }
                }
                is NamedParameter -> {
                    val value = arg.value
                    if (value != null) extracted[arg.name] = value
                }
            }
        }

        if (st.isCapturing) {
            st.capturedConfig.putAll(extracted)
        } else {
            val unknown = extracted.keys.filter { it !in supportedConfigKeys }
            if (unknown.isNotEmpty()) {
                LoggerFactory.getLogger(JdbtFunctions::class.java)
                    .warn("Unsupported config keys ignored: {}", unknown)
            }
        }
        return ""
    }

    @JvmStatic
    fun varFn(vararg args: Any?): Any? {
        if (args.isEmpty() || args[0] == null) {
            throw IllegalArgumentException("var() requires a variable name")
        }
        val name = args[0].toString()
        val hasDefault = args.size >= 2
        val defaultValue = if (hasDefault) unwrapNamed(args[1]) else null

        val st = state.get()
        if (st != null && st.variables.containsKey(name)) {
            return st.variables[name]
        }
        if (hasDefault) return defaultValue
        if (st?.isCapturing == true) return ""
        throw IllegalArgumentException("Required variable '$name' is not defined (set in dbt_project.yml vars or --vars)")
    }

    @JvmStatic
    fun envVar(vararg args: Any?): String {
        if (args.isEmpty() || args[0] == null) {
            throw IllegalArgumentException("env_var() requires an environment variable name")
        }
        val name = args[0].toString()
        val hasDefault = args.size >= 2
        val defaultValue = if (hasDefault) unwrapNamed(args[1])?.toString() else null

        val value = System.getenv(name)
        if (value != null) return value
        if (defaultValue != null) return defaultValue
        if (state.get()?.isCapturing == true) return ""
        throw IllegalArgumentException("Environment variable '$name' is not set and no default was provided")
    }

    @JvmStatic
    fun isIncremental(): Boolean = state.get()?.isIncremental == true

    private fun unwrapNamed(value: Any?): Any? = when (value) {
        is NamedParameter -> value.value
        else -> value
    }
}
