# JDBT 2.0 Architecture

## Overview

JDBT 2.0 separates SQL templating from database materialization DDL. Instead of running Python/Jinja materialization scripts through Jinjava, all DDL generation lives in strongly typed Kotlin [`SqlDialect`](../app/src/main/kotlin/io/jdbt/dialect/SqlDialect.kt) implementations, while [`TemplateEngine`](../app/src/main/kotlin/io/jdbt/templating/TemplateEngine.kt) focuses strictly on SQL expressions (`ref`, `source`, `config`, `var`, `is_incremental`, and user macros).

```mermaid
flowchart LR
    CLI["CLI (Clikt 5)\nRun / Compile / Test / Dag / Validate"] --> Facade["JdbtEngine\n(Embeddable JVM Facade)"]
    App["Host JVM App\n(Spring / Ktor / Batch)"] --> Facade

    Facade --> Loader["ModelExecutor\n(Project, Profile, Schema, Macro, Model Parsers)"]
    Loader --> Template["TemplateEngine\n(Jinjava 2.8)"]
    Loader --> Selector["ModelSelector\n(+, @, globs, tag, path, config, source)"]

    Facade --> Validator["ProjectValidator"]
    Facade --> Compiler["Compiler"]
    Facade --> Runner["Runner"]
    Facade --> TestRunner["TestRunner"]

    Compiler --> Assembler["SqlAssembler\n(Relation + Ephemeral CTEs)"]
    Runner --> Assembler
    Runner --> Adapter["DatabaseAdapter\n(JdbcDatabaseAdapter)"]
    TestRunner --> Adapter
    Adapter --> Dialects["SqlDialect\nDuckDB / PostgreSQL / Oracle"]
```

## Package Layout

| Package | Responsibility |
|---|---|
| `io.jdbt` | `JdbtEngine` embeddable public API and `Main.kt` CLI bootstrap |
| `io.jdbt.cli` | Clikt 5 subcommands (`run`, `compile`, `test`, `dag`, `validate`, `list-macros`) |
| `io.jdbt.config` | Jackson data classes for `dbt_project.yml`, `profiles.yml`, and `schema.yml` / `sources.yml` |
| `io.jdbt.model` | Domain models (`DbtModel`, `Relation`, `Macro`) and structured result types (`RunSummary`, `TestSummary`, `CompileResult`, `ValidationResult`) |
| `io.jdbt.dialect` | `SqlDialect` contract + `DuckDbDialect`, `PostgresDialect`, `OracleDialect`, and `SqlDialectRegistry` |
| `io.jdbt.templating` | Reusable Jinjava `TemplateEngine` with `ref()`, `source()`, `config()`, `var()`, `env_var()`, and `is_incremental()` |
| `io.jdbt.parser` | Recursive loaders for projects (hierarchical `models:` config), profiles (with env var expansion), schemas/sources, macros, and SQL models |
| `io.jdbt.execution` | `DagBuilder`, `DagVisualizer`, `ModelSelector`, `SqlAssembler`, `Compiler`, `Runner`, `TestRunner`, `ProjectValidator`, `DatabaseAdapter`, and `JdbcDatabaseAdapter` |

## Execution Lifecycle (`Runner`)

1. Filter disabled models (`enabled = false`) and sort selected models topologically via `DagBuilder`.
2. For each non-ephemeral model:
   - Skip automatically if any upstream dependency failed in the current run.
   - Ensure the target schema exists (once per schema, via `dialect.createSchemaSql`).
   - Query `adapter.getRelationType(relation)` via JDBC metadata to determine whether the target currently exists as a `TABLE`, `VIEW`, or neither.
   - Determine `isIncremental = (materialized == "incremental" && !fullRefresh && existingType == "TABLE")`.
   - Render the model SQL via `SqlAssembler`, automatically inlining any recursive upstream `ephemeral` models as leading CTEs.
   - Drop conflicting relation types (e.g., switching a model from `view` to `table` or vice versa).
   - Execute `pre_hook`s, dialect DDL statements, and `post_hook`s inside a single transaction when `dialect.supportsTransactionalDdl` is true (rolling back on any failure).
   - Count resulting rows for tables/incremental models and optionally attach a relation comment.

## Adding a New SQL Dialect

1. Implement `SqlDialect` in `io.jdbt.dialect` (quoting, schema creation, table/view/incremental DDL, metadata casing).
2. Register the database type string in `SqlDialectRegistry.resolve(...)`.
3. Add the JDBC URL pattern in `JdbcDatabaseAdapter.buildJdbcUrl(...)` (or use `jdbc_url` in `profiles.yml`) and add the JDBC driver to `gradle/libs.versions.toml` and `app/build.gradle.kts`.
4. Add unit tests in `SqlDialectTest.kt`.
