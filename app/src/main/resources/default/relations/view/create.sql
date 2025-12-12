{% macro get_create_view_as_sql(relation, sql) -%}
  {{ default__get_create_view_as_sql(relation, sql) }}
{%- endmacro %}

{% macro default__get_create_view_as_sql(relation, sql) -%}
  {{ return(create_view_as(relation, sql)) }}
{% endmacro %}


/* {# keep logic under old name for backwards compatibility #} */
{% macro create_view_as(relation, sql) -%}
  {{ default__create_view_as(relation, sql) }}
{%- endmacro %}

{% macro default__create_view_as(relation, sql) -%}
  
  {# Add DROP to match table behavior - was in statement() block that was removed #}
  drop view if exists {{ relation.render() }} cascade;
  
  create view {{ relation.render() }}
    {% set contract_config = config.get('contract') %}
    {% if contract_config.enforced %}
      {{ get_assert_columns_equivalent(sql) }}
    {%- endif %}
  as (
    {{ sql }}
  );
{%- endmacro %}
