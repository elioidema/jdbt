package io.jdbt.parser

import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ProfileParserTest {

    @Test
    fun `should parse profiles and resolve target overrides`(@TempDir tempDir: Path) {
        tempDir.resolve("profiles.yml").writeText(
            """
            my_profile:
              target: dev
              outputs:
                dev:
                  type: duckdb
                  path: ":memory:"
                  schema: main
                prod:
                  type: postgres
                  host: db.example.com
                  port: 5432
                  user: analytics
                  pass: secret
                  dbname: warehouse
                  schema: analytics
            """.trimIndent()
        )

        val parser = ProfileParser()
        val profiles = parser.parseProfiles(tempDir)

        val (defaultTarget, devOut) = parser.resolveTarget(profiles, "my_profile")
        assertEquals("dev", defaultTarget)
        assertEquals("duckdb", devOut.type)
        assertEquals(":memory:", devOut.path)

        val (overrideTarget, prodOut) = parser.resolveTarget(profiles, "my_profile", targetOverride = "prod")
        assertEquals("prod", overrideTarget)
        assertEquals("postgres", prodOut.type)
        assertEquals("secret", prodOut.effectivePassword())
        assertEquals("warehouse", prodOut.effectiveDatabase())
    }

    @Test
    fun `should expand shell and dbt-style env_var expressions`() {
        val parser = ProfileParser()
        val env = mapOf("DB_HOST" to "pg.internal", "DB_PASS" to "s3cr3t")
        val input = """
            host: ${'$'}{DB_HOST}
            port: ${'$'}{DB_PORT:-5432}
            pass: "{{ env_var('DB_PASS') }}"
            schema: "{{ env_var('DB_SCHEMA', 'public') }}"
        """.trimIndent()

        val expanded = parser.expandEnvVars(input) { env[it] }
        assertEquals(
            """
            host: pg.internal
            port: 5432
            pass: "s3cr3t"
            schema: "public"
            """.trimIndent(),
            expanded
        )

        assertThrows(IllegalArgumentException::class.java) {
            parser.expandEnvVars("pass: {{ env_var('MISSING_VAR') }}") { null }
        }
    }
}
