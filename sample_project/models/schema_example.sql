{{ config(schema='custom_schema', materialized='view') }}

select * from {{ ref('aliased_example') }}
