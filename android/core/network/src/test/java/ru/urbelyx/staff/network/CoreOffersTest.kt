package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Предложенные заявки (договор 0.39.0): список, принять, отказаться. */
class CoreOffersTest {
    private val offer = """{"id":"offer-1","taskId":"$TASK","number":41,"title":"Течь","categories":["Сантехник"],"detail":"Протекает стояк","urgency":"normal","serviceName":"ЖЭУ-1","address":null,"dueAt":"2030-01-01T10:00:00Z",
        "complexity":2,"offeredAt":"2029-12-31T10:00:00Z","expiresAt":"2029-12-31T10:10:00Z","expired":false}"""

    private val card = WorkerOffer("offer-1", TASK, 41, "Течь", "", "")

    @Test fun listShowsOnlyWhatIsKnownBeforeAccepting() {
        val stub = CoreStub(mapOf("GET /me/offers" to (200 to """{"items":[$offer]}""")))
        val item = WorkerApi(ROOT) { stub.open(it) }.offers("o-1").single()
        assertEquals(WorkerOffer("offer-1", TASK, 41, "Течь: Протекает стояк", "", "2030-01-01T10:00:00Z", work = "Сантехник · сложность: обычная"), item)
        assertEquals(false, item.free)
    }

    @Test fun wordsOfTheDispatcherAreShownBeforeAccepting() {
        val told = offer.replace("\"complexity\":2", "\"note\":\"Капает кран, нужна прокладка\",\"complexity\":2")
        val stub = CoreStub(mapOf("GET /me/offers" to (200 to """{"items":[$told]}""")))
        assertEquals("Капает кран, нужна прокладка", WorkerApi(ROOT) { stub.open(it) }.offers("o-1").single().note)
    }

    @Test fun aFreeTaskIsTakenWithTheVersionThatWasRead() {
        val open = """{"taskId":"$TASK","version":3,"number":42,"title":"Вид работ уточняется","categories":[],"detail":null,"urgency":"emergency",
            "serviceName":"ЖЭУ-1","address":"ул. Учебная, 1","dueAt":"2030-01-01T10:00:00Z","complexity":3}"""
        val stub = CoreStub(mapOf("GET /me/offers" to (200 to """{"items":[$offer],"open":[$open],"openTotal":1}"""), "POST /tasks/$TASK/take" to (200 to CoreStub.task("assigned"))))
        val api = WorkerApi(ROOT) { stub.open(it) }
        val (offered, free) = api.offers("o-8")
        assertEquals(listOf(false, true), listOf(offered.free, free.free))
        assertEquals(listOf("Вид работ уточняется", "сложность: сложная", true, true), listOf(free.topic, free.work, free.urgent, free.emergency))
        assertEquals(41L, api.acceptOffer("o-8", free, "take-key").id)
        assertEquals(3, JSONObject(stub.calls.last().text()).getInt("expectedVersion"))
        assertEquals("take-key", stub.calls.last().getRequestProperty("Idempotency-Key"))
    }

    @Test fun anAnswerToAChangedOfferIsRefusedInCoreWords() {
        val stub = CoreStub(mapOf("POST /tasks/$TASK/offer/accept" to (409 to """{"code":"offer_closed","message":"Заявку изменили. Посмотрите новую карточку и ответьте ещё раз"}""")))
        val failure = assertThrows(WorkerApiException::class.java) { WorkerApi(ROOT) { stub.open(it) }.acceptOffer("o-9", card, "k") }
        assertEquals("offer_closed", failure.code)
        assertEquals("offer-1", JSONObject(stub.calls.single().text()).getString("offerId"))
        assertTrue("новое предложение по той же заявке — другая карточка", card.key != card.copy(id = "offer-2").key)
    }

    @Test fun olderCoreOrAnotherRoleHasNoOffers() {
        assertTrue(WorkerApi(ROOT) { CoreStub(emptyMap()).open(it) }.offers("o-2").isEmpty())
        val forbidden = CoreStub(mapOf("GET /me/offers" to (403 to """{"code":"forbidden","message":"Нет права"}""")))
        assertTrue(WorkerApi(ROOT) { forbidden.open(it) }.offers("o-3").isEmpty())
        val down = CoreStub(mapOf("GET /me/offers" to (503 to "")))
        assertEquals(503, assertThrows(WorkerApiException::class.java) { WorkerApi(ROOT) { down.open(it) }.offers("o-4") }.status)
    }

    @Test fun acceptMakesTheTaskMineAndTheSecondOneHearsWhy() {
        val stub = CoreStub(mapOf("POST /tasks/$TASK/offer/accept" to (200 to CoreStub.task("assigned"))))
        val mine = WorkerApi(ROOT) { stub.open(it) }.acceptOffer("o-5", card, "accept-key")
        assertEquals(41L, mine.id)
        assertEquals("ул. Учебная, 1, кв. 5", mine.address)
        assertEquals("accept-key", stub.calls.single().getRequestProperty("Idempotency-Key"))
        val late = CoreStub(mapOf("POST /tasks/$TASK/offer/accept" to (409 to """{"code":"already_taken","message":"Заявку уже взял другой исполнитель"}""")))
        val failure = assertThrows(WorkerApiException::class.java) { WorkerApi(ROOT) { late.open(it) }.acceptOffer("o-6", card, "k") }
        assertEquals("already_taken", failure.code)
        assertEquals("Заявку уже взял другой исполнитель", failure.message)
    }

    @Test fun declineSendsTheReasonCodeAndReturnsWhatIsLeft() {
        val stub = CoreStub(mapOf("POST /tasks/$TASK/offer/decline" to (200 to """{"items":[]}""")))
        assertTrue(WorkerApi(ROOT) { stub.open(it) }.declineOffer("o-7", card, OfferDeclineReason.NO_PARTS, "decline-key").isEmpty())
        assertEquals("no_parts", JSONObject(stub.calls.single().text()).getString("reason"))
        assertEquals("offer-1", JSONObject(stub.calls.single().text()).getString("offerId"))
        assertEquals(listOf("busy", "not_mine", "no_parts", "shift_ends", "other"), OfferDeclineReason.entries.map { it.code })
    }

    @Test fun chiefSeesThatCoreIsStillLookingForAWorker() {
        fun state(value: String) = CoreTasks.toForeman(JSONObject(CoreStub.task("new", ""","dispatch":{"state":"$value","waitingUntil":null,"reason":null,"pending":1}"""))).dispatch
        assertEquals(listOf("queued", "offering", "waiting_shift", "", ""), listOf("queued", "offering", "waiting_shift", "alerted", "manual").map(::state))
        assertEquals("", CoreTasks.toForeman(JSONObject(CoreStub.task("new"))).dispatch)
    }
}
