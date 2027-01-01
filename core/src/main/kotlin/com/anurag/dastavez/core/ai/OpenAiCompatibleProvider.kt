package com.anurag.dastavez.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Works with any service that offers an OpenAI-style /chat/completions endpoint. */
object OpenAiCompatibleProviderFactory : AiProviderFactory {
    override val id = "openai-compatible"
    override val displayName = "OpenAI-compatible"
    override val defaultModel = "" // Differs per service, so the user enters it.
    override val defaultBaseUrl = "https://api.openai.com/v1"
    override fun create(config: AiConfig, http: HttpClient): AiProvider = OpenAiCompatibleProvider(config, http)
}

/** ADAPTER: maps [AiRequest] to the chat completions format. */
class OpenAiCompatibleProvider(
    private val config: AiConfig,
    private val http: HttpClient,
    private val name: String = "The AI service",
    /** Its name differs between services and models, so it is only sent where it is known. */
    private val limitField: String? = null,
) : AiProvider {
    override suspend fun generate(request: AiRequest): String {
        val body = buildJsonObject {
            put("model", config.model)
            limitField?.let { put(it, request.maxOutputTokens) }
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", request.system) }
                addJsonObject { put("role", "user"); put("content", request.prompt) }
            }
        }
        val response = http.postJson(
            url = "${config.baseUrl.trimEnd('/')}/chat/completions",
            headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
            body = body.toString(),
        ).requireSuccess(name)
        val text = try {
            Json.parseToJsonElement(response).jsonObject["choices"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        } catch (e: IllegalArgumentException) {
            throw AiException("$name sent an answer the app could not read.", e)
        }
        return text?.takeIf { it.isNotBlank() } ?: throw AiException("$name sent an empty answer.")
    }
}
