package ru.urbelyx.staff.offline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.NEW_TASK_PATH
import ru.urbelyx.staff.network.SavedNewTask
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException

class StaffCommandProcessorTest {
    private val key = "profile-1"

    private class FakeStore : StaffPendingStore {
        val assignments = mutableListOf<PendingStaffAssignmentEntity>()
        val reviews = mutableListOf<PendingCompletionReviewEntity>()
        override suspend fun pendingAssignments(profileKey: String) = assignments.filter { it.profileKey == profileKey }
        override suspend fun pendingReviews(profileKey: String) = reviews.filter { it.profileKey == profileKey }
        override suspend fun clearAssignment(operation: PendingStaffAssignmentEntity) { assignments.removeAll { it.operationId == operation.operationId } }
        override suspend fun failAssignment(operation: PendingStaffAssignmentEntity, reason: String) {
            assignments.replaceAll { if (it.operationId == operation.operationId) it.copy(error = reason) else it }
        }
        override suspend fun clearReview(operation: PendingCompletionReviewEntity) { reviews.removeAll { it.operationId == operation.operationId } }
        override suspend fun failReview(operation: PendingCompletionReviewEntity, reason: String) {
            reviews.replaceAll { if (it.operationId == operation.operationId) it.copy(error = reason) else it }
        }
        val aiDecisions = mutableListOf<PendingAiDecisionEntity>()
        override suspend fun pendingAiDecisions(profileKey: String) = aiDecisions.filter { it.profileKey == profileKey }
        override suspend fun clearAiDecision(decision: PendingAiDecisionEntity) { aiDecisions.removeAll { it.suggestionId == decision.suggestionId } }
        val commands = mutableListOf<PendingStaffCommandEntity>()
        override suspend fun pendingCommands(profileKey: String) = commands.filter { it.profileKey == profileKey }
        override suspend fun clearCommand(command: PendingStaffCommandEntity) { commands.removeAll { it.operationId == command.operationId } }
        override suspend fun failCommand(command: PendingStaffCommandEntity, reason: String) {
            commands.replaceAll { if (it.operationId == command.operationId) it.copy(error = reason) else it }
        }
    }

    private class FakeGateway(var userId: Long = 7, var failure: Exception? = null, val refuse: Map<String, WorkerApiException> = emptyMap()) : StaffSyncGateway {
        val sent = mutableListOf<String>()
        override fun meUserId(): Long { failure?.let { throw it }; return userId }
        override fun assign(applicationId: Long, assigneeUserId: Long, operationId: String) { refuse[operationId]?.let { throw it }; sent += operationId }
        override fun review(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String) { refuse[operationId]?.let { throw it }; sent += operationId }
        override fun command(method: String, path: String, body: String, operationId: String) { refuse[operationId]?.let { throw it }; sent += "$method $path $operationId" }
        override fun decideAi(suggestionId: Long, accept: Boolean) { refuse["ai$suggestionId"]?.let { throw it }; sent += "ai$suggestionId:${if (accept) "yes" else "no"}" }
    }

    private fun assignment(op: String, app: Long = 1, error: String? = null) = PendingStaffAssignmentEntity(key, app, 42, op, createdAt = app, error = error)
    private fun review(op: String, app: Long = 2, decision: String = "accept") = PendingCompletionReviewEntity(key, app, 9, decision, if (decision == "return") "нет фото" else "", op, app, null)

    @Test fun sendsEverythingWithTheStoredKeysAndClearsIt() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1"); reviews += review("r1") }
        val gateway = FakeGateway()
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf("a1", "r1"), gateway.sent)
        assertTrue(store.assignments.isEmpty() && store.reviews.isEmpty())
    }

    /** Просят подтвердить вход: это не отказ в действиях, очередь ждёт целиком. */
    @Test fun closedSignInIsNotARefusalOfTheCommands() = runBlocking {
        listOf("password_change_required", "device_approval_required", "second_factor_required").forEach { code ->
            val store = FakeStore().apply { assignments += assignment("a1"); reviews += review("r1") }
            val gateway = FakeGateway(refuse = mapOf("a1" to WorkerApiException(403, "Подтвердите вход", code = code)))
            assertEquals(code, PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7).runPass())
            assertNull(store.assignments.single().error)
            assertNull(store.reviews.single().error)
        }
    }

    @Test fun aReviewIsSentWithTheVersionThePersonSaw() = runBlocking {
        val seen = mutableListOf<Int?>()
        val reviews = mutableListOf(review("r1"), review("r2", app = 3))
        val store = object : StaffPendingStore by FakeStore() {
            override suspend fun pendingReviews(profileKey: String) = reviews.toList()
            override suspend fun clearReview(operation: PendingCompletionReviewEntity) { reviews.remove(operation) }
            override suspend fun seenVersion(operationId: String): Int? = if (operationId == "r1") 4 else null
        }
        val gateway = object : StaffSyncGateway by FakeGateway() {
            override fun reviewSeen(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String, seenVersion: Int?) { seen += seenVersion }
        }
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf(4, null), seen)
        assertTrue(reviews.isEmpty())
    }

    @Test fun aiAnswersGoAfterStaffCommandsAndEveryServerVerdictIsFinal() = runBlocking {
        val store = FakeStore().apply {
            aiDecisions += PendingAiDecisionEntity(key, 11, 50, accept = true, createdAt = 1)
            aiDecisions += PendingAiDecisionEntity(key, 12, 51, accept = false, createdAt = 2)
            aiDecisions += PendingAiDecisionEntity(key, 13, 52, accept = true, createdAt = 3)
        }
        // 13 was already decided by someone else (409): nothing to keep for the employee.
        val gateway = FakeGateway(refuse = mapOf("ai13" to WorkerApiException(409, "Подсказка уже решена")))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf("ai11:yes", "ai12:no"), gateway.sent)
        assertTrue(store.aiDecisions.isEmpty())
    }

    @Test fun moduleCommandsKeepTheirKeyAndARefusalStaysVisible() = runBlocking {
        val store = FakeStore().apply {
            commands += PendingStaffCommandEntity("c1", key, "POST", "/workers/12/absence", "{}", "Отпуск: Иванов", createdAt = 1)
            commands += PendingStaffCommandEntity("c2", key, "POST", "/workers/12/transfer", "{}", "Передача заявок", createdAt = 2)
        }
        val gateway = FakeGateway(refuse = mapOf("c2" to WorkerApiException(400, "Получатель не работает в этом ЖЭУ")))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf("POST /workers/12/absence c1"), gateway.sent)
        assertEquals("c2", store.commands.single().operationId)
        assertTrue(store.commands.single().error!!.contains("ЖЭУ"))
    }

    private class NewTaskStore(command: PendingStaffCommandEntity) : StaffPendingStore by FakeStore() {
        var command: PendingStaffCommandEntity? = command
        var sure = false
        override suspend fun pendingCommands(profileKey: String) = listOfNotNull(command)
        override suspend fun clearCommand(command: PendingStaffCommandEntity) { this.command = null }
        override suspend fun failCommand(command: PendingStaffCommandEntity, reason: String) { this.command = this.command!!.copy(error = reason) }
        override suspend fun confirmed(operationId: String) = sure
        override suspend fun saveCommandBody(command: PendingStaffCommandEntity, body: String) { this.command = this.command!!.copy(body = body) }
    }

    /** Часы телефона спешат на час: ядро всё равно узнаёт, что житель сообщил два часа назад, а повтор уходит тем же содержимым. */
    @Test fun newTaskTellsWhenTheResidentCalledAndRepeatsTheSameBody() = runBlocking {
        val hour = 3_600_000L
        val created = 1_900_000_000_000L
        val store = NewTaskStore(PendingStaffCommandEntity("n1", key, "POST", NEW_TASK_PATH, SavedNewTask("""{"title":"Течь"}""", "{}", sent = false).encode(), "Новая заявка", created))
        val bodies = mutableListOf<String>()
        var lose = true
        val gateway = object : StaffSyncGateway by FakeGateway() {
            override fun clockAheadMs() = hour
            override fun command(method: String, path: String, body: String, operationId: String) { bodies += SavedNewTask.decode(body).request; if (lose) throw IOException("ответ потерян") }
        }
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7, now = { created + 2 * hour }).runPass())
        lose = false
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7, now = { created + 3 * hour }).runPass())
        assertNull(store.command)
        assertEquals(java.time.Instant.ofEpochMilli(created - hour).toString(), org.json.JSONObject(bodies.first()).getString("receivedAt"))
        assertEquals(bodies.first(), bodies.last())
    }

    /** Первая попытка сорвалась сразу после набора: время набора всё равно уходит, и повтор через три минуты его не меняет. */
    @Test fun failedFirstTryKeepsTheTimeOfTheCall() = runBlocking {
        val created = 1_900_000_000_000L
        val store = NewTaskStore(PendingStaffCommandEntity("n1", key, "POST", NEW_TASK_PATH, SavedNewTask("{}", "{}", sent = false).encode(), "Новая заявка", created))
        val bodies = mutableListOf<String>()
        val gateway = object : StaffSyncGateway by FakeGateway() {
            override fun command(method: String, path: String, body: String, operationId: String) {
                bodies += SavedNewTask.decode(body).request
                if (bodies.size == 1) throw WorkerApiException(403, "Подтвердите телефон", "device_approval_required")
            }
        }
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7, now = { created + 2_000 }).runPass())
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7, now = { created + 180_000 }).runPass())
        assertEquals(java.time.Instant.ofEpochMilli(created).toString(), org.json.JSONObject(bodies.last()).getString("receivedAt"))
        assertEquals(bodies.first(), bodies.last())
    }

    /** После «Исправить» заявка легла в очередь заново, а житель сообщил ещё в первый раз. */
    @Test fun correctedTaskKeepsTheFirstTime() = runBlocking {
        val first = 1_900_000_000_000L
        val store = NewTaskStore(PendingStaffCommandEntity("n2", key, "POST", NEW_TASK_PATH, SavedNewTask("{}", "{}", sent = false, typedAt = first).encode(), "Новая заявка", first + 600_000))
        val bodies = mutableListOf<String>()
        val gateway = object : StaffSyncGateway by FakeGateway() {
            override fun command(method: String, path: String, body: String, operationId: String) { bodies += SavedNewTask.decode(body).request }
        }
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7, now = { first + 700_000 }).runPass())
        assertEquals(java.time.Instant.ofEpochMilli(first).toString(), org.json.JSONObject(bodies.single()).getString("receivedAt"))
    }

    /** Заявка ждала сутки: её могли завести без нас, поэтому сама не уходит. */
    @Test fun oldNewTaskWaitsForThePerson() = runBlocking {
        val store = NewTaskStore(PendingStaffCommandEntity("n1", key, "POST", NEW_TASK_PATH, SavedNewTask("{}", "{}", sent = false).encode(), "Новая заявка", 0))
        val gateway = FakeGateway()
        val late = StaffCommandProcessor(store, gateway, key, 7, now = { 25 * 3_600_000L })
        assertEquals(PassResult.COMPLETE, late.runPass())
        assertEquals(PendingSummary.NEW_TASK_HELD, store.command!!.error)
        assertTrue(gateway.sent.isEmpty())
        store.sure = true
        store.command = store.command!!.copy(error = null)
        assertEquals(PassResult.COMPLETE, late.runPass())
        assertEquals(1, gateway.sent.size)
    }

    @Test fun aiAnswerWaitsForTheNetwork() = runBlocking {
        val store = FakeStore().apply { aiDecisions += PendingAiDecisionEntity(key, 11, 50, accept = true, createdAt = 1) }
        val gateway = FakeGateway(refuse = mapOf("ai11" to WorkerApiException(503, "Нет связи с сервером")))
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(1, store.aiDecisions.size)
    }

    @Test fun noNetworkKeepsCommandsForTheNextTry() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1") }
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, FakeGateway(failure = IOException("offline")), key, 7).runPass())
        assertEquals(1, store.assignments.size)
        assertNull(store.assignments.single().error)
    }

    @Test fun updateRequiredLeavesCommandsUntouched() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1") }
        val gateway = FakeGateway(refuse = mapOf("r1" to WorkerApiException(426, "Обновите приложение")))
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertNull(store.reviews.single().error)
    }

    @Test fun conflictIsKeptWithAPlainReasonAndTheRestStillGoes() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1", 1); assignments += assignment("a2", 3); reviews += review("r1") }
        val gateway = FakeGateway(refuse = mapOf("a1" to WorkerApiException(409, "Заявку уже назначил Сидоров")))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf("a2", "r1"), gateway.sent)
        assertEquals("a1", store.assignments.single().operationId)
        assertTrue(store.assignments.single().error!!.contains("Сидоров"))
    }

    @Test fun refusalTellsThatDangerWordsWereHeard() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1", decision = "return"); reviews += review("r2", app = 3, decision = "return") }
        val gateway = FakeGateway(refuse = mapOf(
            "r1" to WorkerApiException(409, "Работник прислал новый отчёт. ${WorkerApiException.HEARD}", "stale_report", dangerHeard = true),
            "r2" to WorkerApiException(404, "Не найдена", "not_found", dangerHeard = true),
        ))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertTrue(store.reviews.all { it.error!!.endsWith(WorkerApiException.HEARD) })
    }

    @Test fun refusalOfARepeatDoesNotPromiseASignal() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1", app = 3, decision = "return") }
        val gateway = FakeGateway(refuse = mapOf("r1" to WorkerApiException(404, "Не найдена. ${WorkerApiException.HEARD_BEFORE}", "not_found")))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        val said = store.reviews.single().error!!
        assertTrue(said.contains("напишите о ней ещё раз") && WorkerApiException.HEARD !in said)
    }

    @Test fun refusedCommandsAreNotResentAutomatically() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1", error = "уже назначено") }
        val gateway = FakeGateway()
        StaffCommandProcessor(store, gateway, key, 7).runPass()
        assertTrue(gateway.sent.isEmpty())
    }

    @Test fun anotherEmployeeOnThePhoneSendsNothing() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1") }
        val gateway = FakeGateway(userId = 8)
        assertEquals(PassResult.PROFILE_MISMATCH, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertTrue(gateway.sent.isEmpty())
        assertEquals(1, store.assignments.size)
    }

    /** Мастер решал без сети, а право на одно из действий закончилось: отказ касается только этого действия. */
    @Test fun refusedRightStopsOnlyItsOwnCommand() = runBlocking {
        val store = FakeStore().apply {
            assignments += assignment("a1", 1); assignments += assignment("a2", 3)
            reviews += review("r1", app = 4); reviews += review("r2", app = 5, decision = "return")
            aiDecisions += PendingAiDecisionEntity(key, 11, 50, accept = true, createdAt = 1)
            aiDecisions += PendingAiDecisionEntity(key, 12, 51, accept = true, createdAt = 2)
            commands += PendingStaffCommandEntity("c1", key, "POST", "/workers/12/absence", "{}", "Отпуск", createdAt = 1)
            commands += PendingStaffCommandEntity("c2", key, "POST", "/workers/13/absence", "{}", "Отпуск", createdAt = 2)
        }
        val denied = WorkerApiException(403, "Нет права на действие", "forbidden")
        val gateway = FakeGateway(refuse = mapOf(
            "a1" to denied, "r1" to WorkerApiException(403, "Свою работу принять нельзя: её должен принять другой ответственный", "own_work"),
            "ai11" to denied, "c1" to denied,
        ))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(listOf("a2", "r2", "ai12:yes", "POST /workers/13/absence c2"), gateway.sent)
        assertEquals("Не выполнено. Нет права на действие", store.assignments.single().error)
        assertTrue(store.reviews.single().error!!.contains("Свою работу принять нельзя"))
        assertEquals("c1", store.commands.single().operationId)
        assertTrue(store.commands.single().error != null && store.aiDecisions.isEmpty())
        // Следующий проход отказанное не повторяет.
        gateway.sent.clear()
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertTrue(gateway.sent.isEmpty())
    }

    @Test fun refusedRightTellsThatDangerWordsWereHeard() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1", decision = "return") }
        val gateway = FakeGateway(refuse = mapOf("r1" to WorkerApiException(403, "Нет права на действие. ${WorkerApiException.HEARD}", "forbidden", dangerHeard = true)))
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertTrue(store.reviews.single().error!!.endsWith(WorkerApiException.HEARD))
    }

    /** Закрыт сам вход: проверка в начале прохода останавливает отправку и ничего не помечает отказанным. */
    @Test fun closedAccountStopsBeforeTheFirstCommand() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1") }
        val gateway = FakeGateway(failure = WorkerApiException(403, "Доступ закрыт"))
        assertEquals(PassResult.AUTH_BLOCKED, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertTrue(gateway.sent.isEmpty())
        assertNull(store.assignments.single().error)
    }

    @Test fun onlyARefusedStaffRowCanBeRemoved() {
        val rows = PendingSummary.of(emptyList(), listOf(assignment("wait", 1), assignment("no", 2, error = "Не выполнено. Нет права на действие")),
            listOf(review("back", 3, "return").copy(error = "Не выполнено. Нет права на действие"), review("again", 4).copy(error = PendingSummary.REVIEW_FAILED))).items
        assertEquals(listOf("no", "back"), rows.filter { it.removable }.map { it.operationId })
        assertEquals("причину возврата больше прочитать негде", "нет фото", rows.first { it.operationId == "back" }.text)
    }

    @Test fun revokedSessionStopsWithoutLosingCommands() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1", decision = "return") }
        val gateway = FakeGateway(refuse = mapOf("r1" to WorkerApiException(401, "Сессия истекла")))
        assertEquals(PassResult.AUTH_BLOCKED, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals(1, store.reviews.size)
        assertNull(store.reviews.single().error)
    }

    /** Решение, на которое экран не дождался ответа, уходит само, а не ждёт «Повторить». */
    @Test fun unansweredReviewIsSentAgain() = runBlocking {
        val store = FakeStore().apply { reviews += review("r1").copy(error = PendingSummary.REVIEW_FAILED); reviews += review("r2", 8).copy(error = "Не выполнено. Нет права на действие") }
        val gateway = FakeGateway()
        assertEquals(PassResult.COMPLETE, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertEquals("отказ сам не повторяется", listOf("r2"), store.reviews.map { it.operationId })
    }

    @Test fun serverErrorRetriesLater() = runBlocking {
        val store = FakeStore().apply { assignments += assignment("a1") }
        val gateway = FakeGateway(refuse = mapOf("a1" to WorkerApiException(503, "Недоступно")))
        assertEquals(PassResult.RETRY, StaffCommandProcessor(store, gateway, key, 7).runPass())
        assertNull(store.assignments.single().error)
    }

    @Test fun summaryCombinesEveryRoleAndSeparatesProblems() {
        val worker = listOf(
            WorkerOutboxEntity("w1", key, 5, WorkerOfflineRepository.KIND_COMPLETE, "", "in_progress", null, WorkerOfflineRepository.STATE_PENDING, 1, 0, null),
            WorkerOutboxEntity("w2", key, 6, WorkerOfflineRepository.KIND_START, "", "new", null, WorkerOfflineRepository.STATE_CONFLICT, 2, 1, "Статус заявки изменился"),
            WorkerOutboxEntity("w3", key, 7, WorkerOfflineRepository.KIND_PROGRESS, "", "new", null, WorkerOfflineRepository.STATE_ACKED, 3, 1, null),
        )
        val summary = PendingSummary.of(worker, listOf(assignment("a1", 4, error = "уже назначено")), listOf(review("r1", 8, "return")))
        assertEquals(listOf("w1", "w2", "a1", "r1"), summary.items.map { it.operationId })
        assertEquals(2, summary.waiting)
        assertEquals(2, summary.problems)
        assertEquals(PendingItem.Kind.REVIEW_RETURN, summary.items.last().kind)
    }
}
