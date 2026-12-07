# JDBT 2.0 — Embeddable JVM SQL-DAG Runner

A lean, zero-Python, Kotlin/JVM SQL transformation engine inspired by dbt's project conventions (`dbt_project.yml`, `profiles.yml`, `models/**/*.sql`, `macros/**/*.sql`, `tests/**/*.sql`, `sources.yml`).

Run SQL model DAGs from the **CLI** or **embed directly inside Java/Kotlin applications** (Spring Boot, Ktor, batch jobs) using an existing JDBC `DataSource` or `Connection`.

> **Design Philosophy (2026 Rewrite):** Rather than trying to emulate dbt-core's Python-Jinja materialization runtime inside Jinjava (a losing battle now that official `dbt-oss` v2.0 ships as a native Rust binary), JDBT 2.0 implements `table`, `view`, `ephemeral`, and `incremental` materializations **natively in Kotlin per SQL dialect** (`DuckDB`, `PostgreSQL`, `Oracle`). Jinjava is used strictly for what it is great at: `ref()`, `source()`, `config()`, `var()`, `is_incremental()`, and user SQL macros.

---

## Key Features

- **Embeddable JVM Library (`JdbtEngine`)** — Run, compile, test, validate, and inspect DAGs programmatically from Kotlin or Java with a `DataSource`, `Connection`, or `profiles.yml`.
- **Native SQL Dialects** — Clean, deterministic Kotlin DDL for **DuckDB**, **PostgreSQL**, and **Oracle** (no vendored dbt macros, no macro migration step).
- **Materializations**
  - `view` — `CREATE OR REPLACE VIEW` (or `DROP VIEW` + `CREATE VIEW` on PostgreSQL)
  - `table` — `CREATE OR REPLACE TABLE` (DuckDB), atomic temp-table rename (PostgreSQL), drop/create (Oracle)
  - `ephemeral` — Recursive topological CTE inlining (merges cleanly into models that already have a `WITH` clause)
  - `incremental` — Supports `append`, `delete+insert`, and `merge` strategies with `unique_key`, `is_incremental()`, `{{ this }}`, and `--full-refresh`
- **Model Configuration & Hierarchy** — Recursive `models/**/*.sql` discovery with dbt-style hierarchical `dbt_project.yml` `models:` config overridden by inline `{{ config(...) }}` (including `pre_hook` and `post_hook`).
- **Jinja2 Templating (Jinjava 2.8)** — `ref()`, `source()`, `config()`, `var()`, `env_var()`, `is_incremental()`, `{{ this }}`, `{{ target }}`, and user macros with **native default arguments**.
- **Data Quality Tests** — Singular SQL tests (`tests/**/*.sql`) plus YAML generic column tests (`not_null`, `unique`, `accepted_values`, `relationships`).
- **Model Selection** — Exact names, globs (`stg_*`), graph operators (`+model`, `model+`, `+model+`, `@model`), `tag:`, `path:`, `config.<k>:<v>`, `source:`, comma intersection, and `--exclude`.
- **Static Validation & DAG Export** — `jdbt validate` catches missing refs, cycles, bad incremental configs, and template syntax errors offline; `jdbt dag` outputs ASCII trees, **Mermaid** diagrams, or **Graphviz DOT**.

---

## Quick Start (Zero External Setup)

The included [`sample_project`](sample_project/) defaults to an embedded **DuckDB** database (`target/sample.duckdb`), so you can run it immediately with only JDK 21 installed:

```bash
# 1. Validate the sample project statically
./gradlew :app:run --args="validate --project-dir sample_project"

# 2. Inspect the dependency graph (tree, mermaid, or dot)
./gradlew :app:run --args="dag --project-dir sample_project --format tree"

# 3. Run all models (creates DuckDB tables, views, ephemeral CTEs, and incremental ledger)
./gradlew :app:run --args="run --project-dir sample_project --visualize-dag"

# 4. Re-run to see the incremental delete+insert strategy in action
./gradlew :app:run --args="run --project-dir sample_project --select factuur_ledger"

# 5. Run all singular + YAML schema tests (not_null, unique, accepted_values, relationships)
./gradlew :app:run --args="test --project-dir sample_project"
```

On Windows, you can also use the included shortcuts:

```bat
run.bat
test.bat
```

---

## CLI Reference

| Command | Description |
|---|---|
| `jdbt run` | Execute models in DAG order (`--project-dir`, `--profiles-dir`, `--target/-t`, `--select/-s`, `--exclude`, `--full-refresh`, `--fail-fast`, `--vars`, `--log-sql`, `--visualize-dag`) |
| `jdbt compile` | Compile models to `target/compiled/<project>/models/*.sql` without touching the database |
| `jdbt test` | Run singular SQL tests (`tests/**/*.sql`) and YAML generic tests (`not_null`, `unique`, `accepted_values`, `relationships`) |
| `jdbt dag` | Render the model DAG (`--format tree\|mermaid\|dot`, supports `--select` and `--exclude`) |
| `jdbt validate` | Static validation of config, refs, sources, cycles, incremental rules, and Jinja syntax |
| `jdbt list-macros` | List user-defined macros (`--format table\|json\|csv`) |

### Selection Examples

```bash
jdbt run --project-dir sample_project --select "+factuur_totaal_per_personeel"
jdbt run --project-dir sample_project --select "tag:mart" --exclude "factuur_ledger"
jdbt run --project-dir sample_project --select "path:models/staging,config.materialized:table"
jdbt run --project-dir sample_project --vars '{"vat_rate": 0.09, "min_bedrag": 50}'
jdbt run --project-dir sample_project --target postgres_dev --full-refresh
```

---

## Embedding JDBT in a Kotlin / Java Application

Use [`JdbtEngine`](app/src/main/kotlin/io/jdbt/JdbtEngine.kt) to run SQL pipelines directly inside your JVM service without spawning subprocesses:

### Using an existing `DataSource` (e.g., Spring Boot / HikariCP)

```kotlin
import io.jdbt.JdbtEngine
import io.jdbt.dialect.PostgresDialect
import java.nio.file.Path

JdbtEngine.withDataSource(
    projectDir = Path.of("analytics"),
    dataSource = dataSource,
    dialect = PostgresDialect(),
    defaultSchema = "analytics"
).use { engine ->
    val validation = engine.validate()
    require(validation.isValid) { "Invalid project: ${validation.errors}" }

    val runSummary = engine.run(
        select = listOf("tag:mart"),
        variables = mapOf("vat_rate" to 0.21)
    )
    check(runSummary.isSuccess) { "Failed models: ${runSummary.failed}" }

    val testSummary = engine.test()
    check(testSummary.isSuccess) { "Failed tests: ${testSummary.failed}" }
}
```

### Using `profiles.yml` or an externally managed `Connection`

```kotlin
// From dbt_project.yml + profiles.yml
JdbtEngine.fromProject(Path.of("sample_project"), target = "duckdb_dev").use { engine ->
    val summary = engine.run()
    println("Succeeded: ${summary.succeeded}, duration: ${summary.totalDurationMs} ms")
}

// Bound to a caller-managed java.sql.Connection (caller remains responsible for closing)
JdbtEngine.withConnection(
    projectDir = Path.of("sample_project"),
    connection = jdbcConnection,
    dialect = DuckDbDialect(),
    defaultSchema = "analytics"
).use { engine ->
    engine.run(fullRefresh = true)
}
```

---

## Dialect Support Matrix

| Capability | DuckDB (`duckdb`) | PostgreSQL (`postgres`) | Oracle (`oracle`) |
|---|---|---|---|
| Schema auto-creation | `CREATE SCHEMA IF NOT EXISTS` | `CREATE SCHEMA IF NOT EXISTS` | Skipped (Oracle schemas = users) |
| `table` | `CREATE OR REPLACE TABLE` | Temp table + atomic `ALTER TABLE RENAME` | `DROP TABLE IF EXISTS` + `CREATE TABLE AS` |
| `view` | `CREATE OR REPLACE VIEW` | `DROP VIEW IF EXISTS` + `CREATE VIEW` | `CREATE OR REPLACE VIEW` |
| `ephemeral` | CTE injection | CTE injection | CTE injection |
| `incremental`: `append` | `INSERT INTO` | `INSERT INTO` | `INSERT INTO` |
| `incremental`: `delete+insert` | Temp table + `DELETE` + `INSERT` | Temp table + `DELETE USING` + `INSERT` | Staging table + `DELETE` + `INSERT` |
| `incremental`: `merge` | Temp table + `MERGE INTO` | Temp table + `MERGE INTO` (PG 15+) | Inline `MERGE INTO` |
| Transactional DDL | Yes | Yes | No (Oracle DDL auto-commits) |
| Relation comments | `COMMENT ON` | `COMMENT ON` | `COMMENT ON TABLE` |

---

## Project Configuration

### `profiles.yml`
Searched in order: `--profiles-dir`, `<projectDir>/profiles.yml`, `~/.dbt/profiles.yml`.
Supports `${ENV_VAR}`, `${ENV_VAR:-default}`, and `{{ env_var('ENV_VAR', 'default') }}` expansion, as well as optional `jdbc_url` overrides.

### `models/**/schema.yml` & `sources.yml`
Supports dbt-style `sources:` (with `database`, `schema`, and table `identifier`) and `models:` column tests (`not_null`, `unique`, `accepted_values`, `relationships`).

### User Macros (`macros/**/*.sql`)
Standard Jinja2 macro signatures with default arguments work natively — no migration step needed:

```sql
{% macro eur_with_vat(column_name, vat_rate=0.21, precision=2) %}
    ROUND(CAST({{ column_name }} AS DOUBLE) * (1.0 + {{ vat_rate }}), {{ precision }})
{% endmacro %}
```

---

## Building, Testing & Packaging

**Prerequisites:** JDK 21+ (Gradle 9.9.3 is included via wrapper).

```bash
# Run unit tests + DuckDB end-to-end integration tests
./gradlew test

# Build fat JAR (app/build/libs/jdbt-2.0.0.jar)
./gradlew :app:shadowJar

# Build all distribution archives (fat JAR, ZIP, TAR with bin/jdbt launch scripts)
./gradlew :app:packageAll

# Run the packaged fat JAR directly
java -jar app/build/libs/jdbt-2.0.0.jar run --project-dir sample_project
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for module boundaries and instructions on adding new SQL dialects.

---

## Tech Stack (December 2026)

- **Kotlin** `2.5.0` / **Gradle** `9.9.3` / **Shadow** `com.gradleup.shadow:9.6.1`
- **Jinjava** `2.8.5` (Jinja2 templating)
- **Clikt** `5.2.1` (CLI)
- **Jackson** `2.23.0` (YAML / JSON parsing)
- **DuckDB JDBC** `2.0.1.0`, **PostgreSQL JDBC** `42.7.15`, **Oracle `ojdbc11`** `23.26.4.0.0`
- **SLF4J** `2.0.20` / **Logback** `1.6.8`
- **JUnit Jupiter** `6.1.3` / **Mockito** `5.25.0`
