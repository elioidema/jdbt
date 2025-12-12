{%- macro postgres__create_view_as(relation, sql) -%}
  {# Add DROP to match system macro behavior #}
  drop view if exists {{ relation }} cascade;
  
  create or replace view {{ relation }} as (
    {{ sql }}
  );
{%- endmacro -%}
