WITH facturen_per_personeel AS (
    SELECT
        {{ full_name('p.voornaam', 'p.achternaam') }} AS personeelsnaam,
        f.bedrag,
        f.bedrag_incl_btw
    FROM {{ ref('eph_actieve_facturen') }} AS f
    JOIN {{ ref('personeel') }} AS p
      ON f.personeelsnummer_goedkeurder = p.personeelsnummer
)

SELECT
    personeelsnaam,
    COUNT(*) AS aantal_facturen,
    ROUND(SUM(bedrag), 2) AS totaal_bedrag,
    ROUND(SUM(bedrag_incl_btw), 2) AS totaal_incl_btw
FROM facturen_per_personeel
GROUP BY personeelsnaam
ORDER BY personeelsnaam
