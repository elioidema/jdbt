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
- **Model Configuration**: Support for `enabled`, `alias`, `schema`, and `materialized` configs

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
```

Or on Windows:
```batch
gradlew.bat run --args="run --project-dir C:\path\to\your\project"
```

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

- [ ] Incremental materialization
- [ ] Snapshot support
- [ ] Test execution
- [ ] Documentation generation
- [ ] Additional database adapters (Snowflake, BigQuery, Redshift)
- [ ] Parallel execution
- [ ] Macro support

## Contributing

Contributions are welcome! Please feel free to submit issues or pull requests.

## License

[Your License Here]

## Acknowledgments

Inspired by [dbt-core](https://github.com/dbt-labs/dbt-core) by dbt Labs.
