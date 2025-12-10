{{ config(materialized='table') }}

WITH facturen_per_personeel AS (
    SELECT
        p.voornaam || ' ' || p.achternaam AS personeelsnaam,
        f.bedrag
    FROM
        {{ ref('factuur') }} AS f
    JOIN
        {{ ref('personeel') }} AS p
        ON f.personeelsnummer_goedkeurder = p.personeelsnummer
)

SELECT
    personeelsnaam,
    SUM(bedrag) AS totaal_bedrag
FROM
    facturen_per_personeel
GROUP BY
    personeelsnaam
ORDER BY
    personeelsnaam
