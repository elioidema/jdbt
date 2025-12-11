{{ config(materialized='view', tags=['nightly', 'reporting']) }}

select 
    'Tagged Model' as description,
    current_timestamp as created_at
