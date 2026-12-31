package ru.urbelyx.staff.offline

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import java.io.IOException
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.NewTaskReport
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerPhotoUploadResult
import ru.urbelyx.staff.network.WorkerApiException

@RunWith(AndroidJUnit4::class)
class WorkerOfflineEngineTest {
    private lateinit var context: Context
    private lateinit var repository: WorkerOfflineRepository
    private lateinit var profileKey: String
    private lateinit var app: WorkerApplication

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("urbelyx-staff-offline.db")
        context.deleteDatabase("urbelyx-staff-offline-secure.db")
        OfflineDatabase.clearInstanceForTests()
        context.filesDir.resolve("worker-attachments").deleteRecursively()
        repository = WorkerOfflineRepository(context)
        profileKey = kotlinx.coroutines.runBlocking { repository.saveProfile("https://worker.test", "worker", "Worker") }
        app = WorkerApplication(41L, "QA-41", "Test", "normal", "in_progress", "Address", "Description", "", "", "", "", "", "2026-01-01", "2026-01-01")
        kotlinx.coroutines.runBlocking { repository.saveApplication(profileKey, app) }
    }

    @After fun tearDown() { OfflineDatabase.clearInstanceForTests() }

    @Test fun draftOutboxAndEncryptedPhotoSurviveDatabaseReopen() = kotlinx.coroutines.runBlocking {
        val text = "Промежуточная работа сохранена"
        repository.saveDraftText(profileKey, app.id, text, "Черновик результата")
        val photo = byteArrayOf(1, 3, 5, 7, 9)
        val attachment = repository.addDraftAttachment(profileKey, app.id, "image/jpeg", photo)
        val operation = repository.enqueueProgress(profileKey, app, text)
        val encryptedFile = java.io.File(attachment.encryptedPath)
        assertTrue(encryptedFile.exists())
        assertFalse(photo.contentEquals(encryptedFile.readBytes()))
        val databaseBytes = context.getDatabasePath("urbelyx-staff-offline-secure.db").readBytes()
        assertFalse("SQLite plaintext header is absent", databaseBytes.take(16).toByteArray().contentEquals("SQLite format 3\u0000".toByteArray()))
        assertFalse("address canary is absent from raw DB", databaseBytes.toString(Charsets.ISO_8859_1).contains("Sensitive Street 11"))

        OfflineDatabase.clearInstanceForTests()
        repository = WorkerOfflineRepository(context)
        assertEquals("запись уже в очереди, в поле её нет", "", repository.draft(profileKey, app.id)?.progressText)
        assertEquals("Черновик результата", repository.draft(profileKey, app.id)?.completionText)
        assertEquals(text, repository.operation(operation.operationId)?.payload)
        assertEquals(operation.operationId, repository.nextReadyOperation(profileKey)?.operationId)
        val restored = repository.attachment(attachment.attachmentId)!!
        assertArrayEquals(photo, repository.attachmentStore.read(profileKey, restored.attachmentId, restored.encryptedPath))
        assertNull(repository.cachedApplication("another-profile", app.id))
    }

    @Test fun completionReviewKeepsOneStableDecisionKeyAcrossDatabaseReopen() = kotlinx.coroutines.runBlocking {
        val first = repository.beginCompletionReview("staff-profile", 704, 19, "return", "Укажите выполненные замеры.", seenVersion = 5)
        val same = repository.beginCompletionReview("staff-profile", 704, 19, "return", "Укажите выполненные замеры.", seenVersion = 6)
        assertEquals(5, repository.seenVersion(first.operationId))
        assertEquals(first.operationId, same.operationId)
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.beginCompletionReview("staff-profile", 704, 19, "accept", "") }
        }

        OfflineDatabase.clearInstanceForTests()
        repository = WorkerOfflineRepository(context)
        val restored = repository.pendingCompletionReview("staff-profile", 704)
        assertNotNull(restored)
        assertEquals(first.operationId, restored!!.operationId)
        assertEquals("return", restored.decision)
        assertEquals("Укажите выполненные замеры.", restored.note)
        repository.confirmCompletionReview(restored)
        assertNull(repository.pendingCompletionReview("staff-profile", 704))
    }

    @Test fun legacyPlaintextDatabaseMigratesWithoutDeletingDraftsOrOperationsEarly() = kotlinx.coroutines.runBlocking {
        val legacyName = "urbelyx-staff-offline.db"
        val legacyFile = context.getDatabasePath(legacyName)
        legacyFile.parentFile?.mkdirs()
        val legacy = PlainSQLiteDatabase.openOrCreateDatabase(legacyFile, null)
        try {
            listOf(
                "CREATE TABLE `worker_profile` (`profileKey` TEXT NOT NULL, `baseUrl` TEXT NOT NULL, `login` TEXT NOT NULL, `displayName` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`profileKey`))",
                "CREATE TABLE `worker_application_cache` (`profileKey` TEXT NOT NULL, `applicationId` INTEGER NOT NULL, `publicNumber` TEXT NOT NULL, `topic` TEXT NOT NULL, `priority` TEXT NOT NULL, `status` TEXT NOT NULL, `address` TEXT NOT NULL, `description` TEXT NOT NULL, `dueAt` TEXT NOT NULL, `departmentName` TEXT NOT NULL, `departmentPhone` TEXT NOT NULL, `completionReportState` TEXT NOT NULL, `completionResult` TEXT NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `cachedAt` INTEGER NOT NULL, PRIMARY KEY(`profileKey`, `applicationId`))",
                "CREATE TABLE `worker_draft` (`profileKey` TEXT NOT NULL, `applicationId` INTEGER NOT NULL, `progressText` TEXT NOT NULL, `completionText` TEXT NOT NULL, `revision` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`profileKey`, `applicationId`))",
                "CREATE TABLE `worker_attachment` (`attachmentId` TEXT NOT NULL, `profileKey` TEXT NOT NULL, `applicationId` INTEGER NOT NULL, `encryptedPath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sha256` TEXT NOT NULL, `byteCount` INTEGER NOT NULL, `state` TEXT NOT NULL, `remoteId` INTEGER, `operationId` TEXT, `error` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`attachmentId`))",
                "CREATE INDEX `index_worker_attachment_profileKey_applicationId` ON `worker_attachment` (`profileKey`, `applicationId`)",
                "CREATE UNIQUE INDEX `index_worker_attachment_operationId` ON `worker_attachment` (`operationId`)",
                "CREATE TABLE `worker_outbox` (`operationId` TEXT NOT NULL, `profileKey` TEXT NOT NULL, `applicationId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `payload` TEXT NOT NULL, `expectedStatus` TEXT NOT NULL, `attachmentId` TEXT, `state` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, `error` TEXT, PRIMARY KEY(`operationId`))",
                "CREATE INDEX `index_worker_outbox_profileKey_createdAt` ON `worker_outbox` (`profileKey`, `createdAt`)",
                "CREATE INDEX `index_worker_outbox_profileKey_applicationId_createdAt` ON `worker_outbox` (`profileKey`, `applicationId`, `createdAt`)",
                "CREATE TABLE `worker_outbox_dependency` (`operationId` TEXT NOT NULL, `dependsOnOperationId` TEXT NOT NULL, PRIMARY KEY(`operationId`, `dependsOnOperationId`))",
                "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)",
                "INSERT INTO room_master_table (id, identity_hash) VALUES(42, 'fc6b4c1ad552c6bf0f4f67c5437db979')",
            ).forEach(legacy::execSQL)
            legacy.execSQL("INSERT INTO worker_profile VALUES(?,?,?,?,?)", arrayOf(profileKey, "https://worker.test", "worker", "Worker", 1))
            legacy.execSQL("INSERT INTO worker_application_cache VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", arrayOf(profileKey, app.id, "QA-41", "Test", "normal", "in_progress", "Sensitive Street 11", "Sensitive request body", "", "JEU", "", "", "", "", "", 10L))
            legacy.execSQL("INSERT INTO worker_draft VALUES(?,?,?,?,?,?)", arrayOf(profileKey, app.id, "Migration keeps this progress draft", "Migration keeps this report", 2L, 11L))
            legacy.execSQL("INSERT INTO worker_outbox VALUES(?,?,?,?,?,?,?,?,?,?,?)", arrayOf("d039ee50-eec4-47db-af73-cf47392003d0", profileKey, app.id, "PROGRESS", "Migration operation body", "in_progress", null, "PENDING", 12L, 0, null))
            legacy.version = 1
        } finally { legacy.close() }

        OfflineDatabase.clearInstanceForTests()
        OfflineDatabase.prepare(context)
        repository = WorkerOfflineRepository(context)
        assertEquals("Migration keeps this report", repository.draft(profileKey, app.id)?.completionText)
        assertEquals("Migration operation body", repository.nextReadyOperation(profileKey)?.payload)
        assertFalse("plaintext source is removed only after verified copy", legacyFile.exists())
        val secureBytes = context.getDatabasePath("urbelyx-staff-offline-secure.db").readBytes()
        assertFalse(secureBytes.toString(Charsets.ISO_8859_1).contains("Sensitive Street 11"))
    }

    @Test fun interruptedPhotoRegistrationRecoversDurableFinalAndStagingFiles() = kotlinx.coroutines.runBlocking {
        val photo = byteArrayOf(9, 7, 5, 3, 1)
        val ids = listOf(java.util.UUID.randomUUID().toString(), java.util.UUID.randomUUID().toString())
        ids.forEachIndexed { index, id ->
            val path = repository.attachmentStore.pathFor(profileKey, id)
            repository.database.dao().insertAttachment(
                WorkerAttachmentEntity(id, profileKey, app.id, path, "image/jpeg", "", 0, "PREPARING", null, null, null, index.toLong()),
            )
            repository.attachmentStore.write(profileKey, id, photo)
            if (index == 1) {
                val target = java.io.File(path)
                assertTrue(target.renameTo(java.io.File(target.parentFile, "$id.staging")))
            }
        }
        OfflineDatabase.clearInstanceForTests()
        repository = WorkerOfflineRepository(context)
        repository.recoverPreparedAttachments()
        ids.forEach { id ->
            val restored = repository.attachment(id)!!
            assertEquals("DRAFT", restored.state)
            assertArrayEquals(photo, repository.attachmentStore.read(profileKey, id, restored.encryptedPath))
        }
    }

    @Test fun assignmentRefreshAndRevocationKeepDraftsPhotosAndOutboxForReconciliation() = kotlinx.coroutines.runBlocking {
        repository.saveDraftText(profileKey, app.id, "Progress survives", "Completion survives")
        val photo = repository.addDraftAttachment(profileKey, app.id, "image/jpeg", byteArrayOf(2, 4, 6))
        val operation = repository.enqueueProgress(profileKey, app, "Progress survives")
        val other = app.copy(id = 42L, publicNumber = "QA-42")
        repository.saveApplications(profileKey, listOf(other))
        assertEquals("STALE", repository.cachedApplicationEntry(profileKey, app.id)?.assignmentState)
        repository.markApplicationRevoked(profileKey, app.id)
        assertEquals("REVOKED", repository.cachedApplicationEntry(profileKey, app.id)?.assignmentState)
        // Запись ждёт отправки: что с ней делать, решит ядро.
        assertEquals(WorkerOfflineRepository.STATE_PENDING, repository.operation(operation.operationId)?.state)
        assertEquals("Completion survives", repository.draft(profileKey, app.id)?.completionText)
        assertTrue(java.io.File(photo.encryptedPath).exists())
    }

    @Test fun lostResponseAfterCommitReplaysSameUuidAndAppliesOnce() = kotlinx.coroutines.runBlocking {
        val operation = repository.enqueueProgress(profileKey, app, "Проверка идемпотентности")
        val gateway = CommitThenLoseResponseGateway(app)
        val processor = WorkerOutboxProcessor(repository, gateway, profileKey, "worker")
        assertEquals(PassResult.RETRY, processor.runPass())
        assertEquals(1, gateway.committedCount)
        assertEquals(WorkerOfflineRepository.STATE_UNKNOWN, repository.operation(operation.operationId)?.state)

        assertEquals(PassResult.COMPLETE, processor.runPass())
        assertEquals(1, gateway.committedCount)
        assertEquals(2, gateway.receivedOperationIds.size)
        assertEquals(operation.operationId, gateway.receivedOperationIds[0])
        assertEquals(operation.operationId, gateway.receivedOperationIds[1])
        assertEquals(WorkerOfflineRepository.STATE_ACKED, repository.operation(operation.operationId)?.state)
    }

    @Test fun http426LeavesOutboxCommandsUntouchedAtEveryRequestStageAndRetriesSameUuids() = kotlinx.coroutines.runBlocking {
        for (stage in listOf("me", "application", "operation")) {
            context.deleteDatabase("urbelyx-staff-offline.db")
            context.deleteDatabase("urbelyx-staff-offline-secure.db")
            OfflineDatabase.clearInstanceForTests()
            repository = WorkerOfflineRepository(context)
            profileKey = repository.saveProfile("https://worker.test", "worker", "Worker")
            repository.saveApplication(profileKey, app)
            val startApp = app.copy(id = 42L, publicNumber = "QA-42", status = "new")
            repository.saveApplication(profileKey, startApp)
            repository.enqueueStart(profileKey, startApp)
            repository.enqueueProgress(profileKey, app, "Сохранить отчёт")
            val photo = repository.addDraftAttachment(profileKey, app.id, "image/jpeg", byteArrayOf(1, 2, 3, 4))
            repository.enqueueCompletion(profileKey, app, "Работа выполнена")
            val operationIds = repository.database.dao().unresolvedOperationIds(profileKey, app.id) +
                repository.database.dao().unresolvedOperationIds(profileKey, startApp.id)
            if (stage == "me") assertTrue(repository.claim(operationIds.last()))
            val initial = operationIds.associateWith { id -> repository.operation(id)!! }
            val gateway = Http426Gateway(app, startApp, stage)
            val processor = WorkerOutboxProcessor(repository, gateway, profileKey, "worker")
            assertEquals("426 at $stage", PassResult.RETRY, processor.runPass())
            operationIds.forEach { id ->
                val after = repository.operation(id)
                assertEquals("state at $stage", initial[id]?.state, after?.state)
                assertEquals("attempts at $stage", initial[id]?.attempts, after?.attempts)
                assertEquals("error at $stage", initial[id]?.error, after?.error)
            }
            assertEquals("QUEUED", repository.attachment(photo.attachmentId)?.state)
            gateway.failAt = null
            assertEquals(PassResult.COMPLETE, processor.runPass())
            operationIds.forEach { id -> assertTrue("UUID $id was replayed", gateway.receivedIds.any { it == id || it == initial[id]?.attachmentId }) }
        }
    }

    @Test fun changedServerStatusBlocksQueuedMutationWithoutDroppingDraft() = kotlinx.coroutines.runBlocking {
        val operation = repository.enqueueStart(profileKey, app.copy(status = "new"))
        repository.saveDraftText(profileKey, app.id, "Сохранить до сверки", "Результат остается локально")
        val changed = app.copy(status = "awaiting_review")
        val gateway = CommitThenLoseResponseGateway(changed)
        val processor = WorkerOutboxProcessor(repository, gateway, profileKey, "worker")

        assertEquals(PassResult.COMPLETE, processor.runPass())
        assertEquals(0, gateway.committedCount)
        assertEquals(WorkerOfflineRepository.STATE_CONFLICT, repository.operation(operation.operationId)?.state)
        assertEquals("Результат остается локально", repository.draft(profileKey, app.id)?.completionText)
    }

    private class CommitThenLoseResponseGateway(private val current: WorkerApplication) : WorkerSyncGateway {
        var committedCount = 0
        val receivedOperationIds = mutableListOf<String>()
        private val receipts = mutableSetOf<String>()
        override fun me() = "worker"
        override fun application(id: Long) = ApplicationDetails(current, emptyList())
        override fun start(id: Long, operationId: String) = current
        override fun progress(id: Long, operationId: String, text: String, taskId: String): WorkerApplication {
            receivedOperationIds += operationId
            if (receipts.add(operationId)) committedCount++
            if (receivedOperationIds.size == 1) throw IOException("response lost after commit")
            return current.copy(updatedAt = "2026-11-03T00:00:00Z")
        }
        override fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray) = WorkerPhotoUploadResult(9001L, true)
        override fun complete(id: Long, operationId: String, text: String) = current.copy(status = "awaiting_review")
        override fun sendReport(id: Long, operationId: String, report: NewTaskReport) = Unit
        override fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray) = Unit
    }

    private class Http426Gateway(
        private val current: WorkerApplication,
        private val startApp: WorkerApplication,
        var failAt: String?,
    ) : WorkerSyncGateway {
        val receivedIds = mutableListOf<String>()
        private fun maybeFail(stage: String) {
            if (failAt == stage) { failAt = null; throw WorkerApiException(426, "Update required") }
        }
        override fun me(): String { maybeFail("me"); return "worker" }
        override fun application(id: Long): ApplicationDetails { maybeFail("application"); return ApplicationDetails(if (id == startApp.id) startApp else current, emptyList()) }
        override fun start(id: Long, operationId: String): WorkerApplication { receivedIds += operationId; maybeFail("operation"); return startApp.copy(status = "in_progress") }
        override fun progress(id: Long, operationId: String, text: String, taskId: String): WorkerApplication { receivedIds += operationId; maybeFail("operation"); return current }
        override fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult { receivedIds += operationId; maybeFail("operation"); return WorkerPhotoUploadResult(9002L, true) }
        override fun complete(id: Long, operationId: String, text: String): WorkerApplication { receivedIds += operationId; maybeFail("operation"); return current.copy(status = "awaiting_review") }
        override fun sendReport(id: Long, operationId: String, report: NewTaskReport) { receivedIds += operationId; maybeFail("operation") }
        override fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray) { receivedIds += photoId; maybeFail("operation") }
    }
}
