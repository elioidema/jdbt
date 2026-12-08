<div align="center">

# JDBT

**SQL transformation pipelines on the JVM — no Python required.**

[![Java 21+](https://img.shields.io/badge/Java-21%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Kotlin 2.5](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Databases](https://img.shields.io/badge/Databases-DuckDB%20%7C%20PostgreSQL%20%7C%20Oracle-00758F)](#supported-databases)
[![Version](https://img.shields.io/badge/version-2.0.0-blue)](#packaging--distribution)

Write SQL models with `{{ ref() }}`, `{{ source() }}`, and Jinja macros. Run them in dependency order from the **CLI** or embed them directly inside any **Java or Kotlin application**.

[Quick Start](#quick-start) · [Your First Project](#your-first-project) · [CLI Reference](#cli-reference) · [Embed in Java / Kotlin](#embed-in-java--kotlin) · [Supported Databases](#supported-databases)

</div>

---

## How It Works

```mermaid
flowchart LR
    subgraph Project["Your SQL Project"]
        SQL["models/**/*.sql\nSELECT + ref() / source()"]
        YAML["dbt_project.yml\nprofiles.yml · schema.yml"]
        MAC["macros/**/*.sql\ntests/**/*.sql"]
    end

    subgraph JDBT["JDBT Engine (JVM)"]
        Parse["Parse & Validate"] --> DAG["Build DAG"] --> Compile["Render SQL + CTEs"] --> Run["Execute DDL & Tests"]
    end

    subgraph DB["Target Database (JDBC)"]
        Duck["DuckDB"]
        PG["PostgreSQL"]
        Ora["Oracle"]
    end

    Project --> JDBT --> DB
```

JDBT follows familiar dbt project conventions (`dbt_project.yml`, `profiles.yml`, `models/`, `macros/`, `tests/`) while implementing all table, view, ephemeral, and incremental DDL natively in Kotlin per database dialect.

---

## Quick Start

**Prerequisite:** JDK 21 or newer. Nothing else to install — Gradle and DuckDB are bundled.

The included [`sample_project/`](sample_project/) runs against a local DuckDB file (`sample_project/target/sample.duckdb`), so you can try everything right away:

```bash
# Build the standalone executable JAR
./gradlew :app:shadowJar

# 1. Validate the project (checks config, refs, cycles, and template syntax)
java -jar app/build/libs/jdbt-2.0.0.jar validate --project-dir sample_project

# 2. Run all models and print the dependency graph
java -jar app/build/libs/jdbt-2.0.0.jar run --project-dir sample_project --visualize-dag

# 3. Run data quality tests (YAML column tests + custom SQL tests)
java -jar app/build/libs/jdbt-2.0.0.jar test --project-dir sample_project
```

> [!TIP]
> On Windows, you can use `.\gradlew.bat :app:shadowJar` or run the sample directly via `run.bat` and `test.bat`.

<details>
<summary><strong>See sample output</strong></summary>

```text
DAG Visualization (Model -> Dependencies):
|-- factuur_ledger [incremental]
|   |-- eph_actieve_facturen [ephemeral]
|   |   `-- factuur [table]
|   `-- personeel [table]
`-- factuur_totaal_per_personeel [table]
    |-- eph_actieve_facturen [ephemeral]
    |   `-- factuur [table]
    `-- personeel [table]

Run finished for 'sample_project' [target=duckdb_dev, dialect=duckdb] in 677 ms
  [SUCCESS] factuur -> analytics.factuur (table) (4 rows) [601 ms] - Created table
  [SKIPPED] eph_actieve_facturen -> analytics.eph_actieve_facturen (ephemeral) [0 ms] - Ephemeral model (inlined as CTE)
  [SUCCESS] personeel -> analytics.personeel (table) (6 rows) [20 ms] - Created table
  [SUCCESS] factuur_ledger -> analytics.factuur_ledger (incremental) (3 rows) [26 ms] - Created incremental
  [SUCCESS] factuur_totaal_per_personeel -> analytics.factuur_totaal_per_personeel (table) (3 rows) [24 ms] - Created table
Summary: PASS=4 SKIP=1 ERROR=0
```

Running `jdbt test` checks every schema rule and custom SQL assertion:

```text
  [PASS] [GENERIC] not_null_personeel_personeelsnummer
  [PASS] [GENERIC] unique_personeel_personeelsnummer
  [PASS] [GENERIC] accepted_values_factuur_status
  [PASS] [GENERIC] relationships_factuur_personeelsnummer_goedkeurder__personeelsnummer__personeel
  ...
  [PASS] [SINGULAR] assert_positive_factuurbedrag
Done in 614 ms. PASS=12 FAIL=0 ERROR=0
```

</details>

---

## Your First Project

A JDBT project is just a folder of SQL files and two small YAML files:

```text
my_project/
├── dbt_project.yml          # Project name, paths, vars, folder-level model defaults
├── profiles.yml             # Database connection targets (or place in ~/.dbt/profiles.yml)
├── macros/
│   └── formatting.sql       # Reusable Jinja SQL macros (default arguments supported)
├── models/
│   ├── staging/
│   │   ├── schema.yml       # Source declarations & column tests
│   │   └── stg_orders.sql
│   └── marts/
│       └── fct_orders.sql
└── tests/
    └── assert_positive.sql  # Custom SQL test (passes when 0 rows returned)
```

### 1. Project & Connection Config

<details open>
<summary><strong><code>dbt_project.yml</code></strong> — paths, variables, and folder-level defaults</summary>

```yaml
name: 'my_project'
version: '1.0.0'
profile: 'my_profile'

model-paths: ['models']
macro-paths: ['macros']
test-paths: ['tests']

vars:
  vat_rate: 0.21

models:
  my_project:
    +materialized: view          # default for all models
    staging:
      +tags: ['staging']
    marts:
      +materialized: table       # overrides default for models/marts/**
      +tags: ['mart']
```

Inline `{{ config(...) }}` inside a `.sql` file always overrides `dbt_project.yml`.

</details>

<details>
<summary><strong><code>profiles.yml</code></strong> — DuckDB, PostgreSQL, and Oracle targets with environment variables</summary>

JDBT searches for `profiles.yml` in: `--profiles-dir` → `<project-dir>/profiles.yml` → `~/.dbt/profiles.yml`.
Both `${ENV_VAR:-default}` and `{{ env_var('ENV_VAR', 'default') }}` are supported.

```yaml
my_profile:
  target: local_duckdb
  outputs:
    local_duckdb:
      type: duckdb
      path: "target/dev.duckdb"     # or ":memory:"
      schema: analytics

    postgres_prod:
      type: postgres
      host: "${PG_HOST:-localhost}"
      port: 5432
      user: "${PG_USER}"
      pass: "${PG_PASS}"
      dbname: "${PG_DB:-warehouse}"
      schema: analytics

    oracle_prod:
      type: oracle
      host: "${ORA_HOST:-localhost}"
      port: 1521
      service_name: "${ORA_SERVICE:-FREEPDB1}"
      user: "${ORA_USER}"
      pass: "${ORA_PASS}"
      schema: ANALYTICS
      # Optional: pass a full JDBC URL directly with `jdbc_url: "jdbc:..."`
```

</details>

### 2. Writing Models

Models are plain `SELECT` queries. JDBT infers execution order automatically from `{{ ref('...') }}`:

```sql
-- models/marts/fct_orders.sql
{{ config(
    materialized='incremental',
    incremental_strategy='delete+insert',
    unique_key='order_id',
    tags=['finance']
) }}

SELECT
    o.order_id,
    o.customer_id,
    {{ eur_with_vat('o.amount') }} AS gross_amount,
    o.updated_at
FROM {{ ref('stg_orders') }} o
JOIN {{ source('raw', 'customers') }} c ON o.customer_id = c.id
{% if is_incremental() %}
WHERE o.updated_at >= (SELECT MAX(updated_at) FROM {{ this }})
{% endif %}
```

#### Materializations

| Materialization | Behavior |
|---|---|
| `view` *(default)* | Creates or replaces a database view |
| `table` | Rebuilds the target table from scratch |
| `ephemeral` | Not created in the database; inlined as a leading `WITH` CTE in downstream models (including nested ephemerals) |
| `incremental` | Creates the table on first run (or `--full-refresh`); subsequent runs execute `append`, `delete+insert`, or `merge` |

#### Available Template Helpers

| Helper | Example |
|---|---|
| Model dependency | `{{ ref('stg_orders') }}` |
| External source | `{{ source('raw', 'customers') }}` |
| Model config | `{{ config(materialized='table', schema='marts', alias='orders', enabled=true, pre_hook='...', post_hook='...') }}` |
| Variables | `{{ var('vat_rate') }}` or `{{ var('vat_rate', 0.21) }}` |
| Environment variable | `{{ env_var('APP_ENV', 'dev') }}` |
| Incremental flag & target | `{% if is_incremental() %}` and `{{ this }}` |
| Target info | `{{ target.name }}`, `{{ target.type }}`, `{{ target.schema }}` |
| User macros | `{% macro eur_with_vat(col, rate=0.21) %}...{% endmacro %}` *(default arguments work natively)* |

### 3. Sources & Data Quality Tests

Declare external tables and column tests in any `.yml` file under `models/`:

```yaml
# models/staging/schema.yml
version: 2

sources:
  - name: raw
    schema: raw_landing
    tables:
      - name: customers
        identifier: raw_customers_v2

models:
  - name: fct_orders
    columns:
      - name: order_id
        tests: [not_null, unique]
      - name: status
        tests:
          - accepted_values:
              values: ['open', 'paid', 'cancelled']
      - name: customer_id
        tests:
          - relationships:
              to: ref('dim_customers')
              field: customer_id
```

You can also add **singular SQL tests** in `tests/**/*.sql`. A test passes when its query returns **0 rows**:

```sql
-- tests/assert_positive_totals.sql
SELECT order_id, gross_amount
FROM {{ ref('fct_orders') }}
WHERE gross_amount <= 0
```

---

## CLI Reference

| Command | What it does |
|---|---|
| `jdbt run` | Execute models in DAG order |
| `jdbt compile` | Render compiled SQL to `target/compiled/<project>/models/*.sql` without touching the database |
| `jdbt test` | Execute all YAML generic tests and singular SQL tests |
| `jdbt dag` | Print the dependency graph (`--format tree`, `mermaid`, or `dot`) |
| `jdbt validate` | Check config, missing refs, cycles, incremental rules, and Jinja syntax offline |
| `jdbt list-macros` | List discovered user macros (`--format table`, `json`, or `csv`) |

### Useful Flags & Recipes

```bash
# Run a model and all its upstream dependencies
jdbt run --project-dir my_project --select "+fct_orders"

# Run all models in a folder or with a tag, excluding one model
jdbt run --project-dir my_project --select "tag:mart" --exclude "fct_legacy"

# Intersect selectors with a comma (AND)
jdbt run --project-dir my_project --select "path:models/staging,config.materialized:table"

# Select by upstream source
jdbt run --project-dir my_project --select "source:raw.customers+"

# Pass variables at runtime and rebuild incremental tables from scratch
jdbt run --project-dir my_project --vars '{"vat_rate": 0.09}' --full-refresh

# Switch target profile, log generated SQL, and stop on first failure
jdbt run --project-dir my_project --target postgres_prod --log-sql --fail-fast

# Export the DAG as a Mermaid flowchart
jdbt dag --project-dir my_project --format mermaid
```

> [!NOTE]
> Supported selector operators: exact names, globs (`stg_*`), `+model` (upstream), `model+` (downstream), `+model+` (both), `@model` (descendants + their ancestors), `tag:`, `path:`, `config.<key>:<value>`, `source:`, comma intersection, and `--exclude`.

---

## Embed in Java / Kotlin

Use `JdbtEngine` to run SQL pipelines directly inside your JVM service (Spring Boot, Ktor, Quarkus, batch jobs) with your existing connection pool — no subprocesses needed.

### Kotlin (with an existing `DataSource`)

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
    val check = engine.validate()
    require(check.isValid) { "Project errors: ${check.errors}" }

    val run = engine.run(
        select = listOf("tag:mart"),
        variables = mapOf("vat_rate" to 0.21)
    )
    check(run.isSuccess) { "Failed models: ${run.failed}" }

    val tests = engine.test()
    check(tests.isSuccess) { "Failed tests: ${tests.failed}" }
}
```

### Java (with `profiles.yml` or an existing `Connection`)

```java
import io.jdbt.JdbtEngine;
import io.jdbt.dialect.DuckDbDialect;
import io.jdbt.model.RunSummary;
import java.nio.file.Path;

// From dbt_project.yml + profiles.yml
try (JdbtEngine engine = JdbtEngine.fromProject(Path.of("sample_project"), null, "duckdb_dev")) {
    RunSummary summary = engine.run();
    System.out.println("Succeeded: " + summary.getSucceeded() + " in " + summary.getTotalDurationMs() + " ms");
}

// Or attach to an externally managed JDBC Connection (caller keeps ownership of closing it)
try (JdbtEngine engine = JdbtEngine.withConnection(Path.of("sample_project"), connection, new DuckDbDialect(), "analytics")) {
    engine.run();
}
```

---

## Supported Databases

| Feature | DuckDB (`duckdb`) | PostgreSQL (`postgres`) | Oracle (`oracle`) |
|---|:---:|:---:|:---:|
| Auto-create schema | `CREATE SCHEMA IF NOT EXISTS` | `CREATE SCHEMA IF NOT EXISTS` | Skipped *(schemas = users)* |
| `table` | `CREATE OR REPLACE TABLE` | Temp table + atomic `RENAME` | `DROP TABLE IF EXISTS` + `CREATE TABLE AS` |
| `view` | `CREATE OR REPLACE VIEW` | `DROP VIEW IF EXISTS` + `CREATE VIEW` | `CREATE OR REPLACE VIEW` |
| `ephemeral` (CTEs) | Yes | Yes | Yes |
| `incremental`: `append` | `INSERT INTO` | `INSERT INTO` | `INSERT INTO` |
| `incremental`: `delete+insert` | Temp table + `DELETE` + `INSERT` | Temp table + `DELETE USING` + `INSERT` | Staging table + `DELETE` + `INSERT` |
| `incremental`: `merge` | Temp table + `MERGE INTO` | Temp table + `MERGE INTO` *(PG 15+)* | Inline `MERGE INTO` |
| Transactional DDL | Yes | Yes | No *(Oracle DDL auto-commits)* |
| `pre_hook` / `post_hook` | Yes | Yes | Yes |

---

## Packaging & Distribution

```bash
# Run all unit and DuckDB integration tests
./gradlew test

# Build a single self-contained fat JAR -> app/build/libs/jdbt-2.0.0.jar
./gradlew :app:shadowJar

# Build fat JAR + ZIP & TAR bundles (includes bin/jdbt and bin/jdbt.bat launch scripts)
./gradlew :app:packageAll
```

After extracting `app/build/distributions/app-2.0.0.zip` (or `.tar`), run:

```bash
./bin/jdbt run --project-dir /path/to/project          # Linux / macOS
bin\jdbt.bat run --project-dir C:\path\to\project      # Windows
```

For internals and adding custom SQL dialects, see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
