{{ config(materialized='ephemeral') }}

SELECT
    factuurnummer,
    factuurdatum,
    bedrag,
    {{ eur_with_vat('bedrag', var('vat_rate', 0.21)) }} AS bedrag_incl_btw,
    status,
    personeelsnummer_opsteller,
    personeelsnummer_goedkeurder
FROM {{ ref('factuur') }}
WHERE status <> 'geannuleerd'
  AND bedrag >= {{ var('min_bedrag', 0) }}
