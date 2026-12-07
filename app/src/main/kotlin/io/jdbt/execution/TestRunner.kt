package io.jdbt.execution

import io.jdbt.config.GenericTestSpec
import io.jdbt.model.DbtModel
import io.jdbt.model.TestKind
import io.jdbt.model.TestResult
import io.jdbt.model.TestStatus
import io.jdbt.model.TestSummary
import io.jdbt.templating.RenderContext
import io.jdbt.templating.TemplateEngine
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.slf4j.LoggerFactory

/**
 * Executes both singular SQL tests (`tests/**/*.sql`) and YAML generic schema tests
 * (`not_null`, `unique`, `accepted_values`, `relationships`).
 *
 * Following dbt convention, a test passes when its query returns 0 rows.
 */
class TestRunner(
    private val adapter: DatabaseAdapter,
    private val templateEngine: TemplateEngine,
    private val defaultSchema: String? = adapter.getDefaultSchema(),
    private val logSql: Boolean = false
) {
    private val logger = LoggerFactory.getLogger(TestRunner::class.java)

    fun runTests(
        allModels: List<DbtModel>,
        selectedModelNames: Set<String>? = null,
        singularTestDirs: List<Path> = emptyList(),
        genericTests: List<GenericTestSpec> = emptyList(),
        variables: Map<String, Any?> = emptyMap(),
        targetInfo: Map<String, Any?> = emptyMap()
    ): TestSummary {
        val startAll = System.currentTimeMillis()
        val activeModels = allModels.filter { it.enabled }
        val refMap = SqlAssembler.buildRefMap(activeModels, defaultSchema)
        val modelMap = activeModels.associateBy { it.name }

        val results = mutableListOf<TestResult>()

        // 1. Run generic YAML schema tests
        val filteredGenericTests = if (selectedModelNames != null) {
            genericTests.filter { it.modelName in selectedModelNames }
        } else {
            genericTests
        }

        for (spec in filteredGenericTests) {
            val sql = compileGenericTestSql(spec, modelMap)
            results.add(executeTest(spec.testName, TestKind.GENERIC, sql))
        }

        // 2. Run singular SQL tests
        val singularFiles = collectSingularTests(singularTestDirs)
        for (file in singularFiles) {
            val testName = file.nameWithoutExtension
            val rawSql = file.readText()
            val meta = templateEngine.extractMetadata(rawSql, testName)

            if (selectedModelNames != null && meta.refs.isNotEmpty() && meta.refs.none { it in selectedModelNames }) {
                continue
            }

            val start = System.currentTimeMillis()
            try {
                val renderedSql = templateEngine.render(
                    rawSql,
                    RenderContext(
                        refMap = refMap,
                        variables = variables,
                        target = targetInfo
                    )
                ).trim().trimEnd(';')
                results.add(executeTest(testName, TestKind.SINGULAR, renderedSql))
            } catch (e: Exception) {
                results.add(
                    TestResult(
                        name = testName,
                        kind = TestKind.SINGULAR,
                        status = TestStatus.ERROR,
                        durationMs = System.currentTimeMillis() - start,
                        error = e
                    )
                )
            }
        }

        return TestSummary(
            results = results,
            totalDurationMs = System.currentTimeMillis() - startAll
        )
    }

    internal fun compileGenericTestSql(spec: GenericTestSpec, modelMap: Map<String, DbtModel>): String {
        val dialect = adapter.dialect
        val model = modelMap[spec.modelName]
        val tableRef = if (model != null) {
            dialect.qualify(SqlAssembler.resolveRelation(model, defaultSchema))
        } else {
            dialect.quoteIdentifier(spec.modelName)
        }
        val col = dialect.quoteIdentifier(spec.columnName)

        return when (spec) {
            is GenericTestSpec.NotNull ->
                "SELECT * FROM $tableRef WHERE $col IS NULL"

            is GenericTestSpec.Unique ->
                "SELECT $col, COUNT(*) AS duplicate_count FROM $tableRef WHERE $col IS NOT NULL GROUP BY $col HAVING COUNT(*) > 1"

            is GenericTestSpec.AcceptedValues -> {
                val valueList = spec.values.joinToString(", ") { v ->
                    when {
                        v == null -> "NULL"
                        !spec.quote -> v.toString()
                        v is Number || v is Boolean -> v.toString()
                        else -> "'${dialect.escapeStringLiteral(v.toString())}'"
                    }
                }
                "SELECT $col FROM $tableRef WHERE $col IS NOT NULL AND $col NOT IN ($valueList)"
            }

            is GenericTestSpec.Relationships -> {
                val parentModel = modelMap[spec.targetModel]
                val parentRef = if (parentModel != null) {
                    dialect.qualify(SqlAssembler.resolveRelation(parentModel, defaultSchema))
                } else {
                    dialect.quoteIdentifier(spec.targetModel)
                }
                val parentCol = dialect.quoteIdentifier(spec.targetField)
                """
                SELECT child.$col
                FROM $tableRef AS child
                LEFT JOIN $parentRef AS parent ON child.$col = parent.$parentCol
                WHERE child.$col IS NOT NULL AND parent.$parentCol IS NULL
                """.trimIndent()
            }
        }
    }

    private fun executeTest(name: String, kind: TestKind, sql: String): TestResult {
        val start = System.currentTimeMillis()
        return try {
            if (logSql) {
                logger.info("Executing test '{}' ({}):\n{}", name, kind, sql)
            }
            val rows = adapter.executeQuery(sql)
            val durationMs = System.currentTimeMillis() - start
            val status = if (rows.isEmpty()) TestStatus.PASS else TestStatus.FAIL
            logger.info("{} [{}] {} ({} failing rows, {} ms)", status, kind, name, rows.size, durationMs)
            TestResult(
                name = name,
                kind = kind,
                status = status,
                failingRows = rows.size,
                durationMs = durationMs,
                sql = sql
            )
        } catch (e: Exception) {
            val durationMs = System.currentTimeMillis() - start
            logger.error("ERROR [{}] {}: {}", kind, name, e.message)
            TestResult(
                name = name,
                kind = kind,
                status = TestStatus.ERROR,
                durationMs = durationMs,
                sql = sql,
                error = e
            )
        }
    }

    private fun collectSingularTests(testDirs: List<Path>): List<Path> {
        val files = mutableListOf<Path>()
        for (dir in testDirs) {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) continue
            Files.walk(dir).use { stream ->
                stream.asSequence()
                    .filter { Files.isRegularFile(it) && it.extension.equals("sql", ignoreCase = true) }
                    .sorted()
                    .forEach { files.add(it) }
            }
        }
        return files
    }
}
