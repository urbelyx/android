package ru.urbelyx.staff.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Поддельное ядро для тестов: ответ по «МЕТОД путь?запрос», все вызовы записываются. */
internal class CoreStub(private val routes: Map<String, Pair<Int, String>>) {
    val calls = mutableListOf<Call>()

    fun open(url: URL): HttpURLConnection = Call(url) { method ->
        val key = "$method ${url.path}" + (url.query?.let { "?$it" } ?: "")
        routes[key] ?: routes["$method ${url.path}"] ?: (404 to """{"code":"not_found","message":"нет: $key"}""")
    }.also(calls::add)

    fun paths(): List<String> = calls.map { "${it.requestMethod} ${it.url.path}" + (it.url.query?.let { q -> "?$q" } ?: "") }

    class Call(url: URL, private val reply: (String) -> Pair<Int, String>) : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()
        private val answer by lazy { reply(requestMethod) }
        fun text(): String = body.toString(Charsets.UTF_8.name())
        /** Подключение Android знает PATCH, подключение Java на компьютере — нет. */
        override fun setRequestMethod(value: String) { if (value == "PATCH") method = value else super.setRequestMethod(value) }
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int = answer.first
        override fun getInputStream(): InputStream = ByteArrayInputStream(answer.second.toByteArray())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(answer.second.toByteArray())
        override fun getOutputStream(): OutputStream = body
    }

    companion object {
        const val ROOT = "https://core.example.test"
        const val TASK = "11111111-1111-4111-8111-111111111111"
        const val ME = "22222222-2222-4222-8222-222222222222"
        const val SERVICE = "33333333-3333-4333-8333-333333333333"
        const val PERSON = "44444444-4444-4444-8444-444444444444"

        fun task(status: String, extra: String = "") = """{"id":"$TASK","number":41,"version":3,"title":"Течь: стояк","description":"Капает с потолка",
            "workTypeTitle":"Течь","serviceId":"$SERVICE","serviceName":"ЖЭУ-1","address":{"text":"ул. Учебная, 1","premise":"5"},
            "status":"$status","escalationLevel":0,"dueAt":"2030-01-01T10:00:00Z","receivedAt":"2029-12-31T10:00:00Z","createdAt":"2029-12-31T10:00:00Z"$extra}"""

        fun me(vararg grants: Pair<String, String>) = """{"userId":"$ME","orgId":"o","name":"Иван","roles":[],"grants":[""" +
            grants.joinToString(",") { """{"permission":"${it.first}","scope":"${it.second}"${if (it.second == "service") ""","serviceIds":["$SERVICE"]""" else ""}}""" } +
            """],"memberships":[{"serviceId":"$SERVICE","serviceName":"ЖЭУ-1"}]}"""
    }
}
