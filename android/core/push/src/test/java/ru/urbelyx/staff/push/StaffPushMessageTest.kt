package ru.urbelyx.staff.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffPushMessageTest {
    private fun data(vararg pairs: Pair<String, String>) = mapOf("lockText" to "Новая заявка", *pairs)

    @Test fun assignedOpensTheApplicationAndSharesTheKeyWithTheFifteenMinuteCheck() {
        val message = StaffPushMessage.parse(data("type" to "assigned", "channel" to "assigned", "screen" to "application",
            "title" to "Новая заявка № 2611-0042", "body" to "Протечка", "applicationId" to "42", "publicNumber" to "2611-0042"))!!
        assertEquals(StaffPushChannel.ASSIGNED, message.channel)
        assertEquals(42L, message.applicationId)
        assertEquals("assigned:42", message.pollingKey)
        assertEquals("assigned:42", message.notificationKey)
        assertTrue(message.channel.urgent)
    }

    @Test fun everyKindHasItsOwnChannelAndPollingKeysMatchNewWorkNotifications() {
        val expected = mapOf("power_job" to "assigned:7", "report_returned" to "returned:7", "unassigned" to "unassigned:7", "report_review" to "review:7")
        for ((type, key) in expected) assertEquals(key, StaffPushMessage.parse(data("type" to type, "applicationId" to "7"))!!.pollingKey)
        for (type in listOf("resident_handoff", "resident_reply", "incident", "transfer", "app_update")) {
            assertEquals(type, StaffPushChannel.forType(type).id)
            assertNull(StaffPushMessage.parse(data("type" to type, "applicationId" to "7"))!!.pollingKey)
        }
        assertEquals(StaffPushChannel.OTHER, StaffPushChannel.forType("something_new"))
        assertEquals(StaffPushChannel.entries.size, StaffPushChannel.entries.map { it.id }.toSet().size)
    }

    @Test fun residentHandoffCarriesOnlyASafeRequestId() {
        val message = StaffPushMessage.parse(data("type" to "resident_handoff", "screen" to "resident_chat", "requestId" to "req-1"))!!
        assertEquals("resident_chat", message.screen)
        assertEquals("req-1", message.requestId)
        assertEquals("", StaffPushMessage.parse(data("type" to "resident_handoff", "requestId" to "../../etc"))!!.requestId)
    }

    @Test fun residentChatMessageGoesToTheResidentRepliesChannelAndOpensTheChat() {
        val message = StaffPushMessage.parse(data("type" to "resident_chat_message", "channel" to "resident_reply", "screen" to "resident_chat", "requestId" to "15", "title" to "Сообщение жителя"))!!
        assertEquals(StaffPushChannel.RESIDENT_REPLY, message.channel)
        assertEquals("15", message.requestId)
        assertEquals("resident_chat_message::15", message.notificationKey)
        assertEquals(StaffPushChannel.OTHER, StaffPushMessage.parse(data("type" to "brand_new", "channel" to "unknown"))!!.channel)
    }

    @Test fun sessionRevokedIsSilentAndNeedsNoApplication() {
        val message = StaffPushMessage.parse(mapOf("type" to "session_revoked", "sessionKind" to "worker"))!!
        assertTrue(message.isSessionRevoked)
        assertEquals("worker", message.sessionKind)
        assertFalse(StaffPushMessage.parse(data("type" to "assigned"))!!.isSessionRevoked)
    }

    @Test fun brokenOrForeignMessagesAreIgnoredAndTextIsBounded() {
        assertNull(StaffPushMessage.parse(emptyMap()))
        assertNull(StaffPushMessage.parse(mapOf("type" to "<script>")))
        val message = StaffPushMessage.parse(mapOf("type" to "assigned", "applicationId" to "-5", "screen" to "evil", "title" to "x".repeat(500), "body" to "a\u0000b"))!!
        assertNull(message.applicationId)
        assertEquals("home", message.screen)
        assertEquals(120, message.title.length)
        assertEquals("a b", message.body)
        assertEquals("Новое рабочее событие", message.lockText)
    }

    @Test fun buildConfigWithoutKeysTurnsProvidersOff() {
        assertFalse(StaffPushConfig().firebaseConfigured)
        assertFalse(StaffPushConfig(firebaseAppId = "1:2:android:3", firebaseApiKey = "k").firebaseConfigured)
        assertTrue(StaffPushConfig("1:2:android:3", "key", "project", "123").firebaseConfigured)
        assertTrue(StaffPushConfig(ruStoreProjectId = "rs-1").ruStoreConfigured)
    }

    /** Ровно то, что шлёт ядро: server/src/modules/push/service/kinds.ts, pushData. */
    @Test fun corePushOpensTheTaskByItsNumber() {
        fun core(kind: String) = mapOf("type" to kind, "channel" to kind, "screen" to "task", "title" to "Новая заявка №577", "body" to "Канализация",
            "lockText" to "Новая заявка", "taskId" to "0b5e1c1e-7a5b-4d55-9a3e-5b7d0f4a1c22", "number" to "577", "sentAt" to "2026-12-21T06:00:00.000Z")
        val assigned = StaffPushMessage.parse(core("assigned"))!!
        assertEquals("application", assigned.screen)
        assertEquals(577L, assigned.applicationId)
        assertEquals(StaffPushChannel.ASSIGNED, assigned.channel)
        assertEquals("assigned:577", assigned.pollingKey)
        val returned = StaffPushMessage.parse(core("returned"))!!
        assertEquals(StaffPushChannel.REPORT_RETURNED, returned.channel)
        assertEquals("returned:577", returned.pollingKey)
        assertEquals("review:577", StaffPushMessage.parse(core("review"))!!.pollingKey)
        assertEquals(StaffPushChannel.INCIDENT, StaffPushMessage.parse(core("emergency"))!!.channel)
        assertEquals("application", StaffPushMessage.parse(core("escalated"))!!.screen)
    }

    /** Просьба и спор ведут к списку передач: заявку чужой службы ядро до согласия не покажет. */
    @Test fun handoverPushesOpenTheListAndResultsUseTheTransferChannel() {
        fun core(type: String, channel: String) = StaffPushMessage.parse(mapOf("type" to type, "channel" to channel, "screen" to "task", "title" to "Вам передают заявку №41",
            "taskId" to "0b5e1c1e-7a5b-4d55-9a3e-5b7d0f4a1c22", "number" to "41"))!!
        listOf("transfer_request", "transfer_dispute").forEach { type ->
            assertEquals("home", core(type, "escalated").screen)
            assertEquals(type, core(type, "escalated").type)
        }
        listOf("handover_moved", "handover_kept").forEach { type ->
            assertEquals("application", core(type, type).screen)
            assertEquals(StaffPushChannel.TRANSFER, core(type, type).channel)
        }
        assertEquals(StaffPushChannel.INCIDENT, core("handover_emergency", "handover_emergency").channel)
    }

    /** Запись исполнителя видит диспетчер: уведомление показывается и открывает заявку. */
    @Test fun workerNoteOpensTheTask() {
        val note = StaffPushMessage.parse(mapOf("type" to "task_note", "channel" to "task_note", "screen" to "task", "title" to "Запись по заявке №41",
            "taskId" to "0b5e1c1e-7a5b-4d55-9a3e-5b7d0f4a1c22", "number" to "41"))!!
        assertEquals("application", note.screen)
        assertEquals(41L, note.applicationId)
        assertEquals(StaffPushChannel.REPORT_REVIEW, note.channel)
        assertNull(note.pollingKey)
    }

    /** Пришёл день отложенной заявки: исполнителю в канал заявок, а нет его — руководителю в «Просрочки и назначения». */
    @Test fun returnDayOpensTheTask() {
        fun core(type: String) = StaffPushMessage.parse(mapOf("type" to type, "channel" to type, "screen" to "task", "title" to "Сегодня вернуться к заявке №41",
            "taskId" to "0b5e1c1e-7a5b-4d55-9a3e-5b7d0f4a1c22", "number" to "41"))!!
        assertEquals(StaffPushChannel.ASSIGNED, core("wait_over").channel)
        assertEquals(StaffPushChannel.ESCALATED, core("wait_over_away").channel)
        listOf("wait_over", "wait_over_away").forEach { assertEquals("application" to 41L, core(it).let { push -> push.screen to push.applicationId }) }
    }

    /** Предложение и его снятие: один номер уведомления, чтобы второе убрало первое. */
    @Test fun offerOpensOffersAndOfferClosedStaysSilent() {
        fun core(kind: String) = StaffPushMessage.parse(mapOf("type" to kind, "channel" to kind, "screen" to "offers", "title" to "Вам предложена заявка №41",
            "body" to "Течь", "lockText" to "Предложена заявка", "number" to "41"))!!
        val offer = core("offer")
        assertEquals("offers", offer.screen)
        assertEquals(StaffPushChannel.OFFER, offer.channel)
        assertTrue(offer.channel.urgent)
        assertEquals("offer:41", offer.notificationKey)
        assertFalse(offer.isOfferClosed)
        assertTrue(core("offer_closed").isOfferClosed)
    }

    /** Сигнал «никто не принял» и проверка раз в 15 минут говорят об одном: второй раз не звонит. */
    @Test fun dispatchSignalsShareTheKeyWithUnassigned() {
        for (type in listOf("not_accepted", "needs_manual")) {
            assertEquals("unassigned:9", StaffPushMessage.parse(data("type" to type, "channel" to "escalated", "number" to "9"))!!.pollingKey)
        }
    }

    @Test fun reportFromCoreOpensTheReportAndDoesNotReplaceTheReviewNotification() {
        val id = "3f2b8c1e-0000-4000-8000-000000000001"
        val waiting = StaffPushMessage.parse(data("type" to "report_review", "channel" to "report_review", "screen" to "report", "reportId" to id, "number" to "42"))!!
        assertEquals("report", waiting.screen)
        assertEquals(id, waiting.requestId)
        assertEquals(StaffPushChannel.REPORT_REVIEW, waiting.channel)
        assertNull(waiting.pollingKey)
        val review = StaffPushMessage.parse(data("type" to "review", "channel" to "review", "screen" to "task", "number" to "42"))!!
        assertEquals("review:42", review.pollingKey)
        assertFalse(waiting.notificationKey == review.notificationKey)
        assertEquals(StaffPushChannel.REPORT_RETURNED, StaffPushMessage.parse(data("type" to "report_rejected", "screen" to "report", "reportId" to id))!!.channel)
        assertEquals(StaffPushChannel.REPORT_RETURNED, StaffPushMessage.parse(data("type" to "report_confirm", "channel" to "returned", "screen" to "report", "reportId" to id))!!.channel)
        assertEquals(StaffPushChannel.ASSIGNED, StaffPushMessage.parse(data("type" to "report_closed", "channel" to "report_closed", "screen" to "report", "reportId" to id))!!.channel)
    }

    /** Ровно то, что шлёт ядро: server/src/modules/signals/service/deliver.ts, dataOf. */
    private fun signal(type: String, channel: String, sentAt: String, vararg extra: Pair<String, String>) = StaffPushMessage.parse(mapOf("type" to type, "channel" to channel,
        "signalId" to "3f2b8c1e-0000-4000-8000-000000000009", "signalKind" to type, "title" to "Сигнал", "lockText" to "Сигнал", "sentAt" to sentAt, *extra))!!

    @Test fun repeatedSignalReplacesTheLineButIsANewEventForTheFifteenMinuteCheck() {
        val task = arrayOf("screen" to "task", "number" to "577")
        val first = signal("emergency", "emergency", "2026-12-23T05:00:00.000Z", *task)
        val again = signal("emergency", "emergency", "2026-12-23T05:05:00.000Z", *task)
        assertEquals(StaffPushChannel.INCIDENT, first.channel)
        assertEquals("application", first.screen)
        assertEquals(first.notificationKey, again.notificationKey)
        assertEquals(1, first.deliveredKeys.size)
        assertFalse(first.deliveredKeys == again.deliveredKeys)
    }

    /** Отправка могла удаться не с первого раза: ключ считается от вызова, как в списке сигналов. */
    @Test fun signalKeyIsTheTimeOfTheCallNotOfTheSending() {
        val late = signal("emergency", "emergency", "2026-12-23T05:03:30.000Z", "screen" to "task", "number" to "577", "calledAt" to "2026-12-23T05:00:00.000Z")
        assertEquals("signal:3f2b8c1e-0000-4000-8000-000000000009:1798002000000", late.signalKey)
        assertNull(StaffPushMessage.parse(data("type" to "assigned", "number" to "577", "calledAt" to "2026-12-23T05:00:00.000Z"))!!.signalKey)
    }

    @Test fun signalsThatNeedAnAnswerUseTheUrgentChannel() {
        for (type in listOf("escalated", "unclassified", "not_accepted", "needs_manual", "transfer_request", "transfer_dispute", "outage_check", "unparsed")) {
            val message = signal(type, "escalated", "2026-12-23T05:00:00.000Z", "screen" to "home")
            assertEquals(StaffPushChannel.ESCALATED, message.channel)
            assertTrue(message.channel.urgent)
            assertEquals("home", message.screen)
        }
        assertEquals(listOf("review:577", "signal:3f2b8c1e-0000-4000-8000-000000000009:1798002000000"),
            signal("review", "review", "2026-12-23T05:00:00.000Z", "screen" to "task", "number" to "577").deliveredKeys)
    }
}
