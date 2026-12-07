{% macro eur_with_vat(column_name, vat_rate=0.21, precision=2) %}
    ROUND(CAST({{ column_name }} AS DOUBLE) * (1.0 + {{ vat_rate }}), {{ precision }})
{% endmacro %}

{% macro full_name(first_col, last_col, separator=' ') %}
    ({{ first_col }} || '{{ separator }}' || {{ last_col }})
{% endmacro %}
