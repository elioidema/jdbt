{{ config(alias='my_custom_alias', materialized='table') }}

select 1 as id, 'aliased' as type
