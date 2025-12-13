{%- macro default__create_view_as(relation, sql) -%}
    DROP VIEW IF EXISTS {{ relation }};
    CREATE VIEW {{ relation }} AS {{ sql }}
{%- endmacro -%}
