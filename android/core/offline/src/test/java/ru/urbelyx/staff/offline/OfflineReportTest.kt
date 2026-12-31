package ru.urbelyx.staff.offline

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.NewTaskReport
import ru.urbelyx.staff.network.TaskWait
import ru.urbelyx.staff.network.WaitReason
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

    /** Прежняя сборка сохранила снимок не тем видом, приложение обновили: отчёт не должен остаться без фото. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun photoSavedByAnOlderBuildLeavesAsJpeg() = runBlocking {
        val webp = java.io.ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it)
        }.toByteArray()
        val id = "22222222-2222-4222-8222-222222222222"
        val stored = repository.attachmentStore.write(profile, id, webp)
        database.dao().insertAttachment(WorkerAttachmentEntity(id, profile, app.id, stored.path, "image/webp", stored.sha256, stored.byteCount, "DRAFT", null, null, null, 1))
        repository.enqueueCompletion(profile, app, "Заменил кран", performedAt = 1_000L)
        val core = FakeCore(app)
        assertEquals(PassResult.COMPLETE, run(core))
        val (type, bytes) = core.photoFiles.single()
        assertEquals("image/jpeg", type)
        assertEquals(listOf(0xFF, 0xD8, 0xFF), bytes.take(3).map { it.toInt() and 0xFF })
    }

    private suspend fun postpone(note: String = "Жду кран") = repository.enqueueWait(profile, app, WaitReason.MATERIAL, "2030-01-05", note, "Отложить №41 до 5 января")

    @Test fun postponedWithoutConnectionReachesCoreOnce() = runBlocking {
        val first = postpone()
        assertEquals("вторая не добавляется", first.operationId, postpone("Другое").operationId)
        val item = repository.observePendingSummary(profile).first().decisionFor(41)!!
        assertEquals(PendingItem.Kind.TASK_WAIT to "Отложить №41 до 5 января", item.kind to item.label)
        assertTrue("в пояснении могла быть опасность", item.saidWords)
        val core = FakeCore(app).apply { loseAnswers = 1 }
        assertEquals(PassResult.RETRY, run(core))
        assertEquals(PassResult.COMPLETE, run(core))
        assertEquals(listOf(first.operationId, first.operationId), core.operations)
        assertEquals("2030-01-05", repository.cachedApplication(profile, 41)?.wait?.until)
    }

    /** Пока связи не было, заявку отложил мастер: чужое решение не перезаписываем, а «Начать» за отказом не застревает. */
    @Test fun changedWaitIsNotOverwrittenAndDoesNotHoldTheWork() = runBlocking {
        postpone()
        kotlinx.coroutines.delay(5)
        repository.enqueueStart(profile, app)
        val core = FakeCore(app.copy(wait = TaskWait("resident", "2030-02-01")))
        assertEquals(PassResult.COMPLETE, run(core))
        assertTrue(core.operations.isEmpty())
        assertEquals(listOf("WAIT" to "CONFLICT", "START" to "ACKED"), states())
        val refused = repository.observePendingSummary(profile).first().items.single()
        assertEquals("Жду кран", refused.text)
        repository.removeRefused(refused.operationId)
        assertTrue(repository.observePendingSummary(profile).first().isEmpty)
    }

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

    /** Набрал без сети «Пахнет газом», а заявку тем временем передали, сдали или вернули: решает ядро, слова в телефоне не остаются. */
    @Test fun noteReachesTheCoreWhateverHappenedToTheTask() = runBlocking {
        repository.enqueueProgress(profile, app, "Пахнет газом")
        val core = FakeCore(app).apply { taskGone = true }
        run(core); run(core)
        assertEquals(listOf("note:Пахнет газом"), core.log)
        assertEquals(listOf("11111111-1111-4111-8111-111111111111"), core.notes)
        assertEquals("ACKED", states().single { it.first == "PROGRESS" }.second)
        assertEquals("REVOKED", repository.cachedApplicationEntry(profile, app.id)?.assignmentState)
    }

    /** Запись в очереди, поле пустое: второй раз её случайно не отправить. Начатый отчёт остаётся. */
    @Test fun queuedNoteLeavesTheField() = runBlocking {
        repository.saveDraftText(profile, app.id, "Жду прокладку", "Заменил")
        val note = repository.enqueueProgress(profile, app.copy(status = "in_progress"), "Жду прокладку")
        assertEquals("Жду прокладку", note.payload)
        assertEquals("" to "Заменил", repository.draft(profile, app.id)!!.let { it.progressText to it.completionText })
    }

    @Test fun refusedStartDoesNotHoldTheNote() = runBlocking {
        repository.enqueueProgress(profile, app, "Пахнет газом")
        val core = FakeCore(app).apply { refuseStart = true }
        run(core)
        assertEquals(listOf("note:Пахнет газом"), core.log)
        assertEquals(listOf("START" to "CONFLICT", "PROGRESS" to "ACKED"), states())
    }

    @Test fun noteIsSentForAnyStatusAndRefusalKeepsTheReason() = runBlocking {
        val working = app.copy(status = "in_progress")
        repository.enqueueProgress(profile, working, "Жду прокладку")
        run(FakeCore(app.copy(status = "awaiting_review")).apply { refuse = "Отчёт можно добавить только к задаче в работе" })
        val op = database.dao().allOperations().single()
        assertEquals(listOf("CONFLICT", "Отчёт можно добавить только к задаче в работе"), listOf(op.state, op.error))
    }

    /** Заявку передали, ядро отказало, но слова об опасности сохранило: запись дошла. Отчёт с тем же признаком не принят, обычная запись не сохранена. */
    @Test fun heardNoteOfATransferredTaskIsNotShownAsUnsent() = runBlocking {
        val working = app.copy(status = "in_progress")
        fun refused(heard: Boolean) = FakeCore(app).apply { refusal = WorkerApiException(404, "Заявка передана", "task_transferred", dangerHeard = heard) }
        repository.saveApplication(profile, working)
        repository.enqueueProgress(profile, working, "Пахнет газом")
        assertEquals(PassResult.COMPLETE, run(refused(true)))
        assertEquals(listOf("PROGRESS" to "ACKED"), states())
        assertEquals("REVOKED", repository.cachedApplicationEntry(profile, app.id)?.assignmentState)
        repository.enqueueProgress(profile, working, "Жду прокладку")
        run(refused(false))
        assertEquals(listOf("ACKED", "CONFLICT"), states().map { it.second })
        repository.enqueueCompletion(profile, working, "Пахнет газом, ушёл")
        run(refused(true))
        assertEquals("CONFLICT", states().single { it.first == "COMPLETE" }.second)
    }

    /** Карточки уже нет: набранный текст виден в строке, строку можно убрать. Ждущее отправки и отчёт с фото так не убрать. */
    @Test fun refusedNoteCanBeReadAndRemoved() = runBlocking {
        val working = app.copy(status = "in_progress")
        suspend fun items() = repository.observePendingSummary(profile).first().items
        val note = repository.enqueueProgress(profile, working, "Жду прокладку")
        repository.removeRefused(note.operationId)
        assertEquals("ещё уйдёт сама", listOf(false), items().map { it.removable })
        run(FakeCore(app).apply { refusal = WorkerApiException(404, "Заявка передана", "task_transferred") })
        assertEquals(listOf<Any?>("Жду прокладку", true, "Заявка передана"), items().single().let { listOf(it.text, it.removable, it.problem) })
        repository.removeRefused(note.operationId)
        assertTrue(items().isEmpty())
        val report = repository.enqueueCompletion(profile, working, "Заменил кран")
        run(FakeCore(app).apply { refuse = "Отчёт уже отправлен" })
        repository.removeRefused(report.operationId)
        assertEquals(listOf<Any?>("Заменил кран", false), items().single().let { listOf(it.text, it.removable) })
    }

    @Test fun lostAnswerRepeatsSameNote() = runBlocking {
        repository.enqueueProgress(profile, app.copy(status = "in_progress"), "Пахнет газом")
        val core = FakeCore(app).apply { loseAnswers = 1 }
        assertEquals(PassResult.RETRY, run(core))
        assertEquals(PassResult.COMPLETE, run(core))
        assertEquals(2, core.operations.size)
        assertEquals(1, core.operations.distinct().size)
        assertEquals("ACKED", states().single().second)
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

    private val secretSeen = """{"taskId":"11111111-1111-4111-8111-111111111111","seen":{"title":"Течь у Петровой","workTypeTitle":"Течь","address":{"text":"ул. Учебная, 1","premise":"77","entrance":"3"},"description":"Петрова просит срочно"}}"""
    private val secret = app.copy(
        topic = "Течь у Петровой", address = "ул. Учебная, 1, подъезд 3, кв. 77", description = "Петрова просит срочно",
        completionReviewNote = "Петрова не согласна", completionResult = "Сделано у Петровой", seenContent = secretSeen,
    )

    /** Всё, что лежит в базе телефона по заявкам: карточки, запомненное содержание, очередь отчётов. */
    private suspend fun stored() = listOf(
        database.dao().allApplications(), database.dao().metadata("seen_content:$profile:${app.id}"), database.dao().allOperations().map { it.payload },
    ).toString()

    private suspend fun assertNoResidentData() = stored().let { text ->
        listOf("Петров", "кв. 77", "premise", "подъезд").forEach { assertTrue("осталось «$it»: $text", it !in text) }
    }

    @Test fun reassignedTaskKeepsReportButLosesResidentData() = runBlocking {
        repository.saveApplication(profile, secret)
        photo(1)
        repository.enqueueCompletion(profile, secret, "Заменил кран")
        repository.markApplicationRevoked(profile, app.id)
        val row = repository.cachedApplicationEntry(profile, app.id)!!
        assertEquals(listOf("REVOKED", "Течь", "ул. Учебная, 1", ""), listOf(row.assignmentState, row.topic, row.address, row.description))
        assertEquals("Заменил кран", repository.draft(profile, app.id)?.completionText)
        // Отчёт составлен до передачи: уходит ровно тем, чем был, со снимком, а после ответа сервера копии нет и в очереди.
        val core = FakeCore(app).apply { taskGone = true }
        assertEquals(PassResult.COMPLETE, run(core))
        assertEquals("Петрова просит срочно", org.json.JSONObject(core.reports.single().seen).getString("description"))
        assertEquals(2, core.log.size)
        assertNoResidentData()
    }

    @Test fun residentPhoneStaysOnlyWhileTheTaskIsMine() = runBlocking {
        val key = "resident_phone:$profile:${app.id}"
        val open = app.copy(residentPhone = "+70000000001")
        repository.saveApplication(profile, open)
        assertEquals("+70000000001", repository.cachedApplication(profile, app.id)?.residentPhone)
        // Передали: номера нет ни на экране, ни в базе телефона.
        repository.markApplicationRevoked(profile, app.id)
        assertEquals("", repository.cachedApplication(profile, app.id)?.residentPhone)
        assertNull(database.dao().metadata(key))
        // Заявка пропала из списка: то же самое.
        repository.saveApplications(profile, listOf(open))
        assertEquals("+70000000001", repository.cachedApplication(profile, app.id)?.residentPhone)
        repository.saveApplications(profile, emptyList())
        assertNull(database.dao().metadata(key))
        // Ядро перестало отдавать номер: сохранённый не остаётся.
        repository.saveApplication(profile, open)
        repository.saveApplication(profile, app)
        assertNull(database.dao().metadata(key))
    }

    @Test fun waitingIsRememberedUntilItEnds() = runBlocking {
        val wait = ru.urbelyx.staff.network.TaskWait("material", "2030-12-30", "насос", "Пётр")
        suspend fun saved() = repository.cachedApplicationEntry(profile, app.id)?.let { repository.withWait(it).wait }
        repository.saveApplication(profile, app.copy(wait = wait))
        assertEquals(wait, saved())
        assertEquals(wait, repository.cachedApplication(profile, app.id)?.wait)
        repository.saveApplication(profile, app)
        assertNull("продолжили", saved())
        repository.saveApplications(profile, listOf(app.copy(wait = wait)))
        repository.markApplicationRevoked(profile, app.id)
        assertNull("передали другому", saved())
    }

    @Test fun reportWrittenAfterReassignmentStillFindsItsTask() = runBlocking {
        repository.saveApplication(profile, secret)
        repository.saveApplications(profile, emptyList())
        assertNoResidentData()
        val core = FakeCore(app).apply { taskGone = true }
        repository.enqueueCompletion(profile, repository.cachedApplication(profile, app.id)!!, "Заменил кран")
        run(core)
        assertEquals("11111111-1111-4111-8111-111111111111", core.reports.single().taskId)
        assertEquals("", core.reports.single().seen)
    }

    /** Снятая заявка остаётся в списке, только пока на телефоне есть неотправленное. */
    @Test fun unsentWorkIsTextPhotoOrQueuedAction() = runBlocking {
        assertEquals(emptySet<Long>(), repository.unsentWork(profile))
        repository.enqueueCompletion(profile, app, "Заменил кран", performedAt = 1_000L)
        assertEquals(setOf(app.id), repository.unsentWork(profile))
        assertEquals(PassResult.COMPLETE, run(FakeCore(app)))
        assertEquals("текст отправленного отчёта в черновике не в счёт", emptySet<Long>(), repository.unsentWork(profile))
        photo(1)
        assertEquals(setOf(app.id), repository.unsentWork(profile))
        repository.saveDraftText(profile, 42, "", "Начал писать")
        assertEquals(setOf(app.id, 42L), repository.unsentWork(profile))
    }

    @Test fun taskThatCameBackIsShownInFullAgain() = runBlocking {
        repository.saveApplication(profile, secret)
        repository.markApplicationRevoked(profile, app.id)
        repository.saveApplications(profile, emptyList())
        assertEquals("REVOKED", repository.cachedApplicationEntry(profile, app.id)?.assignmentState)
        repository.saveApplications(profile, listOf(secret))
        val row = repository.cachedApplicationEntry(profile, app.id)!!
        assertEquals(listOf("ACTIVE", secret.address), listOf(row.assignmentState, row.address))
        assertEquals(secretSeen, database.dao().metadata("seen_content:$profile:${app.id}"))
    }

    @Test fun dataLeftByPreviousAppVersionIsRemovedOnNextRefresh() = runBlocking {
        database.dao().saveApplication(secret.toCache(profile).copy(assignmentState = "STALE"))
        database.dao().deleteMetadata("seen_content:$profile:${app.id}")
        repository.saveApplications(profile, emptyList())
        assertNoResidentData()
        assertEquals("Заявка", repository.cachedApplicationEntry(profile, app.id)?.topic)
    }

    @Test fun electricianKeepsResultFormWithoutDebtorData() = runBlocking {
        val work = ru.urbelyx.staff.network.FieldWork("cutoff", "Отключить", "Петрова", 9_876.0, 5, null, null, null, null, false, true, true,
            ru.urbelyx.staff.network.FieldWork.DEFAULT_OUTCOMES, null)
        repository.saveApplication(profile, secret.copy(fieldWork = work))
        repository.markApplicationRevoked(profile, app.id)
        assertNoResidentData()
        val left = repository.cachedApplication(profile, app.id)!!.fieldWork!!
        assertNull(left.debt)
        assertTrue(left.requiresSealNumber)
    }

    @Test fun onlyStreetAndHouseRemain() {
        mapOf(
            "ул. Учебная, 1, подъезд 3, кв. 77" to "ул. Учебная, 1", "ул. Учебная, 12а кв 5" to "ул. Учебная, 12а",
            "ул. Учебная 12, 2 подъезд, 3 этаж" to "ул. Учебная 12", "ул. Учебная, 5-12" to "ул. Учебная, 5",
            "ул. Учебная, 5, домофон 12, тел. +7 900" to "ул. Учебная, 5", "п. Учебный, ул. Подгорная, 7/1" to "п. Учебный, ул. Подгорная, 7/1",
            "" to "",
        ).forEach { (full, short) -> assertEquals(short, ResidentPrivacy.streetAndHouse(full)) }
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
        val photoFiles = mutableListOf<Pair<String, ByteArray>>()
        val operations = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var refuseStart = false
        var refusal: WorkerApiException? = null

        private fun answer() { if (loseAnswers > 0) { loseAnswers--; throw IOException("ответ потерян") } }
        override fun me() = "worker"
        override fun application(id: Long) = if (taskGone) throw WorkerApiException(404, "Передана", "task_transferred") else ApplicationDetails(app, emptyList())
        override fun start(id: Long, operationId: String): WorkerApplication {
            if (refuseStart) throw WorkerApiException(409, "Заявку уже изменили", "stale_version")
            return app.copy(status = "in_progress")
        }
        override fun progress(id: Long, operationId: String, text: String, taskId: String): WorkerApplication? {
            refusal?.let { throw it }
            refuse?.let { throw WorkerApiException(409, it, "wrong_status") }
            log += "note:$text"; notes += taskId; operations += operationId
            answer()
            return if (taskGone) null else app
        }
        override fun wait(id: Long, operationId: String, reason: WaitReason?, until: String, note: String): WorkerApplication {
            operations += operationId
            answer()
            return app.copy(wait = reason?.let { TaskWait(it.code, until, note) })
        }
        override fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult = error("фото отчёта идёт в отчёт")
        override fun complete(id: Long, operationId: String, text: String): WorkerApplication = error("прежний способ не используется")
        override fun sendReport(id: Long, operationId: String, report: NewTaskReport) {
            refusal?.let { throw it }
            refuse?.let { throw WorkerApiException(409, it, "report_exists") }
            log += "report"; reports += report; operations += operationId
            answer()
        }
        override fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray) {
            check(reports.any { it.id == reportId && photoId in it.photoIds })
            log += "photo:$photoId"; photoFiles += mimeType to bytes
            answer()
        }
    }
}
