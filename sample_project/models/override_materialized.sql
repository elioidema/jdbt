{{ config(materialized='table') }}

select * from {{ ref('aliased_example') }}
