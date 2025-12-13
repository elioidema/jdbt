{%- macro default__create_view_as(relation, sql) -%}
    CREATE OR REPLACE VIEW {{ relation }} AS {{ sql }}
{%- endmacro -%}
