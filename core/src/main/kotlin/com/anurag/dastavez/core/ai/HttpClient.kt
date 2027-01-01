package com.anurag.dastavez.core.ai

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpResponse(val status: Int, val body: String)

/** Small seam so providers can be tested without a network. */
fun interface HttpClient {
    suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse
}

class UrlConnectionHttpClient : HttpClient {
    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                // Never forward the API key to a redirected host.
                connection.instanceFollowRedirects = false
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                connection.outputStream.use { it.write(body.toByteArray()) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                HttpResponse(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            } catch (e: IOException) {
                throw AiException("Could not reach the AI service. Check your internet connection.", e)
            } finally {
                connection.disconnect()
            }
        }
}

/** Shared by providers. Never includes the response body or key in the message. */
internal fun HttpResponse.requireSuccess(vendor: String): String = when (status) {
    in 200..299 -> body
    400 -> throw AiException("$vendor rejected the request (400). Check the API key and model name.", status = status)
    401 -> throw AiException("$vendor rejected the API key (401).", status = status)
    402, 403 -> throw AiException("$vendor refused access ($status). Check the API key, and whether your plan includes this model.", status = status)
    404 -> throw AiException("$vendor could not find this model or address (404).", status = status)
    429 -> throw AiException("$vendor usage limit reached (429). Try again later.", status = status)
    else -> throw AiException("$vendor returned an error ($status).", status = status)
}
