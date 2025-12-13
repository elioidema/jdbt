{% macro validate_sql(sql) -%}
  {{ return(default__validate_sql(sql)) }}
{% endmacro %}

{% macro default__validate_sql(sql) -%}
  {% call statement('validate_sql') -%}
    explain {{ sql }}
  {% endcall %}
  
{% endmacro %}
