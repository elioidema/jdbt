{% macro date_trunc(datepart, date) -%}
  {{ return(default__date_trunc (datepart, date)) }}
{%- endmacro %}

{% macro default__date_trunc(datepart, date) -%}
    date_trunc('{{datepart}}', {{date}})
{%- endmacro %}
