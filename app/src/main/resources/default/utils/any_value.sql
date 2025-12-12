{% macro any_value(expression) -%}
    {{ return(default__any_value (expression)) }}
{% endmacro %}

{% macro default__any_value(expression) -%}

    any_value({{ expression }})

{%- endmacro %}
