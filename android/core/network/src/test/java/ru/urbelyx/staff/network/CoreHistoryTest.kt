package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** История заявки словами: что произошло и почему. Данные выдуманные. */
class CoreHistoryTest {
    private fun row(json: String = "{}") = JSONObject(json)

    @Test
    fun handoverIsTold() {
        assertEquals("Просьба передать: ЖЭУ-3", CoreReports.label("handover_request", row("""{"serviceName":"ЖЭУ-3","reason":"Не наш стояк"}""")))
        assertEquals("Не наш стояк", CoreReports.reason("handover_request", row("""{"reason":"Не наш стояк"}""")))
        assertEquals("Диспетчер оставил у прежней службы", CoreReports.label("handover_keep", row()))
        assertEquals("Вентиль перекрыт", CoreReports.reason("emergency_resolved", row("""{"reason":"Вентиль перекрыт"}""")))
        assertEquals("Исправлено: адрес и описание", CoreReports.label("edit", row("""{"changes":[{"field":"description"},{"field":"address"}]}""")))
        assertEquals("Отказ: Пётр, занят", CoreReports.label("offer_declined", row("""{"people":["Пётр"],"reason":"busy"}""")))
    }

    /** Код причины людям не показываем: он уже переведён в самой строке. */
    @Test
    fun codesAreNotShown() {
        assertEquals("Другая организация отказалась", CoreReports.label("partner_work_ended", row("""{"reason":"refused"}""")))
        assertEquals("Работу отдали другой организации: Лифтовая", CoreReports.label("partner_work", row("""{"reason":"Лифтовая"}""")))
        assertEquals("Отделена вторая заявка: №1499", CoreReports.label("split", row("""{"reason":"№1499"}""")))
        listOf("partner_work" to "Лифтовая", "partner_work_ended" to "refused", "split" to "№1499", "wait" to "material", "wait_ended" to "expired", "offer_declined" to "busy", "dispatch_alerted" to "no_area")
            .forEach { (action, code) -> assertNull(action, CoreReports.reason(action, row("""{"reason":"$code"}"""))) }
    }

    /** Все действия из договора (task-flow.yaml, TaskHistoryItem.action) названы: «Изменена» человеку ничего не говорит. */
    @Test
    fun everyActionHasItsWords() {
        val actions = """created assign take start complete confirm return resolve referral transfer cancel classify escalate outage_check outage_off
            outage_link outage_repair note edit handover_request handover_decline handover_dispute handover_withdraw handover_keep handover_close offered
            offer_declined offers_closed dispatch_waiting dispatch_alerted complexity offer_note report_received report_held report_confirmed report_other_work
            report_taken report_opinion report_accepted report_rejected report_recheck triage triage_release signal_accepted signal_released
            signal_handover emergency_confirmed emergency_dismissed emergency_resolved danger_resolved danger_dismissed dangers_merged danger_split
            partner_work partner_work_ended split wait wait_ended emergency photo_added photo_removed resident_reply resident_message resident_rated report_moved report_replaced"""
        actions.split(Regex("\\s+")).forEach { assertFalse(it, CoreReports.label(it, row()) in setOf("Изменена", "Отчёт с телефона")) }
    }
}
