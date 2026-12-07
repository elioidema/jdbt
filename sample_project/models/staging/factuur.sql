{{ config(materialized='table') }}

SELECT
    1 AS factuurnummer,
    DATE '2026-01-15' AS factuurdatum,
    100.00 AS bedrag,
    'betaald' AS status,
    1 AS personeelsnummer_opsteller,
    3 AS personeelsnummer_goedkeurder
UNION ALL
SELECT
    2 AS factuurnummer,
    DATE '2026-01-20' AS factuurdatum,
    250.50 AS bedrag,
    'betaald' AS status,
    2 AS personeelsnummer_opsteller,
    4 AS personeelsnummer_goedkeurder
UNION ALL
SELECT
    3 AS factuurnummer,
    DATE '2026-02-01' AS factuurdatum,
    75.25 AS bedrag,
    'open' AS status,
    3 AS personeelsnummer_opsteller,
    1 AS personeelsnummer_goedkeurder
UNION ALL
SELECT
    4 AS factuurnummer,
    DATE '2026-02-10' AS factuurdatum,
    500.00 AS bedrag,
    'geannuleerd' AS status,
    5 AS personeelsnummer_opsteller,
    6 AS personeelsnummer_goedkeurder
