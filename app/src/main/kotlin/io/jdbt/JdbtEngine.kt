package io.jdbt

import io.jdbt.dialect.DuckDbDialect
import io.jdbt.dialect.SqlDialect
import io.jdbt.dialect.SqlDialectRegistry
import io.jdbt.execution.Compiler
import io.jdbt.execution.DagVisualizer
import io.jdbt.execution.DatabaseAdapter
import io.jdbt.execution.JdbcDatabaseAdapter
import io.jdbt.execution.ModelExecutor
import io.jdbt.execution.ProjectValidator
import io.jdbt.execution.Runner
import io.jdbt.execution.TestRunner
import io.jdbt.model.CompileResult
import io.jdbt.model.RunSummary
import io.jdbt.model.TestSummary
import io.jdbt.model.ValidationResult
import io.jdbt.templating.TemplateEngine
import java.nio.file.Path
import java.sql.Connection
import javax.sql.DataSource
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/**
 * Primary embeddable JVM facade for running, compiling, testing, and validating JDBT SQL-DAG
 * projects from Kotlin or Java applications without shelling out to a CLI or Python runtime.
 *
 * Example (embedded with a DataSource):
 * ```kotlin
 * JdbtEngine.withDataSource(
 *     projectDir = Path.of("analytics"),
 *     dataSource = myDataSource,
 *     dialect = PostgresDialect(),
 *     defaultSchema = "analytics"
 * ).use { engine ->
 *     val summary = engine.run(select = listOf("+fct_orders"))
 *     check(summary.isSuccess)
 * }
 * ```
 */
class JdbtEngine private constructor(
    private val projectDir: Path,
    private val profilesDir: Path?,
    private val targetOverride: String?,
    private val useProfilesFile: Boolean,
    private val adapterProvider: (ModelExecutor.LoadedProject) -> DatabaseAdapter,
    private val ownsAdapter: Boolean
) : AutoCloseable {

    private var activeAdapter: DatabaseAdapter? = null

    companion object {
        /**
         * Creates an engine configured from `dbt_project.yml` and `profiles.yml`.
         */
        @JvmStatic
        @JvmOverloads
        fun fromProject(
            projectDir: Path,
            profilesDir: Path? = null,
            target: String? = null
        ): JdbtEngine = JdbtEngine(
            projectDir = projectDir,
            profilesDir = profilesDir,
            targetOverride = target,
            useProfilesFile = true,
            adapterProvider = { loaded ->
                val profileOutput = loaded.profileOutput
                    ?: throw IllegalStateException(
                        "No profile '${loaded.projectConfig.profile}' found in profiles.yml. " +
                            "Provide a profiles.yml or use JdbtEngine.withDataSource(...)."
                    )
                JdbcDatabaseAdapter(profileOutput, projectDir)
            },
            ownsAdapter = true
        )

        /**
         * Creates an engine using an existing JDBC [DataSource] (ideal for Spring Boot / Ktor / Micronaut).
         */
        @JvmStatic
        @JvmOverloads
        fun withDataSource(
            projectDir: Path,
            dataSource: DataSource,
            dialect: SqlDialect,
            defaultSchema: String? = null,
            targetName: String = "embedded"
        ): JdbtEngine = JdbtEngine(
            projectDir = projectDir,
            profilesDir = null,
            targetOverride = targetName,
            useProfilesFile = false,
            adapterProvider = { JdbcDatabaseAdapter.fromDataSource(dataSource, dialect, defaultSchema) },
            ownsAdapter = true
        )

        /**
         * Creates an engine bound to an externally managed JDBC [Connection].
         * The caller retains ownership of closing the connection.
         */
        @JvmStatic
        @JvmOverloads
        fun withConnection(
            projectDir: Path,
            connection: Connection,
            dialect: SqlDialect,
            defaultSchema: String? = null,
            targetName: String = "embedded"
        ): JdbtEngine = JdbtEngine(
            projectDir = projectDir,
            profilesDir = null,
            targetOverride = targetName,
            useProfilesFile = false,
            adapterProvider = {
                JdbcDatabaseAdapter.fromConnection(
                    connection = connection,
                    dialect = dialect,
                    defaultSchema = defaultSchema,
                    ownsConnection = false
                )
            },
            ownsAdapter = false
        )

        /**
         * Creates an engine with a custom [DatabaseAdapter] (e.g., for tests or custom integrations).
         */
        @JvmStatic
        @JvmOverloads
        fun withAdapter(
            projectDir: Path,
            adapter: DatabaseAdapter,
            targetName: String = "custom"
        ): JdbtEngine = JdbtEngine(
            projectDir = projectDir,
            profilesDir = null,
            targetOverride = targetName,
            useProfilesFile = false,
            adapterProvider = { adapter },
            ownsAdapter = false
        )
    }

    @JvmOverloads
    fun run(
        select: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
        fullRefresh: Boolean = false,
        failFast: Boolean = false,
        variables: Map<String, Any?> = emptyMap(),
        logSql: Boolean = false,
        addComments: Boolean = true
    ): RunSummary {
        val loaded = loadProject(select, exclude)
        val adapter = getOrCreateAdapter(loaded)
        val engine = buildTemplateEngine(loaded, variables)
        val resolvedTarget = loaded.targetName ?: targetOverride ?: "default"
        val schema = adapter.getDefaultSchema() ?: loaded.defaultSchema

        val runner = Runner(
            adapter = adapter,
            templateEngine = engine,
            defaultSchema = schema,
            logSql = logSql,
            addComments = addComments,
            projectName = loaded.projectName,
            targetName = resolvedTarget
        )

        return runner.run(
            models = loaded.allModels,
            selectedModels = loaded.selectedModels,
            fullRefresh = fullRefresh,
            failFast = failFast,
            variables = variables,
            targetInfo = buildTargetInfo(resolvedTarget, adapter.dialect.name, schema, adapter.getDatabaseName())
        )
    }

    @JvmOverloads
    fun compile(
        select: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
        variables: Map<String, Any?> = emptyMap(),
        writeToTarget: Boolean = false
    ): CompileResult {
        val loaded = loadProject(select, exclude)
        val dialect = activeAdapter?.dialect
            ?: loaded.profileOutput?.let { SqlDialectRegistry.resolve(it.type) }
            ?: DuckDbDialect()
        val schema = activeAdapter?.getDefaultSchema() ?: loaded.defaultSchema
        val resolvedTarget = loaded.targetName ?: targetOverride ?: "default"
        val engine = buildTemplateEngine(loaded, variables)

        val compiler = Compiler(engine, schema, dialect)
        val compiled = compiler.compile(
            models = loaded.allModels,
            modelsToCompile = loaded.selectedModels,
            variables = variables,
            targetInfo = buildTargetInfo(resolvedTarget, dialect.name, schema, loaded.profileOutput?.effectiveDatabase())
        )

        if (writeToTarget) {
            val outDir = projectDir.resolve(loaded.projectConfig.targetPath)
                .resolve("compiled")
                .resolve(loaded.projectName)
                .resolve("models")
            outDir.createDirectories()
            compiled.forEach { (name, sql) ->
                outDir.resolve("$name.sql").writeText(sql)
            }
        }

        val ephemerals = loaded.selectedModels
            .filter { it.materialized == "ephemeral" }
            .map { it.name }
            .toSet()

        return CompileResult(
            projectName = loaded.projectName,
            compiledSql = compiled,
            ephemeralModels = ephemerals
        )
    }

    @JvmOverloads
    fun test(
        select: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
        variables: Map<String, Any?> = emptyMap(),
        logSql: Boolean = false
    ): TestSummary {
        val loaded = loadProject(select, exclude)
        val adapter = getOrCreateAdapter(loaded)
        val engine = buildTemplateEngine(loaded, variables)
        val schema = adapter.getDefaultSchema() ?: loaded.defaultSchema
        val resolvedTarget = loaded.targetName ?: targetOverride ?: "default"

        val selectedNames = if (select.isNotEmpty() || exclude.isNotEmpty()) {
            loaded.selectedModels.map { it.name }.toSet()
        } else {
            null
        }

        val testDirs = loaded.projectConfig.testPaths.map { projectDir.resolve(it) }
        val testRunner = TestRunner(adapter, engine, schema, logSql)

        return testRunner.runTests(
            allModels = loaded.allModels,
            selectedModelNames = selectedNames,
            singularTestDirs = testDirs,
            genericTests = loaded.schemas.genericTests,
            variables = variables,
            targetInfo = buildTargetInfo(resolvedTarget, adapter.dialect.name, schema, adapter.getDatabaseName())
        )
    }

    fun validate(): ValidationResult {
        val loaded = loadProject()
        return ProjectValidator().validate(loaded)
    }

    @JvmOverloads
    fun dag(
        select: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
        format: String = "tree"
    ): String {
        val loaded = loadProject(select, exclude)
        return DagVisualizer().render(loaded.selectedModels.filter { it.enabled }, format)
    }

    override fun close() {
        if (ownsAdapter) {
            activeAdapter?.close()
            activeAdapter = null
        }
    }

    private fun loadProject(
        select: List<String> = emptyList(),
        exclude: List<String> = emptyList()
    ): ModelExecutor.LoadedProject =
        ModelExecutor(projectDir, profilesDir).loadProject(
            selectPatterns = select,
            excludePatterns = exclude,
            targetOverride = if (useProfilesFile) targetOverride else null,
            loadProfile = useProfilesFile
        )

    private fun getOrCreateAdapter(loaded: ModelExecutor.LoadedProject): DatabaseAdapter {
        val existing = activeAdapter
        if (existing != null) return existing
        val created = adapterProvider(loaded)
        activeAdapter = created
        return created
    }

    private fun buildTemplateEngine(
        loaded: ModelExecutor.LoadedProject,
        variables: Map<String, Any?>
    ): TemplateEngine = TemplateEngine(
        macros = loaded.macros,
        sourceRegistry = loaded.schemas.sourceRegistry,
        defaultVars = loaded.projectConfig.vars + variables
    )

    private fun buildTargetInfo(
        name: String,
        type: String,
        schema: String?,
        database: String?
    ): Map<String, Any?> = mapOf(
        "name" to name,
        "type" to type,
        "schema" to (schema ?: ""),
        "database" to (database ?: "")
    )
}
