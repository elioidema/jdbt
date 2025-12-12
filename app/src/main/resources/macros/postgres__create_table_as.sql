{%- macro postgres__create_table_as(target_relation, sql) -%}
    DROP TABLE IF EXISTS {{ target_relation }} CASCADE;
    CREATE TABLE {{ target_relation }} AS {{ sql }}
{%- endmacro -%}
