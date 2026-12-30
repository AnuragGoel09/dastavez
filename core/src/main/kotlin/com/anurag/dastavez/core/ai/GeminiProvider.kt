package com.anurag.dastavez.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

object GeminiProviderFactory : AiProviderFactory {
    override val id = "gemini"
    override val displayName = "Google Gemini"
    override val defaultModel = "gemini-3.5-flash-lite"
    override val defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta"
    override fun create(config: AiConfig, http: HttpClient): AiProvider = GeminiProvider(config, http)
}

/** ADAPTER: maps [AiRequest] to Gemini's Interactions API. */
class GeminiProvider(private val config: AiConfig, private val http: HttpClient) : AiProvider {
    override suspend fun generate(request: AiRequest): String {
        val body = buildJsonObject {
            put("model", config.model)
            put("system_instruction", request.system)
            put("input", request.prompt)
            put("store", false)
            putJsonObject("generation_config") { put("max_output_tokens", request.maxOutputTokens) }
        }
        val response = http.postJson(
            url = "${config.baseUrl.trimEnd('/')}/interactions",
            headers = mapOf("x-goog-api-key" to config.apiKey),
            body = body.toString(),
        ).requireSuccess("Gemini")
        return parse(response)
    }

    private fun parse(response: String): String {
        val text = try {
            Json.parseToJsonElement(response).jsonObject["steps"]?.jsonArray.orEmpty()
                .map { it.jsonObject }
                .filter { it["type"]?.jsonPrimitive?.contentOrNull == "model_output" }
                .flatMap { it["content"]?.jsonArray.orEmpty() }
                .map { it.jsonObject }
                .filter { it["type"]?.jsonPrimitive?.contentOrNull == "text" }
                .mapNotNull { it["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("")
        } catch (e: IllegalArgumentException) {
            throw AiException("Gemini sent an answer the app could not read.", e)
        }
        if (text.isBlank()) throw AiException("Gemini sent an empty answer.")
        return text
    }
}
