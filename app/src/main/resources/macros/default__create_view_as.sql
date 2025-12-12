{%- macro default__create_view_as(target_relation, sql) -%}
    CREATE OR REPLACE VIEW {{ target_relation }} AS {{ sql }}
{%- endmacro -%}
