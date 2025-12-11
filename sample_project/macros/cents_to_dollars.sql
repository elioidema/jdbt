{% macro cents_to_dollars(column_name, precision) %}
    {%- if precision is none -%}
        ({{ column_name }} / 100)::numeric(16, 2)
    {%- else -%}
        ({{ column_name }} / 100)::numeric(16, {{ precision }})
    {%- endif -%}
{% endmacro %}
