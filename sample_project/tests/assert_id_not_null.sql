select * from {{ ref('model_a') }} where id is null
