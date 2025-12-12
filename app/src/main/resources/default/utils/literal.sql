{%- macro string_literal(value) -%}
  {{ return(default__string_literal (value)) }}
{%- endmacro -%}

{% macro default__string_literal(value) -%}
    '{{ value }}'
{%- endmacro %}
