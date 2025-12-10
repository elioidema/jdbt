package io.jdbt.templating

import com.hubspot.jinjava.Jinjava
import com.hubspot.jinjava.lib.fn.ELFunctionDefinition

class TemplateEngine {
    private val jinjava = Jinjava()

    init {
        jinjava.globalContext.registerFunction(ELFunctionDefinition("", "ref", JdbtFunctions::class.java, "ref", String::class.java))
        jinjava.globalContext.registerFunction(ELFunctionDefinition("", "source", JdbtFunctions::class.java, "source", String::class.java, String::class.java))
        jinjava.globalContext.registerFunction(ELFunctionDefinition("", "config", JdbtFunctions::class.java, "config", Object::class.java))
    }

    fun render(template: String, context: Map<String, String>): String {
        JdbtFunctions.currentContext.set(context)
        try {
            return jinjava.render(template, emptyMap<String, Any>())
        } finally {
            JdbtFunctions.currentContext.remove()
        }
    }
}

object JdbtFunctions {
    val currentContext = ThreadLocal<Map<String, String>>()

    @JvmStatic
    fun ref(modelName: String): String {
        val context = currentContext.get()
        if (context == null) {
            return modelName // Return dummy/identity for extraction phase
        }
        return context[modelName] ?: error("Model '$modelName' not found in context")
    }

    @JvmStatic
    fun source(sourceName: String, tableName: String): String {
        // Simple implementation: just return source.table
        // In a real implementation, this would look up the source configuration
        return "$sourceName.$tableName"
    }

    @JvmStatic
    fun config(args: Any): String {
        // Supported config keys
        val supportedKeys = setOf("materialized", "schema", "alias", "tags", "enabled")
        
        if (args is Map<*, *>) {
            val unknownKeys = args.keys.filter { it.toString() !in supportedKeys }
            if (unknownKeys.isNotEmpty()) {
                println("Warning: The following config keys in model are not yet supported by JDBT: $unknownKeys")
            }
        }
        
        return ""
    }
}
