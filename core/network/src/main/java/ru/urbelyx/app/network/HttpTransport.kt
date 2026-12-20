package ru.urbelyx.app.network

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Ответ сервера: код и тело как текст. */
data class HttpResponse(val status: Int, val body: String)

/** Ответ с телом как байты (снимок). */
class BinaryResponse(val status: Int, val contentType: String?, val body: ByteArray)

/** Один HTTP-запрос. Отдельный интерфейс — чтобы проверять разбор ответов без сети. */
fun interface HttpTransport {
    fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse

    /** То же с телом-байтами. По умолчанию — через текстовый [send] (для проверок без сети). */
    fun sendBytes(method: String, url: String, headers: Map<String, String>, body: ByteArray?): BinaryResponse {
        val r = send(method, url, headers, body?.let { String(it, Charsets.ISO_8859_1) })
        return BinaryResponse(r.status, null, r.body.toByteArray(Charsets.ISO_8859_1))
    }
}

/** Обычный HttpURLConnection: 15 с на соединение, 30 с на ответ, без кэша. */
class UrlConnectionTransport : HttpTransport {
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
        val r = sendBytes(method, url, headers, body?.toByteArray(Charsets.UTF_8))
        return HttpResponse(r.status, r.body.toString(Charsets.UTF_8))
    }

    override fun sendBytes(method: String, url: String, headers: Map<String, String>, body: ByteArray?): BinaryResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val output = ByteArrayOutputStream()
                input.copyTo(output)
                output.toByteArray()
            } ?: ByteArray(0)
            return BinaryResponse(status, connection.contentType, bytes)
        } finally {
            connection.disconnect()
        }
    }
}
