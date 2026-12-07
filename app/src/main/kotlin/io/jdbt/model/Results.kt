package io.jdbt.model

enum class ModelStatus {
    SUCCESS,
    SKIPPED,
    ERROR
}

data class ModelRunResult(
    val modelName: String,
    val relation: String,
    val materialized: String,
    val status: ModelStatus,
    val rowCount: Long? = null,
    val durationMs: Long = 0L,
    val executedSql: List<String> = emptyList(),
    val message: String? = null,
    val error: Throwable? = null
)

data class RunSummary(
    val projectName: String,
    val targetName: String,
    val dialectName: String,
    val results: List<ModelRunResult>,
    val totalDurationMs: Long
) {
    val succeeded: Int get() = results.count { it.status == ModelStatus.SUCCESS }
    val skipped: Int get() = results.count { it.status == ModelStatus.SKIPPED }
    val failed: Int get() = results.count { it.status == ModelStatus.ERROR }
    val isSuccess: Boolean get() = failed == 0
}

enum class TestStatus {
    PASS,
    FAIL,
    ERROR
}

enum class TestKind {
    SINGULAR,
    GENERIC
}

data class TestResult(
    val name: String,
    val kind: TestKind,
    val status: TestStatus,
    val failingRows: Int = 0,
    val durationMs: Long = 0L,
    val sql: String = "",
    val error: Throwable? = null
)

data class TestSummary(
    val results: List<TestResult>,
    val totalDurationMs: Long
) {
    val passed: Int get() = results.count { it.status == TestStatus.PASS }
    val failed: Int get() = results.count { it.status == TestStatus.FAIL }
    val errors: Int get() = results.count { it.status == TestStatus.ERROR }
    val isSuccess: Boolean get() = failed == 0 && errors == 0
}

data class CompileResult(
    val projectName: String,
    val compiledSql: Map<String, String>,
    val ephemeralModels: Set<String>
)

enum class ValidationSeverity {
    ERROR,
    WARNING
}

data class ValidationIssue(
    val severity: ValidationSeverity,
    val location: String,
    val message: String
)

data class ValidationResult(
    val issues: List<ValidationIssue>
) {
    val errors: List<ValidationIssue> get() = issues.filter { it.severity == ValidationSeverity.ERROR }
    val warnings: List<ValidationIssue> get() = issues.filter { it.severity == ValidationSeverity.WARNING }
    val isValid: Boolean get() = errors.isEmpty()
}
