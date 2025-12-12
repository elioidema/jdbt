# JDBT - JVM-Based Data Build Tool

A modern, JVM-based implementation of DBT (Data Build Tool) written in Kotlin. JDBT provides a compatible alternative to DBT that runs on the JVM, enabling seamless integration with existing DBT projects while leveraging the power and ecosystem of the Java platform.

## Features

### Core DBT Compatibility
- **Model Execution**: Run SQL models with dependency resolution and topological sorting
- **Jinja Templating**: Full support for Jinja2 templates with `{{ ref() }}`, `{{ source() }}`, and `{{ config() }}` functions
- **Materialization Strategies**: 
  - `table` - Full refresh with DROP/CREATE
  - `view` - CREATE OR REPLACE VIEW
  - `ephemeral` - Injected as CTEs (Common Table Expressions)
- **Model Configuration**: Support for `enabled`, `alias`, `schema`, `tags`, and `materialized` configs
- **Model Selection**: Powerful `--select` and `--exclude` syntax with wildcards, graph operators, and selector methods
- **Macros**: Reusable SQL snippets with Jinja2 syntax for code reusability

### Advanced Features
- **Automatic Schema Creation**: Schemas are created automatically if they don't exist
- **Schema Concatenation**: Custom schemas concatenated with default schema (e.g., `public_custom_schema`)
- **Ephemeral Models as CTEs**: Recursive dependency resolution with proper topological ordering
- **DBT-Style Logging**: Execution time tracking and row count reporting
  ```
  INFO io.jdbt.execution.Runner -- OK created table factuur with 3 rows in 0.018s
  INFO io.jdbt.execution.Runner -- OK created view model_b in 0.004s
  ```

### Database Support
- PostgreSQL
- Oracle
- DuckDB (with file search path support)

## Quick Start

### Prerequisites
- JDK 21 or higher
- Gradle 8.x

### Installation

Clone the repository:
```bash
git clone <repository-url>
cd jdbt
```

### Running Your First Project

1. **Configure your profile** (`profiles.yml`):
```yaml
default:
  target: postgres_dev
  outputs:
    postgres_dev:
      type: postgres
      host: localhost
      user: dbt_user
      pass: dbt_pass
      port: 5432
      dbname: dbt_database
      schema: public
```

2. **Create a DBT project** (`dbt_project.yml`):
```yaml
name: 'my_project'
version: '1.0.0'
config-version: 2
profile: 'default'
model-paths: ['models']
```

3. **Write your first model** (`models/my_model.sql`):
```sql
{{ config(materialized='table') }}

select 1 as id, 'Hello JDBT' as message
```

4. **Run the project**:
```bash
./gradlew run --args="run --project-dir /path/to/your/project"

# Run with DDL logging enabled
./gradlew run --args="run --project-dir /path/to/your/project --log-sql"
```

Or on Windows:
```batch
gradlew.bat run --args="run --project-dir C:\path\to\your\project"
```

5. **Compile models without executing** (optional):
```bash
./gradlew run --args="compile --project-dir /path/to/your/project"
```

This generates executable SQL in `target/compiled/<project_name>/models/` for inspection and debugging.

## Project Structure

```
jdbt/
├── app/
│   └── src/
│       ├── main/kotlin/io/jdbt/
│       │   ├── cli/           # Command-line interface
│       │   ├── config/        # Configuration parsers
│       │   ├── execution/     # Model execution engine
│       │   ├── model/         # Model definitions
│       │   ├── parser/        # YAML and SQL parsers
│       │   └── templating/    # Jinja template engine
│       └── test/              # Unit tests
├── sample_project/            # Example DBT project
└── README.md
```

## Model Configuration

JDBT supports the following model configurations:

### Materialization
```sql
{{ config(materialized='table') }}  -- Creates a table
{{ config(materialized='view') }}   -- Creates a view
{{ config(materialized='ephemeral') }} -- Injected as CTE
```

### Aliasing
```sql
{{ config(alias='my_custom_table_name') }}
```

### Custom Schema
```sql
{{ config(schema='analytics') }}
-- Creates table in: default_schema_analytics
```

### Disable Models
```sql
{{ config(enabled=false) }}
```

## Template Functions

### ref()
Reference another model:
```sql
select * from {{ ref('upstream_model') }}
```

### source()
Reference a source table:
```sql
select * from {{ source('raw_data', 'customers') }}
```

### config()
Configure model properties:
```sql
{{ config(materialized='table', schema='staging') }}
```

## Macros

JDBT supports DBT-style macros for reusable SQL snippets. Macros are defined using Jinja2 syntax and stored in the `macros/` directory.

### Creating Macros

Create a `.sql` file in your `macros/` directory:

```sql
-- macros/cents_to_dollars.sql
{% macro cents_to_dollars(column_name, precision) %}
    {%- if precision is none -%}
        ({{ column_name }} / 100)::numeric(16, 2)
    {%- else -%}
        ({{ column_name }} / 100)::numeric(16, {{ precision }})
    {%- endif -%}
{% endmacro %}
```

### Using Macros

Call macros in your models:

```sql
{{ config(materialized='table') }}

SELECT 
    id,
    {{ cents_to_dollars('100', none) }} as price_dollars,
    {{ cents_to_dollars('100', 3) }} as price_dollars_precise
FROM my_table
```

### Built-in Example Macros

The sample project includes several example macros:

**cents_to_dollars** - Convert cents to dollars:
```sql
{{ cents_to_dollars('price_cents', 2) }}
```

**safe_divide** - Division with zero handling:
```sql
{{ safe_divide('revenue', 'quantity', 0) }}
```

**surrogate_key** - Generate MD5 hash keys:
```sql
{{ surrogate_key('id,name,email') }}
```

**date_spine** - Generate date ranges:
```sql
{{ date_spine("'2024-01-01'", "'2024-12-31'") }}
```

### Migrating from DBT

If you're migrating existing DBT macros, see [MACRO_MIGRATION.md](MACRO_MIGRATION.md) for a complete guide on converting macros with default arguments.

### Macro Best Practices

- **Test thoroughly**: Verify macro output with different inputs

### Adapter Dispatch

JDBT supports adapter-specific macro dispatch, allowing you to define database-specific implementations of your macros.

**Naming Convention:**
- Default implementation: `default__macro_name`
- Adapter-specific: `postgres__macro_name`, `oracle__macro_name`, etc.

**Usage:**
Call the macro by its base name (e.g., `macro_name`). JDBT will automatically dispatch to the correct implementation based on the active profiled adapter.

```jinja
{% macro create_table_as(relation, sql) %}
  {%- if adapter_name == 'postgres' -%}
    {{ postgres__create_table_as(relation, sql) }}
  {%- else -%}
    {{ default__create_table_as(relation, sql) }}
  {%- endif -%}
{% endmacro %}
```

## Migrate Command

JDBT provides a `migrate` command to help port existing DBT macros to JDBT format. This is particularly useful for handling DBT's `{% macro name(arg=value) %}` syntax which differs slightly in JDBT's Jinjava implementation.

### Usage

```bash
# Migrate all macros in the project
./gradlew run --args="migrate --project-dir /path/to/project"
```

The command scans `macros/` for files using DBT default argument syntax and converts them to a pattern supported by Jinjava, preserving the original logic. Original files are backed up with a `.original` extension.

## Model Selection Syntax

JDBT supports powerful model selection using `--select` and `--exclude` flags, compatible with DBT's selection syntax.

### Basic Selection

**Select a specific model**:
```bash
jdbt run --select model_name
```

**Select multiple models** (union):
```bash
jdbt run --select model_a --select model_b
# or
jdbt run --select "model_a model_b"
```

### Wildcard Patterns

**Select all models matching a pattern**:
```bash
jdbt run --select "model_*"        # All models starting with "model_"
jdbt run --select "*_staging"      # All models ending with "_staging"
jdbt run --select "fact_*"         # All fact tables
```

### Graph Operators

**Upstream dependencies** (`+`):
```bash
jdbt run --select +model_b
# Runs model_b and all its upstream dependencies
```

**Downstream dependencies** (`+`):
```bash
jdbt run --select model_a+
# Runs model_a and all models that depend on it
```

**Both directions** (`+model+`):
```bash
jdbt run --select +model_b+
# Runs model_b, all upstream dependencies, and all downstream dependencies
```

**At operator** (`@`):
```bash
jdbt run --select @model_b
# Runs model_b, all its descendants, and all ancestors of those descendants
# Useful in CI/CD to ensure all necessary upstream models are included
```

### Selector Methods

**Tag-based selection**:
```sql
-- In your model:
{{ config(tags=['nightly', 'reporting']) }}
```
```bash
jdbt run --select tag:nightly
```

**Path-based selection**:
```bash
jdbt run --select path:models/staging
jdbt run --select path:models/marts/finance
```

**Config-based selection**:
```bash
jdbt run --select config.materialized:table
jdbt run --select config.schema:analytics
```

### Exclusion

**Exclude specific models**:
```bash
jdbt run --select "model_*" --exclude model_a
# Runs all models starting with "model_" except model_a
```

**Exclude with graph operators**:
```bash
jdbt run --select model_a+ --exclude model_c+
# Runs model_a and descendants, but excludes model_c and its descendants
```

### Advanced Patterns

**Intersection** (comma-separated):
```bash
jdbt run --select "tag:nightly,path:models/staging"
# Only models that are BOTH tagged 'nightly' AND in 'models/staging'
```

**Complex combinations**:
```bash
# Run all staging models except disabled ones
jdbt run --select "path:models/staging" --exclude "config.enabled:false"

# Run all tables in the marts layer
jdbt run --select "path:models/marts,config.materialized:table"

# Run a model and its upstream, but exclude a specific branch
jdbt run --select +final_model --exclude +expensive_model
```

### Common Use Cases

**Development - run a single model**:
```bash
jdbt run --select my_model
```

**Development - run a model and test changes**:
```bash
jdbt run --select +my_model  # Include dependencies
```

**CI/CD - run changed models and downstream**:
```bash
jdbt run --select model_a+  # Run model_a and everything that depends on it
```

**Production - run tagged models**:
```bash
jdbt run --select tag:nightly
jdbt run --select tag:hourly
```

**Debugging - exclude problematic models**:
```bash
jdbt run --exclude broken_model
```


## Compile Command

The `compile` command generates executable SQL from your models without running them against the database. This is useful for:
- **Debugging**: Inspect the final SQL before execution
- **Validation**: Verify Jinja templating and macro resolution
- **Manual Execution**: Copy compiled SQL to run in your database client
- **CI/CD**: Validate model compilation in automated pipelines

### Basic Usage

```bash
# Compile all models
./gradlew run --args="compile --project-dir /path/to/project"

# Compile specific models
./gradlew run --args="compile --project-dir /path/to/project --select my_model"

# Compile with exclusions
./gradlew run --args="compile --project-dir /path/to/project --select 'model_*' --exclude model_a"
```

### Output Location

Compiled SQL is written to `target/compiled/<project_name>/models/`:

```
my_project/
├── models/
│   ├── model_a.sql          # Source model
│   └── model_b.sql          # Source model
└── target/
    └── compiled/
        └── my_project/
            └── models/
                ├── model_a.sql  # Compiled SQL with CREATE statement
                └── model_b.sql  # Compiled SQL with CREATE statement
```

### What Gets Compiled

- **Jinja Templates**: All `{{ }}` expressions are rendered
- **Macros**: Macro calls are expanded with their definitions
- **ref() Functions**: Replaced with actual table/view names
- **config() Functions**: Applied to generate appropriate CREATE statements
- **Ephemeral Models**: Included as CTEs in dependent models
- **Materialization**: Wrapped with CREATE TABLE/VIEW statements

### Model Selection

The compile command supports the same `--select` and `--exclude` syntax as the run command:

```bash
# Compile models with dependencies
./gradlew run --args="compile --project-dir /path/to/project --select +my_model"

# Compile by tag
./gradlew run --args="compile --project-dir /path/to/project --select tag:nightly"

# Compile by path
./gradlew run --args="compile --project-dir /path/to/project --select path:models/staging"
```

## Ephemeral Models


Ephemeral models are rendered as CTEs, supporting complex dependency chains:

```sql
-- models/ephemeral_a.sql
{{ config(materialized='ephemeral') }}
select 1 as id

-- models/ephemeral_b.sql
{{ config(materialized='ephemeral') }}
select * from {{ ref('ephemeral_a') }}

-- models/final_model.sql
{{ config(materialized='view') }}
select * from {{ ref('ephemeral_b') }}
```

Generates:
```sql
CREATE OR REPLACE VIEW final_model AS 
WITH ephemeral_a AS (
  select 1 as id
),
ephemeral_b AS (
  select * from ephemeral_a
)
select * from ephemeral_b
```

## Development

### Running Tests
```bash
./gradlew test
```

### Building the Project
```bash
./gradlew build
```

### Running the Sample Project
```bash
./run.bat  # Windows
./gradlew run --args="run --project-dir sample_project"  # Cross-platform
```

## Distribution

### Building Packages

JDBT can be packaged for distribution in multiple formats:

```bash
# Build fat JAR (single executable JAR with all dependencies)
./gradlew shadowJar

# Build distribution packages (ZIP and TAR with launch scripts)
./gradlew distZip distTar

# Build everything
./gradlew package
```

### Package Outputs

- **Fat JAR**: `app/build/libs/jdbt-1.0.0.jar`
- **Distribution ZIP**: `app/build/distributions/app.zip`
- **Distribution TAR**: `app/build/distributions/app.tar`

### Using the Packaged Application

**Fat JAR**:
```bash
java -jar jdbt-1.0.0.jar run --project-dir /path/to/project
```

**Distribution Package** (after extracting):
```bash
# Unix/Linux/Mac
./bin/jdbt run --project-dir /path/to/project

# Windows
bin\jdbt.bat run --project-dir C:\path\to\project
```

**Custom JVM Options**:
```bash
# Set memory limit
export JDBT_OPTS="-Xmx1g"
./bin/jdbt run --project-dir /path/to/project
```

## Architecture

JDBT is built with a modular architecture:

- **Parser Layer**: Parses `dbt_project.yml`, `profiles.yml`, and SQL models
- **Template Engine**: Jinja2-compatible templating using JinJava
- **DAG Builder**: Topological sorting of models based on dependencies
- **Execution Engine**: Materializes models with proper schema management
- **Database Adapters**: Pluggable adapters for different database types

## Roadmap

- [x] Model selection syntax (`--select`, `--exclude`)
- [x] Macro support (including System Macros and Dispatch)
- [x] Migration tooling (`migrate` command)
- [ ] Incremental materialization
- [ ] Snapshot support
- [ ] Test execution
- [ ] Documentation generation
- [ ] Additional database adapters (Snowflake, BigQuery, Redshift)
- [ ] Parallel execution

## Contributing

Contributions are welcome! Please feel free to submit issues or pull requests.

## License

[Your License Here]

## Acknowledgments

Inspired by [dbt-core](https://github.com/dbt-labs/dbt-core) by dbt Labs.
