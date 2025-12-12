{%- macro default__create_view_as(target_relation, sql) -%}
    DROP VIEW IF EXISTS {{ target_relation }} CASCADE;
    CREATE OR REPLACE VIEW {{ target_relation }} AS {{ sql }}
{%- endmacro -%}
