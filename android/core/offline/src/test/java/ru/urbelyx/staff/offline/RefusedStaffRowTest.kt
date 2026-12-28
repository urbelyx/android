package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** «Убрать» для назначения и решения мастера: только то, в чём сервер отказал. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class RefusedStaffRowTest {
    private lateinit var database: OfflineDatabase
    private lateinit var repository: WorkerOfflineRepository
    private val key = "staff-1"

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, OfflineDatabase::class.java).allowMainThreadQueries().build()
        repository = WorkerOfflineRepository(context, database, EncryptedAttachmentStore(context) { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
    }

    @After fun close() = database.close()

    @Test fun refusedAssignmentIsRemovedAndTheApplicationCanBeAssignedAnew() = runBlocking {
        val first = repository.beginStaffAssignment(key, 41, 7, seenVersion = 3)
        assertFalse("ещё уйдёт сама", repository.removeRefusedStaff(key, first.operationId))
        repository.failAssignment(first, "Не выполнено. Нет права на действие")
        assertFalse("чужая очередь", repository.removeRefusedStaff("staff-2", first.operationId))
        assertTrue(repository.removeRefusedStaff(key, first.operationId))
        assertNull(repository.pendingStaffAssignment(key, 41))
        assertNull(repository.seenVersion(first.operationId))
        assertEquals("другого работника теперь выбрать можно", 8L, repository.beginStaffAssignment(key, 41, 8).assigneeUserId)
    }

    @Test fun refusedReviewIsRemovedButAnUnansweredOneStays() = runBlocking {
        val refused = repository.beginCompletionReview(key, 41, 9, "return", "нет фото", 3)
        val unanswered = repository.beginCompletionReview(key, 42, 10, "accept", "", 5)
        repository.failReview(refused, "Не выполнено. Нет права на действие")
        repository.failReview(unanswered, PendingSummary.REVIEW_FAILED)
        assertTrue(repository.removeRefusedStaff(key, refused.operationId))
        assertFalse(repository.removeRefusedStaff(key, unanswered.operationId))
        assertEquals(listOf(unanswered.operationId), repository.pendingCompletionReviews(key).map { it.operationId })
    }
}
