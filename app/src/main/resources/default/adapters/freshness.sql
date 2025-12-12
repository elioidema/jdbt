{% macro collect_freshness(source, loaded_at_field, filter) %}
  {{ return(default__collect_freshness(source, loaded_at_field, filter))}}
{% endmacro %}

{% macro default__collect_freshness(source, loaded_at_field, filter) %}
  
  
{% endmacro %}

{% macro collect_freshness_custom_sql(source, loaded_at_query) %}
  {{ return(default__collect_freshness_custom_sql(source, loaded_at_query))}}
{% endmacro %}

{% macro default__collect_freshness_custom_sql(source, loaded_at_query) %}
  
  
{% endmacro %}
