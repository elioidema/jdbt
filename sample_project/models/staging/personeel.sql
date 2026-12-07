{{ config(materialized='table') }}

SELECT 1 AS personeelsnummer, 'Jaap'  AS voornaam, 'Eden'          AS achternaam
UNION ALL
SELECT 2 AS personeelsnummer, 'Fanny' AS voornaam, 'Blankers-Koen' AS achternaam
UNION ALL
SELECT 3 AS personeelsnummer, 'Anton' AS voornaam, 'Geessink'      AS achternaam
UNION ALL
SELECT 4 AS personeelsnummer, 'Ard'   AS voornaam, 'Schenk'        AS achternaam
UNION ALL
SELECT 5 AS personeelsnummer, 'Sven'  AS voornaam, 'Kramer'        AS achternaam
UNION ALL
SELECT 6 AS personeelsnummer, 'Ireen' AS voornaam, 'Wüst'          AS achternaam
