package io.jdbt.model

import java.nio.file.Path

/**
 * Represents a DBT-style macro (reusable SQL snippet).
 *
 * Macros are defined using Jinja2 syntax: {% macro macro_name(arg1, arg2='default') %} SQL template
 * body {% endmacro %}
 */
data class Macro(val name: String, val arguments: List<String>, val body: String, val path: Path)
