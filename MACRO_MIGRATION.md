# Migrating DBT Macros to JDBT

This guide explains how to migrate existing DBT macros to JDBT. While JDBT provides full Jinja2 macro support through Jinjava, there are minor syntax differences when handling default arguments.

## Key Difference

**DBT (Jinja2)** supports default values in macro signatures:
```sql
{% macro my_macro(arg1, arg2='default') %}
```

**JDBT (Jinjava)** requires explicit argument passing and conditional logic:
```sql
{% macro my_macro(arg1, arg2) %}
    {%- if arg2 is none -%}
        -- use default value
    {%- else -%}
        -- use provided value
    {%- endif -%}
{% endmacro %}
```

## Migration Steps

### 1. Update Macro Signatures

**Before (DBT):**
```sql
{% macro cents_to_dollars(column_name, precision=2) %}
    ({{ column_name }} / 100)::numeric(16, {{ precision }})
{% endmacro %}
```

**After (JDBT):**
```sql
{% macro cents_to_dollars(column_name, precision) %}
    {%- if precision is none -%}
        ({{ column_name }} / 100)::numeric(16, 2)
    {%- else -%}
        ({{ column_name }} / 100)::numeric(16, {{ precision }})
    {%- endif -%}
{% endmacro %}
```

### 2. Update Macro Calls

**Before (DBT):**
```sql
-- Uses default precision=2
{{ cents_to_dollars('price') }}

-- Overrides with precision=3
{{ cents_to_dollars('price', 3) }}
```

**After (JDBT):**
```sql
-- Explicitly pass none for default
{{ cents_to_dollars('price', none) }}

-- Pass custom value
{{ cents_to_dollars('price', 3) }}
```

## Common Migration Patterns

### Pattern 1: Single Default Argument

**DBT:**
```sql
{% macro safe_divide(numerator, denominator, default_value=0) %}
    CASE 
        WHEN {{ denominator }} = 0 THEN {{ default_value }}
        ELSE {{ numerator }} / {{ denominator }}
    END
{% endmacro %}
```

**JDBT:**
```sql
{% macro safe_divide(numerator, denominator, default_value) %}
    {%- if default_value is none -%}
    CASE 
        WHEN {{ denominator }} = 0 THEN 0
        ELSE {{ numerator }} / {{ denominator }}
    END
    {%- else -%}
    CASE 
        WHEN {{ denominator }} = 0 THEN {{ default_value }}
        ELSE {{ numerator }} / {{ denominator }}
    END
    {%- endif -%}
{% endmacro %}
```

### Pattern 2: Multiple Default Arguments

**DBT:**
```sql
{% macro format_currency(amount, currency='USD', decimals=2) %}
    CONCAT(
        '{{ currency }} ',
        ROUND({{ amount }}, {{ decimals }})
    )
{% endmacro %}
```

**JDBT:**
```sql
{% macro format_currency(amount, currency, decimals) %}
    {%- set curr = currency if currency is not none else 'USD' -%}
    {%- set dec = decimals if decimals is not none else 2 -%}
    CONCAT(
        '{{ curr }} ',
        ROUND({{ amount }}, {{ dec }})
    )
{% endmacro %}
```

### Pattern 3: Boolean Defaults

**DBT:**
```sql
{% macro generate_schema_name(custom_schema_name, node, include_prefix=true) %}
    {%- if custom_schema_name is none -%}
        {{ node.schema }}
    {%- elif include_prefix -%}
        {{ node.schema }}_{{ custom_schema_name }}
    {%- else -%}
        {{ custom_schema_name }}
    {%- endif -%}
{% endmacro %}
```

**JDBT:**
```sql
{% macro generate_schema_name(custom_schema_name, node, include_prefix) %}
    {%- set should_include = include_prefix if include_prefix is not none else true -%}
    {%- if custom_schema_name is none -%}
        {{ node.schema }}
    {%- elif should_include -%}
        {{ node.schema }}_{{ custom_schema_name }}
    {%- else -%}
        {{ custom_schema_name }}
    {%- endif -%}
{% endmacro %}
```

## Macros Without Default Arguments

Good news! Macros without default arguments work identically in both DBT and JDBT:

```sql
{% macro surrogate_key(field_list) %}
    MD5(CONCAT(
        {%- for field in field_list.split(',') %}
        COALESCE(CAST({{ field | trim }} AS VARCHAR), '')
        {%- if not loop.last %},{% endif %}
        {%- endfor %}
    ))
{% endmacro %}
```

**Usage (same in both):**
```sql
{{ surrogate_key('id,name,email') }}
```

## Migration Checklist

When migrating a DBT project to JDBT:

- [ ] Copy macro files from `macros/` directory to JDBT project
- [ ] For each macro with default arguments:
  - [ ] Remove `=default` from macro signature
  - [ ] Add conditional logic to handle `none` values
  - [ ] Update the default value in the conditional block
- [ ] Update all macro calls in models:
  - [ ] Add `none` for arguments that should use defaults
  - [ ] Ensure all required arguments are passed
- [ ] Test macros with the sample models
- [ ] Verify SQL output matches expected results

## Testing Your Migrated Macros

1. **Create a test model** that uses your macro:
```sql
{{ config(materialized='view') }}

SELECT 
    {{ your_macro('test_value', none) }} as test_default,
    {{ your_macro('test_value', 'custom') }} as test_custom
```

2. **Run the model** and check the generated SQL:
```bash
./gradlew run --args="run --project-dir your_project --select your_test_model"
```

3. **Verify the output** matches your expectations

## Tips for Smooth Migration

1. **Start with simple macros**: Migrate macros without default arguments first
2. **Test incrementally**: Migrate and test one macro at a time
3. **Use consistent patterns**: Stick to the same conditional logic pattern across all macros
4. **Document defaults**: Add comments in your macros explaining default values
5. **Keep DBT versions**: Consider keeping original DBT macros in a separate directory for reference

## Example: Complete Migration

Here's a complete before/after example:

### DBT Version
```sql
-- macros/string_utils.sql
{% macro truncate_string(text, max_length=50, suffix='...') %}
    CASE 
        WHEN LENGTH({{ text }}) > {{ max_length }}
        THEN SUBSTRING({{ text }}, 1, {{ max_length }}) || '{{ suffix }}'
        ELSE {{ text }}
    END
{% endmacro %}
```

**Usage:**
```sql
{{ truncate_string('description') }}
{{ truncate_string('description', 100) }}
{{ truncate_string('description', 100, ' [more]') }}
```

### JDBT Version
```sql
-- macros/string_utils.sql
{% macro truncate_string(text, max_length, suffix) %}
    {%- set len = max_length if max_length is not none else 50 -%}
    {%- set suf = suffix if suffix is not none else '...' -%}
    CASE 
        WHEN LENGTH({{ text }}) > {{ len }}
        THEN SUBSTRING({{ text }}, 1, {{ len }}) || '{{ suf }}'
        ELSE {{ text }}
    END
{% endmacro %}
```

**Usage:**
```sql
{{ truncate_string('description', none, none) }}
{{ truncate_string('description', 100, none) }}
{{ truncate_string('description', 100, ' [more]') }}
```

## Need Help?

If you encounter issues during migration:

1. Check the [README.md](README.md) for macro documentation
2. Review the sample macros in `sample_project/macros/`
3. Look at the `macro_demo` model for usage examples
4. Verify your Jinja2 syntax is correct

## Compatibility Summary

| Feature | DBT | JDBT | Notes |
|---------|-----|------|-------|
| Basic macros | ✅ | ✅ | Identical syntax |
| Macro arguments | ✅ | ✅ | Identical syntax |
| Default arguments | ✅ | ⚠️ | Requires conditional logic |
| Macro calls | ✅ | ✅ | Must pass `none` for defaults |
| Multiple macros per file | ✅ | ✅ | Identical syntax |
| Jinja2 filters | ✅ | ✅ | Identical syntax |
| Loops in macros | ✅ | ✅ | Identical syntax |
| Conditionals in macros | ✅ | ✅ | Identical syntax |

**Legend:**
- ✅ Fully compatible
- ⚠️ Compatible with minor syntax changes
