{% macro safe_divide(numerator, denominator, default_value) %}
    {%- if default_value is none -%}
    CASE 
        WHEN {{ denominator }} = 0 THEN 0
        ELSE {{ numerator }} / {{ denominator }}
    END
    {%- else -%}
    CASE 
        WHEN {{ denominator }} = 0 THEN {{ default_value }}
        ELSE {{ numerator }} / {{ denominator }}
    END
    {%- endif -%}
{% endmacro %}

{% macro surrogate_key(field_list) %}
    MD5(CONCAT(
        {%- for field in field_list.split(',') %}
        COALESCE(CAST({{ field | trim }} AS VARCHAR), '')
        {%- if not loop.last %},{% endif %}
        {%- endfor %}
    ))
{% endmacro %}

{% macro date_spine(start_date, end_date) %}
    WITH RECURSIVE date_spine AS (
        SELECT {{ start_date }}::DATE AS date_day
        UNION ALL
        SELECT (date_day + INTERVAL '1 day')::DATE
        FROM date_spine
        WHERE date_day < {{ end_date }}::DATE
    )
    SELECT date_day FROM date_spine
{% endmacro %}
