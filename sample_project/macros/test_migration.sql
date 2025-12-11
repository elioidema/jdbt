{% macro test_macro(arg1, arg2, arg3) %}
    {%- set arg2 = arg2 if arg2 is not none else 'default_val' -%}
    {%- set arg3 = arg3 if arg3 is not none else 123 -%}
    SELECT 
        '{{ arg1 }}' as col1,
        '{{ arg2 }}' as col2,
        {{ arg3 }} as col3
{% endmacro %}
