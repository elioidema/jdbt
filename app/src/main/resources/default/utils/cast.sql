{% macro cast(field, type) %}
  {{ return(default__cast (field, type)) }}
{% endmacro %}

{% macro default__cast(field, type) %}
    cast({{field}} as {{type}})
{% endmacro %}
