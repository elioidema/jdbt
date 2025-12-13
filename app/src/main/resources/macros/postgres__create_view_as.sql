{%- macro postgres__create_view_as(relation, sql) -%}
    DROP VIEW IF EXISTS {{ relation }} CASCADE;
    CREATE VIEW {{ relation }} AS {{ sql }}
{%- endmacro -%}
