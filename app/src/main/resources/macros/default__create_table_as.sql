{%- macro default__create_table_as(is_temporary, relation, sql) -%}
    {%- if is_temporary -%}
    CREATE TEMPORARY TABLE {{ relation }} AS {{ sql }}
    {%- else -%}
    DROP TABLE IF EXISTS {{ relation }};
    CREATE TABLE {{ relation }} AS {{ sql }}
    {%- endif -%}
{%- endmacro -%}
