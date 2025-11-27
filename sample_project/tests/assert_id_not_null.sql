select * from {{ ref('example') }} where id is null
