package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Мелкие ошибки экранов: суть в списках и ответ жителю в закрытой заявке. Данные выдуманные. */
class TaskGistTest {
    @Test
    fun gistIsKindOfWorkAndWhatHappened() {
        assertEquals("Течь: стояк", taskGist("Течь", "Течь: стояк\nКапает с потолка"))
        assertEquals("заголовок со слов жителя", "Течь: Льёт на кухне", taskGist("Течь", "Льёт на кухне\nВторой день"))
        assertEquals("заголовок повторяет вид работ", "Течь: Мокрая стена, третий этаж", taskGist("Течь", "течь\nМокрая  стена,\nтретий этаж"))
        assertEquals("уточнять нечем", "Течь", taskGist("Течь", "Течь\nтечь"))
        assertEquals("данные жителя убраны с телефона", "Течь", taskGist("Течь", ""))
        assertEquals("вида работ нет", "Не горит лампа", taskGist("Не горит лампа", "Не горит лампа"))
        assertEquals("Течь: стояк", CoreTasks.toWorker(JSONObject(CoreStub.task("assigned"))).gist)
        assertEquals("Течь: стояк", CoreTasks.toForeman(JSONObject(CoreStub.task("assigned"))).gist)
    }

    @Test
    fun closedByPhoneShowsTheAnswerNotAReport() {
        val byPhone = JSONObject(CoreStub.task("closed", ""","resolution":"solved_by_phone","resultNote":"Перекройте кран""""))
        assertEquals("Перекройте кран", CoreTasks.toForeman(byPhone).residentAnswer)
        assertEquals("", CoreTasks.toForeman(JSONObject(CoreStub.task("closed", ""","resultNote":"Заменили кран""""))).residentAnswer)
        assertEquals("", CoreTasks.toForeman(JSONObject(CoreStub.task("closed", ""","resolution":"passed_to_partner","resultNote":"Отдали""""))).residentAnswer)
        assertEquals("Присоединена к известной аварии", CoreReports.label("emergency_joined", JSONObject()))
    }

    @Test
    fun archiveShowsAnswersFromTheChatAndSurvivesWithoutThem() {
        val closed = CoreStub.task("closed", ""","resolution":"consultation","resultNote":"Объяснили","source":{"kind":"messenger"}""")
        val talk = """{"waiting":false,"items":[{"id":"m1","from":"resident","kind":"message","text":"Когда придут?","createdAt":"2030-01-01T05:00:00Z"},
            {"id":"m2","from":"staff","kind":"message","text":"Мастер будет завтра","createdAt":"2030-01-01T06:00:00Z"}]}"""
        fun card(vararg more: Pair<String, Pair<Int, String>>): SectionDetail {
            val core = CoreStub(mapOf("GET /tasks" to (200 to """{"items":[$closed]}"""), "GET /tasks/$TASK" to (200 to closed), *more))
            val http = StaffMobileApi(ROOT) { core.open(it) }
            return http.sectionItem("n-gist-${more.size}", "archive", "41")
        }
        val full = card("GET /tasks/$TASK/resident-messages" to (200 to talk)).fields.associate { it.label to it.value }
        assertEquals("Объяснили", full["Что ответили жителю"])
        assertEquals("01.01.2030 11:00: Мастер будет завтра", full["Ответы жителю в чате"])
        val refused = card("GET /tasks/$TASK/resident-messages" to (403 to """{"code":"forbidden","message":"Нет прав"}"""), "x" to (200 to "")).fields.map { it.label }
        assertTrue("Что ответили жителю" in refused && "Ответы жителю в чате" !in refused && "Отчёт" !in refused)
    }
}
