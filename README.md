# JDBT - JVM-Based Data Build Tool

A modern, JVM-based implementation of DBT (Data Build Tool) written in Kotlin. JDBT provides a compatible alternative to DBT that runs on the JVM, enabling seamless integration with existing DBT projects while leveraging the power and ecosystem of the Java platform.

## Table of Contents

- [Introduction](#introduction)
- [Features](#features)
- [Compatibility with DBT](#compatibility-with-dbt)
- [Quick Start](#quick-start)
- [Usage](#usage)
- [Migrating from DBT](#migrating-from-dbt)
- [Development](#development)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)
- [Acknowledgments](#acknowledgments)

## Introduction

JDBT is a JVM-native implementation of DBT that allows you to:
- Run existing DBT projects without Python dependencies
- Leverage the JVM ecosystem for data transformation workflows
- Integrate data pipelines with Java/Kotlin applications
- Use familiar DBT syntax and project structure

Built with Kotlin and designed for performance, JDBT supports the core DBT features you rely on while providing a path to JVM-based data engineering.

## Features

### Core DBT Compatibility

- ✅ **Model Execution** - Run SQL models with dependency resolution and topological sorting
- ✅ **Jinja Templating** - Full support for `{{ ref() }}`, `{{ source() }}`, and `{{ config() }}`
- ✅ **Materialization Strategies**
  - `table` - Full refresh with DROP/CREATE
  - `view` - CREATE OR REPLACE VIEW
  - `ephemeral` - Injected as CTEs (Common Table Expressions)
- ✅ **Model Configuration** - `enabled`, `alias`, `schema`, `tags`, `materialized`
- ✅ **Model Selection** - Powerful `--select` and `--exclude` syntax with wildcards and graph operators
- ✅ **Macros** - Reusable SQL snippets with Jinja2 syntax
- ✅ **Adapter Dispatch** - Database-specific macro implementations

### Advanced Features

- **Automatic Schema Creation** - Schemas created automatically if they don't exist
- **Schema Concatenation** - Custom schemas concatenated with default schema (e.g., `public_custom_schema`)
- **Ephemeral Models as CTEs** - Recursive dependency resolution with proper topological ordering
- **DBT-Style Logging** - Execution time tracking and row count reporting
- **Macro Migration** - Automated conversion of DBT macros to JDBT format
- **Macro Discovery** - List all available macros with source paths and categories
- **Macro Usage Tracking** - See which macros were used during model execution

### Database Support

- PostgreSQL
- Oracle  
- DuckDB (with file search path support)

## Compatibility with DBT

### What Works

JDBT is compatible with most DBT projects out of the box:

| Feature | Status | Notes |
|---------|--------|-------|
| SQL Models | ✅ Full | All materialization types supported |
| Jinja Templates | ✅ Full | Using Jinjava library |
| `ref()` and `source()` | ✅ Full | Dependency resolution works |
| Model Selection | ✅ Full | `--select`, `--exclude`, graph operators |
| Macros | ✅ Partial | Utility macros work, see migration guide |
| Tests | ⏳ Planned | Not yet implemented |
| Snapshots | ⏳ Planned | Not yet implemented |
| Incremental Models | ⏳ Planned | Not yet implemented |

### Differences from DBT

- **Macro Syntax**: Default arguments use `{% set %}` instead of `arg=value` (auto-migrated)
- **Adapter Methods**: Limited adapter API (core features available)
- **Python Models**: Not supported (SQL only)
- **Hooks**: Pre/post hooks not yet implemented

## Quick Start

### Prerequisites

- JDK 21 or higher
- Gradle 8.x (included via wrapper)

### Installation

```bash
git clone <repository-url>
cd jdbt
```

### Your First JDBT Project

1. **Create `profiles.yml`**:
```yaml
default:
  target: dev
  outputs:
    dev:
      type: postgres
      host: localhost
      user: your_user
      pass: your_password
      port: 5432
      dbname: your_database
      schema: public
```

2. **Create `dbt_project.yml`**:
```yaml
name: 'my_project'
version: '1.0.0'
config-version: 2
profile: 'default'
model-paths: ['models']
```

3. **Create your first model** (`models/my_model.sql`):
```sql
{{ config(materialized='table') }}

select 1 as id, 'Hello JDBT' as message
```

4. **Run it**:
```bash
./gradlew run --args="run --project-dir ."
```

## Usage

### Run Command

Execute models in your project:

```bash
# Run all models
./gradlew run --args="run --project-dir /path/to/project"

# Run with DDL logging
./gradlew run --args="run --project-dir /path/to/project --log-sql"

# Run specific models
./gradlew run --args="run --project-dir /path/to/project --select my_model"

# Run with exclusions
./gradlew run --args="run --project-dir /path/to/project --select 'model_*' --exclude model_a"
```

**Options**:
- `--project-dir` - Path to your DBT project (required)
- `--select` - Select specific models (supports wildcards, graph operators)
- `--exclude` - Exclude specific models
- `--log-sql` - Log generated DDL statements
- `--visualize-dag` - Generate DAG visualization
- `--list-macros` - List all macros used during execution

### Compile Command

Generate SQL without executing:

```bash
# Compile all models
./gradlew run --args="compile --project-dir /path/to/project"

# Compile specific models
./gradlew run --args="compile --project-dir /path/to/project --select my_model"
```

Output is written to `target/compiled/<project_name>/models/`

**Use Cases**:
- Debugging - Inspect final SQL before execution
- Validation - Verify Jinja templating and macro resolution
- Manual Execution - Copy compiled SQL to run in your database client
- CI/CD - Validate model compilation in automated pipelines

### Test Command

Run tests on your models:

```bash
# Run all tests
./gradlew run --args="test --project-dir /path/to/project"

# Run specific tests
./gradlew run --args="test --project-dir /path/to/project --select test_name"
```

### List Macros Command

List all available macros with their sources and categories:

```bash
# List all macros
./gradlew run --args="list-macros --project-dir /path/to/project"

# Filter by category
./gradlew run --args="list-macros --project-dir /path/to/project --category system"
./gradlew run --args="list-macros --project-dir /path/to/project --category adapter"

# Output as JSON
./gradlew run --args="list-macros --project-dir /path/to/project --format json"

# Output as CSV
./gradlew run --args="list-macros --project-dir /path/to/project --format csv"
```

**Options**:
- `--category` - Filter by category: `system`, `default`, `adapter`, `user`, or `all` (default: `all`)
- `--format` - Output format: `table`, `json`, or `csv` (default: `table`)

**Categories**:
- `system` - Core JDBT macros (create_table_as, create_view_as, etc.)
- `default` - DBT default macros
- `adapter` - Database-specific macros (postgres__, oracle__, etc.)
- `user` - Project-specific macros from your macros/ directory

**Use Cases**:
- **Discovery**: See what macros are available
- **Debugging**: Find macro source files
- **Documentation**: Generate macro inventory
- **Analysis**: Understand macro loading priority

### Migrate Command

Convert DBT macros to JDBT format:

```bash
# Migrate all macros
./gradlew run --args="migrate --project-dir /path/to/project"

# Revert migrations
./gradlew run --args="migrate --project-dir /path/to/project --revert"
```

**What It Does**:
1. Converts default argument syntax (`arg=value` → `{% set %}`)
2. Replaces `adapter.dispatch()` with direct macro calls
3. Removes unsupported features (`run_hooks`, `statement` blocks)
4. Skips materialization and test files automatically
5. Creates `.original` backups for safety

### Model Selection Syntax

JDBT supports DBT's powerful selection syntax:

```bash
# Wildcards
--select "model_*"              # All models starting with "model_"
--select "*_staging"            # All models ending with "_staging"

# Graph operators
--select "+model_b"             # model_b and all upstream dependencies
--select "model_a+"             # model_a and all downstream dependencies
--select "+model_b+"            # model_b, upstream, and downstream
--select "@model_b"             # model_b and all ancestors of descendants

# Selector methods
--select "tag:nightly"          # Models tagged 'nightly'
--select "path:models/staging"  # Models in staging directory
--select "config.materialized:table"  # All table materializations

# Intersection (comma = AND)
--select "tag:nightly,path:models/staging"  # Tagged AND in path

# Exclusion
--select "model_*" --exclude "model_a"
```

## Migrating from DBT

### Step 1: Verify Compatibility

Check your DBT project for features that need migration:

```bash
# Check for macros with default arguments
grep -r "macro.*=" macros/

# Check for Python models
find models/ -name "*.py"
```

### Step 2: Run Migration

```bash
./gradlew run --args="migrate --project-dir /path/to/your/dbt/project"
```

This will:
- ✅ Convert macro default arguments
- ✅ Replace `adapter.dispatch()` calls
- ✅ Remove unsupported DBT features
- ✅ Create `.original` backups

### Step 3: Test Your Project

```bash
# Compile to check for errors
./gradlew run --args="compile --project-dir /path/to/your/dbt/project"

# Run a single model
./gradlew run --args="run --project-dir /path/to/your/dbt/project --select my_model"

# Run all models
./gradlew run --args="run --project-dir /path/to/your/dbt/project"
```

### Step 4: Review Skipped Files

The migrate command skips files that aren't compatible:
- Materialization definitions (`materializations/`)
- Test macros (`generic_test_sql/`, `unit_test_sql/`)

These features aren't needed for model execution in JDBT.

### Revert if Needed

```bash
./gradlew run --args="migrate --project-dir /path/to/your/dbt/project --revert"
```

For detailed migration patterns, see [MACRO_MIGRATION.md](MACRO_MIGRATION.md).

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

### Distribution

Build distributable packages:

```bash
# Fat JAR (single executable with all dependencies)
./gradlew shadowJar

# Distribution packages (ZIP/TAR with launch scripts)
./gradlew distZip distTar

# Build everything
./gradlew package
```

**Outputs**:
- Fat JAR: `app/build/libs/jdbt-1.0.0.jar`
- Distribution ZIP: `app/build/distributions/app.zip`
- Distribution TAR: `app/build/distributions/app.tar`

**Using Packaged Application**:

```bash
# Fat JAR
java -jar jdbt-1.0.0.jar run --project-dir /path/to/project

# Distribution (after extracting)
./bin/jdbt run --project-dir /path/to/project  # Unix/Linux/Mac
bin\jdbt.bat run --project-dir C:\path\to\project  # Windows

# Custom JVM options
export JDBT_OPTS="-Xmx1g"
./bin/jdbt run --project-dir /path/to/project
```

### Architecture

JDBT is built with a modular architecture:

- **Parser Layer** - Parses `dbt_project.yml`, `profiles.yml`, and SQL models
- **Template Engine** - Jinja2-compatible templating using Jinjava
- **DAG Builder** - Topological sorting of models based on dependencies
- **Execution Engine** - Materializes models with proper schema management
- **Database Adapters** - Pluggable adapters for different database types

## Roadmap

- [x] Model selection syntax (`--select`, `--exclude`)
- [x] Macro support (including system macros and dispatch)
- [x] Migration tooling (`migrate` command)
- [x] Compile command
- [ ] Incremental materialization
- [ ] Snapshot support
- [ ] Test execution
- [ ] Documentation generation
- [ ] Additional database adapters (Snowflake, BigQuery, Redshift)
- [ ] Parallel execution
- [ ] Pre/post hooks

## Contributing

Contributions are welcome! Please feel free to submit issues or pull requests.

### Guidelines

- Follow Kotlin coding conventions
- Add tests for new features
- Update documentation as needed
- Keep commits focused and atomic

## License

[Your License Here]

## Acknowledgments

Inspired by [dbt-core](https://github.com/dbt-labs/dbt-core) by dbt Labs.

Built with:
- [Kotlin](https://kotlinlang.org/)
- [Jinjava](https://github.com/HubSpot/jinjava) - Jinja2 templating for Java
- [Clikt](https://github.com/ajalt/clikt) - Kotlin command-line interface
- [SnakeYAML](https://bitbucket.org/snakeyaml/snakeyaml) - YAML parser
