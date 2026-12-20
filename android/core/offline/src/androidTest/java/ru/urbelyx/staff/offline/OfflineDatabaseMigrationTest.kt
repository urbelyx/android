package ru.urbelyx.staff.offline

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDatabaseMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), OfflineDatabase::class.java)

    @Test fun migration4to5KeepsPendingStaffAssignmentsAndAddsAnEmptyReason() {
        val name = "migration-4-5.db"
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO staff_pending_assignment (profileKey, applicationId, assigneeUserId, operationId, createdAt) VALUES ('p1', 1051, 42, 'op-1', 1000)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true, OfflineDatabase.MIGRATION_4_5)
        db.query("SELECT profileKey, applicationId, assigneeUserId, operationId, error FROM staff_pending_assignment").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("p1", c.getString(0))
            assertEquals(1051L, c.getLong(1))
            assertEquals(42L, c.getLong(2))
            assertEquals("op-1", c.getString(3))
            assertTrue(c.isNull(4))
            assertEquals(1, c.count)
        }
    }

    @Test fun migration9to10KeepsCachedApplicationsAndAddsEmptyReturnReason() {
        val name = "migration-9-10.db"
        helper.createDatabase(name, 9).apply {
            execSQL("INSERT INTO worker_application_cache (profileKey, applicationId, publicNumber, topic, priority, status, address, description, dueAt, departmentName, departmentPhone, completionReportState, completionResult, createdAt, updatedAt, cachedAt, assignmentState, fieldWorkJson) VALUES ('p1', 7, 'QA-7', 'Лампа', 'normal', 'in_progress', 'Дом 1', '', '', 'ЖЭУ', '', 'returned', 'Сделал', '', '', 1000, 'ACTIVE', NULL)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 10, true, OfflineDatabase.MIGRATION_9_10)
        db.query("SELECT publicNumber, completionReportState, completionReviewNote FROM worker_application_cache").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("QA-7", c.getString(0))
            assertEquals("returned", c.getString(1))
            assertTrue(c.isNull(2))
            assertEquals(1, c.count)
        }
    }
}
