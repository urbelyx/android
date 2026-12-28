package ru.urbelyx.staff.network

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Сбой после записи тела запроса. Дальше имитируем повтор с ключом, который сохранил экран. */
class BetaLossTest {
    private fun lost(action: String, invoke: (StaffMobileApi) -> Any) {
        CoreIds.clear()
        CoreIds.remember(JSONObject(CoreStub.task("assigned")))
        val sent = mutableListOf<CoreStub.Call>()
        val api = StaffMobileApi(CoreStub.ROOT) { url ->
            CoreStub.Call(url) {
                if (sent.size == 1) throw IOException("Учебный обрыв")
                200 to CoreStub.task(if (action == "cancel") "cancelled" else "new")
            }.also { sent.add(it) }
        }
        try {
            invoke(api)
            fail("Успех без ответа")
        } catch (_: IOException) { }
        invoke(api)
        assertEquals(2, sent.size)
        assertEquals(sent.first().url, sent.last().url)
        assertEquals(sent.first().text(), sent.last().text())
        for (request in sent) {
            assertEquals("beta-repeat", request.getRequestProperty("Idempotency-Key"))
            if (action != "create") assertEquals(3, JSONObject(request.text()).getInt("expectedVersion"))
        }
    }

    @Test fun create() = lost("create") { it.createTask("test", """{"title":"Дверь","address":{"text":"Учебная, 1"}}""", "beta-repeat") }
    @Test fun cancel() = lost("cancel") { it.cancelTask("test", 41, "Ошибка при вводе", "beta-repeat", 3) }
    @Test fun transfer() = lost("transfer") { it.transferTask("test", 41, CoreStub.SERVICE, "Учебная передача", "beta-repeat", 3) }
}
