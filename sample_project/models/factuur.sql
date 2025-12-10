{{ config(materialized='table') }}

select
    1 as factuurnummer,
    '2023-01-15'::date as factuurdatum,
    100.00 as bedrag,
    1 as personeelsnummer_opsteller,
    3 as personeelsnummer_goedkeurder
union all
select
    2 as factuurnummer,
    '2023-01-20'::date as factuurdatum,
    250.50 as bedrag,
    2 as personeelsnummer_opsteller,
    4 as personeelsnummer_goedkeurder
union all
select
    3 as factuurnummer,
    '2023-02-01'::date as factuurdatum,
    75.25 as bedrag,
    3 as personeelsnummer_opsteller,
    1 as personeelsnummer_goedkeurder
