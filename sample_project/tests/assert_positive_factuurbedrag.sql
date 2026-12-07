-- Singular test: fails if any approver has a non-positive invoice total
SELECT
    personeelsnaam,
    totaal_bedrag
FROM {{ ref('factuur_totaal_per_personeel') }}
WHERE totaal_bedrag <= 0
