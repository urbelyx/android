package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FieldWorkTest {
    private val serverJson = """
        {"kind":"cutoff","action":"Отключить электроэнергию","holderName":"Иванов И.И.","debt":15230.5,"months":5,"powerOffSince":null,
         "noticeDeliveredOn":"2026-10-29","noticeMethod":"заказным письмом","allowedFrom":"2026-11-18","cancelled":false,
         "requires":{"meterReading":true,"sealNumber":true},
         "outcomes":[{"code":"done","label":"Выполнено"},{"code":"refused","label":"Не пустили"}],"result":null}
    """.trimIndent()

    @Test fun parsesServerFieldWorkAndSurvivesTheCache() {
        val work = FieldWork.fromJson(JSONObject(serverJson))!!
        assertEquals("cutoff", work.kind)
        assertEquals(15230.5, work.debt!!, 0.001)
        assertNull(work.powerOffSince)
        assertEquals(listOf("done", "refused"), work.outcomes.map { it.code })
        assertEquals(work, FieldWork.fromJsonText(work.toJson().toString()))
        assertNull(FieldWork.fromJson(JSONObject("""{"kind":"repair"}""")))
        assertNull(FieldWork.fromJsonText("not json"))
    }

    @Test fun resultChecksMatchTheServer() {
        val cutoff = FieldWork.fromJson(JSONObject(serverJson))!!
        val restore = cutoff.copy(kind = "restore", requiresSealNumber = false)
        assertEquals("Выберите результат", FieldResult("maybe", null, null).missing(cutoff))
        assertEquals("Укажите показания счётчика", FieldResult("done", null, null).missing(cutoff))
        assertEquals("Укажите номер пломбы", FieldResult("done", "12345", null).missing(cutoff))
        assertEquals("Показания: только цифры, например 12345 или 12345,6", FieldResult("done", "12a", "П1").missing(cutoff))
        assertNull(FieldResult("done", "12345,6", "П 0042").missing(cutoff))
        assertNull(FieldResult("done", "12345", null).missing(restore))
        assertNull(FieldResult("refused", null, null).missing(cutoff))
    }
}
