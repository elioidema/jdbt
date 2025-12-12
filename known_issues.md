# Known Issues and Workarounds

This document tracks known issues in the JDBT DBT macro integration and the workarounds applied.

## 0. Code review issues
- CompileCommand.kt and RunCommand.kt share a lot of code in the run() method
- In MacroParser.kt, point 4. Load user project macros should be moved to a separate method.
- add an option to the run/compile command to list all macros that are loaded for the current adapter along with the path to the macro file and the category of the macro (system, default, adapter, user)


## 1. Direct Adapter-Specific Macro Calls

**Issue**: The `Runner` directly calls `postgres__create_table_as()` and `default__create_view_as()` instead of using the DBT wrapper macros (`create_table_as()`, `create_view_as()`).

**Location**: `app/src/main/kotlin/io/jdbt/execution/Runner.kt` lines 145-162

**Why This Is Wrong**:
- Bypasses DBT's adapter dispatch mechanism
- Hard-codes PostgreSQL adapter
- Won't work with other database adapters (Snowflake, BigQuery, etc.)
- Violates DBT's abstraction layer

**Proper Solution** (not yet implemented):
The Runner should call the wrapper macros:
```kotlin
templateEngine.render(
    "{{ create_table_as(temporary, relation, sql) }}",
    contextVars
)
```

The wrapper macros should then dispatch to the correct adapter implementation based on the configured adapter type.

**Current Workaround**: Directly calling `postgres__*` macros works for PostgreSQL-only projects but is not portable.

---

## 2. Manual DROP Statement Addition

**Issue**: The migrated `postgres__create_table_as` and `default__create_view_as` macros were manually edited to add DROP statements.

**Locations**: 
- `app/src/main/resources/adapters/postgres/adapters.sql` line 5 (table)
- `app/src/main/resources/default/relations/view/create.sql` line 18 (view)

**Why This Was Needed**:
- Original DBT macro doesn't include DROP statement
- DBT handles DROP in materialization logic (via `{% call statement() %}` blocks)
- Our migration removes all `statement()` blocks (DBT runtime feature)
- Without DROP, re-running models fails with "relation already exists" error

**Original DBT Behavior**:
```sql
{%- call statement('main') -%}
  {{ adapter.dispatch('create_table_as', 'dbt')(temporary, relation, sql) }}
{%- endcall -%}
```

The `statement()` block handles execution and the materialization logic calls DROP separately.

**Current Workaround**: Added `drop table if exists {{ relation }} cascade;` directly to the macro.

**Proper Solution** (future work):
- Implement `statement()` block support
- Or handle DROP in materialization logic outside macros
- Or keep current approach but document it

---

## 3. Missing Wrapper Macro Generation

**Issue**: The `TemplateEngine` generates wrapper macros but they may not work correctly for all DBT macros.

**Location**: `app/src/main/kotlin/io/jdbt/templating/TemplateEngine.kt` lines 54-76

**Problem**:
The generated wrapper macro:
```jinja
{% macro create_table_as(temporary, relation, sql) %}
  {{ postgres__create_table_as(temporary, relation, sql) }}
{% endmacro %}
```

Uses `{{` which outputs the return value. But DBT macros output SQL directly (not via return), so this may cause issues.

**Status**: Partially addressed but needs more testing.

---

## 4. Contract Config Objects Not Implemented

**Issue**: DBT macros reference `config.get('contract')` which returns a nested object with `enforced` property.

**Location**: Multiple migrated macros (e.g., `adapters.sql` line 12)

**Current Behavior**: `config.get('contract')` returns `null`, so contract enforcement is skipped.

**Impact**: 
- Contract validation disabled
- Column type checking disabled
- May allow invalid data

**Workaround**: Acceptable for now - contract enforcement is an advanced DBT feature.

---

## 5. Relation Object Methods Partially Implemented

**Issue**: The `Relation` class only implements `include()` and `render()` methods. DBT's Relation object has many more methods.

**Location**: `app/src/main/kotlin/io/jdbt/model/Relation.kt`

**Implemented Methods**:
- ✅ `include(database, schema)` - Render relation name with optional components
- ✅ `render()` - Default string representation

**Missing Methods**:
- `without_identifier()`
- `incorporate()`
- `information_schema()`
- `relation_max_name_length()`

**Impact**: Macros using missing methods will fail.

**Current Workaround**: Basic table/view materialization works. Advanced macros (schema creation, column introspection) are disabled.

---

## 6. Statement Blocks Removed During Migration

**Issue**: All `{% call statement() %}` blocks were removed during macro migration.

**Why**: `statement()` is a DBT runtime feature for executing SQL and capturing results. Not supported in Jinjava.

**Impact**:
- Macros that query database metadata don't work
- `load_result()` calls return empty lists
- Dynamic SQL generation based on DB state is disabled

**Examples**:
- `get_columns_in_relation()` - can't query column metadata
- `list_relations_without_caching()` - can't list tables
- `check_schema_exists()` - can't verify schema

**Workaround**: These macros return empty/default values.

---

## 7. Macro Loading Priority and Overrides

**Issue**: System macros in `macros/` directory are loaded first but can be overridden by DBT default macros in `default/` directory.

**Example**: `default__create_view_as` was added to `macros/default__create_view_as.sql` but was overridden by the version in `default/relations/view/create.sql`.

**Loading Priority** (later overrides earlier):
1. System macros (`macros/`)
2. DBT default macros (`default/`)
3. Adapter-specific macros (`adapters/postgres/`)
4. User project macros

**Impact**: Changes to system macros may not take effect if a DBT macro with the same name exists.

**Workaround**: Edit the macro in the appropriate directory based on loading priority. For core materialization macros, edit the DBT default versions.

**Proper Solution**: 
- Reverse loading priority (user → adapter → default → system)
- Or use explicit override mechanism
- Or document which macros should be edited where

---

## Summary

### Critical Issues
1. **Direct postgres__ calls** - Breaks adapter abstraction ⚠️
2. **Manual macro edits** - Not sustainable for updates
3. **Macro loading priority** - Can cause unexpected overrides

### Acceptable Limitations
4. Contract config - Advanced feature, can skip
5. Statement blocks - Runtime feature, hard to implement
6. Partial Relation object - Basic functionality works (include + render implemented)

### Recommendations

**Short Term**:
1. Fix wrapper macro generation to work correctly
2. Update Runner to use wrapper macros instead of direct calls
3. Document which DBT features are supported

**Long Term**:
1. Implement statement() block support or equivalent
2. Complete Relation object implementation
3. Add adapter abstraction layer
4. Support contract enforcement
