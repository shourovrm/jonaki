package app.jonaki.core.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs Room's generated 13 to 14 migration (where the user answered an approval card, D-199). */
class ApprovalSourceMigrationTest {
    private val databases = MigrationTestDatabases()

    @After
    fun closeConnections() {
        databases.closeAll()
    }

    private fun openVersion13WithStep(): SQLiteConnection {
        val connection = databases.openVersion(13)
        MemorySearchIndex.create(connection)
        connection.execSQL(
            "INSERT INTO threads (id, title, createdAtMillis, updatedAtMillis, webSearchEnabled, toolsAllowedForThread, " +
                "disabledSkills, incognito, safetyCheckOff) VALUES ('t1', 'Trip', 1, 2, 1, 'write_file', '', 0, 0)",
        )
        connection.execSQL(
            "INSERT INTO steps (toolCallId, threadId, toolName, argumentsJson, status, resultText, startedAtMillis, finishedAtMillis) " +
                "VALUES ('s1', 't1', 'write_file', '{}', 'DONE', 'ok', 1, 2)",
        )
        return connection
    }

    @Test
    fun stepSurvivesWithNoApprovalSource() {
        val connection = openVersion13WithStep()

        JonakiDatabase_AutoMigration_13_14_Impl().migrate(connection)

        assertEquals(
            listOf("s1|DONE|null"),
            databases.queryStrings(connection, "SELECT toolCallId, status, approvalSource FROM steps"),
        )
    }

    @Test
    fun upgradedDatabaseHasTheSameTablesAsAFreshOne() {
        val upgraded = openVersion13WithStep()
        JonakiDatabase_AutoMigration_13_14_Impl().migrate(upgraded)
        val fresh = databases.openVersion(14)
        MemorySearchIndex.create(fresh)

        assertEquals(databases.describeTables(fresh), databases.describeTables(upgraded))
    }
}
