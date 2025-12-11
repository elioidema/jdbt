{% macro generate_alias_name(custom_alias_name, node_name) -%}
    {%- if custom_alias_name is none or custom_alias_name == '' -%}
        {{ node_name }}
    {%- else -%}
        {{ custom_alias_name | trim }}
    {%- endif -%}
{%- endmacro %}
