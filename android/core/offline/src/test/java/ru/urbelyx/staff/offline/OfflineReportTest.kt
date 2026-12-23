package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.NewTaskReport
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerPhotoUploadResult

/** Отчёт без сети: уходит первым, фото — следом, и ничего не застревает, что бы ни случилось с заявкой. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class OfflineReportTest {
    private lateinit var database: OfflineDatabase
    private lateinit var repository: WorkerOfflineRepository
    private lateinit var profile: String
    private val seen = """{"taskId":"11111111-1111-4111-8111-111111111111","seen":{"title":"Течь","address":{"text":"ул. Учебная, 1"}}}"""
    private val app = WorkerApplication(41L, "№41", "Течь", "normal", "new", "ул. Учебная, 1", "Течь", "", "", "", "", "", "", "", seenContent = seen)

    @Before fun open() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, OfflineDatabase::class.java).allowMainThreadQueries().build()
        repository = WorkerOfflineRepository(context, database, EncryptedAttachmentStore(context) { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
        profile = repository.saveProfile("https://core.example.test", "worker", "Иван")
        repository.saveApplication(profile, app)
    }

    @After fun close() = database.close()

    private suspend fun photo(vararg bytes: Byte) = repository.addDraftAttachment(profile, app.id, "image/jpeg", bytes).attachmentId
    private suspend fun run(core: FakeCore) = WorkerOutboxProcessor(repository, core, profile, "worker").runPass()
    private suspend fun states() = database.dao().allOperations().sortedBy { it.createdAt }.map { it.kind to it.state }

    @Test fun reportGoesFirstAndPhotosFollow() = runBlocking {
        val photos = listOf(photo(1), photo(2))
        repository.enqueueCompletion(profile, app, "Заменил кран", performedAt = 1_000L)
        val core = FakeCore(app)
        assertEquals(PassResult.COMPLETE, run(core))
        assertEquals("report", core.log.first())
        assertEquals(photos.map { "photo:$it" }.toSet(), core.log.drop(1).toSet())
        val report = core.reports.single()
        assertEquals("11111111-1111-4111-8111-111111111111", report.taskId)
        assertEquals("""{"title":"Течь","address":{"text":"ул. Учебная, 1"}}""", report.seen)
        assertEquals(1_000L, report.performedAt)
        assertTrue(report.composedAt > 1_000L)
        assertTrue(states().all { it.second == "ACKED" })
    }

    @Test fun transferredTaskDoesNotStopReport() = runBlocking {
        repository.enqueueStart(profile, app)
        photo(1)
        repository.enqueueCompletion(profile, app, "Заменил кран")
        val core = FakeCore(app).apply { taskGone = true }
        run(core); run(core)
        assertEquals(1, core.reports.size)
        assertEquals(2, core.log.size)
        // Отклонённое «начать работу» после отчёта больше не висит в «Ждут отправки».
        assertEquals(listOf("START" to "CANCELLED", "COMPLETE" to "ACKED", "PHOTO" to "ACKED"), states())
    }

    @Test fun lostAnswerRepeatsSameReport() = runBlocking {
        photo(1)
        repository.enqueueCompletion(profile, app, "Заменил кран")
        val core = FakeCore(app).apply { loseAnswers = 2 }
        assertEquals(PassResult.RETRY, run(core))
        assertEquals(PassResult.RETRY, run(core))
        assertEquals(PassResult.COMPLETE, run(core))
        assertEquals(1, core.reports.map { it.id }.distinct().size)
        assertEquals(1, core.operations.distinct().size)
        assertTrue(states().all { it.second == "ACKED" })
    }

    @Test fun pressingSendTwiceKeepsOneReportAndNewTextReplacesUnsent() = runBlocking {
        photo(1)
        val first = repository.enqueueCompletion(profile, app, "Заменил кран")
        assertEquals(first.operationId, repository.enqueueCompletion(profile, app, "Заменил кран").operationId)
        val second = repository.enqueueCompletion(profile, app, "Заменил кран и прокладку")
        assertNotEquals(first.operationId, second.operationId)
        val core = FakeCore(app)
        run(core)
        assertEquals(listOf("Заменил кран и прокладку"), core.reports.map { it.text })
        assertEquals(2, core.log.size)
    }

    @Test fun refusedReportCanBeSentAgainWithItsPhotos() = runBlocking {
        val id = photo(1)
        repository.enqueueCompletion(profile, app, "Заменил кран")
        val core = FakeCore(app).apply { refuse = "Отчёт по этой заявке уже отправлен" }
        run(core)
        assertEquals("CONFLICT", states().first { it.first == "COMPLETE" }.second)
        core.refuse = null
        repository.enqueueCompletion(profile, app, "Заменил кран")
        run(core)
        assertEquals(listOf(id), core.reports.single().photoIds)
    }

    @Test fun correctionKeepsPhotosAlreadyOnServer() = runBlocking {
        val sent = photo(1)
        repository.enqueueCompletion(profile, app, "Заменил кран")
        val core = FakeCore(app)
        run(core)
        val added = photo(2)
        repository.enqueueCompletion(profile, app, "Заменил кран, фото счётчика добавил")
        run(core)
        assertEquals(setOf(sent, added), core.reports.last().photoIds.toSet())
        assertEquals(listOf("report", "photo:$sent", "report", "photo:$added"), core.log)
    }

    @Test fun changedCardKeepsWhatWorkerSawInQueuedReport() = runBlocking {
        repository.enqueueCompletion(profile, app, "Заменил кран")
        repository.saveApplication(profile, app.copy(seenContent = seen.replace("Учебная", "Другая")))
        val core = FakeCore(app)
        run(core)
        assertTrue(core.reports.single().seen.contains("Учебная"))
    }

    @Test fun reportOfPreviousAppVersionIsStillReadAsText() {
        assertNull(QueuedReport.decode("Заменил кран."))
        assertNull(QueuedReport.decode("{не разобрать"))
    }

    private class FakeCore(private val app: WorkerApplication) : WorkerSyncGateway {
        var taskGone = false
        var loseAnswers = 0
        var refuse: String? = null
        val log = mutableListOf<String>()
        val reports = mutableListOf<NewTaskReport>()
        val operations = mutableListOf<String>()

        private fun answer() { if (loseAnswers > 0) { loseAnswers--; throw IOException("ответ потерян") } }
        override fun me() = "worker"
        override fun application(id: Long) = if (taskGone) throw WorkerApiException(404, "Передана", "task_transferred") else ApplicationDetails(app, emptyList())
        override fun start(id: Long, operationId: String) = app.copy(status = "in_progress")
        override fun progress(id: Long, operationId: String, text: String) = app
        override fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult = error("фото отчёта идёт в отчёт")
        override fun complete(id: Long, operationId: String, text: String): WorkerApplication = error("прежний способ не используется")
        override fun sendReport(id: Long, operationId: String, report: NewTaskReport) {
            refuse?.let { throw WorkerApiException(409, it, "report_exists") }
            log += "report"; reports += report; operations += operationId
            answer()
        }
        override fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray) {
            check(reports.any { it.id == reportId && photoId in it.photoIds })
            log += "photo:$photoId"
            answer()
        }
    }
}
