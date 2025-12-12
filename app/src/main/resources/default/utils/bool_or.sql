{% macro bool_or(expression) -%}
    {{ return(default__bool_or (expression)) }}
{% endmacro %}

{% macro default__bool_or(expression) -%}

    bool_or({{ expression }})

{%- endmacro %}
