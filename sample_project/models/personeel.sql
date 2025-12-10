{{ config(materialized='table') }}

select 'Jaap' as voornaam, 'Eden' as achternaam, 1 as personeelsnummer
union all
select 'Fanny' as voornaam, 'Blankers-Koen' as achternaam, 2 as personeelsnummer
union all
select 'Anton' as voornaam, 'Geessink' as achternaam, 3 as personeelsnummer
union all
select 'Ard' as voornaam, 'Schenk' as achternaam, 4 as personeelsnummer
union all
select 'Sven' as voornaam, 'Kramer' as achternaam, 5 as personeelsnummer
union all
select 'Ireen' as voornaam, 'Wüst' as achternaam, 6 as personeelsnummer

