{{ config(
    materialized='incremental',
    incremental_strategy='delete+insert',
    unique_key='factuurnummer'
) }}

SELECT
    f.factuurnummer,
    f.factuurdatum,
    {{ full_name('p.voornaam', 'p.achternaam') }} AS goedkeurder,
    f.bedrag,
    f.bedrag_incl_btw,
    f.status
FROM {{ ref('eph_actieve_facturen') }} AS f
JOIN {{ ref('personeel') }} AS p
  ON f.personeelsnummer_goedkeurder = p.personeelsnummer
{% if is_incremental() %}
WHERE f.factuurdatum >= (SELECT COALESCE(MAX(factuurdatum), DATE '1900-01-01') FROM {{ this }})
{% endif %}
