{{ config(materialized='table', tags=['macro_demo']) }}

-- Demonstrating macro usage in a model
SELECT 
    1 as id,
    100 as price_in_cents,
    {{ cents_to_dollars('100', none) }} as price_in_dollars,
    {{ cents_to_dollars('100', 3) }} as price_in_dollars_precise,
    {{ safe_divide('10', '2', none) }} as safe_result,
    {{ safe_divide('10', '0', -1) }} as safe_result_with_default
